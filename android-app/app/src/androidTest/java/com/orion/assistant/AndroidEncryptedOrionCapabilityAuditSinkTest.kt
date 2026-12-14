package com.orion.assistant

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.OrionCapabilityAuditEvent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionCapabilityAuditSinkTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun encryptedAuditJournalCanBeReadAndExportedWithoutRawArguments() {
        val file = File(context.cacheDir, "orion-audit-" + System.nanoTime() + ".enc")
        try {
            val sink = AndroidEncryptedOrionCapabilityAuditSink(
                AndroidEncryptedOrionPreferences(file)
            )
            val digest = "a".repeat(64)
            val started = OrionCapabilityAuditEvent(
                1_700_000_000_000L,
                "files.read.secure",
                OrionCapabilityAuditEvent.Phase.STARTED,
                digest,
                "authorized"
            )
            val finished = started.copy(
                occurredAtEpochMillis = 1_700_000_000_100L,
                phase = OrionCapabilityAuditEvent.Phase.FINISHED,
                outcome = "success"
            )

            assertTrue(sink.append(started))
            assertTrue(sink.append(finished))
            assertEquals(listOf(started, finished), sink.readAll())

            val csv = sink.exportCsv()
            assertTrue(csv.startsWith("occurred_at_epoch_ms,capability_id,phase"))
            assertTrue(csv.contains("files.read.secure"))
            assertTrue(csv.contains(digest))
            assertTrue(csv.contains("success"))
            assertFalse(csv.contains("raw-private-argument"))
        } finally {
            file.delete()
            File(file.parentFile, file.name + ".tmp").delete()
        }
    }

    @Test
    fun corruptedEncryptedAuditStorageFailsClosedOnReadAndAppend() {
        val file = File(context.cacheDir, "orion-audit-corrupt-" + System.nanoTime() + ".enc")
        try {
            val sink = AndroidEncryptedOrionCapabilityAuditSink(
                AndroidEncryptedOrionPreferences(file)
            )
            val event = OrionCapabilityAuditEvent(
                1L,
                "network.lookup",
                OrionCapabilityAuditEvent.Phase.STARTED,
                "b".repeat(64),
                "authorized"
            )
            assertTrue(sink.append(event))

            val bytes = file.readBytes()
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
            file.writeBytes(bytes)

            assertThrows(Exception::class.java) { sink.readAll() }
            assertFalse(sink.append(event))
        } finally {
            file.delete()
            File(file.parentFile, file.name + ".tmp").delete()
        }
    }
    @Test
    fun csvExportNeutralizesSpreadsheetFormulaCells() {
        val file = File(context.cacheDir, "orion-audit-formula-" + System.nanoTime() + ".enc")
        try {
            val sink = AndroidEncryptedOrionCapabilityAuditSink(
                AndroidEncryptedOrionPreferences(file)
            )
            val outcomes = listOf(
                "=1+1", "+1+1", "-1+1", "@SUM(A1:A2)",
                " =1+1", "\t=1+1", "\r=1+1", "\n=1+1"
            )
            val events = outcomes.map { outcome ->
                OrionCapabilityAuditEvent(
                    1L,
                    "files.read.secure",
                    OrionCapabilityAuditEvent.Phase.FINISHED,
                    "c".repeat(64),
                    outcome
                )
            }
            events.forEach { assertTrue(sink.append(it)) }
            val csv = sink.exportCsv()
            outcomes.forEach { outcome ->
                assertTrue(
                    "Formula-like outcome must be prefixed with an apostrophe: " + outcome,
                    csv.contains("\"'" + outcome.replace("\"", "\"\"") + "\"")
                )
            }
            assertEquals(events, sink.readAll())
        } finally {
            file.delete()
            File(file.parentFile, file.name + ".tmp").delete()
        }
    }

}
