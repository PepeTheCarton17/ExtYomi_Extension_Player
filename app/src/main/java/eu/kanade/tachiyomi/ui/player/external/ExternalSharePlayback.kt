package eu.kanade.tachiyomi.ui.player.external

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import dev.icerock.moko.resources.StringResource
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

    /** A post that resolved to both an image gallery and a playlist of videos. */
    data class Mixed(
        val mangaId: Long,
        val chapterId: Long,
        val animeId: Long,
        val episodeId: Long,
    ) : ExternalShareTarget
}

/** A share that could not be opened; the message is shown in the in-app share dialog. */
class ExternalShareException(message: String) : Exception(message)

/**
 * Resolves a share-sheet intent into a normal ExtYomi entry. It runs from MainActivity, after the
 * app UI is already visible, and returns which section (anime, manga or novel) owns the content.
 */
object ExternalSharePlayback {

    suspend fun prepare(
        context: Context,
        share: Intent,
        streamFileDescriptor: ParcelFileDescriptor? = null,
        streamUri: Uri? = null,
        displayName: String? = null,
        mimeType: String? = null,
    ): ExternalShareTarget {
        val type = mimeType?.takeIf { it.isNotBlank() } ?: share.type.orEmpty()
        val stream = streamUri
            ?: IntentCompat.getParcelableExtra(share, Intent.EXTRA_STREAM, Uri::class.java)
            ?: share.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if ((type.startsWith("image/") || share.type.orEmpty().startsWith("image/")) && stream != null) {
            val prepared = ExternalImagePlayback.prepareShared(
                context = context,
                uri = stream,
                title = share.getStringExtra(Intent.EXTRA_TITLE) ?: displayName,
                mimeType = type.takeIf { it.startsWith("image/") } ?: share.type,
                fileDescriptor = streamFileDescriptor,
            ) ?: throw ExternalShareException(
                context.stringResource(AYMR.strings.external_player_media_not_supported),
            )
            return ExternalShareTarget.Manga(prepared.mangaId, prepared.chapterId)
        }

        // A video/audio file shared from the gallery is a content:// URI with a temporary grant.
        // Copy it while the descriptor opened by the share receiver is alive so mpv and history
        // never hit "permission denied" after the share activity is gone.
        if (stream != null &&
            stream.scheme.equals("content", ignoreCase = true) &&
            (
                type.startsWith("video/") ||
                    type.startsWith("audio/") ||
                    share.type.orEmpty().startsWith("video/") ||
                    share.type.orEmpty().startsWith("audio/")
                )
        ) {
            return prepareSharedContent(
                context = context,
                share = share,
                stream = stream,
                fileDescriptor = streamFileDescriptor,
                displayName = displayName,
                mimeType = type.takeIf { it.contains('/') } ?: share.type,
            )
        }

        val sharedText = share.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val sharedUrl = firstUrl(sharedText)?.let { ExternalUrlRouter.normalize(it) }
        if (sharedUrl != null) {
            when (ExternalUrlRouter.kind(sharedUrl)) {
                ExternalUrlKind.IMAGE -> {
                    val prepared = ExternalImagePlayback.prepare(sharedUrl)
                        ?: throw fail(context, AYMR.strings.url_player_error)
                    return ExternalShareTarget.Manga(prepared.mangaId, prepared.chapterId)
                }
                ExternalUrlKind.EPUB -> {
                    val prepared = ExternalEpubPlayback.prepare(context, sharedUrl)
                        ?: throw fail(context, AYMR.strings.url_player_error)
                    return ExternalShareTarget.Novel(prepared.mangaId, prepared.chapterId)
                }
                ExternalUrlKind.VIDEO, ExternalUrlKind.AUDIO -> {
                    val prepared = ExternalPlayback.prepareUrl(sharedUrl, sourceUrl = sharedUrl)
                        ?: throw fail(context, AYMR.strings.url_player_error)
                    return ExternalShareTarget.Anime(
                        prepared.animeId,
                        prepared.episodeId,
                        prepared.positionMs,
                    )
                }
                ExternalUrlKind.UNSUPPORTED -> {
                    if (!ExternalResolverClient.isInstalled(context)) {
                        throw fail(context, AYMR.strings.url_player_unsupported)
                    }
                    val resolved = ExternalResolverClient.resolve(context, sharedUrl)
                    val media = resolved.getOrNull()
                    if (media == null) {
                        val message = when (resolverErrorKind(resolved.exceptionOrNull())) {
                            ResolverErrorKind.EXTENSION_UPDATE ->
                                context.stringResource(AYMR.strings.url_player_extension_update)
                            ResolverErrorKind.UNSUPPORTED_URL ->
                                context.stringResource(AYMR.strings.url_player_url_unsupported)
                            ResolverErrorKind.GENERIC ->
                                context.stringResource(AYMR.strings.url_player_error)
                        }
                        throw ExternalShareException(message)
                    }
                    if (media.isGallery) {
                        val gallery = ExternalImagePlayback.prepareGallery(
                            url = sharedUrl,
                            title = media.title,
                            images = media.images,
                            audio = media.audio,
                        )
                        val playlist = if (media.videos.isNotEmpty()) {
                            ExternalPlayback.preparePlaylist(
                                sourceUrl = sharedUrl,
                                title = media.title,
                                items = media.videos.map { it.toPlaybackItem() },
                            )
                        } else {
                            null
                        }
                        return when {
                            gallery != null && playlist != null -> ExternalShareTarget.Mixed(
                                mangaId = gallery.mangaId,
                                chapterId = gallery.chapterId,
                                animeId = playlist.animeId,
                                episodeId = playlist.episodeId,
                            )
                            gallery != null -> ExternalShareTarget.Manga(gallery.mangaId, gallery.chapterId)
                            playlist != null -> ExternalShareTarget.Anime(
                                playlist.animeId,
                                playlist.episodeId,
                                playlist.positionMs,
                            )
                            else -> throw fail(context, AYMR.strings.url_player_error)
                        }
                    }
                    if (media.items.isNotEmpty()) {
                        val playlist = ExternalPlayback.preparePlaylist(
                            sourceUrl = sharedUrl,
                            title = media.title,
                            items = media.items.map { it.toPlaybackItem() },
                        ) ?: throw fail(context, AYMR.strings.url_player_error)
                        return ExternalShareTarget.Anime(
                            playlist.animeId,
                            playlist.episodeId,
                            playlist.positionMs,
                        )
                    }
                    val mediaUrl = media.url
                        ?: throw fail(context, AYMR.strings.url_player_error)
                    val prepared = ExternalPlayback.prepareUrl(
                        url = mediaUrl,
                        title = media.title,
                        headers = media.headers,
                        audio = media.audio,
                        sourceUrl = sharedUrl,
                        thumbnail = media.thumbnail,
                        qualities = media.qualities,
                    ) ?: throw fail(context, AYMR.strings.url_player_error)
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
            ?: throw fail(context, AYMR.strings.external_player_unsupported_link)
        val prepared = ExternalPlayback.prepare(request)
            ?: throw fail(context, AYMR.strings.url_player_error)
        return ExternalShareTarget.Anime(prepared.animeId, prepared.episodeId, prepared.positionMs)
    }

    private suspend fun prepareSharedContent(
        context: Context,
        share: Intent,
        stream: Uri,
        fileDescriptor: ParcelFileDescriptor?,
        displayName: String?,
        mimeType: String?,
    ): ExternalShareTarget {
        val file = ExternalPlayback.copySharedContent(
            context = context,
            uri = stream,
            fileDescriptor = fileDescriptor,
            mime = mimeType,
            displayName = displayName,
        ) ?: throw ExternalShareException(
            context.stringResource(AYMR.strings.external_share_file_permission),
        )
        val thumbnail = ExternalPlayback.sharedVideoThumbnail(context, file)?.toUri()?.toString()
        val fileUri = Uri.fromFile(file)
        val forwarded = Intent(share).apply {
            this.type = mimeType?.takeIf { it.contains('/') } ?: share.type ?: "video/*"
            putExtra(Intent.EXTRA_STREAM, fileUri)
            val titleExtra = share.getStringExtra("title") ?: share.getStringExtra(Intent.EXTRA_TITLE)
            if (titleExtra.isNullOrBlank() && !displayName.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TITLE, displayName)
            }
        }
        val request = ExternalPlayback.fromIntent(forwarded)
            ?: throw fail(context, AYMR.strings.external_player_unsupported_link)
        val prepared = ExternalPlayback.prepare(
            request.copy(
                sourceUrl = stream.toString(),
                thumbnail = thumbnail,
                mime = mimeType ?: request.mime,
            ),
        ) ?: throw fail(context, AYMR.strings.url_player_error)
        return ExternalShareTarget.Anime(prepared.animeId, prepared.episodeId, prepared.positionMs)
    }

    /** Short text shown in the share loading/error dialog (URL or shared file name). */
    fun describe(share: Intent): String? {
        val text = share.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        firstUrl(text)?.let { return ExternalUrlRouter.normalize(it) ?: it }
        val stream = IntentCompat.getParcelableExtra(share, Intent.EXTRA_STREAM, Uri::class.java)
            ?: share.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        return share.getStringExtra(Intent.EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: stream?.lastPathSegment?.takeIf { it.isNotBlank() }
    }

    private fun firstUrl(text: String): String? =
        Regex("""https?://[^\s<>"']+""")
            .find(text)
            ?.value
            ?.trimEnd(')', '.', ',', ';', ']', '}')

    private fun fail(context: Context, messageRes: StringResource): ExternalShareException =
        ExternalShareException(context.stringResource(messageRes))
}
