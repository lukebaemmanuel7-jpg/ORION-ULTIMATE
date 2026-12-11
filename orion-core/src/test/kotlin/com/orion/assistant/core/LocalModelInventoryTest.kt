package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LocalModelInventoryTest {
    private fun gguf(directory: File, name: String, payload: String = "model"): File =
        File(directory, name).apply {
            writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03, 0x00, 0x00, 0x00) + payload.toByteArray())
        }

    @Test fun scansOnlyValidGgufFilesAndReturnsVerifiedEntries() {
        val dir = createTempDir(prefix = "orion-inventory-")
        try {
            gguf(dir, "alpha.gguf")
            gguf(dir, "beta.GGUF", "second")
            File(dir, "notes.txt").writeText("not a model")
            gguf(dir, "broken.gguf").writeBytes("invalid".toByteArray())

            val result = LocalModelInventory.scan(dir, "arm64-v8a")
            assertEquals(2, result.entries.size)
            assertTrue(result.entries.all { it.integrity == ModelIntegrity.CHECKSUM_VERIFIED })
            assertTrue(result.entries.all { it.family == "unknown" && it.licenseId == "unknown" })
            assertEquals(listOf("broken.gguf"), result.rejectedFiles)
            assertFalse(result.truncated)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun readsStrictSidecarMetadataAndPreservesFriendlyDisplayName() {
        val dir = createTempDir(prefix = "orion-inventory-manifest-")
        try {
            val model = gguf(dir, "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef.gguf")
            ModelManifestCodec.sidecarFor(model).writeText(
                """
                schemaVersion=1
                id=local-${FileSha256.of(model).take(16)}
                displayName=My Local Model
                family=unknown
                parameterCountBillions=0
                quantization=unknown
                maxContextTokens=640
                recommendedMinRamBytes=0
                supportedPlatforms=ANDROID
                supportedArchitectures=arm64-v8a
                runtimeBackend=llama.cpp
                tasks=GENERAL_CHAT
                qualityRank=0
                licenseId=unknown
                sourceUri=local://orion-import
                """.trimIndent()
            )
            val result = LocalModelInventory.scan(dir, "arm64-v8a")
            assertEquals(1, result.entries.size)
            assertEquals("My Local Model", result.entries.single().displayName)
            assertEquals(setOf(ModelTask.GENERAL_CHAT), result.entries.single().tasks)
        } finally {
            dir.deleteRecursively()
        }
    }
    @Test fun rejectsFilesLargerThanConfiguredLimit() {
        val dir = createTempDir(prefix = "orion-inventory-size-")
        try {
            gguf(dir, "large.gguf", "payload")
            val result = LocalModelInventory.scan(dir, "arm64-v8a", maxFileBytes = 8)
            assertTrue(result.entries.isEmpty())
            assertEquals(listOf("large.gguf"), result.rejectedFiles)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun capsNumberOfScannedModelsAndReportsTruncation() {
        val dir = createTempDir(prefix = "orion-inventory-cap-")
        try {
            gguf(dir, "a.gguf", "model-a")
            gguf(dir, "b.gguf", "model-b")
            gguf(dir, "c.gguf", "model-c")
            val result = LocalModelInventory.scan(dir, "arm64-v8a", maxModels = 2)
            assertEquals(2, result.entries.size)
            assertTrue(result.truncated)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun enforcesAggregateHashingBudget() {
        val dir = createTempDir(prefix = "orion-inventory-budget-")
        try {
            gguf(dir, "a.gguf", "payload-one")
            gguf(dir, "b.gguf", "payload-two")
            val result = LocalModelInventory.scan(dir, "arm64-v8a", maxTotalBytes = 20)
            assertEquals(1, result.entries.size)
            assertTrue(result.truncated)
            assertEquals(listOf("b.gguf"), result.rejectedFiles)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun emptyOrMissingDirectoryReturnsEmptyInventory() {
        val dir = File(createTempDir(prefix = "orion-inventory-empty-"), "missing")
        val result = LocalModelInventory.scan(dir, "arm64-v8a")
        assertTrue(result.entries.isEmpty())
        assertTrue(result.rejectedFiles.isEmpty())
        assertFalse(result.truncated)
        dir.parentFile?.deleteRecursively()
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidModelLimit() {
        LocalModelInventory.scan(createTempDir(), "arm64-v8a", maxModels = 0)
    }
}
