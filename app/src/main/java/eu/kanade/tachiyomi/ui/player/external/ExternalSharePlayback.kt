package eu.kanade.tachiyomi.ui.player.external

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.util.system.toast
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.aniyomi.AYMR

/** The app section that should be visible behind the shared media. */
sealed interface ExternalShareTarget {
    data class Anime(
        val animeId: Long,
        val episodeId: Long,
        val positionMs: Long?,
    ) : ExternalShareTarget

    data class Manga(
        val mangaId: Long,
        val chapterId: Long,
    ) : ExternalShareTarget

    data class Novel(
        val mangaId: Long,
        val chapterId: Long,
    ) : ExternalShareTarget
}

/**
 * Resolves a share-sheet intent into a normal ExtYomi entry. It runs from MainActivity, after the
 * app UI is already visible, and returns which section (anime, manga or novel) owns the content.
 */
object ExternalSharePlayback {

    suspend fun prepare(context: Context, share: Intent): ExternalShareTarget? {
        val type = share.type.orEmpty()
        val stream = IntentCompat.getParcelableExtra(share, Intent.EXTRA_STREAM, Uri::class.java)
        if (type.startsWith("image/") && stream != null) {
            val prepared = ExternalImagePlayback.prepareShared(
                context,
                stream,
                share.getStringExtra(Intent.EXTRA_TITLE),
            ) ?: return fail(context, AYMR.strings.external_player_media_not_supported)
            return ExternalShareTarget.Manga(prepared.mangaId, prepared.chapterId)
        }

        val sharedText = share.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val sharedUrl = firstUrl(sharedText)?.let { ExternalUrlRouter.normalize(it) }
        if (sharedUrl != null) {
            when (ExternalUrlRouter.kind(sharedUrl)) {
                ExternalUrlKind.IMAGE -> {
                    val prepared = ExternalImagePlayback.prepare(sharedUrl)
                        ?: return fail(context, AYMR.strings.url_player_error)
                    return ExternalShareTarget.Manga(prepared.mangaId, prepared.chapterId)
                }
                ExternalUrlKind.EPUB -> {
                    val prepared = ExternalEpubPlayback.prepare(context, sharedUrl)
                        ?: return fail(context, AYMR.strings.url_player_error)
                    return ExternalShareTarget.Novel(prepared.mangaId, prepared.chapterId)
                }
                ExternalUrlKind.VIDEO, ExternalUrlKind.AUDIO -> {
                    val prepared = ExternalPlayback.prepareUrl(sharedUrl, sourceUrl = sharedUrl)
                        ?: return fail(context, AYMR.strings.url_player_error)
                    return ExternalShareTarget.Anime(
                        prepared.animeId,
                        prepared.episodeId,
                        prepared.positionMs,
                    )
                }
                ExternalUrlKind.UNSUPPORTED -> {
                    if (!ExternalResolverClient.isInstalled(context)) {
                        return fail(context, AYMR.strings.url_player_unsupported)
                    }
                    val resolved = ExternalResolverClient.resolve(context, sharedUrl)
                    val media = resolved.getOrNull()
                    if (media == null) {
                        val message = resolved.exceptionOrNull()?.message
                        return fail(context, message, AYMR.strings.url_player_error)
                    }
                    if (media.isGallery) {
                        val prepared = ExternalImagePlayback.prepareGallery(
                            url = sharedUrl,
                            title = media.title,
                            images = media.images,
                            audio = media.audio,
                        ) ?: return fail(context, AYMR.strings.url_player_error)
                        return ExternalShareTarget.Manga(prepared.mangaId, prepared.chapterId)
                    }
                    val mediaUrl = media.url ?: return fail(context, AYMR.strings.url_player_error)
                    val prepared = ExternalPlayback.prepareUrl(
                        url = mediaUrl,
                        title = media.title,
                        headers = media.headers,
                        audio = media.audio,
                        sourceUrl = sharedUrl,
                        thumbnail = media.thumbnail,
                    ) ?: return fail(context, AYMR.strings.url_player_error)
                    return ExternalShareTarget.Anime(
                        prepared.animeId,
                        prepared.episodeId,
                        prepared.positionMs,
                    )
                }
            }
        }

        // Video files and Aniyomi share intents carry headers/tracks, so let ExternalPlayback read
        // the original intent instead of reconstructing it from the URL alone.
        val request = ExternalPlayback.fromIntent(share)
            ?: return fail(context, AYMR.strings.external_player_unsupported_link)
        val prepared = ExternalPlayback.prepare(request)
            ?: return fail(context, AYMR.strings.url_player_error)
        return ExternalShareTarget.Anime(prepared.animeId, prepared.episodeId, prepared.positionMs)
    }

    private fun firstUrl(text: String): String? =
        Regex("""https?://[^\s<>"']+""")
            .find(text)
            ?.value
            ?.trimEnd(')', '.', ',', ';', ']', '}')

    private fun fail(context: Context, messageRes: StringResource): Nothing? {
        context.toast(messageRes)
        return null
    }

    private fun fail(context: Context, message: String?, fallbackRes: StringResource): Nothing? {
        context.toast(message?.takeIf { it.isNotBlank() } ?: context.stringResource(fallbackRes))
        return null
    }
}
