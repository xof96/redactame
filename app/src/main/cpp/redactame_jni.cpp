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