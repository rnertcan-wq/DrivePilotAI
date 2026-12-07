package com.mertcan.pilot.setup

import android.content.Context
import java.io.File

internal enum class ModelAssetKind {
    FILE,
    VOSK_ARCHIVE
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
    const val SETUP_VERSION = 2
    const val MIN_FREE_SPACE_BYTES = 1_500_000_000L

    fun root(context: Context): File = File(context.filesDir, "pilot-models")

    val assets = listOf(
        ModelAsset(
            id = "qwen3_06b_q4",
            displayName = "Qwen3 0.6B Q4_K_M",
            url = "https://huggingface.co/Antigma/Qwen3-0.6B-GGUF/resolve/main/qwen3-0.6b-q4_k_m.gguf",
            relativePath = "llm/qwen3-0.6b-q4_k_m.gguf",
            sha256 = "28b1c721c1e476d3e41c629d5993c0aaeca0f3b747afdbab667f5a4bc8e37665",
            expectedBytes = 484_000_000L
        ),
        ModelAsset(
            id = "vosk_tr_small",
            displayName = "Vosk Turkish Small",
            url = "https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip",
            relativePath = "downloads/vosk-model-small-tr-0.3.zip",
            kind = ModelAssetKind.VOSK_ARCHIVE
        )
    )

    const val LLM_MODEL_PATH = "llm/qwen3-0.6b-q4_k_m.gguf"
    const val VOSK_MODEL_DIRECTORY = "stt/vosk-model-small-tr-0.3"
}
