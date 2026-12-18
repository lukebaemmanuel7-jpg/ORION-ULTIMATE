package com.orion.assistant.core

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataOrphanStagingInspectorTest {
    @Test fun missingStagingRootIsAnEmptyReadOnlyResult() {
        val root = Files.createTempDirectory("orion-orphan")
        val result = PortableDataOrphanStagingInspector().inspect(root)
        assertEquals(0, result.inspectedSessions)
        assertTrue(result.findings.isEmpty())
        assertFalse(Files.exists(root.resolve(".orion-staging")))
    }

    @Test fun ignoresTheReservedEmptyRootLockFile() {
        val root = Files.createTempDirectory("orion-orphan-root-lock")
        val staging = root.resolve(".orion-staging")
        Files.createDirectories(staging)
        Files.createFile(staging.resolve(".root.lock"))
        val result = PortableDataOrphanStagingInspector().inspect(root)
        assertEquals(0, result.inspectedSessions)
        assertTrue(result.findings.isEmpty())
    }

    @Test fun reportsAnUnsafeRootLockEntry() {
        val root = Files.createTempDirectory("orion-orphan-unsafe-root-lock")
        val staging = root.resolve(".orion-staging")
        Files.createDirectories(staging)
        Files.createDirectory(staging.resolve(".root.lock"))
        val result = PortableDataOrphanStagingInspector().inspect(root)
        assertEquals(1, result.inspectedSessions)
        assertEquals(PortableDataOrphanState.UNSAFE_ENTRY, result.findings.single().state)
        assertEquals("ROOT_LOCK_FILE_UNSAFE", result.findings.single().detailCode)
    }

    @Test fun unjournaledSessionIsReportedButPreserved() {
        val root = Files.createTempDirectory("orion-orphan")
        val session = root.resolve(".orion-staging/session-a")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup"))
        Files.writeString(session.resolve("payload/item.part"), "partial")
        val result = PortableDataOrphanStagingInspector().inspect(root)
        assertEquals(PortableDataOrphanState.INCOMPLETE_UNJOURNALED, result.findings.single().state)
        assertTrue(Files.exists(session.resolve("payload/item.part")))
    }

    @Test fun malformedJournalIsClassifiedUnsafeAndPreserved() {
        val root = Files.createTempDirectory("orion-orphan")
        val session = root.resolve(".orion-staging/session-b")
        Files.createDirectories(session)
        val journal = session.resolve("transaction.journal")
        Files.writeString(journal, "not a journal")
        val result = PortableDataOrphanStagingInspector().inspect(root)
        assertEquals(PortableDataOrphanState.UNSAFE_ENTRY, result.findings.single().state)
        assertTrue(Files.exists(journal))
    }

    @Test fun sessionLimitReportsTruncation() {
        val root = Files.createTempDirectory("orion-orphan")
        repeat(3) { Files.createDirectories(root.resolve(".orion-staging/session-$it")) }
        val result = PortableDataOrphanStagingInspector(maxSessions = 2).inspect(root)
        assertEquals(2, result.inspectedSessions)
        assertTrue(result.truncated)
    }
}
