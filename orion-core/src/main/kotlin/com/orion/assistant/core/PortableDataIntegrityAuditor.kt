package com.orion.assistant.core

import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** Trusted expected metadata for one file in the portable data tree. */
data class PortableDataExpectedFile(
    val sizeBytes: Long,
    val sha256: String
)

/** Stable finding codes; callers should not parse human-readable messages. */
enum class PortableDataIntegrityCode {
    DATA_ROOT_MISSING,
    DATA_ROOT_NOT_DIRECTORY,
    SYMBOLIC_LINK_REJECTED,
    NON_REGULAR_ENTRY,
    INVALID_RELATIVE_PATH,
    ENTRY_QUOTA_EXCEEDED,
    TOTAL_QUOTA_EXCEEDED,
    TOO_MANY_ENTRIES,
    UNEXPECTED_FILE,
    EXPECTED_FILE_MISSING,
    SIZE_MISMATCH,
    SHA256_MISMATCH,
    READ_FAILED
}

data class PortableDataIntegrityFinding(
    val code: PortableDataIntegrityCode,
    val path: String,
    val detail: String
)

data class PortableDataIntegrityReport(
    val filesScanned: Int,
    val bytesScanned: Long,
    val findings: List<PortableDataIntegrityFinding>
) {
    val isClean: Boolean get() = findings.isEmpty()
}

/**
 * Read-only structural and optional fingerprint audit of ORION's portable data/.
 *
 * Expected hashes must come from a trusted local index or a previously verified
 * signed manifest. A hash calculated during this scan alone is not proof that a
 * file is authentic or unchanged from an earlier trusted state.
 */
class PortableDataIntegrityAuditor(
    private val maxEntries: Int = 4096,
    private val maxTotalBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
) {
    init {
        require(maxEntries in 1..65_536)
        require(maxTotalBytes in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES)
    }

    fun audit(
        rootDirectory: Path,
        expected: Map<String, PortableDataExpectedFile> = emptyMap()
    ): PortableDataIntegrityReport {
        val findings = mutableListOf<PortableDataIntegrityFinding>()
        val seen = linkedSetOf<String>()
        var files = 0
        var totalBytes = 0L
        val root = runCatching { rootDirectory.toRealPath() }.getOrElse {
            return PortableDataIntegrityReport(
                0, 0, listOf(PortableDataIntegrityFinding(
                    PortableDataIntegrityCode.DATA_ROOT_MISSING, "data", "ORION root is unavailable."
                ))
            )
        }
        val data = root.resolve("data")
        if (!Files.exists(data, LinkOption.NOFOLLOW_LINKS)) {
            findings += PortableDataIntegrityFinding(
                PortableDataIntegrityCode.DATA_ROOT_MISSING, "data", "Portable data directory does not exist."
            )
            return PortableDataIntegrityReport(0, 0, findings)
        }
        if (Files.isSymbolicLink(data) || !Files.isDirectory(data, LinkOption.NOFOLLOW_LINKS)) {
            findings += PortableDataIntegrityFinding(
                PortableDataIntegrityCode.DATA_ROOT_NOT_DIRECTORY, "data", "Portable data root is not a safe directory."
            )
            return PortableDataIntegrityReport(0, 0, findings)
        }

        Files.walkFileTree(data, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Files.isSymbolicLink(dir)) {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.SYMBOLIC_LINK_REJECTED,
                        relative(dir), "Symbolic links are not followed."
                    )
                    return FileVisitResult.SKIP_SUBTREE
                }
                if (dir != data) {
                    val parsed = parseDataPath(relative(dir) + "/placeholder")
                    if (parsed == null) findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.INVALID_RELATIVE_PATH,
                        relative(dir), "Directory is outside the canonical data areas."
                    )
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val path = relative(file)
                if (Files.isSymbolicLink(file)) {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.SYMBOLIC_LINK_REJECTED, path, "Symbolic link rejected."
                    )
                    return FileVisitResult.CONTINUE
                }
                if (!attrs.isRegularFile) {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.NON_REGULAR_ENTRY, path, "Only regular files are permitted."
                    )
                    return FileVisitResult.CONTINUE
                }
                val parsed = parseDataPath(path)
                if (parsed == null) {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.INVALID_RELATIVE_PATH, path, "Path is not accepted by the data policy."
                    )
                    return FileVisitResult.CONTINUE
                }
                files++
                if (files > maxEntries) {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.TOO_MANY_ENTRIES, path, "Entry limit exceeded; audit stopped."
                    )
                    return FileVisitResult.TERMINATE
                }
                val size = runCatching { Files.size(file) }.getOrElse {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.READ_FAILED, path, "Could not read file metadata."
                    )
                    return FileVisitResult.CONTINUE
                }
                if (size > parsed.area.maxEntryBytes) findings += PortableDataIntegrityFinding(
                    PortableDataIntegrityCode.ENTRY_QUOTA_EXCEEDED, path, "Area-specific file quota exceeded."
                )
                if (size < 0L || totalBytes > maxTotalBytes - size) {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.TOTAL_QUOTA_EXCEEDED, path, "Aggregate data quota exceeded."
                    )
                    return FileVisitResult.TERMINATE
                }
                totalBytes += size
                seen += path
                val expectedFile = expected[path]
                if (expectedFile == null && expected.isNotEmpty()) {
                    findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.UNEXPECTED_FILE, path, "File is absent from the trusted expected index."
                    )
                } else if (expectedFile != null) {
                    if (expectedFile.sizeBytes != size) findings += PortableDataIntegrityFinding(
                        PortableDataIntegrityCode.SIZE_MISMATCH, path, "File size differs from trusted metadata."
                    )
                    val actualHash = runCatching { sha256(file) }.getOrElse {
                        findings += PortableDataIntegrityFinding(
                            PortableDataIntegrityCode.READ_FAILED, path, "Could not calculate SHA-256."
                        )
                        return FileVisitResult.CONTINUE
                    }
                    if (!expectedFile.sha256.matches(Regex("[a-f0-9]{64}")) ||
                        !actualHash.equals(expectedFile.sha256, ignoreCase = true)) {
                        findings += PortableDataIntegrityFinding(
                            PortableDataIntegrityCode.SHA256_MISMATCH, path, "SHA-256 differs from trusted metadata."
                        )
                    }
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
                findings += PortableDataIntegrityFinding(
                    PortableDataIntegrityCode.READ_FAILED, relative(file), "Filesystem entry could not be inspected."
                )
                return FileVisitResult.CONTINUE
            }

            private fun relative(path: Path): String =
                "data/" + data.relativize(path).joinToString("/") { it.toString() }
        })

        expected.keys.sorted().forEach { path ->
            if (path !in seen) findings += PortableDataIntegrityFinding(
                PortableDataIntegrityCode.EXPECTED_FILE_MISSING, path, "Expected file was not found."
            )
        }
        return PortableDataIntegrityReport(files, totalBytes, findings.sortedWith(
            compareBy<PortableDataIntegrityFinding> { it.path }.thenBy { it.code.name }
        ))
    }


    private fun parseDataPath(path: String): PortableDataPath? {
        val prefix = "data/"
        if (!path.startsWith(prefix)) return null
        return PortableDataPathPolicy.parse(path.removePrefix(prefix))
    }

    private fun sha256(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
