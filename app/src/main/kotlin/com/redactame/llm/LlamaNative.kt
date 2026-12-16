package com.redactame.llm

/**
 * The JNI bridge to llama.cpp. There is one model and one context per process, so callers must
 * not use it from two threads at once (the engine serializes access with a mutex).
 */
object LlamaNative {
    init {
        System.loadLibrary("redactame")
    }

    external fun greeting(): String

    external fun systemInfo(): String

    external fun loadModel(path: String, nCtx: Int, nThreads: Int): Boolean

    external fun unload()

    external fun modelInfo(): String

    /** How many tokens are forbidden (Chinese and Japanese characters), for logs. */
    external fun bannedTokenCount(): Int

    /** Asks the generation in progress to stop at the next word. Safe to call from any thread. */
    external fun cancel()

    /** Human-readable timings of the last [generate] call, for logs. */
    external fun lastTimings(): String

    /** Returns null when the prompt does not fit in the context window. */
    private external fun generateBytes(prompt: ByteArray, maxTokens: Int): ByteArray?

    /** Runs a full prompt (already in the model's chat format) and returns the answer. */
    fun generate(prompt: String, maxTokens: Int): String? =
        generateBytes(prompt.toByteArray(Charsets.UTF_8), maxTokens)
            ?.toString(Charsets.UTF_8)
}
