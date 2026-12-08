package com.orion.assistant.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ModelManifestCodecTest {

    private fun fixture(): Pair<File, File> {
        val directory = Files.createTempDirectory("orion-manifest-test").toFile()
        val model = File(directory, "model.gguf").apply {
            writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03, 0x00, 0x00, 0x00))
        }
        val manifest = ModelManifestCodec.sidecarFor(model)
        manifest.writeText(
            """
            schemaVersion=1
            id=sample-model
            displayName=Sample Model
            family=unknown
            parameterCountBillions=0
            quantization=unknown
            maxContextTokens=2048
            recommendedMinRamBytes=0
            supportedPlatforms=ANDROID
            supportedArchitectures=arm64-v8a
            runtimeBackend=llama.cpp
            tasks=GENERAL_CHAT
            qualityRank=1
            licenseId=unknown
            sourceUri=local://orion-import
            """.trimIndent()
        )
        return model to manifest
    }

    @Test fun validManifestCreatesOnlyDeclaredCapabilities() {
        val (model, _) = fixture()
        val entry = ModelManifestCodec.decode(model)
        val valid = requireNotNull(entry)
        assertEquals(setOf(ModelTask.GENERAL_CHAT), valid.tasks)
        assertEquals("unknown", valid.family)
        assertEquals("unknown", valid.licenseId)
        assertEquals(FileSha256.of(model), valid.sha256)
    }

    @Test fun missingRequiredFieldIsRejected() {
        val (model, manifest) = fixture()
        manifest.writeText(manifest.readText().replace("qualityRank=1\n", ""))
        assertNull(ModelManifestCodec.decode(model))
    }

    @Test fun unknownFieldIsRejected() {
        val (model, manifest) = fixture()
        manifest.appendText("\nvision=true\n")
        assertNull(ModelManifestCodec.decode(model))
    }

    @Test fun undeclaredTaskIsRejected() {
        val (model, manifest) = fixture()
        manifest.writeText(manifest.readText().replace("tasks=GENERAL_CHAT", "tasks=GENERAL_CHAT,MADE_UP"))
        assertNull(ModelManifestCodec.decode(model))
    }

    @Test fun invalidNumericMetadataIsRejected() {
        val (model, manifest) = fixture()
        manifest.writeText(manifest.readText().replace("qualityRank=1", "qualityRank=not-a-number"))
        assertNull(ModelManifestCodec.decode(model))
    }

    @Test fun invalidGgufHeaderIsRejectedEvenWithManifest() {
        val (model, _) = fixture()
        model.writeBytes("not-a-gguf".toByteArray())
        assertNull(ModelManifestCodec.decode(model))
    }

    @Test fun emptyCapabilityValueIsRejected() {
        val (model, manifest) = fixture()
        manifest.writeText(manifest.readText().replace("tasks=GENERAL_CHAT", "tasks=GENERAL_CHAT,"))
        assertNull(ModelManifestCodec.decode(model))
    }
    @Test fun userDeclarationWritesOnlyExplicitTasksAndKeepsUnknownClaims() {
        val (model, manifest) = fixture()
        manifest.delete()
        val entry = ModelManifestCodec.writeLocalDeclaration(
            model, "Declared local model", 4096,
            setOf(ModelTask.GENERAL_CHAT, ModelTask.CODING), "arm64-v8a"
        )
        assertNotNull(entry)
        assertEquals(setOf(ModelTask.GENERAL_CHAT, ModelTask.CODING), entry?.tasks)
        assertEquals("unknown", entry?.family)
        assertEquals("unknown", entry?.quantization)
        assertEquals("unknown", entry?.licenseId)
        assertEquals("local://orion-import", entry?.sourceUri)
        assertEquals(FileSha256.of(model), entry?.sha256)
    }

    @Test fun emptyUserDeclarationIsRejected() {
        val (model, manifest) = fixture()
        manifest.delete()
        assertNull(ModelManifestCodec.writeLocalDeclaration(
            model, "No capability", 1024, emptySet(), "arm64-v8a"
        ))
        assertFalse(manifest.exists())
    }

    @Test fun oversizedManifestIsRejected() {
        val (model, manifest) = fixture()
        manifest.writeText("x".repeat((ModelManifestCodec.MAX_MANIFEST_BYTES + 1).toInt()))
        assertNull(ModelManifestCodec.decode(model))
    }
}
