package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionPreferencesTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun valuesRoundTripWithoutPlaintextOnDisk() {
        val file = File(context.cacheDir, "orion-pref-test/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val store = AndroidEncryptedOrionPreferences(file)
            store.putString("interface", "JARVIS")
            assertEquals("JARVIS", store.getString("interface"))
            store.putBoolean("termux_auto_start", true)
            assertEquals(true, store.getBoolean("termux_auto_start"))
            store.putBoolean("termux_auto_start", false)
            assertEquals(false, store.getBoolean("termux_auto_start"))
            val bytes = file.readBytes()
            assertEquals(false, String(bytes, Charsets.UTF_8).contains("JARVIS"))
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun modifiedEnvelopeFailsAuthentication() {
        val file = File(context.cacheDir, "orion-pref-tamper/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            AndroidEncryptedOrionPreferences(file).putString("interface", "JARVIS")
            val bytes = file.readBytes()
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
            file.writeBytes(bytes)
            assertThrows(Exception::class.java) {
                AndroidEncryptedOrionPreferences(file).getString("interface")
            }
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }
}
