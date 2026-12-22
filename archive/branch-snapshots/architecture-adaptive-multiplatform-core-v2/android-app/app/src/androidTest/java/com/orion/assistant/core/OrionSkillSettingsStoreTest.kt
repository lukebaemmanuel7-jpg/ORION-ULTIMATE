package com.orion.assistant.core

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class OrionSkillSettingsStoreTest {
    private fun store(): Pair<OrionSkillSettingsStore, File> {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "orion-skill-settings-test-${System.nanoTime()}")
        check(root.mkdirs())
        val wrapper = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = root
        }
        return OrionSkillSettingsStore(wrapper) to root
    }

    @Test fun skillGrantsAndCustomTriggersPersist() {
        val (store, root) = store()
        try {
            assertFalse(store.isGranted("memory.search"))
            store.grant("memory.search")
            store.setEnabled("web.search", false)
            store.setTriggers("memory.search", listOf("retrouve mes notes"))
            val restored = OrionSkillSettingsStore(object : ContextWrapper(
                InstrumentationRegistry.getInstrumentation().targetContext
            ) {
                override fun getApplicationContext(): Context = this
                override fun getFilesDir(): File = root
            })
            assertTrue(restored.isGranted("memory.search"))
            assertNull(restored.buildRegistry().get("web.search"))
            assertEquals(setOf("retrouve mes notes"), restored.buildRegistry().get("memory.search")!!.triggers)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun signedConfigurationRoundTripsAndRejectsTampering() {
        val (source, sourceRoot) = store()
        val (destination, destinationRoot) = store()
        try {
            source.grant("memory.search")
            source.setEnabled("web.search", false)
            val bundle = source.exportSigned("phrase secrète suffisamment longue".toCharArray())
            destination.importSigned(bundle, "phrase secrète suffisamment longue".toCharArray())
            assertTrue(destination.isGranted("memory.search"))
            assertNull(destination.buildRegistry().get("web.search"))
            val envelope = org.json.JSONObject(bundle)
            val signature = envelope.getString("signature")
            envelope.put("signature", (if (signature[0] == 'A') "B" else "A") + signature.substring(1))
            assertThrows(IllegalArgumentException::class.java) {
                destination.importSigned(envelope.toString(), "phrase secrète suffisamment longue".toCharArray())
            }
        } finally {
            sourceRoot.deleteRecursively()
            destinationRoot.deleteRecursively()
        }
    }

    @Test fun auditContainsArgumentNamesButNeverArgumentValues() {
        val (store, root) = store()
        try {
            val skill = OrionBuiltinSkills.definitions().first { it.id == "memory.search" }
            store.record(skill, "completed", 5L, setOf("query"))
            val exported = store.exportHistoryJsonl()
            assertTrue(exported.contains("query"))
            assertFalse(exported.contains("secret content"))
            assertEquals(1, store.history().size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun signedBundleUsesSharedTermuxCanonicalJson() {
        val (store, root) = store()
        try {
            store.grant("memory.search")
            store.setTriggers("memory.search", listOf("retrouve mes notes"))
            val bundle = org.json.JSONObject(store.exportSigned("phrase secrète suffisamment longue".toCharArray()))
            val payload = android.util.Base64.decode(bundle.getString("payload"), android.util.Base64.NO_WRAP)
                .toString(Charsets.UTF_8)
            assertEquals(
                """{"grants":{"memory.search":true},"skills":{"memory.search":{"enabled":true,"triggers":["retrouve mes notes"]}},"version":1}""",
                payload
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun automationRunHistoryPersistsAndExportsJsonl() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "orion-automation-history-test-${System.nanoTime()}")
        check(root.mkdirs())
        val wrapper = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = root
        }
        try {
            val store = OrionAutomationStore(wrapper)
            val rule = store.create("device.status", 15L, now = 1_000L)
            assertTrue(store.recordRun(rule.id, 901_000L, "completed", "Appareil disponible"))
            val reopened = OrionAutomationStore(wrapper)
            assertEquals(1, reopened.history().size)
            val jsonl = reopened.exportHistoryJsonl()
            assertTrue(jsonl.contains("device.status"))
            assertTrue(jsonl.contains("Appareil disponible"))
        } finally {
            root.deleteRecursively()
        }
    }


    @Test fun importsPythonPbkdf2HmacBundleVector() {
        val (store, root) = store()
        try {
            val bundle = """{"format":"orion-skill-config","kdf":"PBKDF2-HMAC-SHA256","payload":"eyJncmFudHMiOnsibWVtb3J5LnNlYXJjaCI6dHJ1ZX0sInNraWxscyI6eyJtZW1vcnkuc2VhcmNoIjp7ImVuYWJsZWQiOnRydWUsInRyaWdnZXJzIjpbInJldHJvdXZlIG1lcyBub3RlcyJdfX0sInZlcnNpb24iOjF9","rounds":310000,"salt":"AAECAwQFBgcICQoLDA0ODw==","signature":"St3hVsAPcFTTFLwTuIyqHhz18K6rY1XYvoRVGM12Nco=","version":1}"""
            store.importSigned(bundle, "phrase secrète suffisamment longue".toCharArray())
            assertTrue(store.isGranted("memory.search"))
            assertEquals(setOf("retrouve mes notes"), store.buildRegistry().get("memory.search")!!.triggers)
        } finally {
            root.deleteRecursively()
        }
    }

}
