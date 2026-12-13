package com.orion.assistant.nativeai

/**
 * Small, serialized JNI boundary around the pinned llama.cpp runtime.
 * Model files remain in app-private storage and are never bundled in the APK.
 */
internal class NativeLlamaRuntime {
    companion object {
        @Volatile private var libraryLoaded = false

        @Synchronized
        fun loadLibrary() {
            if (!libraryLoaded) {
                System.loadLibrary("orion_llama")
                libraryLoaded = true
            }
        }
    }

    external fun nativeInit(): String
    external fun nativeLoad(modelPath: String, contextTokens: Int, threads: Int): String?
    external fun nativeGenerate(systemPrompt: String, userPrompt: String, maxTokens: Int): String?
    external fun nativeUnload()
    external fun nativeVersion(): String
}
