#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "ORION-LLAMA", __VA_ARGS__)
namespace {
std::mutex engine_mutex;
llama_model * model = nullptr;
llama_context * context = nullptr;
bool backend_ready = false;
uint32_t active_context_size = 0;
std::atomic<int64_t> generation_deadline_ns{0};
constexpr int64_t GENERATION_TIMEOUT_NS = 90LL * 1000LL * 1000LL * 1000LL;
int64_t monotonic_now_ns() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}
bool generation_abort_callback(void *) {
    const int64_t deadline = generation_deadline_ns.load(std::memory_order_relaxed);
    return deadline > 0 && monotonic_now_ns() >= deadline;
}
bool generation_timed_out() {
    const int64_t deadline = generation_deadline_ns.load(std::memory_order_relaxed);
    return deadline > 0 && monotonic_now_ns() >= deadline;
}
struct GenerationDeadlineGuard {
    GenerationDeadlineGuard() {
        generation_deadline_ns.store(monotonic_now_ns() + GENERATION_TIMEOUT_NS,
                                     std::memory_order_relaxed);
    }
    ~GenerationDeadlineGuard() {
        generation_deadline_ns.store(0, std::memory_order_relaxed);
    }
};
void unload_locked() {
    if (context) { llama_free(context); context = nullptr; }
    active_context_size = 0;
    if (model) { llama_model_free(model); model = nullptr; }
}
std::string to_string(JNIEnv * env, jstring value) {
    if (!value) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_orion_assistant_NativeLlamaEngine_nativeLoadModel(JNIEnv * env, jobject, jstring path_value, jint context_size, jint thread_count) {
    std::lock_guard<std::mutex> lock(engine_mutex);
    const std::string path = to_string(env, path_value);
    if (path.empty()) return JNI_FALSE;
    unload_locked();
    if (!backend_ready) { llama_backend_init(); backend_ready = true; }
    auto mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    mp.use_mmap = true;
    model = llama_model_load_from_file(path.c_str(), mp);
    if (!model) { LOGE("Unable to load GGUF model"); return JNI_FALSE; }
    auto cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(std::clamp(context_size, 512, 2048));
    cp.n_batch = 128;
    cp.n_threads = std::clamp(thread_count, 1, 4);
    cp.n_threads_batch = std::clamp(thread_count, 1, 4);
    cp.abort_callback = generation_abort_callback;
    cp.abort_callback_data = nullptr;
    context = llama_init_from_model(model, cp);
    if (context) active_context_size = cp.n_ctx;
    if (!context) { LOGE("Unable to create inference context"); unload_locked(); return JNI_FALSE; }
    return JNI_TRUE;
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_orion_assistant_NativeLlamaEngine_nativeGenerate(JNIEnv * env, jobject, jstring prompt_value, jint max_tokens) {
    std::lock_guard<std::mutex> lock(engine_mutex);
    if (!model || !context) return nullptr;
    const std::string prompt = to_string(env, prompt_value);
    if (prompt.empty()) return env->NewStringUTF("");
    if (prompt.size() > static_cast<size_t>(INT32_MAX) || active_context_size < 2) return nullptr;
    GenerationDeadlineGuard deadline_guard;
    const llama_vocab * vocab = llama_model_get_vocab(model);
    std::vector<llama_token> tokens(std::max<size_t>(prompt.size() + 16, 64));
    int32_t count = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    if (count < 0) {
        tokens.resize(static_cast<size_t>(-count));
        count = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    }
    if (count <= 0 || count > static_cast<int32_t>(tokens.size()) ||
        static_cast<uint32_t>(count) >= active_context_size || generation_timed_out()) return nullptr;
    llama_memory_clear(llama_get_memory(context));
    llama_batch batch = llama_batch_init(count, 0, 1);
    if (!batch.token) return nullptr;
    batch.n_tokens = count;
    for (int32_t i = 0; i < count; ++i) {
        batch.token[i] = tokens[i]; batch.pos[i] = i;
        batch.n_seq_id[i] = 1; batch.seq_id[i][0] = 0;
        batch.logits[i] = (i == count - 1);
    }
    if (llama_decode(context, batch) != 0 || generation_timed_out()) {
        llama_batch_free(batch);
        return nullptr;
    }
    auto sp = llama_sampler_chain_default_params();
    llama_sampler * sampler = llama_sampler_chain_init(sp);
    if (!sampler) { llama_batch_free(batch); return nullptr; }
    llama_sampler * greedy = llama_sampler_init_greedy();
    if (!greedy) { llama_sampler_free(sampler); llama_batch_free(batch); return nullptr; }
    llama_sampler_chain_add(sampler, greedy);
    std::string output;
    const int remaining = static_cast<int>(active_context_size - static_cast<uint32_t>(count));
    const int limit = std::clamp(max_tokens, 1, std::min(256, remaining));
    bool decode_failed = false;
    for (int i = 0; i < limit; ++i) {
        const llama_token token = llama_sampler_sample(sampler, context, -1);
        llama_sampler_accept(sampler, token);
        if (llama_vocab_is_eog(vocab, token)) break;
        char piece[512];
        int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n < 0) {
            std::vector<char> expanded(static_cast<size_t>(-n));
            n = llama_token_to_piece(vocab, token, expanded.data(),
                                     static_cast<int32_t>(expanded.size()), 0, false);
            if (n > 0) output.append(expanded.data(), static_cast<size_t>(n));
        } else if (n > 0) {
            output.append(piece, static_cast<size_t>(n));
        }
        batch.n_tokens = 1; batch.token[0] = token;
        batch.pos[0] = count + i; batch.n_seq_id[0] = 1;
        batch.seq_id[0][0] = 0; batch.logits[0] = true;
        const int decode_status = llama_decode(context, batch);
        if (decode_status != 0) {
            decode_failed = true;
            LOGE("Native GGUF decode failed during token generation: %d", decode_status);
            break;
        }
        if (generation_timed_out()) break;
    }
    llama_sampler_free(sampler);
    llama_batch_free(batch);
    if (decode_failed) return nullptr;
    if (generation_timed_out()) {
        LOGE("Native GGUF generation exceeded the 90-second deadline");
        return nullptr;
    }
    return env->NewStringUTF(output.c_str());
}
extern "C" JNIEXPORT void JNICALL
Java_com_orion_assistant_NativeLlamaEngine_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(engine_mutex);
    unload_locked();
}
