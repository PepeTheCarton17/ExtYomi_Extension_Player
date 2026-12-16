package mihon.core.migration.migrations

import eu.kanade.domain.source.service.SourcePreferences
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import mihon.domain.extensionrepo.manga.repository.MangaExtensionRepoRepository
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import tachiyomi.core.common.util.lang.withIOContext

/**
 * Older versions mirrored novel APK repositories into the manga extension repo table so their
 * signing keys would be trusted. Move those fingerprints into SourcePreferences and delete only the
 * mirror rows belonging to novel repositories, leaving genuine manga repo rows untouched.
 */
class SeparateNovelReposMigration : Migration {
    override val version = 163f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withIOContext {
        val preferences = migrationContext.get<SourcePreferences>() ?: return@withIOContext true
        val repository = migrationContext.get<MangaExtensionRepoRepository>() ?: return@withIOContext true
        val novelRepos = preferences.novelExtensionRepos().get()
            .map(ExtensionRepoUrl::normalize)
            .filter { it.isNotBlank() }
            .toSet()
        if (novelRepos.isEmpty()) return@withIOContext true

        repository.getAll().toList().forEach { repo ->
            if (ExtensionRepoUrl.normalize(repo.baseUrl) !in novelRepos) return@forEach
            if (repo.signingKeyFingerprint.isNotBlank()) {
                preferences.rememberNovelRepoFingerprint(repo.baseUrl, repo.signingKeyFingerprint)
            }
            repository.deleteRepo(repo.baseUrl)
        }
        true
    }
}
