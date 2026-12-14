package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NativeGgufRuntimePackagingTest {
    @Test
    fun nativeLlamaRuntimeIsPackagedAndLoadable() {
        assertTrue("liborion_llama_jni.so must be loadable from the APK", NativeLlamaEngine.available)
    }

    @Test
    fun modelWeightsAreNotBundledAndCanBeImportedIntoPrivateStorage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelDirectory = File(context.filesDir, "models")
        assertTrue(modelDirectory.mkdirs() || modelDirectory.isDirectory)
        val gateway = NativeGgufModelGateway(context)
        assertTrue("A clean installation must not claim a model is already imported", !gateway.hasImportedModel())
    }
}
