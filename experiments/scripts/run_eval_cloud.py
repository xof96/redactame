"""Run the Redactame evaluation dataset against a hosted (cloud) model.

Same idea as run_eval.py but for HTTP APIs instead of a local Ollama server. It reuses
`build_messages()` from prompt.py, so a cloud model receives exactly the prompt a local model
does, and it saves results in the same format so compare.py / variance.py / check.py work on them.

Python standard library only. API keys come from experiments/.env (git-ignored; copy
experiments/.env.example) or from real environment variables, and are never printed, logged or
put in a URL:

    GEMINI_API_KEY      --provider gemini
    OPENAI_API_KEY      --provider openai
    ANTHROPIC_API_KEY   --provider anthropic

Usage:
    python run_eval_cloud.py --provider gemini --model <model-id> --limit 3
    python run_eval_cloud.py --provider openai --model <model-id> --repeats 3
"""

import argparse
import json
import os
import statistics
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from prompt import PROMPT_VERSION, build_messages  # noqa: E402

SCRIPTS_DIR = Path(__file__).resolve().parent
EXPERIMENTS_DIR = SCRIPTS_DIR.parent

ENV_KEYS = {
    "gemini": "GEMINI_API_KEY",
    "openai": "OPENAI_API_KEY",
    "anthropic": "ANTHROPIC_API_KEY",
}

RETRYABLE_STATUS = {429, 500, 502, 503, 529}
MAX_ATTEMPTS = 5


def load_dotenv(path: Path) -> None:
    """Load KEY=VALUE lines from a local .env into os.environ (real env vars win).

    Tiny stdlib replacement for python-dotenv. The .env file is git-ignored, so keys stay local.
    """
    if not path.exists():
        return
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        name, _, value = line.partition("=")
        value = value.strip().strip('"').strip("'")
        if value:
            os.environ.setdefault(name.strip(), value)


def post_json(url: str, headers: dict, payload: dict) -> dict:
    """POST JSON and return the decoded body, retrying on rate limits and transient errors."""
    data = json.dumps(payload).encode("utf-8")
    for attempt in range(1, MAX_ATTEMPTS + 1):
        request = urllib.request.Request(
            url, data=data, headers={"Content-Type": "application/json", **headers}
        )
        try:
            with urllib.request.urlopen(request, timeout=45) as response:
                return json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as error:
            body = error.read().decode("utf-8", errors="replace")[:500]
            if error.code in RETRYABLE_STATUS and attempt < MAX_ATTEMPTS:
                retry_after = error.headers.get("Retry-After")
                wait = float(retry_after) if retry_after and retry_after.isdigit() else 2 ** attempt
                print(f"  (HTTP {error.code}, retrying in {wait:.0f}s)")
                time.sleep(wait)
                continue
            raise RuntimeError(f"HTTP {error.code}: {body}") from None
        except (urllib.error.URLError, TimeoutError, OSError) as error:
            # Includes read timeouts, which urllib raises as a bare TimeoutError.
            if attempt < MAX_ATTEMPTS:
                time.sleep(2 ** attempt)
                continue
            raise RuntimeError(f"Network error: {getattr(error, 'reason', error)}") from None
    raise RuntimeError("unreachable")


def split_system(messages: list[dict]) -> tuple[str, list[dict]]:
    system = "\n".join(m["content"] for m in messages if m["role"] == "system")
    rest = [m for m in messages if m["role"] != "system"]
    return system, rest


def call_gemini(model, messages, key, args):
    system, rest = split_system(messages)
    config = {"temperature": args.temperature, "maxOutputTokens": args.max_tokens}
    # Gemini 2.5 takes a token budget; Gemini 3.x takes a level and rejects the budget.
    if args.thinking_budget is not None:
        config["thinkingConfig"] = {"thinkingBudget": args.thinking_budget}
    elif args.thinking_level:
        config["thinkingConfig"] = {"thinkingLevel": args.thinking_level}
    payload = {
        "system_instruction": {"parts": [{"text": system}]},
        "contents": [{"role": "user", "parts": [{"text": m["content"]}]} for m in rest],
        "generationConfig": config,
    }
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
    body = post_json(url, {"x-goog-api-key": key}, payload)
    candidates = body.get("candidates") or []
    parts = (candidates[0].get("content", {}).get("parts", []) if candidates else [])
    text = "".join(p.get("text", "") for p in parts if not p.get("thought")).strip()
    usage = body.get("usageMetadata", {})
    # Internal "thinking" tokens are billed as output, so they count toward the cost.
    out_tokens = (usage.get("candidatesTokenCount") or 0) + (usage.get("thoughtsTokenCount") or 0)
    return text, usage.get("promptTokenCount"), out_tokens


def call_openai(model, messages, key, args):
    payload = {"model": model, "messages": messages, "max_completion_tokens": args.max_tokens}
    if args.temperature is not None:
        payload["temperature"] = args.temperature
    body = post_json(
        "https://api.openai.com/v1/chat/completions",
        {"Authorization": f"Bearer {key}"},
        payload,
    )
    choices = body.get("choices") or []
    text = (choices[0].get("message", {}).get("content") or "").strip() if choices else ""
    usage = body.get("usage", {})
    return text, usage.get("prompt_tokens"), usage.get("completion_tokens")


def call_anthropic(model, messages, key, args):
    system, rest = split_system(messages)
    payload = {
        "model": model,
        "max_tokens": args.max_tokens,
        "system": system,
        "messages": rest,
    }
    if args.temperature is not None:
        payload["temperature"] = args.temperature
    body = post_json(
        "https://api.anthropic.com/v1/messages",
        {"x-api-key": key, "anthropic-version": "2023-06-01"},
        payload,
    )
    text = "".join(b.get("text", "") for b in body.get("content", []) if b.get("type") == "text").strip()
    usage = body.get("usage", {})
    return text, usage.get("input_tokens"), usage.get("output_tokens")


CALLERS = {"gemini": call_gemini, "openai": call_openai, "anthropic": call_anthropic}


def load_cases(dataset: Path, limit: int) -> list[dict]:
    lines = dataset.read_text(encoding="utf-8").splitlines()
    cases = [json.loads(line) for line in lines if line.strip()]
    return cases[:limit] if limit else cases


def percentile(values: list[float], pct: float) -> float:
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, round(pct * (len(ordered) - 1)))]


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description="Evaluate a cloud model on the Redactame dataset.")
    parser.add_argument("--provider", required=True, choices=sorted(CALLERS))
    parser.add_argument("--model", required=True, help="Provider model id")
    parser.add_argument("--dataset", default=str(EXPERIMENTS_DIR / "evals" / "dataset.jsonl"))
    parser.add_argument("--limit", type=int, default=0, help="Only run the first N cases")
    parser.add_argument("--repeats", type=int, default=1, help="Run each case N times")
    parser.add_argument("--temperature", type=float, default=0.2,
                        help="Sampling temperature (same as the local evals)")
    parser.add_argument("--no-temperature", action="store_true",
                        help="Do not send temperature (some models only accept their default)")
    parser.add_argument("--max-tokens", type=int, default=512,
                        help="Output cap. Higher than the local 220 because some models count "
                             "internal reasoning tokens against it")
    parser.add_argument("--thinking-budget", type=int, default=None,
                        help="Gemini only: thinking token budget (0 turns thinking off where allowed)")
    parser.add_argument("--thinking-level", default=None,
                        help="Gemini 3.x only: minimal, low, medium or high")
    parser.add_argument("--min-interval", type=float, default=0.0,
                        help="Minimum seconds between requests, to stay under free-tier limits")
    args = parser.parse_args()
    if args.no_temperature:
        args.temperature = None

    load_dotenv(EXPERIMENTS_DIR / ".env")
    key = os.environ.get(ENV_KEYS[args.provider])
    if not key:
        sys.exit(f"Missing {ENV_KEYS[args.provider]}. Add it to experiments/.env "
                 f"(see experiments/.env.example).")

    call = CALLERS[args.provider]
    cases = load_cases(Path(args.dataset), args.limit)
    results = []
    results_dir = EXPERIMENTS_DIR / "results"
    results_dir.mkdir(exist_ok=True)
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    safe_model = args.model.replace(":", "_").replace("/", "_")
    out_file = results_dir / f"{safe_model}-{stamp}.jsonl"
    last_request = 0.0

    for case in cases:
        for run in range(args.repeats):
            wait = args.min_interval - (time.perf_counter() - last_request)
            if wait > 0:
                time.sleep(wait)
            start = time.perf_counter()
            last_request = start
            try:
                text, tokens_in, tokens_out = call(args.model, build_messages(case), key, args)
                error = None
            except RuntimeError as exc:
                text, tokens_in, tokens_out, error = "", None, None, str(exc)
            elapsed = time.perf_counter() - start

            results.append(
                {
                    **case,
                    "model": args.model,
                    "provider": args.provider,
                    "prompt_version": PROMPT_VERSION,
                    "run": run,
                    "output": text,
                    "error": error,
                    "seconds": round(elapsed, 2),
                    "tokens_per_s": None,
                    "input_tokens": tokens_in,
                    "output_tokens": tokens_out,
                }
            )

            # Append each result right away so a crash never loses a long run.
            with out_file.open("a", encoding="utf-8") as handle:
                handle.write(json.dumps(results[-1], ensure_ascii=False) + "\n")

            tag = f"[{case['id']}#{run}]" if args.repeats > 1 else f"[{case['id']}]"
            print("=" * 72)
            print(f"{tag} {case.get('source', 'auto')} -> {case['target']}"
                  f" / {case['style']}  ({elapsed:.1f}s)")
            print(f"INPUT : {case['input']}")
            print(f"OUTPUT: {text}" if not error else f"ERROR : {error}")

    ok = [r for r in results if not r["error"]]
    print("=" * 72)
    print(f"Saved {len(results)} results ({len(results) - len(ok)} errors) to "
          f"{out_file.relative_to(EXPERIMENTS_DIR)}")
    if ok:
        secs = [r["seconds"] for r in ok]
        print(f"latency p50={statistics.median(secs):.2f}s  p95={percentile(secs, 0.95):.2f}s")
        tin = sum(r["input_tokens"] or 0 for r in ok)
        tout = sum(r["output_tokens"] or 0 for r in ok)
        print(f"tokens: {tin} in, {tout} out  ({tin / len(ok):.0f} in / {tout / len(ok):.0f} out per call)")


if __name__ == "__main__":
    main()
