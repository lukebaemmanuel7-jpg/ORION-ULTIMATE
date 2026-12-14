package com.orion.assistant
internal class NativeLlamaEngine {
    external fun nativeLoadModel(path: String, contextSize: Int, threads: Int): Boolean
    external fun nativeGenerate(prompt: String, maxTokens: Int): String?
    external fun nativeUnload()
    companion object {
        val available: Boolean = runCatching { System.loadLibrary("orion_llama_jni"); true }.getOrDefault(false)
    }
}
