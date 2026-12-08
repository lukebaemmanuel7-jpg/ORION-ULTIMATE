package com.orion.assistant.core

import java.nio.file.Files
import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortableDataTrustedIndexStoreTest {
    private val expected = mapOf(
        "data/memory/profile.bin" to PortableDataExpectedFile(4, "d".repeat(64))
    )
    private fun keys() = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private fun envelope(generation: Long, pair: java.security.KeyPair) =
        PortableDataTrustedIndexEnvelope.encodeSigned(
            expected, generation, 1_800_000_000_000L + generation,
            pair.private, pair.public
        )!!

    @Test fun savesAndLoadsOnlyVerifiedSignedBaseline() {
        val root = Files.createTempDirectory("orion-index-store-")
        val pair = keys()
        val store = PortableDataTrustedIndexStore(root)
        assertNull(store.load(pair.public))
        val saved = store.save(envelope(1, pair), pair.public)
        assertNotNull(saved)
        assertEquals(1L, saved.generation)
        val loaded = store.load(pair.public, 1)
        assertNotNull(loaded)
        assertEquals(expected, loaded.files)
        assertTrue(Files.isRegularFile(root.resolve(".orion-integrity/trusted-index.orion")))
    }

    @Test fun rejectsNonIncreasingGenerationAndWrongTrustKey() {
        val root = Files.createTempDirectory("orion-index-store-monotonic-")
        val pair = keys()
        val other = keys()
        val store = PortableDataTrustedIndexStore(root)
        assertNotNull(store.save(envelope(4, pair), pair.public))
        assertNull(store.save(envelope(4, pair), pair.public))
        assertNull(store.save(envelope(3, pair), pair.public))
        assertNull(store.load(other.public))
        assertNotNull(store.save(envelope(5, pair), pair.public, minimumGeneration = 4))
        assertEquals(5L, store.load(pair.public, 5)?.generation)
    }

    @Test fun refusesToReplaceCorruptExistingBaseline() {
        val root = Files.createTempDirectory("orion-index-store-corrupt-")
        val pair = keys()
        val store = PortableDataTrustedIndexStore(root)
        assertNotNull(store.save(envelope(1, pair), pair.public))
        val file = root.resolve(".orion-integrity/trusted-index.orion")
        Files.write(file, byteArrayOf(1, 2, 3))
        assertNull(store.load(pair.public))
        assertNull(store.save(envelope(2, pair), pair.public))
        assertEquals(listOf<Byte>(1, 2, 3), Files.readAllBytes(file).toList())
    }

    @Test fun rejectsSymlinkedBaselinePath() {
        val root = Files.createTempDirectory("orion-index-store-link-")
        val outside = Files.createTempFile("orion-index-outside-", ".bin")
        Files.write(outside, byteArrayOf(9))
        val directory = root.resolve(".orion-integrity")
        Files.createDirectory(directory)
        try {
            Files.createSymbolicLink(directory.resolve("trusted-index.orion"), outside)
        } catch (_: Exception) {
            return
        }
        val pair = keys()
        val store = PortableDataTrustedIndexStore(root)
        assertNull(store.load(pair.public))
        assertTrue(Files.exists(outside))
        assertEquals(listOf<Byte>(9), Files.readAllBytes(outside).toList())
    }
}
