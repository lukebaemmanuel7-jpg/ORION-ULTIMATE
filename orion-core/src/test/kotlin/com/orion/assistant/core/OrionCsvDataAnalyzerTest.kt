package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCsvDataAnalyzerTest {
    @Test fun detectsSemicolonAndComputesNumericStatistics() {
        val result = OrionCsvDataAnalyzer.analyze("Nom;Valeur;Note\nA;10;\"ligne; une\"\nB;20;ok\nC;;fin")
        assertEquals(3, result.rowCount)
        assertEquals(3, result.columnCount)
        assertEquals(';', result.delimiter)
        assertEquals(10.0, result.columns[1].minimum!!, 0.0001)
        assertEquals(20.0, result.columns[1].maximum!!, 0.0001)
        assertEquals(15.0, result.columns[1].average!!, 0.0001)
        assertTrue(result.render().contains("ligne; une"))
    }
    @Test fun supportsQuotedCommasAndEscapedQuotes() {
        val result = OrionCsvDataAnalyzer.analyze("Name,Value\n\"A, B\",12\n\"He said \"\"yes\"\"\",18")
        assertEquals(2, result.rowCount)
        assertEquals(15.0, result.columns[1].average!!, 0.0001)
    }
    @Test fun rejectsMalformedAndOversizedInputs() {
        listOf("A;B\n\"open;1", "A;B\n1;2" + "x".repeat(10_001)).forEach { raw ->
            try { OrionCsvDataAnalyzer.analyze(raw); throw AssertionError("Expected invalid CSV rejection") }
            catch (_: IllegalArgumentException) { /* expected */ }
        }
    }
}