package eu.kanade.tachiyomi.ui.player.external

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import eu.kanade.tachiyomi.source.manga.ExternalImageSource
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.items.chapter.interactor.GetChapterByUrlAndMangaId
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.chapter.repository.ChapterRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.FileInputStream

data class PreparedExternalImage(
    val mangaId: Long,
    val chapterId: Long,
)

/**
 * Turns an image URL into a hidden one-page manga chapter so the normal reader handles zoom,
 * history, sharing and downloads. The entry is reused when the same URL is opened again.
 */
object ExternalImagePlayback {

    private val app: Application by lazy { Injekt.get() }
    private val getMangaByUrlAndSourceId: GetMangaByUrlAndSourceId by lazy { Injekt.get() }
    private val mangaRepository: MangaRepository by lazy { Injekt.get() }
    private val getChapterByUrlAndMangaId: GetChapterByUrlAndMangaId by lazy { Injekt.get() }
    private val chapterRepository: ChapterRepository by lazy { Injekt.get() }
    private val galleryStore: ExternalGalleryStore by lazy { Injekt.get() }

    /**
     * Copies an image shared from the gallery (a temporary content:// grant) into app storage
     * using the descriptor opened by the share receiver while the grant was still valid, then
     * opens it like any other external image. The local file is also used as the entry cover.
     */
    suspend fun prepareShared(
        context: Context,
        uri: Uri,
        title: String? = null,
        mimeType: String? = null,
        fileDescriptor: ParcelFileDescriptor? = null,
    ): PreparedExternalImage? {
        val mime = mimeType?.takeIf { it.isNotBlank() && it.contains('/') }
            ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "image/*"
        if (!mime.startsWith("image/")) return null
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?: uri.lastPathSegment?.substringAfterLast('.', "")?.takeIf { it.length in 2..5 }
            ?: "jpg"
        val directory = File(context.filesDir, "shared_images").apply { mkdirs() }
        val file = File(directory, "shared_${System.currentTimeMillis()}.$extension")
        val copied = withContext(Dispatchers.IO) {
            runCatching {
                val input = if (fileDescriptor != null) {
                    FileInputStream(fileDescriptor.fileDescriptor)
                } else {
                    context.contentResolver.openInputStream(uri) ?: return@runCatching false
                }
                input.use { stream ->
                    file.outputStream().use { output -> stream.copyTo(output) }
                }
                true
            }.getOrDefault(false)
        }
        if (!copied) return null
        val fileUri = file.toUri().toString()
        return prepareEntry(fileUri, title?.takeIf { it.isNotBlank() } ?: file.name, fileUri)
    }

    suspend fun prepare(url: String, title: String? = null): PreparedExternalImage? {
        val normalized = ExternalUrlRouter.normalize(url) ?: return null
        if (ExternalUrlRouter.kind(normalized) != ExternalUrlKind.IMAGE) return null
        val fallbackTitle = normalized.substringAfterLast('/').substringBefore('?').ifBlank { "Imagen" }
        return prepareEntry(normalized, title?.takeIf { it.isNotBlank() } ?: fallbackTitle)
    }

    /**
     * Creates the hidden manga/chapter for a resolved image gallery, storing its images and
     * optional music track for [ExternalImageSource] and the reader audio control.
     */
    suspend fun prepareGallery(
        url: String,
        title: String? = null,
        images: List<String>,
        audio: List<ExternalTrack> = emptyList(),
    ): PreparedExternalImage? {
        if (images.isEmpty()) return null
        val normalized = ExternalUrlRouter.normalize(url) ?: return null
        val fallbackTitle = title?.takeIf { it.isNotBlank() }
            ?: normalized.substringAfterLast('/').substringBefore('?').ifBlank { "Galería" }
        val now = System.currentTimeMillis()
        galleryStore.put(
            ExternalGalleryInfo(
                url = normalized,
                title = fallbackTitle,
                images = images,
                audio = audio,
                updatedAt = now,
            ),
        )
        return prepareEntry(normalized, fallbackTitle, images.firstOrNull())
    }

    private suspend fun prepareEntry(
        normalized: String,
        entryTitle: String,
        thumbnailUrl: String? = null,
    ): PreparedExternalImage? {
        val now = System.currentTimeMillis()
        val cover = thumbnailUrl?.takeIf {
            val lower = it.lowercase()
            lower.startsWith("http://") ||
                lower.startsWith("https://") ||
                lower.startsWith("file://") ||
                lower.startsWith("content://")
        }
        val defaultCover = "android.resource://${app.packageName}/mipmap/ic_default_source"
        return try {
            val existingManga = getMangaByUrlAndSourceId.await(normalized, ExternalImageSource.ID)
            val manga = existingManga ?: run {
                val created = Manga.create().copy(
                    source = ExternalImageSource.ID,
                    url = normalized,
                    title = entryTitle,
                    favorite = false,
                    dateAdded = now,
                    lastUpdate = now,
                    status = SManga.UNKNOWN.toLong(),
                    thumbnailUrl = cover ?: defaultCover,
                    initialized = true,
                    lastModifiedAt = now,
                    version = 1,
                )
                val id = mangaRepository.insertManga(created)
                    ?: getMangaByUrlAndSourceId.await(normalized, ExternalImageSource.ID)?.id
                    ?: return null
                created.copy(id = id)
            }
            if (existingManga != null && cover != null && existingManga.thumbnailUrl != cover) {
                mangaRepository.updateManga(MangaUpdate(id = existingManga.id, thumbnailUrl = cover))
            }

            val chapter = getChapterByUrlAndMangaId.await(normalized, manga.id)
                ?: run {
                    val inserted = chapterRepository.addAllChapters(
                        listOf(
                            Chapter.create().copy(
                                mangaId = manga.id,
                                url = normalized,
                                name = entryTitle,
                                dateFetch = now,
                                dateUpload = now,
                                chapterNumber = 1.0,
                                sourceOrder = 1,
                                lastModifiedAt = now,
                                version = 1,
                            ),
                        ),
                    ).firstOrNull()
                    inserted
                        ?: getChapterByUrlAndMangaId.await(normalized, manga.id)
                        ?: return null
                }

            PreparedExternalImage(manga.id, chapter.id)
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "External image: could not create manga entry" }
            null
        }
    }
}
