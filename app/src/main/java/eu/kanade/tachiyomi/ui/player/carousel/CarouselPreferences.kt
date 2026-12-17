package eu.kanade.tachiyomi.ui.player.carousel

import android.util.Base64
import eu.kanade.tachiyomi.animesource.CarouselFeedItem
import eu.kanade.tachiyomi.animesource.CarouselFollowedProfile
import tachiyomi.core.common.preference.PreferenceStore
import java.nio.charset.StandardCharsets

/**
 * Persistent carousel-only state. Watched items and follows live here instead of the normal
 * anime history/library tables, so browsing the vertical carousel does not flood the user's
 * regular history and can keep its own filter per entry/profile.
 */
class CarouselPreferences(
    private val preferenceStore: PreferenceStore,
) {
    private val watchedPref = preferenceStore.getString(WATCHED_KEY, "")
    private val followPref = preferenceStore.getString(FOLLOW_KEY, "")
    private val followProfilePref = preferenceStore.getString(FOLLOW_PROFILE_KEY, "")
    private val recentSearchPref = preferenceStore.getString(RECENT_SEARCH_KEY, "")

    @Volatile
    private var watchedCache: List<CarouselWatchedItem>? = null

    @Volatile
    private var followCache: Set<String>? = null

    @Volatile
    private var followProfileCache: List<LocalFollowedProfile>? = null

    fun watchedForSource(sourceId: Long): Set<CarouselWatchedKey> =
        readWatched()
            .asSequence()
            .filter { it.sourceId == sourceId }
            .map { CarouselWatchedKey(it.entryUrl, it.episodeUrl) }
            .toSet()

    fun isWatched(sourceId: Long, entryUrl: String, episodeUrl: String): Boolean =
        readWatched().any {
            it.sourceId == sourceId && it.entryUrl == entryUrl && it.episodeUrl == episodeUrl
        }

    fun historyForEntry(sourceId: Long, entryUrl: String): List<CarouselWatchedItem> =
        readWatched()
            .filter { it.sourceId == sourceId && it.entryUrl == entryUrl }
            .sortedByDescending { it.watchedAt }

    fun historyForSource(sourceId: Long): List<CarouselWatchedItem> =
        readWatched()
            .filter { it.sourceId == sourceId }
            .sortedByDescending { it.watchedAt }

    fun recordWatched(
        sourceId: Long,
        item: CarouselFeedItem,
        positionMs: Long,
        durationMs: Long,
    ) {
        val now = System.currentTimeMillis()
        val updated = readWatched()
            .filterNot {
                it.sourceId == sourceId &&
                    it.entryUrl == item.entryUrl &&
                    it.episodeUrl == item.episodeUrl
            }
            .toMutableList()
        updated += CarouselWatchedItem(
            sourceId = sourceId,
            entryUrl = item.entryUrl,
            episodeUrl = item.episodeUrl,
            feedItemId = item.feedItemId,
            title = item.title,
            entryTitle = item.entryTitle,
            thumbnailUrl = item.thumbnailUrl ?: item.coverUrl,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            watchedAt = now,
        )
        val trimmed = updated
            .sortedByDescending { it.watchedAt }
            .take(MAX_WATCHED_ITEMS)
            .sortedBy { it.watchedAt }
        writeWatched(trimmed)
    }

    fun isFollowing(sourceId: Long, entryUrl: String): Boolean =
        readFollows().contains(followKey(sourceId, entryUrl))

    fun setFollowing(
        sourceId: Long,
        entryUrl: String,
        following: Boolean,
        profile: CarouselFollowedProfile? = null,
    ) {
        val key = followKey(sourceId, entryUrl)
        val current = readFollows().toMutableSet()
        if (following) current += key else current -= key
        followCache = current
        followPref.set(current.sorted().joinToString("\n"))

        val profiles = readFollowProfiles().toMutableList()
        profiles.removeAll { it.sourceId == sourceId && it.profile.entryUrl == entryUrl }
        if (following && profile != null) {
            profiles += LocalFollowedProfile(sourceId, profile)
        }
        followProfileCache = profiles
        followProfilePref.set(profiles.joinToString("\n", transform = ::encodeFollowProfileLine))
    }

    fun followedEntryUrlsForSource(sourceId: Long): List<String> {
        val prefix = "$sourceId|"
        return readFollows()
            .filter { it.startsWith(prefix) }
            .mapNotNull { decode(it.removePrefix(prefix)) }
    }

    fun followedProfilesForSource(sourceId: Long): List<CarouselFollowedProfile> =
        readFollowProfiles()
            .filter { it.sourceId == sourceId }
            .map { it.profile }

    fun recentSearchesForSource(sourceId: Long): List<String> =
        recentSearchPref.get()
            .lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('|')
                if (separator <= 0) return@mapNotNull null
                val id = line.substring(0, separator).toLongOrNull() ?: return@mapNotNull null
                if (id != sourceId) return@mapNotNull null
                decode(line.substring(separator + 1))
            }
            .toList()

    fun setRecentSearches(sourceId: Long, queries: List<String>) {
        val others = recentSearchPref.get()
            .lineSequence()
            .filter { line ->
                val separator = line.indexOf('|')
                separator <= 0 || line.substring(0, separator).toLongOrNull() != sourceId
            }
            .toList()
        val lines = others + queries.map { "$sourceId|${encode(it)}" }
        recentSearchPref.set(lines.joinToString("\n"))
    }

    /** Title/avatar metadata of recently watched items, used to enrich legacy follows. */
    fun entryProfilesForSource(sourceId: Long): Map<String, CarouselFollowedProfile> =
        readWatched()
            .asSequence()
            .filter { it.sourceId == sourceId }
            .sortedByDescending { it.watchedAt }
            .associate { item ->
                item.entryUrl to CarouselFollowedProfile(
                    entryUrl = item.entryUrl,
                    title = item.entryTitle.ifBlank { item.title },
                    avatarUrl = item.thumbnailUrl,
                )
            }

    private fun followKey(sourceId: Long, entryUrl: String): String =
        "$sourceId|${encode(entryUrl)}"

    private data class LocalFollowedProfile(
        val sourceId: Long,
        val profile: CarouselFollowedProfile,
    )

    private fun readFollowProfiles(): List<LocalFollowedProfile> {
        followProfileCache?.let { return it }
        val parsed = followProfilePref.get()
            .lineSequence()
            .mapNotNull(::decodeFollowProfileLine)
            .toList()
        followProfileCache = parsed
        return parsed
    }

    private fun encodeFollowProfileLine(entry: LocalFollowedProfile): String = listOf(
        entry.sourceId.toString(),
        encode(entry.profile.entryUrl),
        encode(entry.profile.title),
        encode(entry.profile.avatarUrl.orEmpty()),
        encode(entry.profile.description.orEmpty()),
    ).joinToString("|")

    private fun decodeFollowProfileLine(line: String): LocalFollowedProfile? {
        val parts = line.split('|')
        if (parts.size < 5) return null
        val sourceId = parts[0].toLongOrNull() ?: return null
        val entryUrl = decode(parts[1]) ?: return null
        val title = decode(parts[2]) ?: return null
        val avatar = decode(parts[3]).orEmpty().takeIf { it.isNotEmpty() }
        val description = decode(parts[4]).orEmpty().takeIf { it.isNotEmpty() }
        return LocalFollowedProfile(
            sourceId = sourceId,
            profile = CarouselFollowedProfile(
                entryUrl = entryUrl,
                title = title,
                avatarUrl = avatar,
                description = description,
            ),
        )
    }

    private fun readFollows(): Set<String> {
        followCache?.let { return it }
        val parsed = followPref.get()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        followCache = parsed
        return parsed
    }

    private fun readWatched(): List<CarouselWatchedItem> {
        watchedCache?.let { return it }
        val parsed = watchedPref.get()
            .lineSequence()
            .mapNotNull(::decodeWatchedLine)
            .toList()
        watchedCache = parsed
        return parsed
    }

    private fun writeWatched(items: List<CarouselWatchedItem>) {
        watchedCache = items
        watchedPref.set(items.joinToString("\n") { encodeWatchedLine(it) })
    }

    private fun encodeWatchedLine(item: CarouselWatchedItem): String = listOf(
        item.sourceId.toString(),
        encode(item.entryUrl),
        encode(item.episodeUrl),
        encode(item.feedItemId),
        encode(item.title),
        encode(item.entryTitle),
        encode(item.thumbnailUrl.orEmpty()),
        item.positionMs.toString(),
        item.durationMs.toString(),
        item.watchedAt.toString(),
    ).joinToString("|")

    private fun decodeWatchedLine(line: String): CarouselWatchedItem? {
        val parts = line.split('|')
        if (parts.size < 10) return null
        val sourceId = parts[0].toLongOrNull() ?: return null
        val entryUrl = decode(parts[1]) ?: return null
        val episodeUrl = decode(parts[2]) ?: return null
        val feedItemId = decode(parts[3]) ?: return null
        val title = decode(parts[4]) ?: return null
        val entryTitle = decode(parts[5]) ?: return null
        val thumbnail = decode(parts[6]).orEmpty().takeIf { it.isNotEmpty() }
        return CarouselWatchedItem(
            sourceId = sourceId,
            entryUrl = entryUrl,
            episodeUrl = episodeUrl,
            feedItemId = feedItemId,
            title = title,
            entryTitle = entryTitle,
            thumbnailUrl = thumbnail,
            positionMs = parts[7].toLongOrNull() ?: 0L,
            durationMs = parts[8].toLongOrNull() ?: 0L,
            watchedAt = parts[9].toLongOrNull() ?: 0L,
        )
    }

    private fun encode(value: String): String = Base64.encodeToString(
        value.toByteArray(StandardCharsets.UTF_8),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
    )

    private fun decode(value: String): String? = runCatching {
        String(
            Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
            StandardCharsets.UTF_8,
        )
    }.getOrNull()

    companion object {
        private const val WATCHED_KEY = "pref_carousel_watched_v1"
        private const val FOLLOW_KEY = "pref_carousel_follow_v1"
        private const val FOLLOW_PROFILE_KEY = "pref_carousel_follow_profiles_v1"
        private const val RECENT_SEARCH_KEY = "pref_carousel_recent_searches_v1"
        private const val MAX_WATCHED_ITEMS = 600
    }
}

data class CarouselWatchedKey(
    val entryUrl: String,
    val episodeUrl: String,
)
