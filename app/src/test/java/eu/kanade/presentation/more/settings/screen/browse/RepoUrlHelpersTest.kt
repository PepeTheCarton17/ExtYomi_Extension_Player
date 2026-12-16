package eu.kanade.presentation.more.settings.screen.browse

import eu.kanade.tachiyomi.data.backup.models.backupExtensionReposMapper
import mihon.domain.extensionrepo.model.ExtensionRepo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RepoUrlHelpersTest {

    @Test
    fun `pasted index file is normalized to its base`() {
        assertEquals(
            "https://example.com/repo",
            repoBaseUrl("https://example.com/repo/index.pb"),
        )
    }

    @Test
    fun `index suffix is stripped case-insensitively with query fragment and trailing slash`() {
        assertEquals(
            "https://Ex.com/repo",
            repoBaseUrl("https://Ex.com/repo/INDEX.MIN.JSON/?q=1#x"),
        )
        assertEquals(
            "https://Ex.com/repo",
            repoBaseUrl("https://Ex.com/repo/Index.PB/"),
        )
    }

    @Test
    fun `bare host is preserved`() {
        assertEquals("https://ex.com", repoBaseUrl("https://ex.com"))
    }

    @Test
    fun `query and fragment are stripped from an index url`() {
        assertEquals(
            "https://ex.com/repo",
            repoBaseUrl("https://ex.com/repo/index.pb?x=1"),
        )
        assertEquals(
            "https://ex.com/repo",
            repoBaseUrl("https://ex.com/repo/index.json#section"),
        )
    }

    @Test
    fun `copied url uses the exact recorded source url`() {
        val source = "https://example.com/repo/index.pb"
        assertEquals(source, copiedRepoUrl("https://example.com/repo", source))
    }

    @Test
    fun `copied url falls back for older repos`() {
        assertEquals(
            "https://example.com/repo",
            copiedRepoUrl("https://example.com/repo", null),
        )
    }

    @Test
    fun `backup mapper carries optional source url`() {
        val repo = ExtensionRepo(
            baseUrl = "https://example.com/repo",
            name = "Example",
            shortName = null,
            website = "https://example.com",
            signingKeyFingerprint = "fingerprint",
        )

        assertEquals(
            "https://example.com/repo/index.pb",
            backupExtensionReposMapper(repo, "https://example.com/repo/index.pb").sourceUrl,
        )
        assertNull(backupExtensionReposMapper(repo).sourceUrl)
    }
}
