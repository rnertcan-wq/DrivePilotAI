# PILOT local AI bundle

## First-run behaviour

1. `PilotApplication` queues `ModelDownloadWorker` when the app is opened for the first time.
2. WorkManager requires an unmetered network and non-low storage. On a normal setup this means Wi-Fi only.
3. The worker downloads assets sequentially into `filesDir/pilot-models`.
4. Existing partial files are resumed with HTTP Range when the server supports it.
5. SHA-256 and known byte sizes are verified before a downloaded file is accepted.
6. The Vosk ZIP is extracted with canonical-path checks and a 120 MiB expanded-size ceiling.
7. The setup state is persisted as `QUEUED`, `RUNNING`, `READY` or `FAILED`.

## Installed paths

| Asset | Private path |
|---|---|
| Qwen3 0.6B Q4_K_M | `pilot-models/llm/qwen3-0.6b-q4_k_m.gguf` |
| Vosk Turkish Small | `pilot-models/stt/vosk-model-small-tr-0.3/` |
| EMA Lightning graphs and config | `pilot-models/tts/ema-lightning/` |

## Why these assets

- Qwen3 0.6B Q4_K_M is the compact local language model. The small size is chosen for phone CPU/RAM limits; complex multi-step research can be delegated to the optional online provider in the hybrid architecture.
- Vosk Turkish Small is a phone-oriented streaming recognizer with a small model footprint. It is selected for low-latency capture, not as a claim that it has the accuracy of a large server recognizer.
- EMA Lightning LiteRT is a Turkish-only, 8.6M-parameter TTS model packaged as four LiteRT graphs plus its step table and configuration.

## Important implementation boundary

This change adds the model catalogue, background installer, integrity checks and Android runtime dependencies. It does not yet connect the downloaded GGUF to a llama.cpp JNI engine, connect Vosk to the live microphone session, or implement the EMA LiteRT host loop. Those runtime adapters and the agent tools must be integrated and tested on the target phones before enabling the new local voice path in production.
