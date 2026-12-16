package mihon.core.migration.migrations

import eu.kanade.domain.source.service.SourcePreferences
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import mihon.domain.extensionrepo.anime.repository.AnimeExtensionRepoRepository
import mihon.domain.extensionrepo.manga.repository.MangaExtensionRepoRepository
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import tachiyomi.core.common.util.lang.withIOContext

/**
 * Canonicalizes extension/novel repository URLs stored by older versions. Malformed duplicates
 * (same canonical base or same fingerprint) are merged into one canonical-base row, and the exact
 * pasted source URLs are preserved so the Copy button keeps returning the format the user added.
 */
class NormalizeExtensionReposMigration : Migration {
    override val version = 162f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withIOContext {
        migrationContext.get<AnimeExtensionRepoRepository>()?.let { repository ->
            normalizeExtensionRepos(
                repos = repository.getAll(),
                upsert = { repository.upsertRepo(it) },
                delete = { repository.deleteRepo(it) },
            )
        }
        migrationContext.get<MangaExtensionRepoRepository>()?.let { repository ->
            normalizeExtensionRepos(
                repos = repository.getAll(),
                upsert = { repository.upsertRepo(it) },
                delete = { repository.deleteRepo(it) },
            )
        }
        migrationContext.get<SourcePreferences>()?.let { preferences ->
            repairRepoSourceUrls(preferences)
            repairNovelExtensionRepos(preferences)
        }
        true
    }
}

private suspend fun normalizeExtensionRepos(
    repos: List<ExtensionRepo>,
    upsert: suspend (ExtensionRepo) -> Unit,
    delete: suspend (String) -> Unit,
) {
    val validRepos = repos.filter { ExtensionRepoUrl.normalize(it.baseUrl).isNotBlank() }
    if (validRepos.isEmpty()) return

    val parent = IntArray(validRepos.size) { it }
    fun find(index: Int): Int {
        var current = index
        while (parent[current] != current) {
            parent[current] = parent[parent[current]]
            current = parent[current]
        }
        return current
    }

    fun union(first: Int, second: Int) {
        val rootFirst = find(first)
        val rootSecond = find(second)
        if (rootFirst != rootSecond) parent[rootSecond] = rootFirst
    }

    for (i in validRepos.indices) {
        val first = validRepos[i]
        val firstBase = ExtensionRepoUrl.normalize(first.baseUrl)
        for (j in i + 1 until validRepos.size) {
            val second = validRepos[j]
            val sameBase = firstBase == ExtensionRepoUrl.normalize(second.baseUrl)
            val sameFingerprint = first.signingKeyFingerprint.isNotBlank() &&
                first.signingKeyFingerprint == second.signingKeyFingerprint
            if (sameBase || sameFingerprint) union(i, j)
        }
    }

    val groups = validRepos.indices.groupBy { find(it) }.values
    for (group in groups) {
        val rows = group.map { validRepos[it] }
        val survivor = rows.minWithOrNull(
            compareBy<ExtensionRepo>(
                { it.baseUrl != ExtensionRepoUrl.normalize(it.baseUrl) },
                { ExtensionRepoUrl.normalize(it.baseUrl) },
                { it.baseUrl },
                { it.signingKeyFingerprint },
                { it.name },
                { it.website },
            ),
        ) ?: continue
        val targetBase = ExtensionRepoUrl.normalize(survivor.baseUrl)
        // Remove malformed and merged rows first so the UNIQUE constraints cannot clash.
        rows.filter { it.baseUrl != targetBase }.forEach { delete(it.baseUrl) }
        upsert(survivor.copy(baseUrl = targetBase))
    }
}

private fun repairRepoSourceUrls(preferences: SourcePreferences) {
    val original = preferences.snapshotRepoSourceUrls()
    if (original.isEmpty()) return

    val repaired = LinkedHashMap<String, String>()
    val sortedEntries = original.entries.sortedBy { it.key }

    // Keep exact nonblank values first; deterministic on duplicate canonical keys.
    for ((rawKey, rawValue) in sortedEntries) {
        val canonical = ExtensionRepoUrl.normalize(rawKey)
        if (canonical.isBlank() || rawValue.isBlank()) continue
        if (repaired[canonical].isNullOrBlank()) {
            repaired[canonical] = rawValue
        }
    }

    // Fill missing/blank values: an old index-suffixed key is itself the pasted source URL.
    for ((rawKey, _) in sortedEntries) {
        if (!ExtensionRepoUrl.hasIndexSuffix(rawKey)) continue
        val canonical = ExtensionRepoUrl.normalize(rawKey)
        if (canonical.isBlank() || !repaired[canonical].isNullOrBlank()) continue
        repaired[canonical] = rawKey.trim()
    }
    for ((rawKey, _) in sortedEntries) {
        val canonical = ExtensionRepoUrl.normalize(rawKey)
        if (canonical.isBlank() || !repaired[canonical].isNullOrBlank()) continue
        repaired[canonical] = canonical
    }

    if (repaired != original) {
        preferences.replaceRepoSourceUrls(repaired)
    }
}

private fun repairNovelExtensionRepos(preferences: SourcePreferences) {
    val preference = preferences.novelExtensionRepos()
    val rawUrls = preference.get()
    if (rawUrls.isEmpty()) return

    val normalized = linkedSetOf<String>()
    for (rawUrl in rawUrls) {
        val canonical = ExtensionRepoUrl.normalize(rawUrl)
        if (canonical.isBlank()) continue
        normalized += canonical
        if (ExtensionRepoUrl.hasIndexSuffix(rawUrl) && preferences.repoSourceUrl(canonical) == null) {
            preferences.rememberRepoSourceUrl(canonical, rawUrl.trim())
        }
    }
    if (normalized != rawUrls) {
        preference.set(normalized)
    }
}
