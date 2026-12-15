package eu.kanade.tachiyomi.ui.player.external

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import eu.kanade.tachiyomi.ui.player.PlayerActivity
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import tachiyomi.i18n.aniyomi.AYMR

/**
 * Share-sheet entry for links, images and video files. It has no UI: it forwards the share to the
 * normal player/reader, which turns it into a hidden History entry.
 */
class ExternalShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val type = intent.type.orEmpty()
        val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (type.startsWith("image/") && stream != null) {
            openSharedImage(stream, intent.getStringExtra(Intent.EXTRA_TITLE))
            return
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val sharedUrl = firstUrl(sharedText)?.let { ExternalUrlRouter.normalize(it) }
        val sharedKind = sharedUrl?.let { ExternalUrlRouter.kind(it) }
        if (sharedKind == ExternalUrlKind.IMAGE && sharedUrl != null) {
            lifecycleScope.launch {
                val prepared = ExternalImagePlayback.prepare(sharedUrl)
                if (prepared != null) {
                    startActivity(
                        ReaderActivity.newIntent(
                            this@ExternalShareActivity,
                            prepared.mangaId,
                            prepared.chapterId,
                        ),
                    )
                } else {
                    toast(AYMR.strings.external_player_media_not_supported)
                }
                finish()
            }
            return
        }

        if (sharedKind == ExternalUrlKind.UNSUPPORTED && sharedUrl != null) {
            if (!ExternalResolverClient.isInstalled(applicationContext)) {
                toast(AYMR.strings.url_player_unsupported)
                finish()
                return
            }
            lifecycleScope.launch {
                val resolved = ExternalResolverClient.resolve(applicationContext, sharedUrl)
                val media = resolved.getOrNull()
                if (media == null) {
                    val message = resolved.exceptionOrNull()?.message
                    if (message.isNullOrBlank()) {
                        toast(AYMR.strings.url_player_error)
                    } else {
                        toast(message)
                    }
                    finish()
                    return@launch
                }
                if (media.isGallery) {
                    val prepared = ExternalImagePlayback.prepareGallery(
                        url = sharedUrl,
                        title = media.title,
                        images = media.images,
                        audio = media.audio,
                    )
                    if (prepared != null) {
                        startActivity(
                            ReaderActivity.newIntent(
                                this@ExternalShareActivity,
                                prepared.mangaId,
                                prepared.chapterId,
                            ),
                        )
                    } else {
                        toast(AYMR.strings.url_player_error)
                    }
                    finish()
                    return@launch
                }
                val prepared = ExternalPlayback.prepareUrl(
                    url = media.url ?: return@launch,
                    title = media.title,
                    headers = media.headers,
                    audio = media.audio,
                    sourceUrl = sharedUrl,
                    thumbnail = media.thumbnail,
                )
                if (prepared != null) {
                    startActivity(
                        PlayerActivity.newIntent(
                            this@ExternalShareActivity,
                            prepared.animeId,
                            prepared.episodeId,
                            position = prepared.positionMs,
                        ),
                    )
                } else {
                    toast(AYMR.strings.url_player_error)
                }
                finish()
            }
            return
        }

        if (ExternalPlayback.fromIntent(intent) == null) {
            if (sharedText.contains("http")) {
                if (sharedText.contains(".epub")) {
                    toast(AYMR.strings.external_player_media_not_supported)
                } else {
                    toast(AYMR.strings.external_player_unsupported_link)
                }
            }
            finish()
            return
        }

        startActivity(
            Intent(intent)
                .setClass(applicationContext, PlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }

    private fun openSharedImage(uri: Uri, title: String?) {
        lifecycleScope.launch {
            val prepared = ExternalImagePlayback.prepareShared(this@ExternalShareActivity, uri, title)
            if (prepared != null) {
                startActivity(
                    ReaderActivity.newIntent(
                        this@ExternalShareActivity,
                        prepared.mangaId,
                        prepared.chapterId,
                    ),
                )
            } else {
                toast(AYMR.strings.external_player_media_not_supported)
            }
            finish()
        }
    }

    private fun firstUrl(text: String): String? =
        URL_REGEX.find(text)?.value?.trimEnd(')', '.', ',', ';', ']', '}')

    private companion object {
        val URL_REGEX = Regex("""https?://[^\s<>"']+""")
    }
}
