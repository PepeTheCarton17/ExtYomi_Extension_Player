package com.pepethecarton17.extyomi.resolver

import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * Bound service behind ExtYomi's generic URL resolver. yt-dlp handles video pages and gallery-dl
 * covers image/audio galleries; a redirect/OpenGraph fallback handles share links that those
 * extractors reject. The service never contains site names or per-site rules.
 */
class ResolverService : Service() {

    private val worker = Executors.newSingleThreadExecutor()
    private val replyHandler = Handler(Looper.getMainLooper()) { message ->
        // Capture replyTo before the Looper recycles this Message; reading it inside the
        // worker would see null and the client would wait until its timeout.
        val replyTo = message.replyTo
        val url = message.data?.getString(KEY_URL).orEmpty()
        when (message.what) {
            MSG_RESOLVE -> {
                if (url.isBlank()) {
                    reply(replyTo, error("URL vacía"))
                } else {
                    worker.execute { resolve(replyTo, url) }
                }
            }
            MSG_DOWNLOAD -> {
                if (url.isBlank()) {
                    reply(replyTo, error("URL vacía"))
                } else {
                    val fd = message.data?.parcelableFileDescriptor(KEY_FD)
                    worker.execute { download(replyTo, url, fd) }
                }
            }
        }
        true
    }
    private val messenger = Messenger(replyHandler)

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    /**
     * Downloads [url] with the module's own yt-dlp/FFmpeg and copies the finished file into the
     * file descriptor supplied by ExtYomi, so no external downloader app is needed. If an older
     * client did not send a descriptor, the previous YTDLnis headless handoff is kept as fallback.
     */
    private fun download(replyTo: Messenger?, url: String, pfd: ParcelFileDescriptor?) {
        if (pfd == null) {
            handoffToYtdlnis(replyTo, url)
            return
        }
        val workDir = File(cacheDir, "download-${System.currentTimeMillis()}").apply { mkdirs() }
        val cookieFile = File(workDir, "cookies.txt")
        try {
            YoutubeDL.getInstance().init(applicationContext)
            YtDlpMaintenance.ensureFresh(applicationContext)
            val request = YoutubeDLRequest(url)
            request.addOption("-f", "bv*+ba/b")
            request.addOption("-S", "res:720")
            request.addOption("--merge-output-format", "mp4")
            request.addOption("--no-playlist")
            request.addOption("--no-warnings")
            request.addOption("--cookies", cookieFile.absolutePath)
            request.addOption("-o", File(workDir, "video.%(ext)s").absolutePath)
            YoutubeDL.getInstance().execute(request, "extyomi-dl-${System.nanoTime()}")
            val media = workDir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("video.") && !it.name.endsWith(".part") }
                ?.maxByOrNull { it.length() }
            if (media == null || media.length() <= 0L) {
                reply(replyTo, error("No se pudo descargar el video"))
                return
            }
            FileInputStream(media).use { input ->
                FileOutputStream(pfd.fileDescriptor).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            val extension = media.extension.lowercase().takeIf { it.isNotBlank() } ?: "mp4"
            reply(
                replyTo,
                JSONObject().apply {
                    put("status", "ok")
                    put("ext", extension)
                },
            )
        } catch (e: Throwable) {
            Log.e(TAG, "download failed", e)
            reply(replyTo, error(errorMessage(e)))
        } finally {
            runCatching { pfd.close() }
            runCatching { workDir.deleteRecursively() }
        }
    }

    /**
     * Legacy handoff: sends the URL to YTDLnis' share activity with its background/quick-download
     * extras. Kept only for clients that still call MSG_DOWNLOAD without an output descriptor.
     */
    private fun handoffToYtdlnis(replyTo: Messenger?, url: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, url)
                putExtra("BACKGROUND", true)
                putExtra("quick_download", true)
                putExtra("TYPE", "video")
                setClassName(YTDLNIS_PACKAGE, YTDLNIS_SHARE_ACTIVITY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            reply(replyTo, JSONObject().put("status", "ok"))
        } catch (e: Throwable) {
            Log.e(TAG, "download handoff failed", e)
            reply(replyTo, error("No se pudo abrir YTDLnis"))
        }
    }

    private fun resolve(replyTo: Messenger?, url: String) {
        val cookieFile = File(cacheDir, "resolve-cookies.txt")
        try {
            YoutubeDL.getInstance().init(applicationContext)
            YtDlpMaintenance.ensureFresh(applicationContext)
            runCatching { cookieFile.delete() }
            var ytdlpError: String? = null
            val ytdlpResponse = runCatching {
                resolveWithYtDlp(url, cookieFile)
            }.getOrElse { e ->
                Log.e(TAG, "yt-dlp resolve failed", e)
                ytdlpError = errorMessage(e)
                null
            }
            if (ytdlpResponse != null) {
                val (json, audioOnly) = ytdlpResponse
                if (audioOnly) {
                    // A slideshow/photo post can make yt-dlp return only its music track. If
                    // gallery-dl finds the pictures, prefer the gallery with the audio attached.
                    val gallery = runCatching {
                        GalleryDlRunner.extract(applicationContext, url, cookieFile)
                    }.getOrNull()
                    if (gallery != null && gallery.images.isNotEmpty()) {
                        reply(replyTo, galleryJson(gallery))
                        return
                    }
                }
                reply(replyTo, json)
                return
            }
            // 1. gallery-dl on the original link.
            val gallery = runCatching {
                GalleryDlRunner.extract(applicationContext, url, cookieFile)
            }.onFailure { Log.e(TAG, "gallery-dl resolve failed", it) }.getOrNull()
            if (gallery != null) {
                reply(replyTo, galleryJson(gallery))
                return
            }
            // 2. Share/short links (e.g. /share/...) often redirect to the canonical post URL
            // that gallery-dl understands. Follow redirects and retry gallery-dl there.
            val page = fetchPage(url, CRAWLER_UA) ?: fetchPage(url, BROWSER_UA)
            if (page != null && page.finalUrl != url) {
                val redirected = runCatching {
                    GalleryDlRunner.extract(applicationContext, page.finalUrl, cookieFile)
                }.getOrNull()
                if (redirected != null) {
                    reply(replyTo, galleryJson(redirected))
                    return
                }
            }
            // 3. Posts mixing image carousel entries with other media: yt-dlp can list the
            // entries with --ignore-no-formats-error even when the standard call fails. Entries
            // without any playable format are photos; their thumbnails are the full images.
            val playlistGallery = runCatching {
                ytDlpPlaylistImages(url, cookieFile)
            }.onFailure { Log.e(TAG, "yt-dlp playlist image fallback failed", it) }.getOrNull()
            if (playlistGallery != null) {
                reply(replyTo, galleryJson(playlistGallery))
                return
            }
            // 4. Generic OpenGraph metadata: single-image posts whose extractor only exposes
            // og:image/og:title on the final page.
            if (page != null) {
                val openGraph = openGraphMedia(page.html, page.finalUrl)
                if (openGraph != null) {
                    reply(replyTo, openGraph)
                    return
                }
            }
            reply(replyTo, error(ytdlpError ?: "Error de resolución"))
        } catch (e: Throwable) {
            Log.e(TAG, "resolve failed", e)
            reply(replyTo, error(errorMessage(e)))
        } finally {
            runCatching { cookieFile.delete() }
        }
    }

    private fun errorMessage(e: Throwable): String = e.message
        ?.lineSequence()
        ?.filterNot { it.startsWith("WARNING: ffmpeg-location", ignoreCase = true) }
        ?.joinToString("\n")
        ?.trim()
        .orEmpty()
        .ifBlank { "Error de resolución" }

    private fun resolveWithYtDlp(url: String, cookieFile: File): Pair<JSONObject, Boolean> {
        val request = YoutubeDLRequest(url)
        // Same format selection as YTDLnis' in-app player: prefer HLS at up to 720p. On sites
        // such as Facebook/Instagram yt-dlp returns a video-only + audio-only pair; the app
        // adds the second URL as an external audio track. The progressive MP4s on Meta's CDN
        // answer HTTP 500, so they must not be selected as the only stream.
        request.addOption("-S", "res:720,+proto:m3u8")
        request.addOption("--cookies", cookieFile.absolutePath)
        request.addOption("--no-playlist")
        request.addOption("--quiet")
        request.addOption("--no-warnings")
        val info = YoutubeDL.getInstance().getInfo(request)
        val requestedFormats = info.requestedFormats.orEmpty().filter { !it.url.isNullOrBlank() }
        val selectedVideo = requestedFormats.firstOrNull {
            !it.vcodec.isNullOrBlank() && it.vcodec != "none"
        } ?: requestedFormats.firstOrNull()
        val selectedAudio = requestedFormats.firstOrNull {
            (it.vcodec.isNullOrBlank() || it.vcodec == "none") &&
                !it.acodec.isNullOrBlank() &&
                it.acodec != "none"
        } ?: requestedFormats.drop(1).firstOrNull {
            it.vcodec.isNullOrBlank() || it.vcodec == "none"
        }
        val combined = info.formats.orEmpty().lastOrNull {
            !it.url.isNullOrBlank() && it.vcodec != "none" && it.acodec != "none"
        }
        val mediaUrl = selectedVideo?.url?.takeIf { it.isNotBlank() }
            ?: info.url?.takeIf { it.isNotBlank() }
            ?: combined?.url
            ?: info.formats.orEmpty().lastOrNull { !it.url.isNullOrBlank() }?.url
        if (mediaUrl.isNullOrBlank()) {
            throw IllegalStateException("yt-dlp no devolvió una URL reproducible")
        }
        val headers = LinkedHashMap<String, String>()
        (selectedVideo?.httpHeaders?.takeIf { it.isNotEmpty() } ?: info.httpHeaders)
            ?.forEach { (key, value) -> headers[key] = value }
        cookieHeaderFor(cookieFile, mediaUrl)?.let { cookie ->
            if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                headers["Cookie"] = cookie
            }
        }
        val videoIsSilent = selectedVideo?.acodec.isNullOrBlank() || selectedVideo?.acodec == "none"
        val audioUrl = selectedAudio?.url?.takeIf {
            videoIsSilent && it.isNotBlank() && it != mediaUrl
        }
        val audioOnly = selectedVideo?.vcodec == "none"
        val thumbnail = info.thumbnail?.takeIf { it.isNotBlank() }
            ?: info.thumbnails?.lastOrNull { !it.url.isNullOrBlank() }?.url
        val json = JSONObject().apply {
            put("status", "ok")
            put("url", mediaUrl)
            put("title", info.title ?: info.fulltitle ?: "")
            put("ext", selectedVideo?.ext ?: info.ext ?: "")
            put("duration", info.duration)
            if (headers.isNotEmpty()) {
                put("headers", JSONObject(headers as Map<*, *>))
            }
            if (!thumbnail.isNullOrBlank()) {
                put("thumbnail", thumbnail)
            }
            if (audioUrl != null) {
                put("audio", audioArray(listOf(audioUrl)))
            }
        }
        return json to audioOnly
    }

    /**
     * Response for gallery-dl results. Image galleries carry a list of images plus optional audio
     * tracks; video-only/audio-only results keep the normal single-URL video protocol.
     */
    private fun galleryJson(gallery: GalleryDlRunner.GalleryMedia): JSONObject {
        val title = gallery.title.orEmpty()
        if (gallery.images.isNotEmpty()) {
            return JSONObject().apply {
                put("status", "ok")
                put("type", "gallery")
                put("title", title)
                put("images", JSONArray(gallery.images))
                put("thumbnail", gallery.images.first())
                if (gallery.audio.isNotEmpty()) {
                    put("audio", audioArray(gallery.audio))
                }
            }
        }
        if (gallery.videos.isNotEmpty()) {
            return JSONObject().apply {
                put("status", "ok")
                put("url", gallery.videos.first())
                put("title", title)
                put("ext", gallery.ext ?: "mp4")
            }
        }
        val audioUrl = gallery.audio.first()
        val extension = runCatching {
            URI(audioUrl).path.substringAfterLast('.', "").lowercase()
        }.getOrDefault("").takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
        return JSONObject().apply {
            put("status", "ok")
            put("url", audioUrl)
            put("title", title)
            put("ext", extension ?: "mp3")
        }
    }

    private fun audioArray(audio: List<String>): JSONArray = JSONArray().apply {
        audio.forEach { url ->
            put(
                JSONObject().apply {
                    put("url", url)
                    put("lang", "Audio")
                },
            )
        }
    }

    private data class Page(val finalUrl: String, val html: String)

    /** GETs [url], following up to five HTTP redirects, and returns the final URL and HTML. */
    private fun fetchPage(url: String, userAgent: String): Page? {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val conn = try {
                (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", userAgent)
                    setRequestProperty(
                        "Accept",
                        "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    )
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                    setRequestProperty("Accept-Encoding", "gzip")
                }
            } catch (e: Throwable) {
                Log.d(TAG, "page fetch could not open $current", e)
                return null
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: return null
                    current = URL(URL(current), location).toString()
                    return@repeat
                }
                if (code !in 200..299) return null
                val encoding = conn.contentEncoding.orEmpty().lowercase()
                val stream = if (encoding.contains("gzip")) {
                    GZIPInputStream(conn.inputStream)
                } else {
                    conn.inputStream
                }
                val body = stream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                    val sb = StringBuilder()
                    val buffer = CharArray(8192)
                    while (sb.length < MAX_HTML_CHARS) {
                        val read = reader.read(buffer)
                        if (read <= 0) break
                        sb.append(buffer, 0, minOf(read, MAX_HTML_CHARS - sb.length))
                    }
                    sb.toString()
                }
                return Page(current, body)
            } catch (e: Throwable) {
                Log.d(TAG, "page fetch failed for $current", e)
                return null
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun openGraphMedia(html: String, baseUrl: String): JSONObject? {
        val meta = mutableMapOf<String, String>()
        val tagRegex = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
        val attrRegex = Regex("""([a-zA-Z_:][\w:.-]*)\s*=\s*["']([^"']*)["']""")
        for (match in tagRegex.findAll(html)) {
            val attrs = attrRegex.findAll(match.value).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            val key = (attrs["property"] ?: attrs["name"])?.lowercase() ?: continue
            val content = attrs["content"] ?: continue
            if (key !in meta) meta[key] = content
        }
        val image = listOf("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src")
            .firstNotNullOfOrNull { key ->
                meta[key]?.takeIf { it.isNotBlank() }?.let { decodeHtmlEntities(it) }
            }
            ?.let { absoluteUrl(baseUrl, it) }
            ?: return null
        val title = listOf("og:title", "twitter:title")
            .firstNotNullOfOrNull { key -> meta[key]?.takeIf { it.isNotBlank() } }
            ?.let { decodeHtmlEntities(it) }
            ?: Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)?.trim()?.let { decodeHtmlEntities(it) }
        return galleryJson(
            GalleryDlRunner.GalleryMedia(
                title = title?.trim()?.takeIf { it.isNotBlank() },
                images = listOf(image),
                videos = emptyList(),
                audio = emptyList(),
                ext = null,
            ),
        )
    }

    private fun absoluteUrl(baseUrl: String, raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return runCatching {
            if (trimmed.startsWith("//")) {
                URI(baseUrl).scheme + ":" + trimmed
            } else {
                URL(URL(baseUrl), trimmed).toString()
            }
        }.getOrNull()
    }

    private fun decodeHtmlEntities(value: String): String = value
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    /**
     * Runs yt-dlp's JSON extraction with --ignore-no-formats-error. Playlists that mix photo
     * entries (no formats, only thumbnails) with videos fail the normal extractor call, but this
     * mode lists every entry; entries without playable formats are returned as gallery images.
     */
    private fun ytDlpPlaylistImages(
        url: String,
        cookieFile: File,
    ): GalleryDlRunner.GalleryMedia? {
        val args = mutableListOf(
            "-J",
            "--ignore-no-formats-error",
            "--skip-download",
            "--no-warnings",
            "--cookies",
            cookieFile.absolutePath,
            url,
        )
        val result = PythonZipRunner.run(
            applicationContext,
            PythonZipRunner.ytDlpZip(applicationContext),
            args,
            PLAYLIST_TIMEOUT_SECONDS,
        ) ?: return null
        if (result.stdout.isBlank()) return null
        val root = runCatching { JSONObject(result.stdout.trim()) }.getOrNull() ?: return null
        val images = mutableListOf<String>()
        val audio = mutableListOf<String>()
        fun visit(entry: JSONObject) {
            val entries = entry.optJSONArray("entries")
            if (entries != null) {
                for (index in 0 until entries.length()) {
                    entries.optJSONObject(index)?.let(::visit)
                }
                return
            }
            val formats = entry.optJSONArray("formats")
            val hasFormats = formats != null && formats.length() > 0
            if (hasFormats || entry.optString("url").isNotBlank()) {
                // Mixed carousels (photos + videos with sound): keep the video's audio-only track
                // so the gallery reader can play it while showing the images.
                if (formats != null) {
                    var bestAudio: String? = null
                    var bestScore = -1
                    for (index in 0 until formats.length()) {
                        val format = formats.optJSONObject(index) ?: continue
                        val url = format.optString("url")
                        val acodec = format.optString("acodec")
                        val vcodec = format.optString("vcodec")
                        if (
                            url.startsWith("http") &&
                            acodec.isNotBlank() &&
                            acodec != "none" &&
                            (vcodec.isBlank() || vcodec == "none")
                        ) {
                            val score = format.optInt("abr") + format.optInt("tbr")
                            if (score >= bestScore) {
                                bestScore = score
                                bestAudio = url
                            }
                        }
                    }
                    bestAudio?.let { audio += it }
                }
                return
            }
            val imageUrl = pickImageFromEntry(entry) ?: return
            images += imageUrl
        }
        visit(root)
        if (images.isEmpty()) return null
        val title = root.optString("title").takeIf { it.isNotBlank() }
            ?: root.optJSONArray("entries")?.optJSONObject(0)?.optString("description")
                ?.takeIf { it.isNotBlank() }
        return GalleryDlRunner.GalleryMedia(
            title = title,
            images = images.distinct(),
            videos = emptyList(),
            audio = audio.distinct(),
            ext = null,
        )
    }

    private fun pickImageFromEntry(entry: JSONObject): String? {
        entry.optString("thumbnail").takeIf { it.startsWith("http") }?.let { return it }
        val thumbnails = entry.optJSONArray("thumbnails") ?: return null
        var best: String? = null
        var bestScore = -1
        for (index in 0 until thumbnails.length()) {
            val thumb = thumbnails.optJSONObject(index) ?: continue
            val url = thumb.optString("url").takeIf { it.startsWith("http") } ?: continue
            val width = thumb.optInt("width")
            val height = thumb.optInt("height")
            val score = (width * height).coerceAtLeast(index)
            if (score >= bestScore) {
                bestScore = score
                best = url
            }
        }
        return best
    }

    /**
     * Builds the Cookie header for [targetUrl] from yt-dlp's Netscape cookie jar. Some CDNs
     * (TikTok) bind the extracted media URL to the extractor session; without those cookies the
     * player gets HTTP 403 even though the URL was just extracted.
     */
    private fun cookieHeaderFor(cookieFile: File, targetUrl: String): String? {
        if (!cookieFile.isFile) return null
        val uri = runCatching { URI(targetUrl) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path?.takeIf { it.isNotEmpty() } ?: "/"
        val secureUrl = uri.scheme.equals("https", ignoreCase = true)
        val now = System.currentTimeMillis() / 1000
        val cookies = mutableListOf<String>()
        cookieFile.forEachLine { raw ->
            var line = raw
            if (line.startsWith("#HttpOnly_")) {
                line = line.removePrefix("#HttpOnly_")
            } else if (line.isBlank() || line.startsWith("#")) {
                return@forEachLine
            }
            val parts = line.split('\t')
            if (parts.size < 7) return@forEachLine
            val domain = parts[0].trim().trimStart('.').lowercase()
            if (domain.isEmpty()) return@forEachLine
            val includeSubdomains = parts[1].equals("TRUE", ignoreCase = true)
            val cookiePath = parts[2].ifEmpty { "/" }
            val secure = parts[3].equals("TRUE", ignoreCase = true)
            val expires = parts[4].toLongOrNull() ?: 0L
            if (expires > 0 && expires < now) return@forEachLine
            if (secure && !secureUrl) return@forEachLine
            val hostMatches = host == domain || (includeSubdomains && host.endsWith(".$domain"))
            if (!hostMatches) return@forEachLine
            val pathMatches = cookiePath == "/" ||
                path == cookiePath ||
                path.startsWith(cookiePath.trimEnd('/') + "/")
            if (!pathMatches) return@forEachLine
            val name = parts[5]
            val value = parts[6]
            if (name.isNotBlank()) cookies += "$name=$value"
        }
        return cookies.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private fun Bundle.parcelableFileDescriptor(key: String): ParcelFileDescriptor? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelable(key, ParcelFileDescriptor::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelable(key)
        }

    private fun error(message: String): JSONObject = JSONObject().apply {
        put("status", "error")
        put("message", message)
    }

    private fun reply(replyTo: Messenger?, json: JSONObject) {
        if (replyTo == null) {
            Log.w(TAG, "reply dropped: no messenger")
            return
        }
        val payload = json.toString()
        val message = Message.obtain(null, MSG_RESULT).apply {
            data = Bundle().apply { putString(KEY_JSON, payload) }
        }
        runCatching { replyTo.send(message) }
            .onFailure { Log.e(TAG, "reply send failed", it) }
        Log.d(TAG, "reply sent: ${payload.length} bytes")
    }

    companion object {
        const val ACTION = "com.pepethecarton17.extyomi.resolver.RESOLVE"
        const val MSG_RESOLVE = 1
        const val MSG_RESULT = 2
        const val MSG_DOWNLOAD = 3
        const val KEY_URL = "url"
        const val KEY_JSON = "json"
        private const val KEY_FD = "fd"
        private const val YTDLNIS_PACKAGE = "com.deniscerri.ytdl"
        private const val YTDLNIS_SHARE_ACTIVITY = "$YTDLNIS_PACKAGE.receiver.ShareActivity"
        private const val TAG = "ExtYomiResolver"
        private const val MAX_REDIRECTS = 5
        private const val MAX_HTML_CHARS = 600_000
        private const val PLAYLIST_TIMEOUT_SECONDS = 90L
        private const val CRAWLER_UA = "facebookexternalhit/1.1"
        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
