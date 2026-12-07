# Third-party model notices

Pilot downloads the following third-party model weights at first launch. The files are not redistributed inside the APK.

## Qwen3 0.6B GGUF

- Upstream model: https://huggingface.co/Qwen/Qwen3-0.6B
- Quantized file source: https://huggingface.co/Antigma/Qwen3-0.6B-GGUF
- File: `qwen3-0.6b-q4_k_m.gguf`
- License: Apache License 2.0 (confirm the upstream model card before redistributing modified weights)
- SHA-256: `28b1c721c1e476d3e41c629d5993c0aaeca0f3b747afdbab667f5a4bc8e37665`

## Vosk Turkish Small 0.3

- Upstream project: https://alphacephei.com/vosk/
- Model: https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip
- License: Apache License 2.0
- SHA-256: `8c8d07cec1bce31add14967c16891c84152cdf76d391e33c08278119b9ea96e5`

## EMA Lightning LiteRT

- Model project: https://github.com/canberk7/ema-lightning
- Android LiteRT graphs: https://huggingface.co/litert-community/EMA-Lightning-LiteRT
- License: Apache License 2.0
- Turkish-only, single-voice TTS model. The model card documents the graph host loop and its normalization requirements.

The app verifies each large model file against its pinned SHA-256 digest before accepting it. The EMA configuration is checked against the pinned graph names and digests before use.
