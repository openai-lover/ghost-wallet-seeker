#include <jni.h>
#include <llama.h>
#include <atomic>
#include <chrono>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;
std::mutex engine_mutex;
std::atomic<jlong> cancellation_epoch{0};
struct Request {
    Clock::time_point deadline;
    jlong epoch;
};
std::unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
std::unique_ptr<llama_context, decltype(&llama_free)> context{nullptr, llama_free};
std::once_flag backend;

std::string bytes(JNIEnv* env, jbyteArray input) {
    const auto size = env->GetArrayLength(input);
    std::string value(size, '\0');
    env->GetByteArrayRegion(input, 0, size, reinterpret_cast<jbyte*>(value.data()));
    return value;
}
bool should_abort(void* data) {
    auto* request=static_cast<Request*>(data);
    return cancellation_epoch.load() > request->epoch || Clock::now() >= request->deadline;
}
jbyteArray fail(JNIEnv* env, const char* message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
    return nullptr;
}
}

extern "C" JNIEXPORT void JNICALL Java_dev_ghostwallet_ai_GhostModel_stopNative(JNIEnv*, jclass, jlong epoch) {
    auto prev=cancellation_epoch.load();
    while (prev<epoch && !cancellation_epoch.compare_exchange_weak(prev,epoch)) {}
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_dev_ghostwallet_ai_GhostModel_inferNative(
    JNIEnv* env, jclass, jbyteArray filename, jbyteArray promptBytes, jbyteArray grammarBytes, jint timeoutMs, jlong epoch) {
    std::unique_lock<std::mutex> lock(engine_mutex,std::try_to_lock);
    if (!lock.owns_lock()) return fail(env,"Local model is already processing another decision");
    Request request{Clock::now() + std::chrono::milliseconds(timeoutMs),epoch};
    if (should_abort(&request)) return fail(env,"Inference was cancelled");
    std::call_once(backend, llama_backend_init);
    if (!model) {
        auto params = llama_model_default_params();
        params.n_gpu_layers = 0;
        params.progress_callback = [](float, void* data) { return !should_abort(data); };
        params.progress_callback_user_data = &request;
        model.reset(llama_model_load_from_file(bytes(env, filename).c_str(), params));
        if (!model) return fail(env, "Model loading failed, timed out, or was cancelled");
    }
    if (!context) {
        auto params = llama_context_default_params();
        params.n_ctx = 1024;
        params.n_batch = 512;
        params.n_ubatch = 128;
        params.n_threads = 4;
        params.n_threads_batch = 4;
        context.reset(llama_init_from_model(model.get(), params));
        if (!context) return fail(env, "Model memory allocation failed");
    }
    auto* ctx = context.get();
    llama_memory_clear(llama_get_memory(ctx), true);
    llama_set_abort_callback(ctx, should_abort, &request);
    // The persistent context never retains a pointer into a completed JNI call.
    struct ClearAbort { llama_context* ctx; ~ClearAbort() { llama_set_abort_callback(ctx, nullptr, nullptr); } } cleanup{ctx};
    const auto* vocab = llama_model_get_vocab(model.get());
    std::string prompt = bytes(env, promptBytes);
    std::vector<llama_token> tokens(820);
    int count = llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), tokens.size(), false, true);
    if (count <= 0) return fail(env, "Input exceeds the local context window");
    for (int start = 0; start < count; start += 256) {
        if (should_abort(&request) || llama_decode(ctx, llama_batch_get_one(tokens.data() + start, std::min(256, count-start))))
            return fail(env, "Input decoding failed, timed out, or was cancelled");
    }
    std::string grammar = bytes(env, grammarBytes);
    auto grammar_sampler = llama_sampler_init_grammar(vocab, grammar.c_str(), "root");
    if (!grammar_sampler) return fail(env, "Invalid output grammar");
    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> chain(
        llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
    llama_sampler_chain_add(chain.get(), grammar_sampler);
    llama_sampler_chain_add(chain.get(), llama_sampler_init_greedy());
    std::string output;
    for (int step = 0; step < 140; ++step) {
        if (should_abort(&request)) return fail(env, "Inference timed out or was cancelled");
        auto token = llama_sampler_sample(chain.get(), ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) {
            auto result = env->NewByteArray(output.size());
            env->SetByteArrayRegion(result, 0, output.size(), reinterpret_cast<const jbyte*>(output.data()));
            return result;
        }
        char piece[1024];
        int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n < 0) return fail(env, "Invalid token piece");
        output.append(piece, n);
        if (llama_decode(ctx, llama_batch_get_one(&token, 1))) return fail(env, "Generation interrupted");
    }
    return fail(env, "Model exceeded output limit");
}
