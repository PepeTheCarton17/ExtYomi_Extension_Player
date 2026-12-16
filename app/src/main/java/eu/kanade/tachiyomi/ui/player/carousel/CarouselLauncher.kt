package eu.kanade.tachiyomi.ui.player.carousel

import android.content.Context
import android.content.Intent
import eu.kanade.tachiyomi.ui.player.PlayerActivity

/**
 * Intent helpers shared by the Sources entry, the anime entry screen and PlayerActivity.
 */
object CarouselLauncher {
    const val EXTRA_CAROUSEL_SOURCE_ID = "carousel_source_id"
    const val EXTRA_CAROUSEL_ENTRY_ANIME_ID = "carousel_entry_anime_id"

    fun openSource(context: Context, sourceId: Long) {
        val intent = Intent(context, PlayerActivity::class.java).apply {
            putExtra(EXTRA_CAROUSEL_SOURCE_ID, sourceId)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
    }

    fun openEntryEpisode(
        context: Context,
        sourceId: Long,
        animeId: Long,
        episodeId: Long,
    ) {
        val intent = Intent(context, PlayerActivity::class.java).apply {
            putExtra("animeId", animeId)
            putExtra("episodeId", episodeId)
            putExtra(EXTRA_CAROUSEL_SOURCE_ID, sourceId)
            putExtra(EXTRA_CAROUSEL_ENTRY_ANIME_ID, animeId)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
    }
}
