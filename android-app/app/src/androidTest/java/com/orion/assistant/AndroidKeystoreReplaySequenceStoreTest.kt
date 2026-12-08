package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreReplaySequenceStore
import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreReplaySequenceStoreTest {
    @Test
    fun replaySequencePersistsEncryptedAcrossStoreInstances() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = UUID.randomUUID().toString()
        val first = AndroidKeystoreReplaySequenceStore(context)
        assertTrue(first.acceptIfFresh(session, 0L, 64L))
        assertTrue(first.acceptIfFresh(session, 2L, 64L))

        val file = File(context.noBackupFilesDir, "orion-sync-replay.enc")
        assertTrue(file.isFile)
        val raw = file.readBytes()
        assertFalse(raw.toString(Charsets.ISO_8859_1).contains(session))

        val restarted = AndroidKeystoreReplaySequenceStore(context)
        assertFalse(restarted.acceptIfFresh(session, 2L, 64L))
        assertTrue(restarted.acceptIfFresh(session, 3L, 64L))
    }
}
