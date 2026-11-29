package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PortableDataVersionManagerTest {
    private val hashA = "a".repeat(64)
    private val hashB = "b".repeat(64)
    private fun snapshot(
        generation: Long,
        time: Long,
        files: Map<String, PortableDataExpectedFile>,
        parent: String? = null,
        pinned: Boolean = false
    ) = assertNotNull(PortableDataVersionManager.createSnapshot(
        generation, time, parent, files, pinned
    ))

    @Test fun canonicalSnapshotRoundTripsAndHasStableContentIdentity() {
        val files = mapOf(
            "data/memory/profile.json" to PortableDataExpectedFile(12, hashA),
            "data/knowledge/facts.bin" to PortableDataExpectedFile(8, hashB)
        )
        val first = snapshot(1, 1_800_000_000_000L, files)
        val second = snapshot(1, 1_800_000_000_000L, files.toSortedMap())
        assertEquals(first.versionId, second.versionId)
        val encoded = assertNotNull(PortableDataVersionManager.encode(first))
        val decoded = assertNotNull(PortableDataVersionManager.decode(encoded))
        assertEquals(first, decoded)
    }

    @Test fun rejectsTamperingMalformedPathsAndInvalidFingerprints() {
        val valid = assertNotNull(PortableDataVersionManager.encode(
            snapshot(1, 1_800_000_000_000L, mapOf(
                "data/memory/profile.json" to PortableDataExpectedFile(12, hashA)
            ))
        ))
        val changed = valid.copyOf().also { it[it.indexOfFirst { b -> b == '1'.code.toByte() }] = '2'.code.toByte() }
        assertNull(PortableDataVersionManager.decode(changed))
        assertNull(PortableDataVersionManager.createSnapshot(
            2, 1_800_000_000_001L, null,
            mapOf("../escape" to PortableDataExpectedFile(1, hashA))
        ))
        assertNull(PortableDataVersionManager.createSnapshot(
            2, 1_800_000_000_001L, null,
            mapOf("data/memory/bad" to PortableDataExpectedFile(1, "bad"))
        ))
    }

    @Test fun computesAddedModifiedRemovedAndUnchangedPaths() {
        val old = snapshot(1, 1_800_000_000_000L, mapOf(
            "data/memory/a" to PortableDataExpectedFile(1, hashA),
            "data/memory/b" to PortableDataExpectedFile(2, hashA),
            "data/memory/c" to PortableDataExpectedFile(3, hashA)
        ))
        val newer = snapshot(2, 1_800_000_000_100L, mapOf(
            "data/memory/a" to PortableDataExpectedFile(1, hashA),
            "data/memory/b" to PortableDataExpectedFile(2, hashB),
            "data/memory/d" to PortableDataExpectedFile(4, hashA)
        ), parent = old.versionId)
        val diff = assertNotNull(PortableDataVersionManager.diff(old, newer))
        assertEquals(listOf("data/memory/d"), diff.added)
        assertEquals(listOf("data/memory/b"), diff.modified)
        assertEquals(listOf("data/memory/c"), diff.removed)
        assertEquals(1, diff.unchangedCount)
    }

    @Test fun retentionKeepsNewestPinnedAndRecentVersionsWithoutDeletingAnything() {
        val versions = (1L..5L).map { generation ->
            snapshot(
                generation,
                1_700_000_000_000L + generation * 1000,
                mapOf("data/memory/profile" to PortableDataExpectedFile(generation, hashA)),
                pinned = generation == 2L
            )
        }
        val plan = PortableDataVersionManager.planRetention(
            versions,
            PortableDataRetentionPolicy(
                maxVersions = 2,
                minimumAgeToKeepMillis = 10_000,
                nowEpochMillis = 1_800_000_000_000L
            )
        )
        assertEquals(PortableDataVersionStatus.VALID, plan.status)
        assertEquals(listOf(versions[1].versionId, versions[3].versionId, versions[4].versionId).sortedBy {
            versions.indexOfFirst { v -> v.versionId == it }
        }, plan.retainedVersionIds)
        assertEquals(listOf(versions[0].versionId, versions[2].versionId), plan.eligibleForPruning)
    }

    @Test fun rejectsUnorderedOrDuplicateHistoryAndInvalidPolicy() {
        val one = snapshot(1, 1_800_000_000_000L, emptyMap())
        val two = snapshot(2, 1_800_000_000_001L, emptyMap(), parent = one.versionId)
        assertEquals(
            PortableDataVersionStatus.INVALID_HISTORY,
            PortableDataVersionManager.planRetention(
                listOf(two, one),
                PortableDataRetentionPolicy(nowEpochMillis = 1_800_000_000_100L)
            ).status
        )
        assertEquals(
            PortableDataVersionStatus.INVALID_RETENTION_POLICY,
            PortableDataVersionManager.planRetention(
                listOf(one),
                PortableDataRetentionPolicy(maxVersions = 0, nowEpochMillis = 1_800_000_000_100L)
            ).status
        )
    }

    @Test fun emptyHistoryIsExplicitAndNoPruneCandidateIsInvented() {
        val plan = PortableDataVersionManager.planRetention(
            emptyList(),
            PortableDataRetentionPolicy(nowEpochMillis = 1_800_000_000_000L)
        )
        assertEquals(PortableDataVersionStatus.EMPTY_HISTORY, plan.status)
        assertEquals(emptyList(), plan.eligibleForPruning)
    }
}
