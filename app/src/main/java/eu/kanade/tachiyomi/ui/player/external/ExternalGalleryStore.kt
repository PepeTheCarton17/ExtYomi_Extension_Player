package eu.kanade.tachiyomi.ui.player.external

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Images and optional audio tracks resolved for an external gallery page (for example a photo
 * slideshow with music). Keyed by the original page URL, which is also the hidden manga/chapter
 * URL, so reopening the entry from History finds the same list. Direct URLs expire, so sharing
 * the page again refreshes the stored entry.
 */
@Serializable
data class ExternalGalleryInfo(
    val url: String,
    val title: String? = null,
    val images: List<String> = emptyList(),
    val audio: List<ExternalTrack> = emptyList(),
    val updatedAt: Long = 0L,
)

class ExternalGalleryStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun put(info: ExternalGalleryInfo) {
        val current = readAll().toMutableMap()
        current[info.url] = info
        prefs.edit().putString(KEY_ITEMS, json.encodeToString(current)).apply()
    }

    @Synchronized
    fun get(url: String): ExternalGalleryInfo? = readAll()[url]

    @Synchronized
    fun all(): List<ExternalGalleryInfo> = readAll().values.sortedByDescending { it.updatedAt }

    private fun readAll(): Map<String, ExternalGalleryInfo> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, ExternalGalleryInfo>>(raw)
        }.getOrDefault(emptyMap())
    }

    private companion object {
        const val PREFS_NAME = "external_gallery"
        const val KEY_ITEMS = "items"
    }
}
