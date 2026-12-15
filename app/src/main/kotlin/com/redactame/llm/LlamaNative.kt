package com.redactame.llm

object LlamaNative {
    init {
        System.loadLibrary("redactame")
    }

    external fun greeting(): String
    
    external fun systemInfo(): String
}