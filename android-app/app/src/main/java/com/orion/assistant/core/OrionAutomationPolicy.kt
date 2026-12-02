package com.orion.assistant.core

import java.time.Instant
import java.time.temporal.ChronoUnit

enum class OrionRecurrenceUnit { MINUTES, HOURS, DAYS, WEEKS }

data class OrionRecurrence(
    val every: Int,
    val unit: OrionRecurrenceUnit,
    val startsAtEpochMillis: Long,
    val endsAtEpochMillis: Long? = null
) {
    init {
        require(every in 1..10_000)
        require(startsAtEpochMillis >= 0L)
        require(endsAtEpochMillis == null || endsAtEpochMillis >= startsAtEpochMillis)
    }

    fun occurrenceAtOrBefore(nowEpochMillis: Long): Long? {
        if (nowEpochMillis < startsAtEpochMillis) return null
        val intervalMillis = intervalMillis() ?: return null
        val steps = (nowEpochMillis - startsAtEpochMillis) / intervalMillis
        val due = runCatching {
            Math.addExact(startsAtEpochMillis, Math.multiplyExact(steps, intervalMillis))
        }.getOrNull() ?: return null
        return due.takeIf { endsAtEpochMillis == null || it <= endsAtEpochMillis }
    }

    fun nextAfter(epochMillis: Long): Long? {
        val intervalMillis = intervalMillis() ?: return null
        val base = maxOf(epochMillis, startsAtEpochMillis - 1L)
        val steps = if (base < startsAtEpochMillis) 0L
            else ((base - startsAtEpochMillis) / intervalMillis) + 1L
        val next = runCatching {
            Math.addExact(startsAtEpochMillis, Math.multiplyExact(steps, intervalMillis))
        }.getOrNull() ?: return null
        return next.takeIf { endsAtEpochMillis == null || it <= endsAtEpochMillis }
    }

    private fun intervalMillis(): Long? {
        val unitMillis = when (unit) {
            OrionRecurrenceUnit.MINUTES -> 60_000L
            OrionRecurrenceUnit.HOURS -> 3_600_000L
            OrionRecurrenceUnit.DAYS -> 86_400_000L
            OrionRecurrenceUnit.WEEKS -> 604_800_000L
        }
        return runCatching { Math.multiplyExact(every.toLong(), unitMillis) }.getOrNull()
    }
}

enum class OrionConditionOperator { EQUALS, NOT_EQUALS, CONTAINS, GREATER_THAN, EXISTS }

data class OrionAutomationCondition(
    val key: String,
    val operator: OrionConditionOperator,
    val expected: String? = null
) {
    init {
        require(key.matches(Regex("[A-Za-z0-9_.-]{1,80}")))
        require((operator == OrionConditionOperator.EXISTS) == (expected == null))
        require(expected == null || expected.length <= 256)
    }

    fun matches(values: Map<String, String>): Boolean {
        val actual = values[key] ?: return false
        return when (operator) {
            OrionConditionOperator.EXISTS -> true
            OrionConditionOperator.EQUALS -> actual == expected
            OrionConditionOperator.NOT_EQUALS -> actual != expected
            OrionConditionOperator.CONTAINS -> actual.contains(expected.orEmpty(), ignoreCase = true)
            OrionConditionOperator.GREATER_THAN ->
                actual.toDoubleOrNull()?.let { left ->
                    expected?.toDoubleOrNull()?.let { left > it }
                } ?: false
        }
    }
}

data class OrionAutomationRule(
    val id: String,
    val recurrence: OrionRecurrence,
    val conditions: List<OrionAutomationCondition> = emptyList(),
    val enabled: Boolean = true
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        require(conditions.size <= 16)
    }

    /** A rule fires only when its time is due and every explicit condition is true. */
    fun evaluate(nowEpochMillis: Long, values: Map<String, String>): OrionAutomationDecision {
        if (!enabled) return OrionAutomationDecision(false, null, "Règle désactivée.")
        val due = recurrence.occurrenceAtOrBefore(nowEpochMillis)
            ?: return OrionAutomationDecision(false, null, "Aucune occurrence échue.")
        val failed = conditions.firstOrNull { !it.matches(values) }
        return if (failed == null) {
            OrionAutomationDecision(true, due, "Échéance atteinte et conditions satisfaites.")
        } else {
            OrionAutomationDecision(false, due, "Condition non satisfaite : ${failed.key}.")
        }
    }
}

data class OrionAutomationDecision(
    val shouldRun: Boolean,
    val occurrenceEpochMillis: Long?,
    val explanation: String
)
