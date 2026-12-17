package eu.kanade.tachiyomi.ui.player.carousel

import eu.kanade.tachiyomi.animesource.CarouselFeedItem
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.player.cache.VideoCacheProxy
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import eu.kanade.tachiyomi.ui.player.loader.EpisodeLoader
import eu.kanade.tachiyomi.ui.player.loader.HosterLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.interactor.GetAnimeByUrlAndSourceId
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.interactor.GetEpisodeByUrlAndAnimeId
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Resolves the next carousel item's hosters/videos without touching playback state and asks
 * [VideoCacheProxy] to prefetch its start into the cache. The chosen hoster/video follows the
 * same priority order as playback so swiping to it can open the cached stream directly.
 */
internal class CarouselPrefetcher(
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val getAnimeByUrlAndSourceId: GetAnimeByUrlAndSourceId = Injekt.get(),
    private val getEpisodeByUrlAndAnimeId: GetEpisodeByUrlAndAnimeId = Injekt.get(),
) {
    suspend fun prefetchItem(
        proxy: VideoCacheProxy?,
        sourceId: Long,
        item: CarouselFeedItem,
    ): Boolean {
        if (item.entryUrl.isBlank() || item.episodeUrl.isBlank()) return false
        val episodeUrlLower = item.episodeUrl.lowercase()
        if (episodeUrlLower.startsWith("magnet:") || episodeUrlLower.contains(".torrent")) return false
        currentCoroutineContext().ensureActive()
        val source = sourceManager.get(sourceId) as? AnimeHttpSource ?: return false
        val localAnime = runCarouselCatching {
            getAnimeByUrlAndSourceId.await(item.entryUrl, sourceId)
        }.getOrNull()
        val localEpisode = localAnime?.let { anime ->
            runCarouselCatching {
                getEpisodeByUrlAndAnimeId.await(item.episodeUrl, anime.id)
            }.getOrNull()
        }
        val anime = localAnime ?: syntheticAnime(item, sourceId)
        val episode = localEpisode ?: syntheticEpisode(item, anime.id)
        currentCoroutineContext().ensureActive()
        val hosters = try {
            EpisodeLoader.getHosters(episode, anime, source)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Carousel prefetch: hosters failed for ${item.feedItemId}" }
            return false
        }
        if (hosters.isEmpty()) return false
        for (hoster in hosters.take(MAX_PREFETCH_HOSTERS)) {
            currentCoroutineContext().ensureActive()
            if (hoster.lazy) continue
            val state = EpisodeLoader.loadHosterVideos(
                source = source,
                hoster = hoster,
                episodeUrl = episode.url,
            )
            if (state !is HosterState.Ready || state.videoList.isEmpty()) continue
            // Same first choice as firstPlayableInPriorityOrder: sources without a hoster list
            // play the first entry, the rest play their preferred video when there is one.
            val preferredIndex = if (state.name == Hoster.NO_HOSTER_LIST) {
                -1
            } else {
                state.videoList.indexOfFirst { it.preferred }
            }
            val firstIndex = preferredIndex.takeIf { it >= 0 } ?: 0
            val candidateIndices = (listOf(firstIndex) + state.videoList.indices)
                .filter { it in state.videoList.indices }
                .distinct()
            for (videoIndex in candidateIndices) {
                currentCoroutineContext().ensureActive()
                val candidate = state.videoList[videoIndex]
                if (candidate.usesHttpServer() || isUncacheableUrl(candidate.videoUrl)) continue
                val resolved = try {
                    HosterLoader.getResolvedVideo(source, candidate)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logcat(LogPriority.WARN, e) { "Carousel prefetch: resolve failed for ${item.feedItemId}" }
                    null
                } ?: continue
                if (resolved.usesHttpServer() || isUncacheableUrl(resolved.videoUrl)) continue
                if (proxy == null) {
                    logcat(LogPriority.DEBUG) {
                        "Carousel preload ready (metadata only): ${item.feedItemId} -> ${state.name}/${resolved.videoTitle}"
                    }
                    return true
                }
                val headers = resolved.headers ?: source.headers
                val cacheKey = VideoCacheProxy.cacheKey(source.id, episode.url, state.name, resolved.videoTitle)
                val started = try {
                    proxy.prefetchStart(
                        url = resolved.videoUrl,
                        headers = headers,
                        cacheKey = cacheKey,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logcat(LogPriority.WARN, e) { "Carousel prefetch failed for ${item.feedItemId}" }
                    false
                }
                if (started) {
                    logcat(LogPriority.DEBUG) {
                        "Carousel preload ready: ${item.feedItemId} -> ${state.name}/${resolved.videoTitle}"
                    }
                    return true
                }
            }
        }
        return false
    }

    private fun syntheticAnime(item: CarouselFeedItem, sourceId: Long): Anime = Anime.create().copy(
        source = sourceId,
        url = item.entryUrl,
        title = item.entryTitle,
        description = item.description,
        genre = item.genres.takeIf { it.isNotEmpty() },
        thumbnailUrl = item.coverUrl,
    )

    private fun syntheticEpisode(item: CarouselFeedItem, animeId: Long): Episode = Episode.create().copy(
        animeId = animeId,
        url = item.episodeUrl,
        name = item.title,
        episodeNumber = item.episodeNumber.toDouble(),
    )

    private fun isUncacheableUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return true
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return true
        if (lower.contains("magnet:") || lower.contains(".torrent")) return true
        return false
    }

    companion object {
        private const val MAX_PREFETCH_HOSTERS = 3
    }
}
