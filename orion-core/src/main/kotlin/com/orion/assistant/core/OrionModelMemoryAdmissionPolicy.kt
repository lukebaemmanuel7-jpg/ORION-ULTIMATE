package com.orion.assistant.core

/**
 * Conservative admission gate for memory-mapped local GGUF inference.
 *
 * The model file is not the complete resident working set: inference needs
 * additional memory for runtime structures, context/KV cache and Android.
 * Keep a fixed system reserve and require 1.5x the model size as a lower bound.
 */
object OrionModelMemoryAdmissionPolicy {
    const val MIN_MODEL_BYTES = 16L * 1024 * 1024
    const val MAX_MODEL_BYTES = 2L * 1024 * 1024 * 1024
    const val MIN_AVAILABLE_BYTES = 900L * 1024 * 1024
    const val SYSTEM_RESERVE_BYTES = 350L * 1024 * 1024

    /** Returns null for an invalid model size; otherwise the minimum free RAM required. */
    fun minimumAvailableBytes(modelBytes: Long): Long? {
        if (modelBytes !in MIN_MODEL_BYTES..MAX_MODEL_BYTES) return null
        // modelBytes is capped at 2 GiB, so this arithmetic cannot overflow.
        val modelWorkingSet = modelBytes + modelBytes / 2
        return maxOf(MIN_AVAILABLE_BYTES, modelWorkingSet + SYSTEM_RESERVE_BYTES)
    }
}
