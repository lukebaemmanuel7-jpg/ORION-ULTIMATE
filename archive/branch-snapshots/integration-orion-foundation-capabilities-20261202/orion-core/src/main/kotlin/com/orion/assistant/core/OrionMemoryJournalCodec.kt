package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Strict, backward-compatible codec for the nine-field ORION structured-memory journal.
 * A malformed non-empty record aborts the load: silently skipping it could erase facts
 * on the next save and is therefore treated as DATA corruption.
 */
object OrionMemoryJournalCodec {
    const val MAX_JOURNAL_BYTES: Int = 32 * 1024 * 1024
    const val MAX_FACTS: Int = 100_000

    fun encode(facts: List<OrionMemoryFact>): String {
        require(facts.size <= MAX_FACTS) { "Memory journal exceeds the fact limit." }
        require(facts.map { it.id }.distinct().size == facts.size) {
            "Memory journal contains duplicate fact identifiers."
        }
        val encoded = facts.joinToString("\n") { fact ->
            listOf(
                fact.id, fact.subject, fact.predicate, fact.value, fact.content,
                fact.source, fact.createdAtMillis.toString(), fact.confidence.toString(),
                fact.tags.sorted().joinToString("\u001f")
            ).joinToString("\t", transform = ::encodeField)
        }
        require(encoded.toByteArray(StandardCharsets.UTF_8).size <= MAX_JOURNAL_BYTES) {
            "Encoded memory journal exceeds the maximum supported size."
        }
        return encoded
    }

    fun decode(text: String): List<OrionMemoryFact> {
        require(text.toByteArray(StandardCharsets.UTF_8).size <= MAX_JOURNAL_BYTES) {
            "Memory journal exceeds the maximum supported size."
        }
        val result = mutableListOf<OrionMemoryFact>()
        val identifiers = mutableSetOf<String>()
        text.lineSequence().filter(String::isNotBlank).forEachIndexed { index, line ->
            require(result.size < MAX_FACTS) { "Memory journal exceeds the fact limit." }
            val fields = line.split('\t')
            require(fields.size == 9) { "Malformed memory journal record at line ${index + 1}." }
            val fact = try {
                OrionMemoryFact(
                    id = decodeField(fields[0]),
                    subject = decodeField(fields[1]),
                    predicate = decodeField(fields[2]),
                    value = decodeField(fields[3]),
                    content = decodeField(fields[4]),
                    source = decodeField(fields[5]),
                    createdAtMillis = decodeField(fields[6]).toLong(),
                    confidence = decodeField(fields[7]).toDouble(),
                    tags = decodeField(fields[8]).split('\u001f')
                        .filter(String::isNotBlank).toSet()
                )
            } catch (failure: Exception) {
                throw IllegalArgumentException(
                    "Invalid memory journal record at line ${index + 1}.", failure
                )
            }
            require(identifiers.add(fact.id)) {
                "Duplicate memory fact identifier at line ${index + 1}."
            }
            result += fact
        }
        return result
    }

    private fun encodeField(value: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decodeField(value: String): String {
        val bytes = Base64.getUrlDecoder().decode(value)
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }
}
