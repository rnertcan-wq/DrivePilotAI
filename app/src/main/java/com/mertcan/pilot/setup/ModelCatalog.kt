package com.mertcan.pilot.setup

import android.content.Context
import java.io.File

internal enum class ModelAssetKind {
    FILE,
    VOSK_ARCHIVE,
    EMA_CONFIG
}

internal data class ModelAsset(
    val id: String,
    val displayName: String,
    val url: String,
    val relativePath: String,
    val sha256: String? = null,
    val expectedBytes: Long = 0L,
    val kind: ModelAssetKind = ModelAssetKind.FILE
)

internal object ModelCatalog {
    const val SETUP_VERSION = 1
    const val MIN_FREE_SPACE_BYTES = 1_200_000_000L

    fun root(context: Context): File = File(context.filesDir, "pilot-models")

    // Qwen3 0.6B Q4_K_M, Vosk Turkish small and EMA Lightning LiteRT.
    // All model files are downloaded to private app storage, never to shared storage.
    val assets = listOf(
        ModelAsset(
            id = "qwen3_06b_q4",
            displayName = "Qwen3 0.6B Q4_K_M",
            url = "https://huggingface.co/Antigma/Qwen3-0.6B-GGUF/resolve/main/qwen3-0.6b-q4_k_m.gguf",
            relativePath = "llm/qwen3-0.6b-q4_k_m.gguf",
            sha256 = "28b1c721c1e476d3e41c629d5993c0aaeca0f3b747afdbab667f5a4bc8e37665"
        ),
        ModelAsset(
            id = "vosk_tr_small",
            displayName = "Vosk Turkish Small",
            url = "https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip",
            relativePath = "downloads/vosk-model-small-tr-0.3.zip",
            sha256 = "8c8d07cec1bce31add14967c16891c84152cdf76d391e33c08278119b9ea96e5",
            kind = ModelAssetKind.VOSK_ARCHIVE
        ),
        ModelAsset(
            id = "ema_config",
            displayName = "EMA Lightning configuration",
            url = "https://huggingface.co/litert-community/EMA-Lightning-LiteRT/resolve/main/config.json",
            relativePath = "tts/ema-lightning/config.json",
            kind = ModelAssetKind.EMA_CONFIG
        ),
        ModelAsset(
            id = "ema_text",
            displayName = "EMA Lightning text graph",
            url = "https://huggingface.co/litert-community/EMA-Lightning-LiteRT/resolve/main/ema_text_multi_fp32.tflite",
            relativePath = "tts/ema-lightning/ema_text_multi_fp32.tflite",
            sha256 = "fbef33f9a96b4cd9f2bd68f4615421f0a0fcd99b75e1d7fcf7956665dc2ab8e6",
            expectedBytes = 4_907_192L
        ),
        ModelAsset(
            id = "ema_align",
            displayName = "EMA Lightning alignment graph",
            url = "https://huggingface.co/litert-community/EMA-Lightning-LiteRT/resolve/main/ema_align_multi_fp32.tflite",
            relativePath = "tts/ema-lightning/ema_align_multi_fp32.tflite",
            sha256 = "c80117ce7fcf38e7f872b80cc35237adaa290342187239e1fee0ca2433f3a6b4",
            expectedBytes = 659_484L
        ),
        ModelAsset(
            id = "ema_step",
            displayName = "EMA Lightning acoustic graph",
            url = "https://huggingface.co/litert-community/EMA-Lightning-LiteRT/resolve/main/ema_step_multi_fp32.tflite",
            relativePath = "tts/ema-lightning/ema_step_multi_fp32.tflite",
            sha256 = "71b98f74248127f25f6bd0f236f5c99cac729595a044be7a14701be76c091a5b",
            expectedBytes = 15_317_440L
        ),
        ModelAsset(
            id = "ema_decoder",
            displayName = "EMA Lightning audio decoder",
            url = "https://huggingface.co/litert-community/EMA-Lightning-LiteRT/resolve/main/ema_decoder_multi_fp16.tflite",
            relativePath = "tts/ema-lightning/ema_decoder_multi_fp16.tflite",
            sha256 = "d94569d7b3eebf12cbaebdf4248d3bb8dd10c604ac75e59fdcde56dd6cd902b3",
            expectedBytes = 6_353_648L
        ),
        ModelAsset(
            id = "ema_step_table",
            displayName = "EMA Lightning step table",
            url = "https://huggingface.co/litert-community/EMA-Lightning-LiteRT/resolve/main/ema_step_table.npz",
            relativePath = "tts/ema-lightning/ema_step_table.npz",
            sha256 = "eb6f5ee686833e752d0dbf6c4a6eccd57e8d5c03b92c225013e0b37b1c7c3834",
            expectedBytes = 29_424L
        )
    )

    const val VOSK_MODEL_DIRECTORY = "stt/vosk-model-small-tr-0.3"
}
