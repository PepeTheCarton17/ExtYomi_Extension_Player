package eu.kanade.tachiyomi.ui.player.external

import android.content.Intent

/**
 * Hands the original share intent to MainActivity without resolving media in the transparent
 * share activity. The app interface is shown first, so a slow resolver does not leave the user
 * staring at a black screen.
 */
object ExternalShareRelay {

    private var pending: Intent? = null

    @Synchronized
    fun set(intent: Intent) {
        pending = Intent(intent)
    }

    @Synchronized
    fun consume(): Intent? = pending.also { pending = null }
}
