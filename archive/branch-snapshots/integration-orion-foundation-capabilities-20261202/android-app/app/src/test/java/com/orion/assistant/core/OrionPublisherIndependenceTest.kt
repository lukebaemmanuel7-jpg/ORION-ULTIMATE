package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OrionPublisherIndependenceTest {
    @Test fun subdomainsOfSamePublisherShareOneIndependenceGroup() {
        assertEquals("example.com", OrionPublisherIndependence.group("news.example.com"))
        assertEquals("example.com", OrionPublisherIndependence.group("research.example.com"))
    }

    @Test fun commonMultiLabelSuffixesKeepRegistrableDomain() {
        assertEquals("example.co.uk", OrionPublisherIndependence.group("news.example.co.uk"))
        assertEquals("example.gouv.fr", OrionPublisherIndependence.group("docs.example.gouv.fr"))
    }

    @Test fun invalidHostIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            OrionPublisherIndependence.group("localhost")
        }
    }
}
