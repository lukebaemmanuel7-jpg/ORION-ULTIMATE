package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class OrionAutomationPolicyTest {
    @Test fun dailyRecurrenceComputesCurrentAndNextOccurrence() {
        val rule = OrionRecurrence(1, OrionRecurrenceUnit.DAYS, 1_000L)
        assertEquals(86_401_000L, rule.occurrenceAtOrBefore(90_000_000L))
        assertEquals(172_801_000L, rule.nextAfter(90_000_000L))
    }

    @Test fun endDateAndOverflowAreBounded() {
        val rule = OrionRecurrence(2, OrionRecurrenceUnit.WEEKS, 100L, 1_209_600_100L)
        assertEquals(1_209_600_100L, rule.occurrenceAtOrBefore(1_209_600_100L))
        assertNull(rule.nextAfter(1_209_600_100L))
        val huge = OrionRecurrence(10_000, OrionRecurrenceUnit.WEEKS, 0L)
        assertNull(huge.nextAfter(Long.MAX_VALUE - 1))
    }

    @Test fun allConditionsMustMatchBeforeRuleCanRun() {
        val rule = OrionAutomationRule(
            "daily-check",
            OrionRecurrence(1, OrionRecurrenceUnit.DAYS, 1_000L),
            listOf(
                OrionAutomationCondition("network", OrionConditionOperator.EQUALS, "online"),
                OrionAutomationCondition("battery.percent", OrionConditionOperator.GREATER_THAN, "20")
            )
        )
        assertFalse(rule.evaluate(86_401_000L, mapOf("network" to "online", "battery.percent" to "12")).shouldRun)
        assertTrue(rule.evaluate(86_401_000L, mapOf("network" to "online", "battery.percent" to "80")).shouldRun)
    }

    @Test fun missingValuesFailClosedAndDisabledRulesNeverRun() {
        val recurrence = OrionRecurrence(1, OrionRecurrenceUnit.HOURS, 0L)
        val condition = OrionAutomationCondition("charging", OrionConditionOperator.EXISTS)
        assertFalse(OrionAutomationRule("r1", recurrence, listOf(condition))
            .evaluate(3_600_000L, emptyMap()).shouldRun)
        assertFalse(OrionAutomationRule("r2", recurrence, enabled = false)
            .evaluate(3_600_000L, emptyMap()).shouldRun)
    }

    @Test fun conditionOperatorsAreDeterministicAndFailClosed() {
        val values = mapOf("state" to "online", "battery.percent" to "78")
        assertTrue(OrionAutomationCondition("state", OrionConditionOperator.EXISTS).matches(values))
        assertTrue(OrionAutomationCondition("state", OrionConditionOperator.NOT_EQUALS, "offline").matches(values))
        assertTrue(OrionAutomationCondition("state", OrionConditionOperator.CONTAINS, "line").matches(values))
        assertTrue(OrionAutomationCondition("battery.percent", OrionConditionOperator.GREATER_THAN, "50").matches(values))
        assertFalse(OrionAutomationCondition("battery.percent", OrionConditionOperator.GREATER_THAN, "not-a-number").matches(values))
        assertFalse(OrionAutomationCondition("missing", OrionConditionOperator.EXISTS).matches(values))
    }

    @Test fun invalidConditionKeysAndIntervalsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            OrionAutomationCondition("battery;delete", OrionConditionOperator.EXISTS)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrionRecurrence(0, OrionRecurrenceUnit.DAYS, 0L)
        }
    }
}
