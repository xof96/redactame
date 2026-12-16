#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <chrono>
#include <string>
#include <vector>

#include "llama.h"

extern "C" JNIEXPORT jstring JNICALL
Java_com_redactame_llm_LlamaNative_greeting(JNIEnv *env, jobject /* this */) {
    std::string text = "Hello from C++";
    return env->NewStringUTF(text.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_redactame_llm_LlamaNative_systemInfo(JNIEnv *env, jobject /* this */) {
    return env->NewStringUTF(llama_print_system_info());
}

// One model and one context for the whole process. Kotlin serializes the calls.
static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;

// Tokens whose attention state is currently stored in the context's memory. The next request
// reuses the longest common prefix (the fixed instructions), so only the new text is read.
static std::vector<llama_token> g_cachedTokens;

// Tokens the model may never produce, see buildBannedTokens().
static std::vector<llama_logit_bias> g_banned;

static std::atomic<bool> g_cancel{false};
static std::string g_lastTimings = "n/a";

// The model sometimes slips into Chinese (for example "vendredi" became "周五。"). Redactame
// only writes Spanish, French and English, so every token that can start a Chinese or
// Japanese character is banned. In UTF-8 those characters (U+3000 to U+9FFF) begin with the
// byte E3 to E9, and fullwidth forms (U+FF00 to U+FFEF) with EF BC or EF BD. No other
// character used by the three languages starts with those bytes.
static void buildBannedTokens() {
    g_banned.clear();
    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    const int32_t total = llama_vocab_n_tokens(vocab);
    char piece[128];
    for (llama_token token = 0; token < total; token++) {
        int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        bool banned = false;
        for (int i = 0; i < n && !banned; i++) {
            unsigned char byte = (unsigned char) piece[i];
            if (byte >= 0xE3 && byte <= 0xE9) banned = true;
            if (byte == 0xEF && i + 1 < n) {
                unsigned char next = (unsigned char) piece[i + 1];
                banned = next == 0xBC || next == 0xBD;
            }
        }
        if (banned) g_banned.push_back({token, -INFINITY});
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_redactame_llm_LlamaNative_loadModel(JNIEnv *env, jobject, jstring path, jint nCtx, jint nThreads) {
    static bool backendReady = false;
    if (!backendReady) {
        llama_backend_init();
        backendReady = true;
    }

    const char *cpath = env->GetStringUTFChars(path, nullptr);
    g_model = llama_model_load_from_file(cpath, llama_model_default_params());
    env->ReleaseStringUTFChars(path, cpath);
    if (!g_model) return JNI_FALSE;

    llama_context_params params = llama_context_default_params();
    params.n_ctx = nCtx;
    params.n_batch = nCtx;
    params.n_threads = nThreads;
    params.n_threads_batch = nThreads;
    g_ctx = llama_init_from_model(g_model, params);
    if (!g_ctx) {
        llama_model_free(g_model);
        g_model = nullptr;
        return JNI_FALSE;
    }
    g_cachedTokens.clear();
    buildBannedTokens();
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_redactame_llm_LlamaNative_unload(JNIEnv *, jobject) {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_cachedTokens.clear();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_redactame_llm_LlamaNative_bannedTokenCount(JNIEnv *, jobject) {
    return (jint) g_banned.size();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_redactame_llm_LlamaNative_modelInfo(JNIEnv *env, jobject) {
    if (!g_model) return env->NewStringUTF("no model");
    char desc[128];
    llama_model_desc(g_model, desc, sizeof(desc));
    std::string info = std::string(desc) + ", params=" + std::to_string(llama_model_n_params(g_model));
    return env->NewStringUTF(info.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_redactame_llm_LlamaNative_cancel(JNIEnv *, jobject) {
    g_cancel = true;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_redactame_llm_LlamaNative_lastTimings(JNIEnv *env, jobject) {
    return env->NewStringUTF(g_lastTimings.c_str());
}

static double elapsedMs(std::chrono::steady_clock::time_point since) {
    return std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - since).count();
}

// Text travels as UTF-8 byte arrays in both directions. JNI's own string functions use a
// "modified" UTF-8 that breaks emojis, and an answer cut in the middle of a character would
// abort the app.
//
// Returns null when the prompt does not fit in the context window.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_redactame_llm_LlamaNative_generateBytes(JNIEnv *env, jobject, jbyteArray prompt, jint maxTokens) {
    if (!g_ctx) return env->NewByteArray(0);
    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    llama_memory_t memory = llama_get_memory(g_ctx);
    g_cancel = false;
    auto startedAt = std::chrono::steady_clock::now();

    jsize length = env->GetArrayLength(prompt);
    std::string text(length, '\0');
    env->GetByteArrayRegion(prompt, 0, length, reinterpret_cast<jbyte *>(text.data()));

    std::vector<llama_token> tokens(text.size() + 16);
    int count = llama_tokenize(vocab, text.c_str(), (int) text.size(),
                               tokens.data(), (int) tokens.size(),
                               /*add_special=*/false, /*parse_special=*/true);
    if (count < 0) return nullptr;
    tokens.resize(count);

    const int room = (int) llama_n_ctx(g_ctx) - count;
    if (room < 16) return nullptr;
    maxTokens = std::min((int) maxTokens, room);

    // Keep the memory of the shared prefix and forget the rest. At least one token must be
    // decoded each time, because that is what produces the scores for the next word.
    int common = 0;
    while (common < (int) g_cachedTokens.size() && common < count &&
           g_cachedTokens[common] == tokens[common]) {
        common++;
    }
    if (common == count) common--;
    if (!llama_memory_seq_rm(memory, 0, common, -1)) {
        llama_memory_clear(memory, true);
        common = 0;
    }
    g_cachedTokens.assign(tokens.begin(), tokens.begin() + common);

    llama_sampler *sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_logit_bias(
        llama_vocab_n_tokens(vocab), (int32_t) g_banned.size(), g_banned.data()));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.2f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string out;
    llama_token next;  // declared outside the loop: the batch points at it
    llama_batch batch = llama_batch_get_one(tokens.data() + common, count - common);
    double promptMs = 0;
    int generated = 0;
    bool ok = true;
    for (int i = 0; i < maxTokens && !g_cancel; i++) {
        if (llama_decode(g_ctx, batch) != 0) {
            ok = false;
            break;
        }
        if (i == 0) {
            promptMs = elapsedMs(startedAt);
            g_cachedTokens.assign(tokens.begin(), tokens.end());
        }
        next = llama_sampler_sample(sampler, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, next)) break;

        char piece[64];
        int n = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, false);
        if (n > 0) out.append(piece, n);
        generated++;

        batch = llama_batch_get_one(&next, 1);
    }
    llama_sampler_free(sampler);

    // Drop the generated words from memory so the next request starts from the prompt.
    if (!ok || !llama_memory_seq_rm(memory, 0, count, -1)) {
        llama_memory_clear(memory, true);
        g_cachedTokens.clear();
    }

    g_lastTimings = "prompt=" + std::to_string(count) + " tokens (" + std::to_string(count - common) +
                    " new) in " + std::to_string((int) promptMs) + " ms, generated=" +
                    std::to_string(generated) + " tokens, total=" + std::to_string((int) elapsedMs(startedAt)) + " ms";

    jbyteArray result = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(result, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return result;
}
