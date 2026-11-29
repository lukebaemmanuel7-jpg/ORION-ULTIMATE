package com.orion.assistant.core

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class WebResearchTest {
    @Test fun queryPlannerRemovesResearchCommandAndBoundsInput() {
        assertEquals("la 5G en Afrique", ResearchQueryPlanner.plan("Recherche sur le web : la 5G en Afrique"))
        assertNull(ResearchQueryPlanner.plan("Cherche sur internet"))
        assertNull(ResearchQueryPlanner.plan("x".repeat(500)))
    }

    @Test fun canonicalUrlRejectsUnsafeSchemesAndCredentials() {
        assertNotNull(ResearchSourceUrlPolicy.canonicalize("https://example.org/article?utm_source=x"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("http://example.org"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("file:///etc/passwd"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://user:pass@example.org/"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://127.0.0.1/private"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://localhost/admin"))
    }

    @Test fun resolvedAddressPolicyRejectsPrivateAndReservedRanges() {
        assertTrue(ResearchSourceUrlPolicy.allResolvedAddressesArePublic(
            listOf(InetAddress.getByName("8.8.8.8"))
        ))
        assertFalse(ResearchSourceUrlPolicy.allResolvedAddressesArePublic(
            listOf(InetAddress.getByName("127.0.0.1"))
        ))
        assertFalse(ResearchSourceUrlPolicy.allResolvedAddressesArePublic(
            listOf(InetAddress.getByName("192.0.2.1"))
        ))
        assertFalse(ResearchSourceUrlPolicy.allResolvedAddressesArePublic(
            listOf(InetAddress.getByName("10.0.0.1"), InetAddress.getByName("8.8.8.8"))
        ))
        assertFalse(ResearchSourceUrlPolicy.allResolvedAddressesArePublic(
            listOf(InetAddress.getByName("2001:db8::1"))
        ))
        assertFalse(ResearchSourceUrlPolicy.allResolvedAddressesArePublic(
            listOf(InetAddress.getByName("2001::1"))
        ))
        assertTrue(ResearchSourceUrlPolicy.allResolvedAddressesArePublic(
            listOf(InetAddress.getByName("2001:4860:4860::8888"))
        ))
    }

    @Test fun clarifiedResearchRequestExtractsOnlyTheTopic() {
        assertEquals(
            "La 5G en Afrique",
            ResearchQueryPlanner.plan("Cherche sur internet\nPrécision utilisateur : La 5G en Afrique")
        )
    }

    @Test fun canonicalUrlDropsTrackingAndFragment() {
        val result = ResearchSourceUrlPolicy.canonicalize("https://Example.org/path?utm_campaign=a&id=2#section")
        assertEquals("https://example.org/path?id=2", result)
    }

    @Test fun resultsAreBoundedRankedDeduplicatedAndCached() {
        var now = 100_000L
        val provider = WebSearchProvider { _, _ ->
            listOf(
                WebSearchHit("https://example.org/5g?utm_source=x", "5G mobile networks", "5G network deployment and mobile connectivity.", "test"),
                WebSearchHit("https://example.org/5g", "5G mobile networks", "5G network deployment and mobile connectivity.", "test"),
                WebSearchHit("https://example.net/other", "Cooking", "A recipe about vegetables.", "test")
            )
        }
        val service = WebResearchService(provider, clock = { now })
        val first = service.search("5G mobile network")
        assertEquals(2, first.results.size)
        assertTrue(first.results.first().relevance >= first.results.last().relevance)
        assertFalse(first.fromCache)
        assertTrue(service.search("5G mobile network").fromCache)
        now += 400_000L
        assertFalse(service.search("5G mobile network").fromCache)
    }

    @Test fun persistenceRequiresSelectionOrOptInAndRelevance() {
        assertFalse(KnowledgeAcquisitionPolicy.maySave(0.9, false, false))
        assertTrue(KnowledgeAcquisitionPolicy.maySave(0.9, true, false))
        assertTrue(KnowledgeAcquisitionPolicy.maySave(0.9, false, true))
        assertFalse(KnowledgeAcquisitionPolicy.maySave(0.1, true, true))
    }

    @Test fun webFallbackIsSelectiveAndNeverOverridesPrivateOrActionIntents() {
        val general = ConversationUnderstanding.analyze("Explique la 5G")
        assertTrue(WebResearchRoutingPolicy.shouldFallback(general, "Je ne sais pas."))
        val fresh = ConversationUnderstanding.analyze("Quel est le prix actuel du carburant ?")
        assertTrue(WebResearchRoutingPolicy.shouldFallback(fresh, "Voici une réponse locale."))
        val personal = ConversationUnderstanding.analyze("Que sais-tu de moi ?")
        assertFalse(WebResearchRoutingPolicy.shouldFallback(personal, "Je ne sais pas."))
        val action = ConversationUnderstanding.analyze("Envoie ce message")
        assertFalse(WebResearchRoutingPolicy.shouldFallback(action, "Je ne sais pas."))
        val summary = ConversationUnderstanding.analyze("Résume ce texte")
        assertFalse(WebResearchRoutingPolicy.shouldFallback(summary, "Je ne sais pas."))
        val personalTopic = ConversationUnderstanding.analyze("Quelle est la dernière information sur moi ?")
        assertFalse(WebResearchRoutingPolicy.shouldFallback(personalTopic, "Je ne sais pas."))
    }


    @Test fun urlCanonicalizationRejectsOversizedAndControlCharacterInputs() {
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://example.org/" + "a".repeat(5_000)))
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://example.org/path\nInjected: true"))
    }

}
