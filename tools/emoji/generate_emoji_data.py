"""Builds app/src/main/assets/emoji/emoji.tsv for the keyboard's emoji panel.

Inputs (public Unicode data, downloaded by hand into one folder, see tools/emoji/README.md):
  emoji-test.txt   from https://unicode.org/Public/emoji/latest/
  es.json, es-419.json, en.json   CLDR annotations, from
                   https://github.com/unicode-org/cldr-json (cldr-annotations-full/annotations/<lang>)
  derived-es.json, derived-es-419.json, derived-en.json   the same repository,
                   cldr-annotations-derived-full/annotationsDerived/<lang> (flags, keycaps)

Usage: python -I generate_emoji_data.py <input folder> <output file>

Output format (UTF-8, tab separated, one emoji per line, lines starting with @ open a category):
  @<category id>
  <emoji> TAB <five skin tone variants separated by spaces, or empty> TAB <keywords separated by |>
"""
import json
import sys
from pathlib import Path

GROUPS = {
    "Smileys & Emotion": "smileys",
    "People & Body": "people",
    "Animals & Nature": "animals",
    "Food & Drink": "food",
    "Travel & Places": "travel",
    "Activities": "activities",
    "Objects": "objects",
    "Symbols": "symbols",
    "Flags": "flags",
}
TONES = range(0x1F3FB, 0x1F400)
VS16 = 0xFE0F


def parse_emoji_test(path):
    """Returns {category: [(codepoints, name)]} keeping fully-qualified entries only."""
    result = {}
    group = None
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("# group:"):
            group = GROUPS.get(line.split(":", 1)[1].strip())
            continue
        if not line or line.startswith("#") or group is None:
            continue
        head, _, tail = line.partition("#")
        codes, _, status = head.partition(";")
        if status.strip() != "fully-qualified":
            continue
        name = tail.split(" ", 3)[3].strip() if len(tail.split(" ", 3)) > 3 else ""
        cps = tuple(int(c, 16) for c in codes.split())
        result.setdefault(group, []).append((cps, name))
    return result


def load_annotations(path):
    data = json.loads(path.read_text(encoding="utf-8"))
    root = data.get("annotations") or data["annotationsDerived"]
    return root["annotations"]


def lookup(annotations, emoji):
    for key in (emoji, emoji.replace("\uFE0F", ""), emoji + "\uFE0F"):
        if key in annotations:
            entry = annotations[key]
            return entry.get("default", []) + entry.get("tts", [])
    return []


def main(folder, out):
    folder = Path(folder)
    groups = parse_emoji_test(folder / "emoji-test.txt")
    es = load_annotations(folder / "es.json")
    es419 = load_annotations(folder / "es-419.json")
    en = load_annotations(folder / "en.json")
    derived = [load_annotations(folder / f"derived-{lang}.json") for lang in ("es-419", "es", "en")]

    lines = []
    total = 0
    for category in GROUPS.values():
        entries = groups.get(category, [])
        # Tone variants hang from their base emoji, matched without the variation selector.
        bases = {}
        variants = {}
        for cps, name in entries:
            tones = [c for c in cps if c in TONES]
            key = tuple(c for c in cps if c not in TONES and c != VS16)
            if not tones:
                bases[key] = (cps, name)
            elif len(set(tones)) == 1 and len(tones) <= 2:
                variants.setdefault(key, {})[tones[0]] = "".join(chr(c) for c in cps)
        lines.append("@" + category)
        for key, (cps, name) in bases.items():
            emoji = "".join(chr(c) for c in cps)
            tone_list = variants.get(key, {})
            tone_text = " ".join(tone_list[t] for t in sorted(tone_list)) if len(tone_list) == 5 else ""
            words = []
            for source in (es419, es, en, *derived):
                words += lookup(source, emoji)
            words.append(name)
            seen, keywords = set(), []
            for word in words:
                word = word.replace("|", " ").replace("\t", " ").strip().lower()
                if word and word not in seen:
                    seen.add(word)
                    keywords.append(word)
            lines.append(f"{emoji}\t{tone_text}\t{'|'.join(keywords)}")
            total += 1
    Path(out).write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"{total} emojis, {Path(out).stat().st_size // 1024} KB")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
