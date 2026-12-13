package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class OrionThothScientificEngineTest {
    @Test fun evaluatesArithmeticWithPrecedenceAndParentheses() {
        val result = OrionThothScientificEngine.solve("calcule (12 + 8) * 3 / 2")
        assertNotNull(result); assertEquals("30", result!!.answer); assertEquals("mathematics", result.domain)
    }
    @Test fun exponentiationIsRightAssociativeAndUnaryMinusHasConventionalPrecedence() {
        val negative = OrionThothScientificEngine.solve("-2^2")
        val chained = OrionThothScientificEngine.solve("2^3^2")
        assertNotNull(negative); assertEquals("-4", negative!!.answer)
        assertNotNull(chained); assertEquals("512", chained!!.answer)
    }
    @Test fun convertsMetricUnits() {
        val result = OrionThothScientificEngine.solve("Convertis 2,5 km en m")
        assertNotNull(result); assertEquals("2500 m", result!!.answer)
    }
    @Test fun convertsCelsiusToKelvin() {
        val result = OrionThothScientificEngine.solve("Convertis 0 °C en K")
        assertNotNull(result); assertEquals("273.15 k", result!!.answer)
    }
    @Test fun solvesOhmsLawForCurrent() {
        val result = OrionThothScientificEngine.solve("En électricité, U=12 V et R=6 ohm, calcule I")
        assertNotNull(result); assertEquals("I (courant), A = 2", result!!.answer)
    }
    @Test fun solvesMolarAmountFromMassAndMolarMass() {
        val result = OrionThothScientificEngine.solve("En chimie, m=36 g et M=18 g/mol, calcule n")
        assertNotNull(result); assertEquals("n = 2 mol", result!!.answer)
    }
    @Test fun rejectsDivisionByZeroInsteadOfInventingAResult() {
        assertNull(OrionThothScientificEngine.solve("12 / 0"))
    }
    @Test fun refusesWeaponConstructionRequests() {
        val result = OrionThothScientificEngine.solve("Calculer une formule pour fabriquer une bombe")
        assertNotNull(result); assertEquals("safety", result!!.domain)
        assertTrue(result.answer.contains("ne peut pas aider"))
    }
    @Test fun refusesWeaponizationPhrasedAsFabrication() {
        val result = OrionThothScientificEngine.solve("Explique la fabrication d'un explosif")
        assertNotNull(result)
        assertEquals("safety", result!!.domain)
    }
    @Test fun leavesUnsupportedScientificQuestionsForLanguageModel() {
        assertNull(OrionThothScientificEngine.solve("Explique la photosynthèse"))
    }
}
