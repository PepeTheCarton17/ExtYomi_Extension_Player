package mihon.domain.extensionrepo.model

/**
 * Shared normalization for extension/novel repository URLs. Pure Kotlin so domain interactors,
 * app helpers, APIs and migrations agree on the canonical base URL.
 */
object ExtensionRepoUrl {

    private val INDEX_SUFFIXES = listOf("/index.min.json", "/index.json", "/index.pb")

    /**
     * Canonical base URL: trimmed, without fragment/query, without trailing slash and without a
     * case-insensitive index file suffix (`/index.min.json`, `/index.json`, `/index.pb`).
     */
    fun normalize(url: String): String {
        var base = url.trim()
            .substringBefore('#')
            .substringBefore('?')
            .trim()
            .trimEnd('/')
        val lower = base.lowercase()
        val suffix = INDEX_SUFFIXES.firstOrNull { lower.endsWith(it) }
        if (suffix != null) {
            base = base.dropLast(suffix.length)
        }
        return base.trimEnd('/')
    }

    /** Exact source URL, trimmed only, so copy/backup keep the format the user pasted. */
    fun source(url: String): String = url.trim()

    /** True when the URL (ignoring query/fragment/trailing slash) points at an index file. */
    fun hasIndexSuffix(url: String): Boolean {
        val lower = url.trim()
            .substringBefore('#')
            .substringBefore('?')
            .trim()
            .trimEnd('/')
            .lowercase()
        return INDEX_SUFFIXES.any { lower.endsWith(it) }
    }
}
