#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "llama.h"

#define PILOT_LOG_TAG "PilotLlama"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, PILOT_LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, PILOT_LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_mutex;
llama_model * g_model = nullptr;
bool g_backend_initialized = false;

std::string from_jstring(JNIEnv * env, jstring value) {
    if (value == nullptr) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

int tokenise(
    const llama_vocab * vocab,
    const std::string & text,
    std::vector<llama_token> & tokens
) {
    int32_t required = llama_tokenize(
        vocab,
        text.c_str(),
        static_cast<int32_t>(text.size()),
        nullptr,
        0,
        true,
        true
    );

    if (required == INT32_MIN || required == 0) return -1;
    if (required < 0) required = -required;

    tokens.resize(static_cast<size_t>(required));
    const int32_t actual = llama_tokenize(
        vocab,
        text.c_str(),
        static_cast<int32_t>(text.size()),
        tokens.data(),
        required,
        true,
        true
    );

    if (actual < 0) return -1;
    tokens.resize(static_cast<size_t>(actual));
    return actual;
}

bool decode_prompt(
    llama_context * context,
    llama_batch & batch,
    const std::vector<llama_token> & tokens
) {
    constexpr int32_t kBatchSize = 256;

    for (size_t offset = 0; offset < tokens.size(); offset += kBatchSize) {
        const size_t count = std::min(
            static_cast<size_t>(kBatchSize),
            tokens.size() - offset
        );

        batch.n_tokens = static_cast<int32_t>(count);
        for (size_t i = 0; i < count; ++i) {
            const size_t absolute = offset + i;
            batch.token[i] = tokens[absolute];
            batch.pos[i] = static_cast<llama_pos>(absolute);
            batch.n_seq_id[i] = 1;
            batch.seq_id[i][0] = 0;
            batch.logits[i] = (absolute == tokens.size() - 1) ? 1 : 0;
        }

        if (llama_decode(context, batch) != 0) {
            LOGE("Prompt decode failed at token %zu", offset);
            return false;
        }
    }
    return true;
}

std::string token_piece(const llama_vocab * vocab, llama_token token) {
    char small_buffer[256];
    int32_t length = llama_token_to_piece(
        vocab, token, small_buffer, sizeof(small_buffer), 0, false
    );

    if (length >= 0) {
        return std::string(small_buffer, static_cast<size_t>(length));
    }

    std::vector<char> large_buffer(static_cast<size_t>(-length));
    length = llama_token_to_piece(
        vocab, token, large_buffer.data(),
        static_cast<int32_t>(large_buffer.size()), 0, false
    );

    if (length <= 0) return {};
    return std::string(large_buffer.data(), static_cast<size_t>(length));
}
} // namespace

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_mertcan_pilot_ai_NativeLlm_nativeLoadModel(
    JNIEnv * env,
    jobject /* thiz */,
    jstring model_path
) {
    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_model != nullptr) return JNI_TRUE;

    const std::string path = from_jstring(env, model_path);
    if (path.empty()) return JNI_FALSE;

    if (!g_backend_initialized) {
        llama_backend_init();
        g_backend_initialized = true;
    }

    llama_model_params params = llama_model_default_params();
    params.n_gpu_layers = 0;

    LOGI("Loading local model from %s", path.c_str());
    g_model = llama_model_load_from_file(path.c_str(), params);

    if (g_model == nullptr) {
        LOGE("llama_model_load_from_file returned null");
        return JNI_FALSE;
    }

    LOGI("Local model loaded successfully");
    return JNI_TRUE;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_mertcan_pilot_ai_NativeLlm_nativeGenerate(
    JNIEnv * env,
    jobject /* thiz */,
    jstring system_prompt,
    jstring user_prompt,
    jint max_tokens
) {
    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_model == nullptr) {
        return env->NewStringUTF("Yerel model henüz yüklenmedi.");
    }

    const std::string system = from_jstring(env, system_prompt);
    const std::string user = from_jstring(env, user_prompt);
    if (user.empty()) {
        return env->NewStringUTF("Bir mesaj yazmalısın.");
    }

    // Qwen3 ChatML template. The empty think block requests a no-thinking answer.
    const std::string prompt =
        "<|im_start|>system\n" + system + "<|im_end|>\n"
        "<|im_start|>user\n" + user + "<|im_end|>\n"
        "<|im_start|>assistant\n<think>\n\n</think>\n";

    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> prompt_tokens;

    if (tokenise(vocab, prompt, prompt_tokens) <= 0) {
        return env->NewStringUTF("İstek yerel model için hazırlanamadı.");
    }

    constexpr uint32_t kContextSize = 2048;
    if (prompt_tokens.size() > kContextSize - 64) {
        return env->NewStringUTF("İstek çok uzun. Daha kısa bir mesaj veya daha az web sonucu dene.");
    }

    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = kContextSize;
    context_params.n_batch = 256;
    context_params.n_ubatch = 256;
    const unsigned int cpu_count = std::thread::hardware_concurrency();
    const int thread_count = std::max(2, std::min(4, static_cast<int>(cpu_count > 1 ? cpu_count - 1 : 2)));
    context_params.n_threads = thread_count;
    context_params.n_threads_batch = thread_count;

    llama_context * context = llama_init_from_model(g_model, context_params);
    if (context == nullptr) {
        return env->NewStringUTF("Yerel model için bellek ayrılamadı. Diğer uygulamaları kapatıp tekrar dene.");
    }

    llama_batch batch = llama_batch_init(256, 0, 1);
    std::string output;

    if (!decode_prompt(context, batch, prompt_tokens)) {
        llama_batch_free(batch);
        llama_free(context);
        return env->NewStringUTF("Model giriş metnini işleyemedi.");
    }

    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    llama_sampler * sampler = llama_sampler_chain_init(sampler_params);
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.65f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    const int limit = std::max(1, std::min(256, static_cast<int>(max_tokens)));
    for (int step = 0; step < limit; ++step) {
        const llama_token token = llama_sampler_sample(sampler, context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;

        output += token_piece(vocab, token);

        batch.n_tokens = 1;
        batch.token[0] = token;
        batch.pos[0] = static_cast<llama_pos>(prompt_tokens.size() + step);
        batch.n_seq_id[0] = 1;
        batch.seq_id[0][0] = 0;
        batch.logits[0] = 1;

        if (llama_decode(context, batch) != 0) {
            LOGE("Generation decode failed at token %d", step);
            break;
        }
    }

    llama_sampler_free(sampler);
    llama_batch_free(batch);
    llama_free(context);

    if (output.empty()) output = "Yerel model yanıt üretemedi. Tekrar deneyebilirsin.";
    return env->NewStringUTF(output.c_str());
}

extern "C"
JNIEXPORT void JNICALL
Java_com_mertcan_pilot_ai_NativeLlm_nativeUnloadModel(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}
