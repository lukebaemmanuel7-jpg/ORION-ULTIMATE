package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelCatalogTest {
    private val gib = 1024L * 1024L * 1024L
    private val mib = 1024L * 1024L

    private fun profile(platform: String = "ANDROID", arch: String = "arm64-v8a") =
        RuntimeCapabilityProfile(
            platform = platform, deviceName = "catalog-test", osVersion = "test",
            cpuArchitecture = arch, logicalProcessors = 8,
            totalRamBytes = 8 * gib, availableRamBytes = 4 * gib, lowMemory = false,
            totalStorageBytes = 64 * gib, freeStorageBytes = 30 * gib,
            gpuRenderer = null, npuStatus = "unknown", batteryPercent = 80,
            charging = true, thermalStatus = "NORMAL", thermalSeverity = 0,
            powerSaveMode = false, networkTransport = "WIFI"
        )

    private fun entry(
        id: String = "qwen-small",
        tasks: Set<ModelTask> = setOf(ModelTask.GENERAL_CHAT),
        installed: Boolean = true,
        integrity: ModelIntegrity = ModelIntegrity.HEADER_VALIDATED,
        platforms: Set<String> = setOf("ANDROID"),
        architectures: Set<String> = setOf("arm64-v8a"),
        backend: String = "llama.cpp",
        size: Long = 300 * mib,
        rank: Int = 3,
        maxContext: Int = 2048
    ) = ModelCatalogEntry(
        id = id, displayName = "Test model", family = "Qwen",
        parameterCountBillions = 0.5, quantization = "Q4_K_M",
        fileName = "$id.gguf", fileBytes = size, maxContextTokens = maxContext,
        recommendedMinRamBytes = 2 * gib, supportedPlatforms = platforms,
        supportedArchitectures = architectures, runtimeBackend = backend,
        tasks = tasks, qualityRank = rank, licenseId = "Apache-2.0",
        sourceUri = "https://example.org/model", installed = installed,
        integrity = integrity
    )

    private fun validGguf(): File = File.createTempFile("orion-local-model", ".gguf").apply {
        // GGUF v3 magic + little-endian version, followed by test payload.
        writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03, 0x00, 0x00, 0x00) + "test".toByteArray())
    }

    @Test fun selectsInstalledValidatedModelForRequestedTask() {
        val catalog = ModelCatalog(listOf(
            entry(id = "chat", rank = 2),
            entry(id = "reasoner", tasks = setOf(ModelTask.REASONING), rank = 9)
        ))
        val result = catalog.select(profile(), ModelCatalogRequest(ModelTask.GENERAL_CHAT, 1024, "llama.cpp"))
        assertEquals("chat", result.entry?.id)
        assertNotNull(result.assessment)
    }

    @Test fun selectsOnlyModelDeclaringTheRequestedSpecialty() {
        val catalog = ModelCatalog(listOf(
            entry(id = "chat-only", tasks = setOf(ModelTask.GENERAL_CHAT), rank = 10),
            entry(id = "translator", tasks = setOf(ModelTask.TRANSLATION), rank = 2)
        ))
        val result = catalog.select(profile(), ModelCatalogRequest(ModelTask.TRANSLATION, 1024, "llama.cpp"))
        assertEquals("translator", result.entry?.id)
    }

    @Test fun generalChatModelIsNotMistakenForSpecialist() {
        val catalog = ModelCatalog(listOf(
            entry(id = "chat-only", tasks = setOf(ModelTask.GENERAL_CHAT))
        ))
        val result = catalog.select(profile(), ModelCatalogRequest(ModelTask.CODING, 1024, "llama.cpp"))
        assertNull(result.entry)
    }

    @Test fun neverSelectsUninstalledOrUnverifiedEntries() {
        val catalog = ModelCatalog(listOf(
            entry(id = "not-installed", installed = false),
            entry(id = "unverified", integrity = ModelIntegrity.UNVERIFIED)
        ))
        val result = catalog.select(profile(), ModelCatalogRequest(ModelTask.GENERAL_CHAT, 1024, "llama.cpp"))
        assertNull(result.entry)
        assertTrue(result.reason.contains("Aucun modèle"))
    }

    @Test fun filtersPlatformArchitectureBackendAndTask() {
        val catalog = ModelCatalog(listOf(
            entry(id = "windows", platforms = setOf("WINDOWS")),
            entry(id = "x86", architectures = setOf("x86_64")),
            entry(id = "other-runtime", backend = "onnx"),
            entry(id = "coding", tasks = setOf(ModelTask.CODING))
        ))
        val result = catalog.select(profile(), ModelCatalogRequest(ModelTask.GENERAL_CHAT, 1024, "llama.cpp"))
        assertNull(result.entry)
    }

    @Test fun architectureAliasesAreResolvedByAdaptiveBroker() {
        val catalog = ModelCatalog(listOf(entry(architectures = setOf("aarch64"))))
        val result = catalog.select(
            profile(arch = "arm64-v8a"),
            ModelCatalogRequest(ModelTask.GENERAL_CHAT, 1024, "llama.cpp")
        )
        assertEquals("qwen-small", result.entry?.id)
    }

    @Test fun rejectsContextAboveModelLimit() {
        val catalog = ModelCatalog(listOf(entry(maxContext = 1024)))
        val result = catalog.select(profile(), ModelCatalogRequest(ModelTask.GENERAL_CHAT, 2048, "llama.cpp"))
        assertNull(result.entry)
    }

    @Test fun rejectsDuplicateIds() {
        var rejected = false
        try { ModelCatalog(listOf(entry(), entry())) } catch (_: IllegalArgumentException) { rejected = true }
        assertTrue(rejected)
    }

    @Test fun checksumVerifiedEntryRequiresSha256() {
        var rejected = false
        try { entry(integrity = ModelIntegrity.CHECKSUM_VERIFIED) } catch (_: IllegalArgumentException) { rejected = true }
        assertTrue(rejected)
    }

    @Test fun localImportedGgufKeepsUnknownMetadataAndOnlyGeneralChatCapability() {
        val file = validGguf()
        try {
            val checksum = FileSha256.of(file)
            val imported = LocalModelCatalogFactory.importedGguf(file, checksum, "arm64-v8a")
            assertNotNull(imported)
            assertEquals("unknown", imported?.family)
            assertEquals("unknown", imported?.quantization)
            assertEquals("unknown", imported?.licenseId)
            assertEquals(setOf(ModelTask.GENERAL_CHAT), imported?.tasks)
            assertEquals(ModelIntegrity.CHECKSUM_VERIFIED, imported?.integrity)
            assertEquals(checksum, imported?.sha256)
        } finally {
            file.delete()
        }
    }

    @Test fun localImportedGgufRejectsMismatchedChecksum() {
        val file = validGguf()
        try {
            val wrongChecksum = "0".repeat(64)
            assertNull(LocalModelCatalogFactory.importedGguf(file, wrongChecksum, "arm64-v8a"))
        } finally {
            file.delete()
        }
    }

    @Test fun localImportedGgufRejectsInvalidHeader() {
        val file = File.createTempFile("orion-invalid-model", ".gguf")
        try {
            file.writeBytes("not-a-gguf".toByteArray())
            assertNull(LocalModelCatalogFactory.importedGguf(file, FileSha256.of(file), "arm64-v8a"))
        } finally {
            file.delete()
        }
    }

    @Test fun localImportedGgufCannotEnterCatalogWithoutVerifiedChecksum() {
        val file = validGguf()
        try {
            assertNull(LocalModelCatalogFactory.importedGguf(file, null, "arm64-v8a"))
        } finally {
            file.delete()
        }
    }

    @Test fun brokerStillEnforcesActualAvailableMemory() {
        val catalog = ModelCatalog(listOf(entry(size = 3 * gib)))
        val constrained = profile().copy(availableRamBytes = 700 * mib)
        val result = catalog.select(constrained, ModelCatalogRequest(ModelTask.GENERAL_CHAT, 512, "llama.cpp"))
        assertNull(result.entry)
        assertFalse(result.assessment?.allowed ?: true)
    }
}
