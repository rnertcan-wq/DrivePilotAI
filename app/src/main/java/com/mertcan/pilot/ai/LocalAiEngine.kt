package com.mertcan.pilot.ai

import android.content.Context
import com.mertcan.pilot.setup.ModelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class NativeLlm {
    external fun nativeLoadModel(modelPath: String): Boolean
    external fun nativeGenerate(systemPrompt: String, userPrompt: String, maxTokens: Int): String
    external fun nativeUnloadModel()

    companion object {
        init {
            System.loadLibrary("pilot_llama")
        }
    }
}

class LocalAiEngine(context: Context) {
    private val appContext = context.applicationContext
    private val native = NativeLlm()
    @Volatile private var loaded = false

    val modelFile: File
        get() = File(ModelCatalog.root(appContext), ModelCatalog.LLM_MODEL_PATH)

    fun isModelDownloaded(): Boolean = modelFile.isFile && modelFile.length() > 400_000_000L

    fun isModelLoaded(): Boolean = loaded

    suspend fun loadModel(): Boolean = withContext(Dispatchers.IO) {
        if (loaded) return@withContext true
        if (!isModelDownloaded()) return@withContext false
        loaded = native.nativeLoadModel(modelFile.absolutePath)
        loaded
    }

    suspend fun answer(
        userPrompt: String,
        systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
        maxTokens: Int = 192
    ): String = withContext(Dispatchers.IO) {
        if (!loaded) {
            if (!loadModel()) {
                return@withContext "Yerel model henüz hazır değil. İlk kurulumun Wi-Fi üzerinden tamamlanmasını bekliyorum."
            }
        }
        native.nativeGenerate(systemPrompt, userPrompt, maxTokens)
    }

    fun unload() {
        if (loaded) {
            native.nativeUnloadModel()
            loaded = false
        }
    }

    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "Sen PILOT adlı Türkçe konuşan, kısa ve doğru cevap veren bir sürüş asistanısın. " +
            "Yanıtlarını doğal Türkçe ver. Bilmediğin güncel bilgiyi uydurma. " +
            "Sürücünün dikkatini dağıtacak uzun yanıtlar verme. " +
            "Araç kullanımıyla ilgili güvenlik kararlarında kesinlik iddiasında bulunma."
    }
}
