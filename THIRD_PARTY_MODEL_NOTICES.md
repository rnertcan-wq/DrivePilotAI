# Third-party model notices

PILOT downloads the following third-party model weights at first launch. The files are not redistributed inside the APK.

## Qwen3 0.6B GGUF

- Upstream model: https://huggingface.co/Qwen/Qwen3-0.6B
- Quantized file source: https://huggingface.co/Antigma/Qwen3-0.6B-GGUF
- File: `qwen3-0.6b-q4_k_m.gguf`
- License: Apache License 2.0
- SHA-256: `28b1c721c1e476d3e41c629d5993c0aaeca0f3b747afdbab667f5a4bc8e37665`

## Vosk Turkish Small 0.3

- Upstream project: https://alphacephei.com/vosk/
- Model: https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip
- License: Apache License 2.0

The Qwen GGUF is checked against its pinned SHA-256 digest. The Vosk archive is downloaded from the official Vosk model host, extracted with canonical-path and expanded-size checks, and validated for its required Kaldi model files. The Vosk model host does not publish a checksum on its model listing, so the app does not claim a pinned upstream archive hash for it.
