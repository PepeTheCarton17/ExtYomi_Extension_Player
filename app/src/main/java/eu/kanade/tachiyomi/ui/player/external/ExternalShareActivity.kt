package eu.kanade.tachiyomi.ui.player.external

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import eu.kanade.tachiyomi.ui.main.MainActivity

/**
 * Share-sheet entry. It does not resolve or render media itself: the share intent is handed to
 * MainActivity immediately, so the app interface is visible while a URL is resolved and the user
 * never waits on a transparent/black activity.
 */
class ExternalShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ExternalShareRelay.set(intent)
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_EXTERNAL_SHARE
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            },
        )
        finish()
        overridePendingTransition(0, 0)
    }
}
