package eu.kanade.presentation.more.settings.screen.browse

import mihon.domain.extensionrepo.model.ExtensionRepoUrl

/**
 * Same normalization the create-repo interactors use, so the exact URL the user pasted can be
 * stored under the canonical base URL that ends up in the repository table.
 */
internal fun repoBaseUrl(url: String): String = ExtensionRepoUrl.normalize(url)

/** Old repos (and repos received from a peer) have no recorded source URL; fall back to the base URL. */
internal fun copiedRepoUrl(baseUrl: String, sourceUrl: String?): String =
    sourceUrl?.takeIf { it.isNotBlank() } ?: baseUrl

/** Accepts both full URLs and bare hosts in repository Discord contacts. */
internal fun discordUrl(contact: String): String =
    if (contact.startsWith("http://") || contact.startsWith("https://")) contact else "https://$contact"
