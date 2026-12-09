package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreAuthenticatedReplayStore
import com.orion.assistant.core.AndroidKeystorePeerReplayIndex
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidKeystorePeerReplayIndexTest {
    @Test
    fun peerRevocationFindsAckedSessionsAfterRestartWithoutTouchingOtherPeers() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = UUID.randomUUID().toString().replace("-", "")
        val peerA = "peer-a-$suffix"
        val peerB = "peer-b-$suffix"
        val sessionA = "session-a-$suffix"
        val sessionB = "session-b-$suffix"
        val replay = AndroidKeystoreAuthenticatedReplayStore(context)
        val index = AndroidKeystorePeerReplayIndex(context)

        assertTrue(replay.acceptAuthenticated(sessionA, 1L, "a".repeat(64)))
        assertTrue(index.record(peerA, sessionA))
        assertTrue(replay.acceptAuthenticated(sessionB, 1L, "b".repeat(64)))
        assertTrue(index.record(peerB, sessionB))

        val restoredIndex = AndroidKeystorePeerReplayIndex(context)
        val revokedSessions = restoredIndex.sessionsFor(peerA)
        assertNotNull(revokedSessions)
        assertTrue(revokedSessions!!.contains(sessionA))
        assertTrue(replay.invalidateSessions(revokedSessions))
        assertTrue(restoredIndex.forget(peerA))

        val afterRestart = AndroidKeystoreAuthenticatedReplayStore(context)
        assertTrue(afterRestart.acceptAuthenticated(sessionA, 1L, "c".repeat(64)))
        assertFalse(afterRestart.acceptAuthenticated(sessionB, 1L, "c".repeat(64)))
        assertTrue(AndroidKeystorePeerReplayIndex(context).sessionsFor(peerB)!!.contains(sessionB))
    }

    @Test
    fun sessionCannotBeAssignedToTwoDifferentPeers() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = UUID.randomUUID().toString().replace("-", "")
        val index = AndroidKeystorePeerReplayIndex(context)
        val session = "session-$suffix"
        assertTrue(index.record("peer-a-$suffix", session))
        assertFalse(index.record("peer-b-$suffix", session))
    }
}
