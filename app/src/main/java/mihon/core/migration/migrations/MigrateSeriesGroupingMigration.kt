package mihon.core.migration.migrations

import eu.kanade.tachiyomi.ui.library.SeriesGrouping
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.library.service.LibraryPreferences

/**
 * Custom-series memberships used to store local database ids, which pointed at unrelated entries
 * after a restore or on another device. Convert every local legacy membership to the stable
 * `(source, url)` format once, using the current library ids to resolve the entries.
 */
class MigrateSeriesGroupingMigration : Migration {
    override val version = 197f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withIOContext {
        val libraryPreferences = migrationContext.get<LibraryPreferences>() ?: return@withIOContext false
        val animeRepository = migrationContext.get<AnimeRepository>() ?: return@withIOContext false
        val mangaRepository = migrationContext.get<MangaRepository>() ?: return@withIOContext false

        val animeIdentities = animeRepository.getAnimeFavorites()
            .associate { it.id to SeriesGrouping.EntryIdentity(it.id, it.source, it.url) }
        val mangaIdentities = mangaRepository.getMangaFavorites()
            .associate { it.id to SeriesGrouping.EntryIdentity(it.id, it.source, it.url) }

        migratePreference(libraryPreferences.seriesGroupingsAnime(), animeIdentities)
        migratePreference(libraryPreferences.seriesGroupingsManga(), mangaIdentities)
        migratePreference(libraryPreferences.seriesGroupingsNovel(), mangaIdentities)
        true
    }

    private fun migratePreference(
        preference: Preference<Set<String>>,
        identitiesById: Map<Long, SeriesGrouping.EntryIdentity>,
    ) {
        val raw = preference.get()
        val migrated = SeriesGrouping.migrateLegacy(raw, identitiesById)
        if (migrated != raw) {
            preference.set(migrated)
        }
    }
}
