package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class OrionStatisticsEngineTest {
    private val engine = OrionStatisticsEngine()

    @Test fun parsesCommonSeparators() {
        assertEquals(listOf("1", "2", "3", "4"),
            engine.parseValues("1, 2; 3 4")?.map { it.stripTrailingZeros().toPlainString() })
    }

    @Test fun computesExpectedOddSampleStatistics() {
        val stats = engine.compute(engine.parseValues("1, 2, 3, 4, 5")!!)!!
        assertEquals(5, stats.count)
        assertEquals(BigDecimal("15"), stats.sum)
        assertEquals(BigDecimal("3"), stats.mean)
        assertEquals(BigDecimal("3"), stats.median)
        assertEquals(BigDecimal("2"), stats.variance)
        assertEquals(kotlin.math.sqrt(2.0), stats.standardDeviation.toDouble(), 1e-12)
        assertEquals(BigDecimal("2"), stats.q1)
        assertEquals(BigDecimal("4"), stats.q3)
    }

    @Test fun computesEvenMedianAndQuartiles() {
        val stats = engine.compute(engine.parseValues("1 2 3 4")!!)!!
        assertEquals(BigDecimal("2.5"), stats.median)
        assertEquals(BigDecimal("1.5"), stats.q1)
        assertEquals(BigDecimal("3.5"), stats.q3)
    }

    @Test fun rejectsMalformedAndOversizedInput() {
        assertNull(engine.parseValues("1, nope, 3"))
        assertNull(engine.parseValues(""))
        assertNull(engine.parseValues("1".repeat(65)))
        assertNull(OrionStatisticsEngine(maxValues = 2).parseValues("1 2 3"))
    }


    @Test fun handlesSingleValueQuartiles() {
        val stats = engine.compute(engine.parseValues("7")!!)!!
        assertEquals(BigDecimal("7"), stats.median)
        assertEquals(BigDecimal("7"), stats.q1)
        assertEquals(BigDecimal("7"), stats.q3)
        assertEquals(BigDecimal.ZERO, stats.variance)
    }

    @Test fun rejectsEmptyData() {
        assertNull(engine.compute(emptyList()))
    }
}
