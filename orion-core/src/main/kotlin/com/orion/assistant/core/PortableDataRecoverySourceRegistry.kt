package com.orion.assistant.core

import java.io.InputStream
import java.security.MessageDigest

/**
 * In-memory registry of recovery sources whose supplied bytes were actually
 * read and fingerprinted against independently trusted expected metadata.
 *
 * Registration does not retain bytes or a stream handle. A future executor
 * must reopen the source and hash it again while copying into isolated staging.
 * The registry is intentionally limited to local-backup evidence; signed
 * archive evidence must be produced by the signature-verification pipeline.
 */
class PortableDataRecoverySourceRegistry {
    private val entries = linkedMapOf<String, PortableDataRecoveryCandidate>()

    @Synchronized
    fun registerLocalBackup(
        sourceId: String,
        targetPath: String,
        expected: PortableDataExpectedFile,
        input: InputStream
    ): PortableDataRecoveryCandidate {
        require(isValidSourceId(sourceId)) { "Invalid recovery source identifier." }
        val relative = targetPath.removePrefix("data/")
        val parsed = if (targetPath.startsWith("data/")) {
            PortableDataPathPolicy.parse(relative)
        } else null
        require(parsed != null && parsed.normalizedPath == targetPath) {
            "Recovery target path is not canonical."
        }
        require(expected.sizeBytes >= 0L && expected.sizeBytes <= parsed.area.maxEntryBytes) {
            "Expected recovery size exceeds the target area's quota."
        }
        require(expected.sha256.matches(SHA256_PATTERN)) { "Invalid expected SHA-256." }
        val key = "$sourceId\u0000$targetPath"
        require(!entries.containsKey(key)) { "Recovery source is already registered." }

        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        input.use { stream ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                var read = stream.read(buffer)
                if (read < 0) break
                if (read == 0) {
                    val single = stream.read()
                    if (single < 0) break
                    buffer[0] = single.toByte()
                    read = 1
                }
                val next = count + read.toLong()
                require(next >= count && next <= expected.sizeBytes) {
                    "Recovery source exceeds trusted expected size."
                }
                digest.update(buffer, 0, read)
                count = next
            }
        }
        require(count == expected.sizeBytes) { "Recovery source size does not match trusted metadata." }
        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        require(actualSha == expected.sha256) { "Recovery source digest does not match trusted metadata." }

        val candidate = PortableDataRecoveryCandidate(
            targetPath = targetPath,
            sourceId = sourceId,
            sizeBytes = count,
            sha256 = actualSha,
            trust = PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP
        )
        entries[key] = candidate
        return candidate
    }

    @Synchronized
    fun snapshotCandidates(): List<PortableDataRecoveryCandidate> =
        entries.values.sortedWith(compareBy<PortableDataRecoveryCandidate> { it.targetPath }.thenBy { it.sourceId })

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun isValidSourceId(value: String): Boolean =
        value.length in 1..96 &&
            value != "." && value != ".." &&
            value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,95}"))

    private companion object {
        const val BUFFER_SIZE = 32 * 1024
        val SHA256_PATTERN = Regex("[a-f0-9]{64}")
    }
}
