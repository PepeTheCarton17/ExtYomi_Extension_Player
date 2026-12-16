package eu.kanade.tachiyomi.data.backup.create.creators

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.backupExtensionReposMapper
import mihon.domain.extensionrepo.manga.interactor.GetMangaExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaExtensionRepoBackupCreator(
    private val getMangaExtensionRepos: GetMangaExtensionRepo = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
) {

    suspend operator fun invoke(): List<BackupExtensionRepos> {
        // Defensive for old data: novel repo mirror rows must never travel as manga backups.
        val novelRepos = sourcePreferences.novelExtensionRepos().get()
            .map(ExtensionRepoUrl::normalize)
            .filter { it.isNotBlank() }
            .toSet()
        return getMangaExtensionRepos.getAll()
            .filterNot { ExtensionRepoUrl.normalize(it.baseUrl) in novelRepos }
            .map { repo ->
                backupExtensionReposMapper(
                    repo = repo,
                    sourceUrl = sourcePreferences.repoSourceUrl(repo.baseUrl),
                )
            }
    }
}
