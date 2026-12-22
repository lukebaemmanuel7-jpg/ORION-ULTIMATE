#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"

namespace {
constexpr const char * TAG = "ORION-LLAMA";
constexpr uint32_t DEFAULT_CONTEXT = 768;
constexpr int32_t DEFAULT_BATCH = 128;
constexpr int32_t DEFAULT_THREADS = 2;
constexpr int32_t MAX_PROMPT_TOKENS = 640;
constexpr int32_t MAX_GENERATION_TOKENS = 256;

std::mutex runtime_mutex;
llama_model * model = nullptr;
llama_context * context = nullptr;
llama_sampler * sampler = nullptr;
bool backend_initialized = false;

void release_model() {
    if (sampler) { llama_sampler_free(sampler); sampler = nullptr; }
    if (context) { llama_free(context); context = nullptr; }
    if (model) { llama_model_free(model); model = nullptr; }
}

std::string jstring_to_string(JNIEnv * env, jstring value) {
    if (!value) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::vector<llama_token> tokenize(const llama_vocab * vocab, const std::string & text) {
    int32_t count = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                   nullptr, 0, true, false);
    if (count >= 0 || count == INT32_MIN) return {};
    std::vector<llama_token> tokens(static_cast<size_t>(-count));
    const int32_t actual = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                          tokens.data(), static_cast<int32_t>(tokens.size()),
                                          true, false);
    if (actual < 0) return {};
    tokens.resize(static_cast<size_t>(actual));
    return tokens;
}

bool decode_prompt(const std::vector<llama_token> & tokens) {
    if (!context || tokens.empty() || tokens.size() > MAX_PROMPT_TOKENS ||
        tokens.size() >= llama_n_ctx(context)) return false;

    llama_memory_clear(llama_get_memory(context), true);
    llama_batch batch = llama_batch_init(static_cast<int32_t>(tokens.size()), 0, 1);
    if (!batch.token || !batch.pos || !batch.n_seq_id || !batch.seq_id || !batch.logits) {
        llama_batch_free(batch);
        return false;
    }
    for (size_t i = 0; i < tokens.size(); ++i) {
        batch.token[i] = tokens[i];
        batch.pos[i] = static_cast<llama_pos>(i);
        batch.n_seq_id[i] = 1;
        batch.seq_id[i][0] = 0;
        batch.logits[i] = (i + 1 == tokens.size()) ? 1 : 0;
    }
    batch.n_tokens = static_cast<int32_t>(tokens.size());
    const int result = llama_decode(context, batch);
    llama_batch_free(batch);
    return result == 0;
}

std::string generate_text(const std::string & system_prompt, const std::string & user_prompt,
                          int32_t max_tokens) {
    if (!model || !context || !sampler || user_prompt.empty()) return {};
    const llama_vocab * vocab = llama_model_get_vocab(model);
    std::string prompt = system_prompt + "\n\nUtilisateur : " + user_prompt + "\nAssistant :";
    const char * chat_template = llama_model_chat_template(model, nullptr);
    if (chat_template) {
        llama_chat_message messages[2] = {
            {"system", system_prompt.c_str()},
            {"user", user_prompt.c_str()}
        };
        std::vector<char> formatted(std::max<size_t>(prompt.size() * 4 + 1024, 4096));
        int32_t formatted_size = llama_chat_apply_template(
            chat_template, messages, 2, true, formatted.data(),
            static_cast<int32_t>(formatted.size()));
        if (formatted_size > 0 && static_cast<size_t>(formatted_size) < formatted.size()) {
            prompt.assign(formatted.data(), static_cast<size_t>(formatted_size));
        }
    }

    const auto tokens = tokenize(vocab, prompt);
    if (!decode_prompt(tokens)) return {};

    llama_sampler_reset(sampler);
    std::string output;
    const int32_t limit = std::clamp(max_tokens, 1, MAX_GENERATION_TOKENS);
    llama_batch batch = llama_batch_init(1, 0, 1);
    if (!batch.token || !batch.pos || !batch.n_seq_id || !batch.seq_id || !batch.logits) {
        llama_batch_free(batch);
        return {};
    }

    llama_pos position = static_cast<llama_pos>(tokens.size());
    for (int32_t i = 0; i < limit && position < static_cast<llama_pos>(llama_n_ctx(context) - 1); ++i) {
        const llama_token token = llama_sampler_sample(sampler, context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        llama_sampler_accept(sampler, token);

        char piece[256];
        const int32_t piece_size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (piece_size > 0) output.append(piece, static_cast<size_t>(piece_size));
        else if (piece_size < 0) {
            std::vector<char> larger(static_cast<size_t>(-piece_size));
            const int32_t retry = llama_token_to_piece(vocab, token, larger.data(),
                static_cast<int32_t>(larger.size()), 0, false);
            if (retry > 0) output.append(larger.data(), static_cast<size_t>(retry));
        }

        batch.n_tokens = 1;
        batch.token[0] = token;
        batch.pos[0] = position++;
        batch.n_seq_id[0] = 1;
        batch.seq_id[0][0] = 0;
        batch.logits[0] = 1;
        if (llama_decode(context, batch) != 0) break;
    }
    llama_batch_free(batch);
    return output;
}
} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_orion_assistant_nativeai_NativeLlamaRuntime_nativeInit(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> guard(runtime_mutex);
    if (!backend_initialized) {
        llama_backend_init();
        backend_initialized = true;
    }
    return env->NewStringUTF(llama_version());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orion_assistant_nativeai_NativeLlamaRuntime_nativeLoad(
    JNIEnv * env, jobject, jstring model_path, jint context_tokens, jint threads) {
    std::lock_guard<std::mutex> guard(runtime_mutex);
    release_model();
    const std::string path = jstring_to_string(env, model_path);
    if (path.empty()) return env->NewStringUTF("Chemin du modèle vide.");
    auto model_params = llama_model_default_params();
    model_params.use_extra_bufts = false;
    model = llama_model_load_from_file(path.c_str(), model_params);
    if (!model) return env->NewStringUTF("Impossible de charger le fichier GGUF.");

    auto context_params = llama_context_default_params();
    const uint32_t trained = static_cast<uint32_t>(std::max(128, llama_model_n_ctx_train(model)));
    context_params.n_ctx = std::clamp(static_cast<uint32_t>(context_tokens), 256u,
                                      std::min(DEFAULT_CONTEXT, trained));
    context_params.n_batch = DEFAULT_BATCH;
    context_params.n_ubatch = DEFAULT_BATCH;
    context_params.n_threads = std::clamp(threads, 1, 4);
    context_params.n_threads_batch = context_params.n_threads;
    context = llama_init_from_model(model, context_params);
    if (!context) {
        release_model();
        return env->NewStringUTF("Impossible d'initialiser le contexte du modèle.");
    }

    auto sampler_params = llama_sampler_chain_default_params();
    sampler = llama_sampler_chain_init(sampler_params);
    if (!sampler) {
        release_model();
        return env->NewStringUTF("Impossible d'initialiser l'échantillonneur.");
    }
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.90f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.35f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    __android_log_print(ANDROID_LOG_INFO, TAG, "Loaded model %s; context=%u",
                        path.c_str(), llama_n_ctx(context));
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orion_assistant_nativeai_NativeLlamaRuntime_nativeGenerate(
    JNIEnv * env, jobject, jstring system_prompt, jstring user_prompt, jint max_tokens) {
    std::lock_guard<std::mutex> guard(runtime_mutex);
    const std::string result = generate_text(
        jstring_to_string(env, system_prompt), jstring_to_string(env, user_prompt), max_tokens);
    if (result.empty()) return nullptr;
    return env->NewStringUTF(result.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_orion_assistant_nativeai_NativeLlamaRuntime_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(runtime_mutex);
    release_model();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orion_assistant_nativeai_NativeLlamaRuntime_nativeVersion(JNIEnv * env, jobject) {
    return env->NewStringUTF(llama_version());
}
