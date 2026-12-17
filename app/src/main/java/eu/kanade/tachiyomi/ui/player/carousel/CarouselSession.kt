package eu.kanade.tachiyomi.ui.player.carousel

import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.anime.model.toSAnime
import eu.kanade.domain.items.episode.interactor.SyncEpisodesWithSource
import eu.kanade.tachiyomi.animesource.CarouselAnimeSource
import eu.kanade.tachiyomi.animesource.CarouselFeedItem
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.entries.anime.interactor.GetAnimeByUrlAndSourceId
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.interactor.GetEpisodeByUrlAndAnimeId
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.ConcurrentHashMap
import eu.kanade.tachiyomi.data.database.models.anime.Episode as DbEpisode

internal suspend fun <T> runCarouselCatching(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

/**
 * Resolves remote [CarouselFeedItem]s to local anime/episode IDs, reusing the same materialization
 * path as deep links and remembering each entryUrl/episodeUrl pair to avoid repeating the network.
 */
internal class CarouselMaterializer(
    private val getAnimeByUrlAndSourceId: GetAnimeByUrlAndSourceId = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val getEpisodeByUrlAndAnimeId: GetEpisodeByUrlAndAnimeId = Injekt.get(),
    private val syncEpisodesWithSource: SyncEpisodesWithSource = Injekt.get(),
    private val episodeRepository: EpisodeRepository = Injekt.get(),
) {
    private val cache = ConcurrentHashMap<String, Pair<Long, Long>>()

    fun clear() {
        cache.clear()
    }

    suspend fun materialize(source: CarouselAnimeSource, item: CarouselFeedItem): Pair<Long, Long> {
        val cacheKey = "${source.id}|${item.entryUrl}|${item.episodeUrl}"
        cache[cacheKey]?.let { return it }

        val sAnime = SAnime.create().apply {
            url = item.entryUrl
            title = item.entryTitle
            thumbnail_url = item.coverUrl
            description = item.description
            genre = item.genres.joinToString(", ")
        }
        val anime = getAnimeByUrlAndSourceId.await(sAnime.url, source.id)
            ?: networkToLocalAnime.await(sAnime.toDomainAnime(source.id))

        var episode = getEpisodeByUrlAndAnimeId.await(item.episodeUrl, anime.id)
        if (episode == null) {
            // Source episode lists (a channel's Shorts tab, for example) can be paginated or not
            // include an older feed item. Keep the full source list when available, but never
            // drop the item that was asked to play: append it to the sync or insert it alone.
            val sourceEpisodes = runCarouselCatching {
                source.getEpisodeList(anime.toSAnime())
            }.getOrNull()
            var added = emptyList<Episode>()
            if (!sourceEpisodes.isNullOrEmpty()) {
                val episodesToSync = if (sourceEpisodes.any { it.url == item.episodeUrl }) {
                    sourceEpisodes
                } else {
                    sourceEpisodes + fallbackSourceEpisode(item)
                }
                added = runCarouselCatching {
                    syncEpisodesWithSource.await(episodesToSync, anime, source, false)
                }.getOrDefault(emptyList())
            }
            episode = added.firstOrNull { it.url == item.episodeUrl }
                ?: getEpisodeByUrlAndAnimeId.await(item.episodeUrl, anime.id)
            if (episode == null) {
                val inserted = runCarouselCatching {
                    episodeRepository.addAllEpisodes(listOf(fallbackEpisode(item, anime.id)))
                }.getOrDefault(emptyList())
                episode = inserted.firstOrNull { it.url == item.episodeUrl }
                    ?: getEpisodeByUrlAndAnimeId.await(item.episodeUrl, anime.id)
            }
        }
        val resolvedEpisode = episode ?: error("Episode not found: ${item.episodeUrl}")
        val result = anime.id to resolvedEpisode.id
        cache[cacheKey] = result
        return result
    }

    private fun fallbackSourceEpisode(item: CarouselFeedItem): SEpisode = SEpisode.create().apply {
        url = item.episodeUrl
        name = item.title.ifBlank { item.episodeUrl }
        episode_number = item.episodeNumber.takeIf { it > 0f } ?: 1f
    }

    private fun fallbackEpisode(item: CarouselFeedItem, animeId: Long): Episode {
        val now = System.currentTimeMillis()
        return Episode.create().copy(
            animeId = animeId,
            url = item.episodeUrl,
            name = item.title.ifBlank { item.episodeUrl },
            episodeNumber = (item.episodeNumber.takeIf { it > 0f } ?: 1f).toDouble(),
            dateFetch = now,
            dateUpload = 0,
        )
    }
}

internal fun buildCarouselEntryItems(anime: Anime, playlist: List<DbEpisode>): List<CarouselFeedItem> =
    playlist.mapNotNull { episode ->
        val episodeId = episode.id ?: return@mapNotNull null
        CarouselFeedItem(
            feedItemId = "entry:${anime.id}:$episodeId",
            entryUrl = anime.url,
            episodeUrl = episode.url,
            title = episode.name,
            entryTitle = anime.title,
            coverUrl = anime.thumbnailUrl,
            episodeNumber = episode.episode_number,
            description = anime.description,
            genres = anime.genre.orEmpty(),
            sectionId = null,
        )
    }

internal data class CarouselPlaybackCore(
    val paused: Boolean,
    val isLoading: Boolean,
    val playbackSpeed: Float,
    val holdSpeed: Float?,
)

internal data class CarouselProgressCore(
    val position: Float,
    val duration: Float,
    val readAhead: Float,
)

internal data class CarouselLiveState(
    val paused: Boolean,
    val isLoading: Boolean,
    val playbackSpeed: Float,
    val holdSpeed: Float?,
    val playbackPosition: Float,
    val playbackDuration: Float,
    val bufferedPosition: Float,
    val isOnlineSource: Boolean,
)
