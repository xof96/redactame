#include <jni.h>
#include <string>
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

static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;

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
    params.n_threads = nThreads;
    params.n_threads_batch = nThreads;
    g_ctx = llama_init_from_model(g_model, params);
    if (!g_ctx) {
        llama_model_free(g_model);
        g_model = nullptr;
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_redactame_llm_LlamaNative_unload(JNIEnv *, jobject) {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_redactame_llm_LlamaNative_modelInfo(JNIEnv *env, jobject) {
    if (!g_model) return env->NewStringUTF("no model");
    char desc[128];
    llama_model_desc(g_model, desc, sizeof(desc));
    std::string info = std::string(desc) + ", params=" + std::to_string(llama_model_n_params(g_model));
    return env->NewStringUTF(info.c_str());
}