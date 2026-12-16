package com.orion.assistant.core

import android.util.AtomicFile
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OrionIdentityRetirementCoordinatorTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val journalFile get() = File(context.noBackupFilesDir, "orion-identity-retirement.txn")
    private val gateFile get() = File(context.noBackupFilesDir, "orion-federation-blocked.v1")
    private lateinit var backend: FakeBackend
    private lateinit var coordinator: OrionIdentityRetirementCoordinator

    @Before
    fun setUp() {
        AtomicFile(journalFile).delete()
        File(journalFile.absolutePath + ".bak").delete()
        File(journalFile.absolutePath + ".new").delete()
        listOf(gateFile, File(gateFile.absolutePath + ".bak"), File(gateFile.absolutePath + ".new"))
            .forEach { it.delete() }
        backend = FakeBackend()
        coordinator = OrionIdentityRetirementCoordinator(context, backend)
    }

    @After
    fun tearDown() {
        AtomicFile(journalFile).delete()
        File(journalFile.absolutePath + ".bak").delete()
        File(journalFile.absolutePath + ".new").delete()
        listOf(gateFile, File(gateFile.absolutePath + ".bak"), File(gateFile.absolutePath + ".new"))
            .forEach { it.delete() }
    }

    @Test
    fun authorityManifestAnchorCannotBeReadOrAdvancedAfterRetirementGateCloses() {
        val anchor = AndroidKeystoreAuthorityManifestAnchor(context)
        assertTrue(AndroidOrionFederationGate(context).block())
        assertThrows(IllegalStateException::class.java) { anchor.storageStatus() }
        assertThrows(IllegalStateException::class.java) { anchor.snapshot() }
    }

    @Test
    fun directKeystoreAccessCannotBypassRetirementGate() {
        val store = AndroidKeystoreFederationKeyStore(context)
        val deviceId = "android-" + UUID.randomUUID().toString()
        val identity = store.createOrLoadIdentity(deviceId, "ORION test")
        assertTrue(AndroidOrionFederationGate(context).block())
        assertThrows(IllegalStateException::class.java) {
            store.sign(deviceId, "must be blocked".toByteArray())
        }
        assertThrows(IllegalStateException::class.java) {
            store.loadIdentity(deviceId, identity.displayName)
        }
        assertThrows(IllegalStateException::class.java) {
            store.createOrLoadIdentity("android-" + UUID.randomUUID().toString(), "ORION blocked")
        }
        assertTrue(store.deleteIdentityKeyMaterial(deviceId))
    }

    @Test
    fun interruptedGateWriteFailsClosedAndCanBeRepairedByRetirement() {
        File(gateFile.absolutePath + ".new").writeBytes(byteArrayOf(0x01, 0x02))
        val gate = AndroidOrionFederationGate(context)
        assertThrows(IllegalStateException::class.java) { gate.requireOpen() }
        assertTrue(gate.block())
        assertThrows(IllegalStateException::class.java) { gate.requireOpen() }
    }

    @Test
    fun exactConfirmationIsRequiredBeforeAnyBackendOperation() {
        assertThrows(IllegalArgumentException::class.java) {
            coordinator.retire(DEVICE_ID, "retirer identité")
        }
        assertFalse(backend.blocked)
        assertEquals(0, backend.operations)
    }

    @Test
    fun retirementPersistsVerifiedStateAndIsIdempotent() {
        val first = coordinator.retire(
            DEVICE_ID, OrionIdentityRetirementCoordinator.CONFIRMATION
        )
        // A fresh coordinator instance must observe the same durable transaction.
        val second = OrionIdentityRetirementCoordinator(context, backend).retire(
            DEVICE_ID, OrionIdentityRetirementCoordinator.CONFIRMATION
        )
        assertEquals(OrionIdentityRetirementStage.VERIFIED, first.stage)
        assertEquals(first, second)
        assertTrue(backend.blocked)
        assertEquals(7, backend.operations)
    }

    @Test
    fun incompleteRetirementCanResumeFromPersistedJournal() {
        backend.failKeyRemovalOnce = true
        assertThrows(IllegalStateException::class.java) {
            coordinator.retire(DEVICE_ID, OrionIdentityRetirementCoordinator.CONFIRMATION)
        }
        assertEquals(OrionIdentityRetirementStage.INCOMPLETE, coordinator.current()?.stage)
        val resumed = coordinator.resumePending()
        assertEquals(OrionIdentityRetirementStage.VERIFIED, resumed?.stage)
        assertTrue(backend.blocked)
    }

    @Test
    fun interruptedJournalWriteClosesFederationInsteadOfStartingFresh() {
        File(journalFile.absolutePath + ".new").writeBytes(byteArrayOf(0x01, 0x02))
        assertThrows(IllegalStateException::class.java) { coordinator.current() }
        assertTrue(backend.blocked)
    }

    @Test
    fun corruptJournalClosesFederationBeforeReportingRecoveryError() {
        journalFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03))
        assertThrows(IllegalStateException::class.java) { coordinator.current() }
        assertTrue(backend.blocked)
    }

    private class FakeBackend : OrionIdentityRetirementBackend {
        var blocked = false
        var operations = 0
        var failKeyRemovalOnce = false

        override fun blockFederation(): Boolean {
            blocked = true
            operations++
            return true
        }

        override fun awaitFederationIdle(): Boolean {
            operations++
            return blocked
        }

        override fun removeIdentityKeys(deviceId: String): Boolean {
            operations++
            if (failKeyRemovalOnce) {
                failKeyRemovalOnce = false
                return false
            }
            return blocked
        }

        override fun removeDeviceIdAndBackup(deviceId: String): Boolean {
            operations++
            return blocked
        }

        override fun removeFederationStores(): Boolean {
            operations++
            return blocked
        }

        override fun verifyNoFederationIdentity(deviceId: String): Boolean {
            operations++
            return blocked
        }
    }

    private companion object {
        const val DEVICE_ID = "android-12345678"
    }
}
