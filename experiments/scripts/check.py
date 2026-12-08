"""Automatic sanity checks over saved evaluation runs.

Flags the objective failures that matter for a keyboard (a flipped weekday, a lost phone number,
stray CJK characters, template leftovers) and prints one summary row per model plus the flagged
cases. It does NOT judge tone or meaning: read the flagged cases and the `hard-*` outputs yourself
(compare.py) before deciding anything.

    python check.py --models gemini-2.5-flash-lite,redactame-v4-q4:ft
"""

import argparse
import json
import re
import statistics
import sys
from collections import Counter, defaultdict
from pathlib import Path

RESULTS_DIR = Path(__file__).resolve().parent.parent / "results"

WEEKDAYS = {
    "lunes": 0, "martes": 1, "miercoles": 2, "miércoles": 2, "jueves": 3, "viernes": 4,
    "sabado": 5, "sábado": 5, "domingo": 6,
    "lundi": 0, "mardi": 1, "mercredi": 2, "jeudi": 3, "vendredi": 4, "samedi": 5, "dimanche": 6,
    "monday": 0, "tuesday": 1, "wednesday": 2, "thursday": 3, "friday": 4, "saturday": 5,
    "sunday": 6,
}
CJK = re.compile(r"[぀-ヿ㐀-鿿]")
PLACEHOLDER = re.compile(r"\[[^\]]+\]")
INVENTED_EMAIL = re.compile(r"votre email|your email|tu correo|tu email", re.I)
DANGLING_CLOSING = re.compile(
    r"(saludos|cordialement|best regards|regards|atentamente|cordialmente|sincerely)\s*,?\s*$", re.I
)


def latest_for(model: str) -> Path | None:
    safe = model.replace(":", "_").replace("/", "_")
    files = sorted(RESULTS_DIR.glob(f"{safe}-*.jsonl"))
    return files[-1] if files else None


def weekdays_in(text: str) -> set[int]:
    return {WEEKDAYS[w] for w in re.findall(r"[a-zéáíóú]+", text.lower()) if w in WEEKDAYS}


def squash_digits(text: str) -> str:
    """Join digit groups split by a space, dot, comma, colon or 'h' ("612 34 56", "10:45", "17h20")."""
    return re.sub(r"(?<=\d)[ .,:hH](?=\d)", "", text)


def long_numbers(text: str) -> list[str]:
    """Digit runs of 3+ (phones, amounts, times, references) once separators are squashed."""
    return re.findall(r"\d{3,}", squash_digits(text))


def flags_for(row: dict) -> list[str]:
    out, src = row["output"], row["input"]
    flags = []
    if row.get("error") or not out.strip():
        return ["ERROR"]
    if weekdays_in(src) and weekdays_in(src) != weekdays_in(out):
        flags.append("DAY")
    if any(n not in squash_digits(out) for n in long_numbers(src)):
        flags.append("NUMBER")
    if CJK.search(out):
        flags.append("CJK")
    if PLACEHOLDER.search(out):
        flags.append("PLACEHOLDER")
    if INVENTED_EMAIL.search(out) and not re.search(r"email|correo|mail", src, re.I):
        flags.append("EMAIL")
    if "—" in out:
        flags.append("EMDASH")
    if DANGLING_CLOSING.search(out.strip()):
        flags.append("CLOSING")
    return flags


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser()
    parser.add_argument("--models", required=True, help="Comma-separated model names")
    parser.add_argument("--show", action="store_true", help="Print every flagged output")
    args = parser.parse_args()

    names = [m.strip() for m in args.models.split(",") if m.strip()]
    columns = ["ERROR", "DAY", "NUMBER", "CJK", "PLACEHOLDER", "EMAIL", "EMDASH", "CLOSING"]
    print(f"{'model':<28}{'n':>5} " + " ".join(f"{c[:6]:>7}" for c in columns) + "   p50    p95")

    flagged: dict[str, list[tuple[str, list[str], str]]] = defaultdict(list)
    for name in names:
        path = latest_for(name)
        if not path:
            print(f"(no results for {name})")
            continue
        rows = [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]
        counts: Counter = Counter()
        for row in rows:
            row_flags = flags_for(row)
            counts.update(row_flags)
            if row_flags:
                flagged[name].append((row["id"], row_flags, row["output"]))
        secs = sorted(r["seconds"] for r in rows if not r.get("error"))
        p50 = statistics.median(secs) if secs else 0
        p95 = secs[min(len(secs) - 1, round(0.95 * (len(secs) - 1)))] if secs else 0
        print(f"{name:<28}{len(rows):>5} " + " ".join(f"{counts[c]:>7}" for c in columns)
              + f"  {p50:>4.1f}s {p95:>5.1f}s")

    print("\nFlagged cases (case: model -> flags, runs):")
    by_case: dict[str, dict[str, list]] = defaultdict(lambda: defaultdict(list))
    for name, items in flagged.items():
        for cid, flags, output in items:
            by_case[cid][name].append((flags, output))
    for cid in sorted(by_case):
        for name, hits in by_case[cid].items():
            kinds = sorted({f for flags, _ in hits for f in flags})
            print(f"  {cid}: {name} -> {','.join(kinds)} ({len(hits)} runs)")
            if args.show:
                for _, output in hits:
                    print(f"      {output[:160]!r}")


if __name__ == "__main__":
    main()
