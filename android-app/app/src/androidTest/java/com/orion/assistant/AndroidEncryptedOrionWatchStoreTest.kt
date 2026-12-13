package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.OrionWatchtowerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionWatchStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun separateWorkerAndUiStoreInstancesDoNotLoseConcurrentEntries() {
        val file = File(context.cacheDir, "orion-watch-concurrency/settings.enc")
        file.parentFile?.deleteRecursively()
        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = OrionWatchtowerEngine(
                AndroidEncryptedOrionWatchStore(AndroidEncryptedOrionPreferences(file))
            )
            val second = OrionWatchtowerEngine(
                AndroidEncryptedOrionWatchStore(AndroidEncryptedOrionPreferences(file))
            )
            val a = pool.submit {
                first.addWatch("https://example.org/one", "Source un")
            }
            val b = pool.submit {
                second.addWatch("https://example.net/two", "Source deux")
            }

            a.get()
            b.get()

            val reloaded = AndroidEncryptedOrionWatchStore(AndroidEncryptedOrionPreferences(file))
            assertEquals(2, reloaded.list().size)
        } finally {
            pool.shutdownNow()
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun watchEntriesSurviveStoreRecreationAndRemainEncryptedOnDisk() {
        val file = File(context.cacheDir, "orion-watch-test/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val preferences = AndroidEncryptedOrionPreferences(file)
            val firstStore = AndroidEncryptedOrionWatchStore(preferences)
            val entry = OrionWatchtowerEngine(firstStore).addWatch(
                url = "https://example.org/scholarships",
                topic = "Bourses japonaises"
            )

            val reloaded = AndroidEncryptedOrionWatchStore(
                AndroidEncryptedOrionPreferences(file)
            )
            assertEquals(entry, reloaded.findById(entry.id))
            assertEquals(1, reloaded.list().size)
            assertFalse(String(file.readBytes(), Charsets.UTF_8).contains("example.org"))
            assertTrue(reloaded.remove(entry.id))
            assertTrue(reloaded.list().isEmpty())
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }
}
