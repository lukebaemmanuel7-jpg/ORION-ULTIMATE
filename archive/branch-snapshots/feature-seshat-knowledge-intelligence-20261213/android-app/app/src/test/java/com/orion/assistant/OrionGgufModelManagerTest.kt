package com.orion.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.MessageDigest

class OrionGgufModelManagerTest {
    private fun validGguf(version: Int = 3): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .put(byteArrayOf(0x47, 0x47, 0x55, 0x46)).putInt(version).putLong(1L).putLong(0L).array()

    private fun ByteArray.sha256(): String =
        MessageDigest.getInstance("SHA-256").digest(this)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    @Test fun importsValidGgufAndRecordsSha256() {
        val directory = Files.createTempDirectory("orion-models").toFile()
        try {
            val bytes = validGguf()
            val model = OrionGgufModelManager(directory).importModel(ByteArrayInputStream(bytes), "qwen2.5-test.gguf")
            assertEquals(bytes.sha256(), model.sha256)
            assertEquals(3, model.ggufVersion)
            assertTrue(model.file.isFile)
            assertEquals(1, OrionGgufModelManager(directory).listModels().size)
        } finally { directory.deleteRecursively() }
    }

    @Test fun rejectsInvalidMagicWithoutPublishingFile() {
        val directory = Files.createTempDirectory("orion-models").toFile()
        try {
            val invalid = validGguf().also { it[0] = 0x58 }
            runCatching { OrionGgufModelManager(directory).importModel(ByteArrayInputStream(invalid), "bad.gguf") }
                .onSuccess { throw AssertionError("Invalid GGUF should be rejected.") }
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally { directory.deleteRecursively() }
    }

    @Test fun rejectsUnsupportedVersion() {
        val directory = Files.createTempDirectory("orion-models").toFile()
        try {
            runCatching { OrionGgufModelManager(directory).importModel(ByteArrayInputStream(validGguf(1)), "old.gguf") }
                .onSuccess { throw AssertionError("Unsupported version should be rejected.") }
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally { directory.deleteRecursively() }
    }

    @Test fun rejectsOversizedInputAndCleansTemporaryFile() {
        val directory = Files.createTempDirectory("orion-models").toFile()
        try {
            val manager = OrionGgufModelManager(directory, maxModelBytes = 24)
            runCatching { manager.importModel(ByteArrayInputStream(validGguf() + byteArrayOf(1)), "large.gguf") }
                .onSuccess { throw AssertionError("Oversized input should be rejected.") }
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally { directory.deleteRecursively() }
    }

    @Test fun resolvesSelectedModelByFullShaId() {
        val directory = Files.createTempDirectory("orion-models").toFile()
        try {
            val manager = OrionGgufModelManager(directory)
            val imported = manager.importModel(ByteArrayInputStream(validGguf()), "local.gguf")
            assertEquals(imported.file.canonicalFile, manager.fileForModelId(imported.id)?.canonicalFile)
            assertEquals(null, manager.fileForModelId("not-a-sha"))
        } finally { directory.deleteRecursively() }
    }

    @Test fun sanitizesImportedDisplayName() {
        val directory = Files.createTempDirectory("orion-models").toFile()
        try {
            val model = OrionGgufModelManager(directory).importModel(ByteArrayInputStream(validGguf()), "../../unsafe name.gguf")
            assertTrue(model.file.name.startsWith("unsafe-name-"))
            assertTrue(model.file.name.endsWith(".gguf"))
        } finally { directory.deleteRecursively() }
    }
}
