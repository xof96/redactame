package com.redactame.llm

object LlamaNative {
    init {
        System.loadLibrary("redactame")
    }

    external fun greeting(): String

    external fun systemInfo(): String

    external fun loadModel(path: String, nCtx: Int, nThreads: Int): Boolean
    external fun unload()
    external fun modelInfo(): String
}