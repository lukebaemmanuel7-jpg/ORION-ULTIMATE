package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCommandEngineTest {
    private val engine = OrionCommandEngine()

    @Test
    fun parsesFrenchWakePrefixAndDocumentNavigation() {
        assertEquals(
            OrionCommandEngine.IntentType.OPEN_DOCUMENTS,
            engine.parse("Orion, ouvre mes documents").type
        )
    }

    @Test
    fun extractsKnowledgeTitleAndContent() {
        val parsed = engine.parse("Apprends que Télécommunications = Transmission d'informations à distance")
        assertEquals(OrionCommandEngine.IntentType.LEARN_KNOWLEDGE, parsed.type)
        assertTrue(parsed.argument.startsWith("Télécommunications\n"))
        assertTrue(parsed.argument.contains("Transmission d'informations à distance"))
    }

    @Test
    fun extractsExplicitWebSearchQuery() {
        val parsed = engine.parse("ORION, cherche sur internet les bases des réseaux informatiques")
        assertEquals(OrionCommandEngine.IntentType.WEB_SEARCH, parsed.type)
        assertEquals("les bases des réseaux informatiques", parsed.argument)
    }

    @Test
    fun distinguishesPersonalMemoryFromKnowledgeSearch() {
        assertEquals(
            OrionCommandEngine.IntentType.REMEMBER,
            engine.parse("Retiens que je préfère les réponses courtes").type
        )
        assertEquals(
            OrionCommandEngine.IntentType.SEARCH_KNOWLEDGE,
            engine.parse("Cherche dans mes connaissances énergie solaire").type
        )
    }

    @Test
    fun recognizesAlternativeMemoryAndVoicePhrases() {
        assertEquals(
            OrionCommandEngine.IntentType.REMEMBER,
            engine.parse("Garde en mémoire que je préfère le français").type
        )
        assertEquals(
            OrionCommandEngine.IntentType.REMEMBER,
            engine.parse("Mémorise que je préfère le français").type
        )
        assertEquals(
            OrionCommandEngine.IntentType.REMEMBER,
            engine.parse("N'oublie pas que je préfère le français").type
        )
        assertEquals(
            OrionCommandEngine.IntentType.OPEN_VOICE,
            engine.parse("Ouvre l'assistant vocal").type
        )
        assertEquals(
            OrionCommandEngine.IntentType.OPEN_INTELLIGENCE,
            engine.parse("Affiche l'intelligence artificielle").type
        )
    }

    @Test
    fun keepsAccentedPayloadAfterWakePrefix() {
        val parsed = engine.parse("Hey ORION, apprends que Télécommunication = Étude des réseaux")
        assertEquals(OrionCommandEngine.IntentType.LEARN_KNOWLEDGE, parsed.type)
        assertEquals("Télécommunication\nÉtude des réseaux", parsed.argument)
    }

    @Test
    fun emptyInputRemainsUnknown() {
        assertEquals(OrionCommandEngine.IntentType.UNKNOWN, engine.parse("   ").type)
    }

    @Test
    fun memorySearchDoesNotBecomeKnowledgeSearch() {
        assertEquals(
            OrionCommandEngine.IntentType.UNKNOWN,
            engine.parse("que sais-tu de mon projet").type
        )
    }

    @Test
    fun unknownInputDoesNotBecomeAnArbitrarySystemCommand() {
        assertEquals(OrionCommandEngine.IntentType.UNKNOWN, engine.parse("lance une commande shell").type)
        assertEquals(OrionCommandEngine.IntentType.UNKNOWN, engine.parse("rm -rf /").type)
    }
}
