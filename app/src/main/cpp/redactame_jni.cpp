#include <jni.h>
#include <string>

extern "C" JNIEXPORT jstring JNICALL
Java_com_redactame_llm_LlamaNative_greeting(JNIEnv *env, jobject /* this */) {
    std::string text = "Hello from C++";
    return env->NewStringUTF(text.c_str());
}