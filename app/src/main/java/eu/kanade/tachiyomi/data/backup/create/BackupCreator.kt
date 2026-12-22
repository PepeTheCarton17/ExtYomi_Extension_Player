package eu.kanade.tachiyomi.data.backup.create

import android.content.Context
import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.backup.BackupFileValidator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeCategoriesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeExtensionRepoBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeSourcesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.CustomButtonBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.ExtensionsBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaCategoriesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaExtensionRepoBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaSourcesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.NovelCategoriesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeSource
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupCustomButtons
import eu.kanade.tachiyomi.data.backup.models.BackupExtension
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.ui.library.SeriesGrouping
import eu.kanade.tachiyomi.util.devicesync.DeviceSyncEngine
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import okio.buffer
import okio.gzip
import okio.sink
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.entries.anime.interactor.GetAnimeFavorites
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.interactor.GetMangaFavorites
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

class BackupCreator(
    private val context: Context,
    private val isAutoBackup: Boolean,

    private val parser: ProtoBuf = Injekt.get(),
    private val getAnimeFavorites: GetAnimeFavorites = Injekt.get(),
    private val getMangaFavorites: GetMangaFavorites = Injekt.get(),
    private val backupPreferences: BackupPreferences = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val animeRepository: AnimeRepository = Injekt.get(),

    private val animeCategoriesBackupCreator: AnimeCategoriesBackupCreator = AnimeCategoriesBackupCreator(),
    private val mangaCategoriesBackupCreator: MangaCategoriesBackupCreator = MangaCategoriesBackupCreator(),
    private val novelCategoriesBackupCreator: NovelCategoriesBackupCreator = NovelCategoriesBackupCreator(),
    private val animeBackupCreator: AnimeBackupCreator = AnimeBackupCreator(),
    private val mangaBackupCreator: MangaBackupCreator = MangaBackupCreator(),
    private val preferenceBackupCreator: PreferenceBackupCreator = PreferenceBackupCreator(),
    private val animeExtensionRepoBackupCreator: AnimeExtensionRepoBackupCreator = AnimeExtensionRepoBackupCreator(),
    private val mangaExtensionRepoBackupCreator: MangaExtensionRepoBackupCreator = MangaExtensionRepoBackupCreator(),
    private val customButtonBackupCreator: CustomButtonBackupCreator = CustomButtonBackupCreator(),
    private val animeSourcesBackupCreator: AnimeSourcesBackupCreator = AnimeSourcesBackupCreator(),
    private val mangaSourcesBackupCreator: MangaSourcesBackupCreator = MangaSourcesBackupCreator(),
    private val extensionsBackupCreator: ExtensionsBackupCreator = ExtensionsBackupCreator(context),
) {

    suspend fun backup(uri: Uri, options: BackupOptions): String {
        var file: UniFile? = null
        try {
            file = if (isAutoBackup) {
                // Get dir of file and create
                val dir = UniFile.fromUri(context, uri)
                // Delete older backups
                dir?.listFiles { _, filename -> FILENAME_REGEX.matches(filename) }
                    .orEmpty()
                    .sortedByDescending { it.name }
                    .drop(MAX_AUTO_BACKUPS - 1)
                    .forEach { it.delete() }
                // Create new file to place backup
                dir?.createFile(getFilename())
            } else {
                UniFile.fromUri(context, uri)
            }

            if (file == null || !file.isFile) {
                throw IllegalStateException(context.stringResource(MR.strings.create_backup_file_error))
            }

            val backup = createBackup(options)

            val byteArray = parser.encodeToByteArray(Backup.serializer(), backup)
            if (byteArray.isEmpty()) {
                throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
            }

            file.openOutputStream()
                .also {
                    // Force overwrite old file
                    (it as? FileOutputStream)?.channel?.truncate(0)
                }
                .sink().gzip().buffer().use {
                    it.write(byteArray)
                }
            val fileUri = file.uri

            // Make sure it's a valid backup file
            BackupFileValidator(context).validate(fileUri)

            if (isAutoBackup) {
                backupPreferences.lastAutoBackupTimestamp().set(Instant.now().toEpochMilli())
            }

            return fileUri.toString()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            file?.delete()
            throw e
        }
    }

    /**
     * Builds the same [Backup] that [backup] writes to disk, without touching the filesystem.
     * Used by the cloud sync, which needs the in-memory model to merge before restoring.
     */
    suspend fun createBackup(options: BackupOptions): Backup {
        val nonFavoriteAnime = if (options.readEntries) {
            animeRepository.getWatchedAnimeNotInLibrary()
        } else {
            emptyList()
        }
        val animeFavorites = getAnimeFavorites.await()
        val backupAnime = backupAnimes(animeFavorites + nonFavoriteAnime, options)
        val nonFavoriteManga = if (options.readEntries) {
            mangaRepository.getReadMangaNotInLibrary()
        } else {
            emptyList()
        }
        val mangaFavorites = getMangaFavorites.await()
        val backupManga = backupMangas(mangaFavorites + nonFavoriteManga, options)

        return Backup(
            backupManga = backupManga,
            backupCategories = backupMangaCategories(options),
            backupNovelCategories = backupNovelCategories(options),
            backupSources = backupMangaSources(backupManga),
            backupPreferences = backupAppPreferences(options).withStableSeriesGrouping(
                animeIdentitiesById = animeFavorites.associate {
                    it.id to SeriesGrouping.EntryIdentity(it.id, it.source, it.url)
                },
                mangaIdentitiesById = mangaFavorites.associate {
                    it.id to SeriesGrouping.EntryIdentity(it.id, it.source, it.url)
                },
            ),
            backupSourcePreferences = backupSourcePreferences(options),
            backupMangaExtensionRepo = backupMangaExtensionRepos(options),

            isLegacy = false,
            backupAnime = backupAnime,
            backupAnimeCategories = backupAnimeCategories(options),
            backupAnimeSources = backupAnimeSources(backupAnime),
            backupExtensions = backupExtensions(options),
            backupAnimeExtensionRepo = backupAnimeExtensionRepos(options),
            backupCustomButton = backupCustomButtons(options),
            // Only a complete baseline is meaningful: restoring hashes without entries,
            // chapters, history, categories or the synced preferences would make the next
            // scan report the missing data as changes or tombstones.
            backupDeviceSync = if (
                options.deviceSyncState &&
                options.libraryEntries &&
                options.readEntries &&
                options.chapters &&
                options.history &&
                options.categories &&
                options.appSettings &&
                options.sourceSettings &&
                options.extensionRepoSettings
            ) {
                DeviceSyncEngine.exportSyncState(context)
            } else {
                null
            },
        )
    }

    private suspend fun backupAnimeCategories(options: BackupOptions): List<BackupCategory> {
        if (!options.categories) return emptyList()

        return animeCategoriesBackupCreator()
    }

    private suspend fun backupMangaCategories(options: BackupOptions): List<BackupCategory> {
        if (!options.categories) return emptyList()

        return mangaCategoriesBackupCreator()
    }

    private suspend fun backupNovelCategories(options: BackupOptions): List<BackupCategory> {
        if (!options.categories) return emptyList()

        return novelCategoriesBackupCreator()
    }

    private suspend fun backupMangas(mangas: List<Manga>, options: BackupOptions): List<BackupManga> {
        if (!options.libraryEntries) return emptyList()

        return mangaBackupCreator(mangas, options)
    }

    private suspend fun backupAnimes(animes: List<Anime>, options: BackupOptions): List<BackupAnime> {
        if (!options.libraryEntries) return emptyList()

        return animeBackupCreator(animes, options)
    }

    private fun backupAnimeSources(animes: List<BackupAnime>): List<BackupAnimeSource> {
        return animeSourcesBackupCreator(animes)
    }
    private fun backupMangaSources(mangas: List<BackupManga>): List<BackupSource> {
        return mangaSourcesBackupCreator(mangas)
    }

    private fun backupAppPreferences(options: BackupOptions): List<BackupPreference> {
        if (!options.appSettings) return emptyList()

        return preferenceBackupCreator.createApp(includePrivatePreferences = options.privateSettings)
    }

    /**
     * Exports custom-series memberships with stable source+url identities. Older builds stored the
     * local entry id, which would point at another entry when restored elsewhere.
     */
    private fun List<BackupPreference>.withStableSeriesGrouping(
        animeIdentitiesById: Map<Long, SeriesGrouping.EntryIdentity>,
        mangaIdentitiesById: Map<Long, SeriesGrouping.EntryIdentity>,
    ): List<BackupPreference> = map { preference ->
        val value = preference.value as? StringSetPreferenceValue ?: return@map preference
        val identitiesById = when (preference.key) {
            LibraryPreferences.SERIES_GROUPINGS_ANIME_PREF_KEY -> animeIdentitiesById
            LibraryPreferences.SERIES_GROUPINGS_MANGA_PREF_KEY,
            LibraryPreferences.SERIES_GROUPINGS_NOVEL_PREF_KEY,
            -> mangaIdentitiesById
            else -> return@map preference
        }
        val migrated = SeriesGrouping.migrateLegacy(value.value, identitiesById)
        if (migrated == value.value) {
            preference
        } else {
            preference.copy(value = StringSetPreferenceValue(migrated))
        }
    }

    private suspend fun backupAnimeExtensionRepos(options: BackupOptions): List<BackupExtensionRepos> {
        if (!options.extensionRepoSettings) return emptyList()

        return animeExtensionRepoBackupCreator()
    }

    private suspend fun backupMangaExtensionRepos(options: BackupOptions): List<BackupExtensionRepos> {
        if (!options.extensionRepoSettings) return emptyList()

        return mangaExtensionRepoBackupCreator()
    }

    private suspend fun backupCustomButtons(options: BackupOptions): List<BackupCustomButtons> {
        if (!options.customButton) return emptyList()

        return customButtonBackupCreator()
    }

    private fun backupSourcePreferences(options: BackupOptions): List<BackupSourcePreferences> {
        if (!options.sourceSettings) return emptyList()

        return preferenceBackupCreator.createSource(includePrivatePreferences = options.privateSettings)
    }

    private fun backupExtensions(options: BackupOptions): List<BackupExtension> {
        if (!options.extensions) return emptyList()

        return extensionsBackupCreator()
    }

    companion object {
        private const val MAX_AUTO_BACKUPS: Int = 4
        private val FILENAME_REGEX = """${BuildConfig.APPLICATION_ID}_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}.tachibk""".toRegex()

        fun getFilename(): String {
            val date = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ENGLISH).format(Date())
            return "${BuildConfig.APPLICATION_ID}_$date.tachibk"
        }
    }
}
