# 5. Cloud rewriting for the MVP

- Status: Deferred on 2026-12-08, the MVP stays on-device ([ADR 6](0006-on-device-base-model.md))
- Date: 2026-12-07
- Would amend: [3. Local-first, on-device processing](0003-local-first-processing.md)

## Context

Every small local model we evaluated (1.5B, 3B, gemma2:2b) kept some defect that a keyboard
cannot afford, such as a shifted weekday, a lost number or stray CJK characters. The model
work was blocking the keyboard itself. We want an MVP that can be used daily now, at no cost.

## Decision

- The MVP rewrites with **Google Gemini `gemini-3.1-flash-lite` on the free tier**.
- The user brings their own API key (BYOK). The app never ships a key.
- The engine is one more adapter behind `TextRewriteEngine`. The domain stays unaware of it.
- Requests use temperature 0.2 and `thinkingLevel: minimal`, with the key in the
  `x-goog-api-key` header and never in a URL or a log.
- The paid tier is a later improvement, not part of the MVP.

Local, on-device inference remains the long-term default. It returns after the MVP as the
offline engine.

## Required safeguards

- Show a consent screen before the first request. It must say that the text goes to Google,
  that free-tier content is used to improve Google products and that people may review it.
- Never send anything from password or sensitive input fields.
- Send only when the user asks for a rewrite.
- Store the key encrypted with the Android Keystore.
- Show a clear message on timeout, rate limit or missing network, and keep the original text.

## Evaluation

60 cases, 3 runs each (180 outputs per model), measured on 2026-11-12 with
`experiments/scripts/run_eval_cloud.py` and `check.py`.

| Model | Day errors | Lost numbers | CJK | p50 | p95 | USD per 1000 (paid) |
|---|---|---|---|---|---|---|
| gemini-3.1-flash-lite | 0 | 0 | 0 | 1.8 s | 25.3 s | about 0.12 |
| gemini-3.5-flash-lite | 0 | 0 | 0 | 1.3 s | 10.1 s | about 0.17 |
| redactame-v4-q4:ft (local) | 2 | 0 | 2 | 2.6 s | 2.8 s | 0 |
| gemma2:2b (local) | 0 | 6 | 0 | 2.5 s | 2.7 s | 0 |

The local latencies come from a desktop, not from a phone. The automatic check flagged one
number for 3.5-flash-lite, a false positive ("one hundred percent" for "100%").

3.1-flash-lite won over 3.5-flash-lite because it is closer to the source text and steadier
(19 of 60 cases varied between runs, against 47 of 60).

## Free-tier limits

- Google does not publish the daily limit for this model. Each account sees its own at
  <https://aistudio.google.com/rate-limit>.
- Observed: 180 requests in one day, spaced 4 s apart, with no rate-limit failure.
- Observed: `gemini-3.8-flash` allows only 20 requests per day, so it was left out.

## Alternatives considered

- **Gemini paid tier.** Cheap and keeps prompts out of product improvement. Postponed
  because the MVP must cost nothing.
- **OpenAI API.** BYOK works, with no free tier that we rely on. "Sign in with ChatGPT" plan
  usage was a limited partner trial for Plus and Pro.
- **Claude API.** BYOK only. Third-party apps may not use consumer account login.
- **OpenRouter.** OAuth PKCE avoids pasting a key, but free models allowed 50 requests per
  day without credits.
- **NVIDIA hosted endpoints (build.nvidia.com).** Free, but the trial terms (version
  2025-09-19) allow only testing and evaluation, forbid uploading personal information and let
  NVIDIA use content to improve its models. A keyboard with real messages breaks them.
- **Own backend proxy.** Needed for a consumer product, too much work for the MVP.
- **Stay local only.** Rejected for now for the quality defects above.

## Consequences

- ADR 3 is relaxed. The MVP needs a network to rewrite, and the product cannot claim
  on-device processing while this engine is the default.
- Free-tier latency is erratic. 21% of calls took over 5 s, above the target of about 3 s.
  The app needs a progress state and a cancel action.
- Google can change limits or retire models, as happened with `gemini-2.5-flash-lite`. The
  model id must be a setting, not a constant buried in code.
- The Gemini API terms (effective 2026-03-23, read on 2026-12-08) say: "Do not submit
  sensitive, confidential, or personal information to the Unpaid Services." A keyboard
  carries personal messages, so the free tier is only acceptable for the author's own testing,
  with that limit in mind. Real daily use or distribution needs the paid tier.
- The same terms require Paid Services for apps offered to users in the EEA, the UK or
  Switzerland, and describe the API as meant for professional or business use, not consumer
  use. Both must be resolved before distributing the app to others.
