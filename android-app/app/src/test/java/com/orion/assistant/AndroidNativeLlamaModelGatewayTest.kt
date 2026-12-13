package com.orion.assistant

import com.orion.assistant.core.OrionModelRequest
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AndroidNativeLlamaModelGatewayTest {
    private fun request() = OrionModelRequest(
        userMessage = "Bonjour ORION",
        conversation = emptyList(),
        memories = emptyList(),
        knowledge = emptyList()
    )

    @Test
    fun missingPrivateModelReturnsUnavailableWithoutLoadingNativeLibrary() {
        val missing = File.createTempFile("orion-model-missing", ".gguf").apply {
            delete()
        }
        val gateway = AndroidNativeLlamaModelGateway(
            modelFileProvider = { missing },
            availableRamBytes = { 2L * 1024L * 1024L * 1024L }
        )

        assertNull(gateway.generate(request()))
    }

    @Test
    fun insufficientMemoryPreventsNativeModelLoad() {
        val placeholder = File.createTempFile("orion-model-placeholder", ".gguf")
        try {
            val gateway = AndroidNativeLlamaModelGateway(
                modelFileProvider = { placeholder },
                availableRamBytes = { 700L * 1024L * 1024L }
            )

            assertNull(gateway.generate(request()))
        } finally {
            placeholder.delete()
        }
    }

    @Test
    fun severeThermalStatePreventsNativeModelLoad() {
        val placeholder = File.createTempFile("orion-model-thermal", ".gguf")
        try {
            val gateway = AndroidNativeLlamaModelGateway(
                modelFile = placeholder,
                availableRamBytes = { 2L * 1024L * 1024L * 1024L },
                thermalStatus = { 4 }
            )

            assertNull(gateway.generate(request()))
        } finally {
            placeholder.delete()
        }
    }
}
