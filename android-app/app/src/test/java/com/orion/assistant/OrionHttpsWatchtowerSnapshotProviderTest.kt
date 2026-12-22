package com.orion.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionHttpsWatchtowerSnapshotProviderTest {
    @Test
    fun readableTextRemovesScriptsNavigationAndMarkup() {
        val html = """
            <html><head><title>Actualités</title><style>.hidden { display:none }</style></head>
            <body><nav>Menu</nav><main><h1>Bourse ouverte</h1>
            <p>La date limite est le <strong>30 juin</strong>.</p>
            <script>secretToken = 'do-not-index';</script></main></body></html>
        """.trimIndent()

        val text = OrionHttpsWatchtowerSnapshotProvider.extractReadableText(html)

        assertTrue(text.contains("Bourse ouverte"))
        assertTrue(text.contains("30 juin"))
        assertFalse(text.contains("Menu"))
        assertFalse(text.contains("secretToken"))
        assertFalse(text.contains("<p>"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun nonHttpsSchemeIsRejectedBeforeNetworkAccess() {
        OrionHttpsWatchtowerSnapshotProvider.validatePublicHttpsUri("http://example.org/news")
    }

    @Test(expected = IllegalArgumentException::class)
    fun embeddedCredentialsAreRejectedBeforeNetworkAccess() {
        OrionHttpsWatchtowerSnapshotProvider.validatePublicHttpsUri("https://user:password@example.org/news")
    }

    @Test(expected = IllegalArgumentException::class)
    fun nonStandardPortIsRejectedBeforeNetworkAccess() {
        OrionHttpsWatchtowerSnapshotProvider.validatePublicHttpsUri("https://example.org:8443/news")
    }

    @Test(expected = IllegalArgumentException::class)
    fun loopbackAddressIsRejected() {
        OrionHttpsWatchtowerSnapshotProvider.validatePublicHttpsUri("https://127.0.0.1/private")
    }

    @Test(expected = IllegalArgumentException::class)
    fun localHostIsRejected() {
        OrionHttpsWatchtowerSnapshotProvider.validatePublicHttpsUri("https://localhost/private")
    }
}
