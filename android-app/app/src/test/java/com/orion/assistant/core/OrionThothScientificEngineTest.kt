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
    @Test fun normalizesElectricalUnitsBeforeApplyingOhmsLaw() {
        val result = OrionThothScientificEngine.solve(
            "En électricité, U=12000 mV et R=6 kohm, calcule I"
        )
        assertNotNull(result)
        assertEquals("I (courant), A = 0.002", result!!.answer)
        val unicodeUnit = OrionThothScientificEngine.solve("U=12 V et R=6 kΩ, calcule I")
        assertNotNull(unicodeUnit)
        assertEquals("I (courant), A = 0.002", unicodeUnit!!.answer)
    }

    @Test fun rejectsMismatchedElectricalUnitsAndConflictingDuplicateMeasurements() {
        assertNull(OrionThothScientificEngine.solve("U=12 A et R=6 ohm, calcule I"))
        assertNull(OrionThothScientificEngine.solve("U=12 V et U=24 V et R=6 ohm, calcule I"))
    }

    @Test fun rejectsContradictoryOhmsLawMeasurements() {
        assertNull(
            OrionThothScientificEngine.solve(
                "En électricité, U=12 V, R=6 ohm et I=3 A, calcule P"
            )
        )
    }
\n    @Test fun solvesUniformMotionSpeedFromDistanceAndTime() {
        val result = OrionThothScientificEngine.solve("En mouvement uniforme, d=100 m et t=20 s, calcule v")
        assertNotNull(result)
        assertEquals("physics-kinematics", result!!.domain)
        assertEquals("v (vitesse), m/s = 5", result.answer)
        assertEquals("v = d / t", result.formula)
    }
    @Test fun solvesUniformMotionDistanceFromSpeedAndTimeWithUnitConversion() {
        val result = OrionThothScientificEngine.solve("v=36 km/h et t=10 min, calcule d")
        assertNotNull(result)
        assertEquals("d (distance), m = 6000", result!!.answer)
    }
    @Test fun solvesUniformMotionTimeFromDistanceAndSpeedInDifferentUnits() {
        val result = OrionThothScientificEngine.solve("d=1 km et v=36 km/h, calcule t")
        assertNotNull(result)
        assertEquals("t (durée), s = 100", result!!.answer)
        assertEquals("t = d / v", result.formula)
    }
    @Test fun rejectsNegativeOrAmbiguousKinematicsData() {
        assertNull(OrionThothScientificEngine.solve("d=-10 m et t=2 s"))
        assertNull(OrionThothScientificEngine.solve("d=10 m t=2 s v=5 m/s"))
        assertNull(OrionThothScientificEngine.solve("d=10 m et t=0 s"))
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
