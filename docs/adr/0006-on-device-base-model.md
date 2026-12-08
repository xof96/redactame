# 6. On-device base model

- Status: Accepted
- Date: 2026-12-08

## Context

We needed one production base model for the on-device rewriting engine. The candidates were
the fine-tuned Qwen2.5 1.5B, the fine-tuned Qwen2.5 3B and gemma2:2b without fine-tuning.

A cloud MVP was evaluated first ([ADR 5](0005-cloud-rewriting-for-the-mvp.md)). We came back
to local inference, and accept some model mistakes because the user can edit the message
before sending it.

## Decision

The MVP uses **Qwen2.5-3B-Instruct fine-tuned and quantized to q4_K_M**
(`redactame-v4-q4:ft`, 1.9 GB).

## Evaluation

60 cases, 3 runs each (180 outputs per model), on a desktop with Ollama, scored with
`experiments/scripts/check.py` and a manual read of the flagged outputs.

| Outputs with | 3B v4 q4 | 1.5B v3.1 f16 | gemma2:2b base |
|---|---|---|---|
| Wrong day | 0 | 4 | 0 |
| Wrong or lost time | 0 | 5 | 3 |
| Chinese characters | 2 | 2 | 0 |
| Invented email or placeholder | 0 | 0 | 7 |
| Dangling sign-off | 10 | 9 | 0 |
| p50 latency | 2.6 s | 2.6 s | 2.5 s |

The script also flags 2 day errors for the 3B model. They are the same two outputs with
Chinese characters, where the Chinese word for Friday replaced the Spanish one. It flags
"100%" rewritten as "not entirely sure" as a lost number, which we do not count.

gemma2:2b was never fine-tuned, so the comparison favors the Qwen models.

We did not quantize the 1.5B model. Quantizing does not fix its day and time errors, and the
current Ollama no longer quantizes a GGUF on import.

## Known defects, accepted for now

- Chinese characters in some outputs (RED-15).
- A sign-off with no name at the end of some messages. The cause is the training data, where
  about 10% of the examples end that way. It will be cleaned before a later training run.

## Consequences

- Latency and memory on a real phone are still unmeasured. That is RED-8. If the 3B model is
  too slow or too large there, this decision is reopened with the 1.5B model as the fallback.
- The quantize step in `experiments/training/README.md` fails with the current Ollama and
  needs an update before the next quantization.
