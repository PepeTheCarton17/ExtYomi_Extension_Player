package eu.kanade.tachiyomi.ui.player.external

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ResolverErrorTest {

    @Test
    fun `extension error codes map to stable categories`() {
        assertEquals(
            ResolverErrorKind.EXTENSION_UPDATE,
            classifyResolverError("extension_update", null),
        )
        assertEquals(
            ResolverErrorKind.UNSUPPORTED_URL,
            classifyResolverError("unsupported_url", null),
        )
        assertEquals(
            ResolverErrorKind.GENERIC,
            classifyResolverError("error", null),
        )
    }

    @Test
    fun `outdated extractor messages ask to update the extension`() {
        assertEquals(
            ResolverErrorKind.EXTENSION_UPDATE,
            classifyResolverError(null, "ERROR: You are using an outdated version of yt-dlp"),
        )
        assertEquals(
            ResolverErrorKind.EXTENSION_UPDATE,
            classifyResolverError(null, "Se necesita actualizar yt-dlp para continuar"),
        )
    }

    @Test
    fun `cookie and unsupported extractor errors map to unsupported URL`() {
        assertEquals(
            ResolverErrorKind.UNSUPPORTED_URL,
            classifyResolverError(null, "ERROR: Sign in to confirm you're not a bot. Use --cookies"),
        )
        assertEquals(
            ResolverErrorKind.UNSUPPORTED_URL,
            classifyResolverError(null, "This video is only available for registered users"),
        )
        assertEquals(
            ResolverErrorKind.UNSUPPORTED_URL,
            classifyResolverError(null, "Unsupported URL: https://example.com/page"),
        )
    }

    @Test
    fun `protocol and binding failures are categorized`() {
        assertEquals(
            ResolverErrorKind.EXTENSION_UPDATE,
            resolverErrorKind(ResolverProtocolException("old", ResolverErrorKind.EXTENSION_UPDATE)),
        )
        assertEquals(
            ResolverErrorKind.EXTENSION_UPDATE,
            resolverErrorKind(ResolverUnavailableException()),
        )
        assertEquals(
            ResolverErrorKind.EXTENSION_UPDATE,
            resolverErrorKind(SecurityException("permission denied")),
        )
        assertEquals(
            ResolverErrorKind.GENERIC,
            resolverErrorKind(ResolverTimeoutException()),
        )
    }
}
