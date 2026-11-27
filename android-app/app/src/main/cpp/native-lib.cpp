#include <jni.h>
#include <android/log.h>
#include <llama.h>
#include <string>
#include <vector>
#include <mutex>
#include <algorithm>
#include <cstring>
#include <new>
#include <exception>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "ORION_LLAMA", __VA_ARGS__)
static std::mutex g_mutex;
static std::once_flag g_backend_once;
static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;
static llama_sampler *g_sampler = nullptr;

class UtfChars {
public:
    UtfChars(JNIEnv *env, jstring value) : env_(env), value_(value), chars_(value ? env->GetStringUTFChars(value, nullptr) : nullptr) {}
    ~UtfChars() { if (chars_) env_->ReleaseStringUTFChars(value_, chars_); }
    const char *get() const { return chars_; }
    UtfChars(const UtfChars &) = delete;
    UtfChars &operator=(const UtfChars &) = delete;
private:
    JNIEnv *env_;
    jstring value_;
    const char *chars_;
};

static void release_locked() {
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_orion_assistant_core_LlamaCppBridge_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint contextSize) {
    UtfChars path(env, jpath);
    if (!path.get() || path.get()[0] == '\0') return JNI_FALSE;
    try {
        std::lock_guard<std::mutex> lock(g_mutex);
        std::call_once(g_backend_once, [] { llama_backend_init(); });
        release_locked();
        llama_model_params mp = llama_model_default_params();
        mp.use_mmap = true;
        g_model = llama_model_load_from_file(path.get(), mp);
        if (!g_model) return JNI_FALSE;
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = (uint32_t)std::clamp((int)contextSize, 512, 1024);
        // n_batch doit pouvoir contenir le prompt complet ; n_ubatch borne
        // la mémoire temporaire consommée par chaque micro-lot.
        cp.n_batch = 1024;
        cp.n_ubatch = 128;
        cp.n_threads = 3;
        cp.n_threads_batch = 3;
        g_ctx = llama_init_from_model(g_model, cp);
        if (!g_ctx) { release_locked(); return JNI_FALSE; }
        g_sampler = llama_sampler_init_greedy();
        if (!g_sampler) { release_locked(); return JNI_FALSE; }
        return JNI_TRUE;
    } catch (const std::exception &e) {
        LOGE("model initialization exception: %s", e.what());
    } catch (...) {
        LOGE("unknown model initialization exception");
    }
    std::lock_guard<std::mutex> lock(g_mutex);
    release_locked();
    return JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orion_assistant_core_LlamaCppBridge_nativeGenerate(JNIEnv *env, jobject, jstring jprompt, jint maxTokens) {
    UtfChars prompt(env, jprompt);
    if (!prompt.get()) return env->NewStringUTF("[ORION] Prompt indisponible.");
    std::lock_guard<std::mutex> lock(g_mutex);
    try {
        if (!g_model || !g_ctx || !g_sampler) {
            return env->NewStringUTF("[ORION] Aucun modèle GGUF n'est chargé.");
        }
        const llama_vocab *vocab = llama_model_get_vocab(g_model);
        const size_t promptBytes = strnlen(prompt.get(), 24000);
        if (promptBytes == 0 || promptBytes >= 24000) {
            return env->NewStringUTF("[ORION] Prompt vide ou trop long.");
        }
        const int needed = -llama_tokenize(vocab, prompt.get(), (int)promptBytes, nullptr, 0, true, true);
        if (needed <= 0 || needed > 8192) {
            return env->NewStringUTF("[ORION] Prompt trop long ou impossible à tokeniser.");
        }
        std::vector<llama_token> tokens((size_t)needed);
        const int count = llama_tokenize(vocab, prompt.get(), (int)promptBytes, tokens.data(), needed, true, true);
        if (count <= 0 || count > needed) {
            return env->NewStringUTF("[ORION] Erreur de tokenisation.");
        }
        tokens.resize((size_t)count);
        const int maxPrompt = (int)llama_n_ctx(g_ctx) - 32;
        if ((int)tokens.size() > maxPrompt) {
            return env->NewStringUTF("[ORION] Contexte trop long. Réduis l'historique ou utilise un prompt plus court.");
        }
        llama_memory_clear(llama_get_memory(g_ctx));
        llama_batch batch = llama_batch_get_one(tokens.data(), (int)tokens.size());
        if (llama_decode(g_ctx, batch) != 0) {
            return env->NewStringUTF("[ORION] Le modèle n'a pas pu traiter le contexte.");
        }
        std::string answer;
        const int limit = std::clamp((int)maxTokens, 1, 160);
        for (int i = 0; i < limit; ++i) {
            const llama_token token = llama_sampler_sample(g_sampler, g_ctx, -1);
            if (llama_vocab_is_eog(vocab, token)) break;
            char piece[4096];
            const int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
            if (n > 0) answer.append(piece, (size_t)n);
            llama_token next = token;
            llama_batch nextBatch = llama_batch_get_one(&next, 1);
            if (llama_decode(g_ctx, nextBatch) != 0) break;
        }
        return env->NewStringUTF(answer.c_str());
    } catch (const std::exception &e) {
        LOGE("generation exception: %s", e.what());
        return env->NewStringUTF("[ORION] Erreur interne pendant la génération.");
    } catch (...) {
        LOGE("unknown generation exception");
        return env->NewStringUTF("[ORION] Erreur interne pendant la génération.");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_orion_assistant_core_LlamaCppBridge_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    release_locked();
}
