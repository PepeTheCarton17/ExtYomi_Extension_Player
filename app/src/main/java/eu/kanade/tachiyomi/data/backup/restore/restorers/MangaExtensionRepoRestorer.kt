package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import mihon.domain.extensionrepo.manga.repository.MangaExtensionRepoRepository
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaExtensionRepoRestorer(
    private val repository: MangaExtensionRepoRepository = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
) {

    suspend operator fun invoke(
        backupRepo: BackupExtensionRepos,
    ) {
        val canonicalBase = ExtensionRepoUrl.normalize(backupRepo.baseUrl)
        if (canonicalBase.isBlank()) return

        // Old backups may include novel repos mirrored into the manga repo list. Restore their trust
        // fingerprint into preferences without recreating a manga table row.
        val novelRepos = sourcePreferences.novelExtensionRepos().get()
            .map(ExtensionRepoUrl::normalize)
            .filter { it.isNotBlank() }
            .toSet()
        if (canonicalBase in novelRepos) {
            if (backupRepo.signingKeyFingerprint.isNotBlank()) {
                sourcePreferences.rememberNovelRepoFingerprint(canonicalBase, backupRepo.signingKeyFingerprint)
            }
            backupRepo.sourceUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { sourceUrl ->
                sourcePreferences.rememberRepoSourceUrlIfAbsent(canonicalBase, sourceUrl)
            }
            return
        }

        val dbRepos = repository.getAll()
        val canonicalRows = dbRepos.filter { ExtensionRepoUrl.normalize(it.baseUrl) == canonicalBase }
        val fingerprintMatches = dbRepos.filter { it.signingKeyFingerprint == backupRepo.signingKeyFingerprint }

        if (canonicalRows.any { it.signingKeyFingerprint != backupRepo.signingKeyFingerprint }) {
            error("Already Exists with different signing key fingerprint")
        }

        val sourceUrl = backupRepo.sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: backupRepo.baseUrl.trim()

        if (canonicalRows.isEmpty()) {
            // Same fingerprint already registered under a different base: skip cleanly.
            if (fingerprintMatches.isNotEmpty()) return

            repository.insertRepo(
                canonicalBase,
                backupRepo.name,
                backupRepo.shortName,
                backupRepo.website,
                backupRepo.signingKeyFingerprint,
                backupRepo.contactDiscord,
            )
            sourcePreferences.rememberRepoSourceUrl(canonicalBase, sourceUrl)
            return
        }

        // Idempotent duplicate: repair malformed bases and merge duplicate fingerprint rows into
        // one canonical-base row. Delete first so the UNIQUE fingerprint constraint cannot clash.
        val canonicalRepo = ExtensionRepo(
            baseUrl = canonicalBase,
            name = backupRepo.name,
            shortName = backupRepo.shortName,
            website = backupRepo.website,
            signingKeyFingerprint = backupRepo.signingKeyFingerprint,
            contactDiscord = backupRepo.contactDiscord,
        )
        val rowsToDelete = dbRepos.filter { repo ->
            repo.baseUrl != canonicalBase &&
                (
                    ExtensionRepoUrl.normalize(repo.baseUrl) == canonicalBase ||
                        repo.signingKeyFingerprint == backupRepo.signingKeyFingerprint
                    )
        }
        rowsToDelete.forEach { repository.deleteRepo(it.baseUrl) }
        repository.upsertRepo(canonicalRepo)
        sourcePreferences.rememberRepoSourceUrl(canonicalBase, sourceUrl)
    }
}
