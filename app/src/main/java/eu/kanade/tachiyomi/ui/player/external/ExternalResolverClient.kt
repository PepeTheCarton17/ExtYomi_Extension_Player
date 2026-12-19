package eu.kanade.tachiyomi.ui.player.external

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.util.AnimeExtensionInstallReceiver
import eu.kanade.tachiyomi.extension.anime.util.AnimeExtensionLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.extensionrepo.anime.interactor.CreateAnimeExtensionRepo
import mihon.domain.extensionrepo.anime.interactor.DeleteAnimeExtensionRepo
import org.json.JSONArray
import org.json.JSONObject
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** One video entry inside a resolver playlist or a mixed gallery post. */
data class ResolvedVideoItem(
    val url: String,
    val title: String?,
    val headers: Map<String, String>,
    val ext: String?,
    val audio: List<ExternalTrack> = emptyList(),
    val thumbnail: String? = null,
    val qualities: List<ExternalQuality> = emptyList(),
)

/** A playable URL, playlist or image gallery returned by the optional resolver extension. */
data class ResolvedMedia(
    val url: String?,
    val title: String?,
    val headers: Map<String, String>,
    val ext: String?,
    val audio: List<ExternalTrack> = emptyList(),
    val images: List<String> = emptyList(),
    val thumbnail: String? = null,
    val qualities: List<ExternalQuality> = emptyList(),
    /** Ordered video entries of a multi-video playlist response. */
    val items: List<ResolvedVideoItem> = emptyList(),
    /** Video entries attached to a gallery response (mixed image + video posts). */
    val videos: List<ResolvedVideoItem> = emptyList(),
) {
    val isGallery: Boolean get() = images.isNotEmpty()
}

/** Result of a download performed by the resolver extension into ExtYomi's output file. */
data class ExternalDownloadResult(val ext: String?)

class ResolverUnavailableException :
    IllegalStateException("La extensión de resolución no está instalada")

class ResolverTimeoutException :
    IllegalStateException("La extensión tardó demasiado en resolver el enlace")

class ResolverProtocolException(message: String) : IllegalStateException(message)

/**
 * Client for the optional GPL-3.0 `ExtYomi Resolver` extension. ExtYomi never runs yt-dlp itself:
 * it binds to the extension's small Messenger service and receives one media URL. Keeping this
 * behind a process boundary is what lets the base app stay Apache-2.0 and free of Python/FFmpeg.
 */
object ExternalResolverClient {

    const val PACKAGE = "com.pepethecarton17.extyomi.resolver"
    const val REPO_URL =
        "https://raw.githubusercontent.com/PepeTheCarton17/Module_Extension/main"
    private const val OLD_REPO_URL =
        "https://raw.githubusercontent.com/PepeTheCarton17/ExtYomi_Extension_Player-Preview/" +
            "main/resolver-repo"
    private const val ACTIVITY = "$PACKAGE.ResolverActivity"
    private const val ACTION = "$PACKAGE.RESOLVE"

    private const val MSG_RESOLVE = 1
    private const val MSG_RESULT = 2
    private const val MSG_DOWNLOAD = 3
    private const val MSG_CANCEL = 4
    private const val KEY_URL = "url"
    private const val KEY_JSON = "json"
    private const val KEY_FD = "fd"
    private const val KEY_REQUEST_ID = "request_id"
    private const val TIMEOUT_MS = 90_000L
    private const val DOWNLOAD_TIMEOUT_MS = 30 * 60 * 1000L

    /** Installed extension version, or null when the extension is absent or not visible. */
    fun installedVersion(context: Context): String? = runCatching {
        val manager = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            manager.getPackageInfo(PACKAGE, 0)
        }
        info.versionName
    }.getOrNull()

    fun isInstalled(context: Context): Boolean = installedVersion(context) != null

    /**
     * Adds the URL Module repo, replacing the old resolver-repo and refreshing the current repo
     * entry. A new module signature must replace any fingerprint restored from a backup, or the
     * extension manager would keep treating the newly signed module as untrusted.
     */
    suspend fun ensureExtensionRepo(context: Context) {
        // A resolver installed with the private installer is not a package, so the bound service
        // can never start. Remove that stale private copy and let the user install the package.
        if (!isInstalled(context)) {
            runCatching {
                AnimeExtensionLoader.uninstallPrivateExtension(context, PACKAGE)
                AnimeExtensionInstallReceiver.notifyRemoved(context, PACKAGE)
            }
        }
        val deleteRepo = Injekt.get<DeleteAnimeExtensionRepo>()
        val createRepo = Injekt.get<CreateAnimeExtensionRepo>()
        runCatching { deleteRepo.await(OLD_REPO_URL) }
        // Recreate the current repo entry as well so a restored backup/old fingerprint is
        // replaced by the fingerprint of the newly signed module.
        runCatching { deleteRepo.await(REPO_URL) }
        createRepo.await(REPO_URL)
        // Refresh the available list so opening Extensions right away shows URL Module even if
        // that screen model already existed before this repo was added/refreshed.
        runCatching { Injekt.get<AnimeExtensionManager>().findAvailableExtensions() }
    }

    /** Resolves [url] in the extension. The caller shows loading UI; this can take several seconds. */
    suspend fun resolve(context: Context, url: String): Result<ResolvedMedia> {
        if (!isInstalled(context)) return Result.failure(ResolverUnavailableException())
        val appContext = context.applicationContext
        return withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.Main.immediate) {
                bindAndResolve(appContext, url)
            }
        } ?: Result.failure(ResolverTimeoutException())
    }

    /**
     * Asks the extension to download [url] with its own yt-dlp/FFmpeg into [outputFile] (passed
     * as a file descriptor, so no public storage or external app is involved). No dialog is shown.
     */
    suspend fun download(context: Context, url: String, outputFile: File): ExternalDownloadResult? {
        if (!isInstalled(context)) return null
        val appContext = context.applicationContext
        return withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
            withContext(Dispatchers.Main.immediate) {
                bindAndDownload(appContext, url, outputFile)
            }
        }
    }

    /** Opens the extension's small maintenance screen (yt-dlp version, update, uninstall). */
    fun openModule(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent().setClassName(PACKAGE, ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    private suspend fun bindAndDownload(
        context: Context,
        url: String,
        outputFile: File,
    ): ExternalDownloadResult? {
        outputFile.parentFile?.mkdirs()
        val pfd = runCatching {
            ParcelFileDescriptor.open(
                outputFile,
                ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_WRITE_ONLY or
                    ParcelFileDescriptor.MODE_TRUNCATE,
            )
        }.getOrNull() ?: return null
        return suspendCancellableCoroutine { continuation ->
            val finished = AtomicBoolean(false)
            lateinit var connection: ServiceConnection

            fun finish(result: ExternalDownloadResult?) {
                if (!finished.compareAndSet(false, true)) return
                runCatching { context.unbindService(connection) }
                runCatching { pfd.close() }
                if (continuation.isActive) continuation.resume(result)
            }

            val reply = Messenger(
                Handler(Looper.getMainLooper()) { message ->
                    if (message.what == MSG_RESULT) {
                        val json = runCatching {
                            JSONObject(message.data?.getString(KEY_JSON).orEmpty())
                        }.getOrNull()
                        if (json?.optString("status") == "ok") {
                            finish(
                                ExternalDownloadResult(
                                    ext = json.optString("ext").takeIf { it.isNotBlank() },
                                ),
                            )
                        } else {
                            finish(null)
                        }
                    }
                    true
                },
            )

            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    if (service == null) {
                        finish(null)
                        return
                    }
                    val request = Message.obtain(null, MSG_DOWNLOAD).apply {
                        data = Bundle().apply {
                            putString(KEY_URL, url)
                            putParcelable(KEY_FD, pfd)
                        }
                        replyTo = reply
                    }
                    runCatching { Messenger(service).send(request) }
                        .onFailure { finish(null) }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    finish(null)
                }

                override fun onBindingDied(name: ComponentName?) {
                    finish(null)
                }
            }

            val bound = runCatching {
                context.bindService(
                    Intent(ACTION).setPackage(PACKAGE),
                    connection,
                    Context.BIND_AUTO_CREATE,
                )
            }.getOrDefault(false)
            if (!bound) finish(null)

            continuation.invokeOnCancellation {
                if (finished.compareAndSet(false, true)) {
                    runCatching { context.unbindService(connection) }
                    runCatching { pfd.close() }
                }
            }
        }
    }

    private suspend fun bindAndResolve(context: Context, url: String): Result<ResolvedMedia> {
        return suspendCancellableCoroutine { continuation ->
            val requestId = UUID.randomUUID().toString()
            val finished = AtomicBoolean(false)
            lateinit var connection: ServiceConnection
            var serviceMessenger: Messenger? = null

            fun finish(result: Result<ResolvedMedia>) {
                if (!finished.compareAndSet(false, true)) return
                runCatching { context.unbindService(connection) }
                if (continuation.isActive) continuation.resume(result)
            }

            fun sendCancel() {
                val messenger = serviceMessenger ?: return
                val cancel = Message.obtain(null, MSG_CANCEL).apply {
                    data = Bundle().apply { putString(KEY_REQUEST_ID, requestId) }
                }
                runCatching { messenger.send(cancel) }
            }

            val reply = Messenger(
                Handler(Looper.getMainLooper()) { message ->
                    if (message.what == MSG_RESULT) {
                        finish(parse(message.data?.getString(KEY_JSON)))
                    }
                    true
                },
            )

            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    if (finished.get()) return
                    if (service == null) {
                        finish(Result.failure(ResolverUnavailableException()))
                        return
                    }
                    val messenger = Messenger(service)
                    serviceMessenger = messenger
                    val request = Message.obtain(null, MSG_RESOLVE).apply {
                        data = Bundle().apply {
                            putString(KEY_URL, url)
                            putString(KEY_REQUEST_ID, requestId)
                        }
                        replyTo = reply
                    }
                    runCatching { messenger.send(request) }
                        .onFailure { finish(Result.failure(it)) }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    finish(Result.failure(ResolverUnavailableException()))
                }

                override fun onBindingDied(name: ComponentName?) {
                    finish(Result.failure(ResolverUnavailableException()))
                }
            }

            val intent = Intent(ACTION).setPackage(PACKAGE)
            val bound = runCatching {
                context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            }.getOrElse {
                finish(Result.failure(it))
                false
            }
            if (!bound) {
                finish(Result.failure(ResolverUnavailableException()))
                return@suspendCancellableCoroutine
            }

            continuation.invokeOnCancellation {
                if (finished.compareAndSet(false, true)) {
                    sendCancel()
                    runCatching { context.unbindService(connection) }
                }
            }
        }
    }

    private fun parse(raw: String?): Result<ResolvedMedia> {
        if (raw.isNullOrBlank()) {
            return Result.failure(ResolverProtocolException("El módulo devolvió una respuesta vacía"))
        }
        return runCatching {
            val json = JSONObject(raw)
            if (json.optString("status") != "ok") {
                throw ResolverProtocolException(
                    json.optString("message").ifBlank { "No se pudo resolver el enlace" },
                )
            }
            val qualities = parseQualities(json)
            val mediaUrl = json.optString("url").takeIf { it.isNotBlank() }
                ?: qualities.firstOrNull()?.url
            val images = json.optJSONArray("images")?.let { array ->
                buildList {
                    for (index in 0 until array.length()) {
                        val imageUrl = array.optString(index)
                        if (imageUrl.isNotBlank()) add(imageUrl)
                    }
                }
            } ?: emptyList()
            val items = parseVideoItems(json.optJSONArray("items"))
            val videos = parseVideoItems(json.optJSONArray("videos"))
            if (mediaUrl == null && images.isEmpty() && items.isEmpty() && videos.isEmpty()) {
                throw ResolverProtocolException("El módulo no devolvió una URL reproducible")
            }
            val headers = parseHeaderMap(json.optJSONObject("headers"))
            val audio = parseAudioTracks(json.optJSONArray("audio"))
            ResolvedMedia(
                url = mediaUrl,
                title = json.optString("title").takeIf { it.isNotBlank() },
                headers = headers,
                ext = json.optString("ext").takeIf { it.isNotBlank() },
                audio = audio,
                images = images,
                thumbnail = json.optString("thumbnail").takeIf { it.isNotBlank() },
                qualities = qualities,
                items = items,
                videos = videos,
            )
        }
    }

    private fun parseVideoItems(array: JSONArray?): List<ResolvedVideoItem> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                parseVideoItem(item)?.let { video -> add(video) }
            }
        }
    }

    private fun parseVideoItem(item: JSONObject): ResolvedVideoItem? {
        val qualities = parseQualities(item)
        val videoUrl = item.optString("url").takeIf { it.isNotBlank() }
            ?: qualities.firstOrNull()?.url
            ?: return null
        return ResolvedVideoItem(
            url = videoUrl,
            title = item.optString("title").takeIf { it.isNotBlank() },
            headers = parseHeaderMap(item.optJSONObject("headers")),
            ext = item.optString("ext").takeIf { it.isNotBlank() },
            audio = parseAudioTracks(item.optJSONArray("audio")),
            thumbnail = item.optString("thumbnail").takeIf { it.isNotBlank() },
            qualities = qualities,
        )
    }

    private fun parseQualities(parent: JSONObject): List<ExternalQuality> {
        val array = parent.optJSONArray("qualities") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val qualityUrl = item.optString("url")
                if (qualityUrl.isBlank()) continue
                val height = item.optInt("height", 0).takeIf { it > 0 }
                val audioOnly = item.optBoolean("audio_only", false) ||
                    item.optBoolean("audioOnly", false)
                val label = item.optString("label").takeIf { it.isNotBlank() }
                    ?: height?.let { "${it}p" }
                    ?: if (audioOnly) "ONLY AUDIO:" else "Video"
                add(
                    ExternalQuality(
                        label = label,
                        url = qualityUrl,
                        headers = parseHeaderMap(item.optJSONObject("headers"))
                            .map { ExternalHeader(it.key, it.value) },
                        audio = parseAudioTracks(item.optJSONArray("audio")),
                        audioOnly = audioOnly,
                        preferred = item.optBoolean("preferred", false),
                        height = height,
                        ext = item.optString("ext").takeIf { it.isNotBlank() },
                    ),
                )
            }
        }
    }

    private fun parseHeaderMap(objectHeaders: JSONObject?): Map<String, String> {
        if (objectHeaders == null) return emptyMap()
        return buildMap {
            objectHeaders.keys().forEach { key ->
                val value = objectHeaders.optString(key)
                if (value.isNotBlank()) put(key, value)
            }
        }
    }

    private fun parseAudioTracks(array: JSONArray?): List<ExternalTrack> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val audioUrl = item.optString("url")
                if (audioUrl.isNotBlank()) {
                    add(ExternalTrack(audioUrl, item.optString("lang")))
                }
            }
        }
    }
}
