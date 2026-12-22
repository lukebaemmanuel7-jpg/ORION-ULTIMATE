package com.orion.assistant

class LlamaBridge {

    companion object {
        init {
            System.loadLibrary("orion_llama")
        }
    }

    external fun nativeStatus(): String
}
