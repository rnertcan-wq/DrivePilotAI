# PILOT local AI bundle

## First-run behaviour

1. `PilotApplication` queues `ModelDownloadWorker` on first app launch.
2. WorkManager requires an unmetered network and non-low storage (normally Wi-Fi).
3. The worker downloads model assets sequentially into `filesDir/pilot-models`.
4. Qwen3 partial downloads resume with HTTP Range when supported and are verified against a pinned SHA-256 digest.
5. The Vosk archive is extracted with canonical-path checks and a 120 MiB expanded-size ceiling.
6. The extracted Vosk directory is checked for `final.mdl`, `Gr.fst` and `HCLr.fst` in the archive's root model folder (the legacy layout used by this Turkish model).
7. The setup state is persisted as `QUEUED`, `RUNNING`, `READY` or `FAILED`.

## Installed paths

| Asset | Private path |
|---|---|
| Qwen3 0.6B Q4_K_M | `pilot-models/llm/qwen3-0.6b-q4_k_m.gguf` |
| Vosk Turkish Small | `pilot-models/stt/vosk-model-small-tr-0.3/` |

## Runtime

- Qwen3 is loaded through the llama.cpp C API using an arm64 JNI bridge. The current context is capped at 2,048 tokens and generation is CPU-only.
- Vosk streams 16 kHz mono PCM from Android AudioRecord and recognizes Turkish locally.
- Turkish speech output uses the device's Android TextToSpeech engine.

The local model is small by design for phone memory limits. It is suitable for short assistant responses and command understanding, not complex long-form reasoning. Fresh information is retrieved by the separate DuckDuckGo web-search adapter.
