package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreAuthenticatedReplayStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreAuthenticatedReplayStoreTest {
    @Test
    fun exactAckRetransmissionIsIdempotentButSequenceReuseIsRejected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = "session-000000001"
        val firstFingerprint = "a".repeat(64)
        val changedFingerprint = "b".repeat(64)

        val first = AndroidKeystoreAuthenticatedReplayStore(context)
        assertTrue(first.acceptAuthenticated(session, 1L, firstFingerprint))

        val afterRestart = AndroidKeystoreAuthenticatedReplayStore(context)
        assertTrue(afterRestart.acceptAuthenticated(session, 1L, firstFingerprint))
        assertFalse(afterRestart.acceptAuthenticated(session, 1L, changedFingerprint))
        assertTrue(afterRestart.acceptAuthenticated(session, 2L, changedFingerprint))
        assertFalse(afterRestart.acceptAuthenticated(session, 1L, changedFingerprint))
        assertTrue(afterRestart.acceptAuthenticated(session, 1L, firstFingerprint))
    }

    @Test
    fun rejectsMalformedSessionSequenceAndFingerprint() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = AndroidKeystoreAuthenticatedReplayStore(context)
        assertFalse(store.acceptAuthenticated("bad", 0L, "a".repeat(64)))
        assertFalse(store.acceptAuthenticated("session-000000002", -1L, "a".repeat(64)))
        assertFalse(store.acceptAuthenticated("session-000000002", 0L, "not-a-digest"))
    }
}
