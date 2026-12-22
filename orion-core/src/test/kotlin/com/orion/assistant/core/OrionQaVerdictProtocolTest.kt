package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OrionQaVerdictProtocolTest {
    @Test
    fun parsesPassOnlyWhenFindingsAreEmpty() {
        val review = OrionQaVerdictProtocol.parse(
            """ORION_QA_VERDICT_V1
                |{"verdict":"PASS","findings":[]}""".trimMargin()
        )
        assertEquals(OrionQaVerdict.PASS, review?.verdict)
        assertEquals(emptyList(), review?.findings)
    }

    @Test
    fun parsesNeedsWorkAndBlockedFindings() {
        val needsWork = OrionQaVerdictProtocol.parse(
            """ORION_QA_VERDICT_V1
                |{"verdict":"NEEDS_WORK","findings":["Add missing evidence"]}""".trimMargin()
        )
        val blocked = OrionQaVerdictProtocol.parse(
            """ORION_QA_VERDICT_V1
                |{"verdict":"BLOCKED","findings":["Authorization evidence unavailable"]}""".trimMargin()
        )
        assertEquals(OrionQaVerdict.NEEDS_WORK, needsWork?.verdict)
        assertEquals(OrionQaVerdict.BLOCKED, blocked?.verdict)
    }

    @Test
    fun rejectsNaturalLanguageAndUnknownOrMalformedVerdicts() {
        assertNull(OrionQaVerdictProtocol.parse("Looks good. PASS"))
        assertNull(OrionQaVerdictProtocol.parse(
            """ORION_QA_VERDICT_V1
                |{"verdict":"APPROVED","findings":[]}""".trimMargin()
        ))
        assertNull(OrionQaVerdictProtocol.parse(
            """ORION_QA_VERDICT_V1
                |{"verdict":"PASS","findings":["but actually a concern"]}""".trimMargin()
        ))
    }

    @Test
    fun rejectsOversizedOrUnboundedFindings() {
        val tooMany = (1..6).joinToString(",") { "\"finding $it\"" }
        assertNull(OrionQaVerdictProtocol.parse(
            "ORION_QA_VERDICT_V1\n{\"verdict\":\"NEEDS_WORK\",\"findings\":[$tooMany]}"
        ))
        val longFinding = "x".repeat(401)
        assertNull(OrionQaVerdictProtocol.parse(
            "ORION_QA_VERDICT_V1\n{\"verdict\":\"BLOCKED\",\"findings\":[\"$longFinding\"]}"
        ))
    }
}
