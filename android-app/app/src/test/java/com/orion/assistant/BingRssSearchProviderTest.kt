package com.orion.assistant

import org.junit.Assert.assertTrue
import org.junit.Test

class BingRssSearchProviderTest {
    @Test
    fun blankQueryReturnsNoResultsWithoutNetworkAccess() {
        assertTrue(BingRssSearchProvider().search("   ", 5).isEmpty())
    }

    @Test
    fun nonPositiveLimitReturnsNoResultsWithoutNetworkAccess() {
        assertTrue(BingRssSearchProvider().search("telecommunication", 0).isEmpty())
    }
}
