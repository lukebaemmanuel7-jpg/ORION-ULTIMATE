package com.orion.assistant.core

import com.fasterxml.jackson.databind.ObjectMapper

/** Machine-readable independent QA decision embedded in the QA task's persisted output. */
enum class OrionQaVerdict { PASS, NEEDS_WORK, BLOCKED }

data class OrionQaReview(
    val verdict: OrionQaVerdict,
    val findings: List<String>
)

/**
 * Strict parser for the QA-01 contract. Natural-language commentary alone is
 * deliberately not accepted as a quality decision.
 *
 * Wire format:
 * ORION_QA_VERDICT_V1
 * {"verdict":"PASS","findings":[]}
 */
object OrionQaVerdictProtocol {
    const val HEADER = "ORION_QA_VERDICT_V1"
    private const val MAX_PAYLOAD_CHARS = 4_096
    private const val MAX_FINDINGS = 5
    private const val MAX_FINDING_CHARS = 400
    private val mapper = ObjectMapper()

    fun parse(output: String?): OrionQaReview? {
        if (output.isNullOrBlank() || output.length > MAX_PAYLOAD_CHARS + HEADER.length + 8) return null
        val lines = output.trim().lines()
        if (lines.size < 2 || lines.first().trim() != HEADER) return null
        val json = lines.drop(1).joinToString("\n").trim()
        val root = runCatching { mapper.readTree(json) }.getOrNull() ?: return null
        if (!root.isObject || root.fieldNames().asSequence().toSet() != setOf("verdict", "findings")) return null
        val verdictText = root.get("verdict")?.takeIf { it.isTextual }?.asText() ?: return null
        val verdict = runCatching { OrionQaVerdict.valueOf(verdictText) }.getOrNull() ?: return null
        val findingsNode = root.get("findings") ?: return null
        if (!findingsNode.isArray || findingsNode.size() > MAX_FINDINGS) return null
        val findings = findingsNode.map { node ->
            if (!node.isTextual) return null
            node.asText().trim().also {
                if (it.isBlank() || it.length > MAX_FINDING_CHARS) return null
            }
        }
        if (verdict == OrionQaVerdict.PASS && findings.isNotEmpty()) return null
        if (verdict != OrionQaVerdict.PASS && findings.isEmpty()) return null
        return OrionQaReview(verdict, findings)
    }
}
