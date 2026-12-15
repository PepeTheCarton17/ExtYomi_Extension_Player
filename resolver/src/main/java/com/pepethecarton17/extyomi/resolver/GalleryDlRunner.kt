package com.pepethecarton17.extyomi.resolver

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs the bundled gallery-dl zipapp with the Python runtime already shipped by youtubedl-android.
 * gallery-dl covers image/audio galleries (posts with several pictures and their music) that
 * yt-dlp does not extract; it is a generic extractor backend, there are no per-site rules here.
 */
object GalleryDlRunner {

    private const val TAG = "ExtYomiResolver"
    private const val ASSET_NAME = "gallery_dl.pyz"
    private const val MAX_HOPS = 3
    private const val TIMEOUT_SECONDS = 60L

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp", "heic", "heif")
    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "weba")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "m4v", "ts", "3gp")

    data class GalleryMedia(
        val title: String?,
        val images: List<String>,
        val videos: List<String>,
        val audio: List<String>,
        val ext: String?,
    )

    /**
     * Returns the gallery found for [url], following gallery-dl's redirect/queue messages (short
     * links such as vm/vt.tiktok.com first return the canonical post URL). Never downloads media.
     */
    fun extract(context: Context, url: String, cookieFile: File?): GalleryMedia? {
        val appContext = context.applicationContext
        val zip = ensureZipExtracted(appContext)
        var current = url
        val visited = mutableSetOf<String>()
        repeat(MAX_HOPS) {
            if (!visited.add(current)) return null
            val output = runGalleryDl(appContext, zip, current, cookieFile) ?: return null
            val messages = parseMessages(output)
            if (messages.isEmpty()) return null
            val nextUrl = messages.firstNotNullOfOrNull { message ->
                if (message.code == CODE_QUEUE) message.url else null
            }
            if (nextUrl != null && nextUrl.startsWith("http") && nextUrl != current) {
                current = nextUrl
                return@repeat
            }
            return buildMedia(messages)
        }
        return null
    }

    private fun ensureZipExtracted(context: Context): File {
        val dir = File(context.filesDir, "gallery-dl").apply { mkdirs() }
        val zip = File(dir, ASSET_NAME)
        val marker = File(dir, "version")
        val current = runCatching { marker.readText() }.getOrNull()
        if (zip.isFile && zip.length() > 0L && current == BuildConfig.VERSION_NAME) return zip
        runCatching { zip.delete() }
        context.assets.open(ASSET_NAME).use { input ->
            zip.outputStream().use { output -> input.copyTo(output) }
        }
        marker.writeText(BuildConfig.VERSION_NAME)
        return zip
    }

    private fun runGalleryDl(context: Context, zip: File, url: String, cookieFile: File?): String? {
        val noBackup = File(context.noBackupFilesDir, "youtubedl-android")
        val packages = File(noBackup, "packages")
        val pythonDir = File(packages, "python")
        val ffmpegDir = File(packages, "ffmpeg")
        val aria2cDir = File(packages, "aria2c")
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val python = File(nativeDir, "libpython.so")
        if (!python.isFile) {
            Log.w(TAG, "gallery-dl skipped: Python runtime is not initialized")
            return null
        }
        val pythonHome = "${pythonDir.absolutePath}/usr"
        val command = mutableListOf(
            python.absolutePath,
            zip.absolutePath,
            "-j",
            "--no-colors",
        )
        if (cookieFile != null && cookieFile.isFile && cookieFile.length() > 0L) {
            command += listOf("--cookies", cookieFile.absolutePath)
        }
        command += url
        val process = try {
            ProcessBuilder(command).apply {
                directory(context.filesDir)
                redirectErrorStream(false)
                environment().apply {
                    put(
                        "LD_LIBRARY_PATH",
                        "${pythonDir.absolutePath}/usr/lib:${ffmpegDir.absolutePath}/usr/lib:" +
                            "${aria2cDir.absolutePath}/usr/lib:" +
                            (System.getenv("LD_LIBRARY_PATH") ?: ""),
                    )
                    put("SSL_CERT_FILE", "${pythonDir.absolutePath}/usr/etc/tls/cert.pem")
                    put("PYTHONHOME", pythonHome)
                    put("HOME", pythonHome)
                    put("TMPDIR", context.cacheDir.absolutePath)
                    put("PYTHONIOENCODING", "utf-8")
                    put(
                        "PATH",
                        (System.getenv("PATH") ?: "") + File.pathSeparator + nativeDir.absolutePath,
                    )
                }
            }.start()
        } catch (e: Throwable) {
            Log.e(TAG, "gallery-dl could not start", e)
            return null
        }
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val outThread = Thread {
            runCatching {
                process.inputStream.bufferedReader().use { reader ->
                    val buffer = CharArray(4096)
                    while (true) {
                        val read = reader.read(buffer)
                        if (read <= 0) break
                        stdout.append(buffer, 0, read)
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        val errThread = Thread {
            runCatching {
                process.errorStream.bufferedReader().use { reader ->
                    val buffer = CharArray(2048)
                    while (true) {
                        val read = reader.read(buffer)
                        if (read <= 0) break
                        stderr.append(buffer, 0, read)
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        val finished = runCatching { process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) }.getOrDefault(false)
        if (!finished) {
            runCatching { process.destroyForcibly() }
            Log.w(TAG, "gallery-dl timed out for $url")
            return null
        }
        runCatching { outThread.join(2_000) }
        runCatching { errThread.join(2_000) }
        val errorText = stderr.toString().trim()
        if (errorText.isNotEmpty()) {
            Log.d(TAG, "gallery-dl stderr: ${errorText.takeLast(800)}")
        }
        return stdout.toString()
    }

    private data class Message(val code: Int, val url: String?, val meta: JSONObject?)

    private fun parseMessages(output: String): List<Message> {
        val trimmed = output.trim()
        if (trimmed.isEmpty()) return emptyList()
        val arrays = parseTopLevelArrays(trimmed)
        val messages = mutableListOf<Message>()
        for (array in arrays) {
            for (index in 0 until array.length()) {
                val element = array.optJSONArray(index) ?: continue
                val code = element.optInt(0, -1)
                if (code < 0) continue
                val payload = element.opt(1)
                val meta = element.optJSONObject(2)
                val url = when (payload) {
                    is String -> payload
                    is JSONObject -> payload.optString("url").takeIf { it.isNotBlank() }
                    else -> null
                }
                messages += Message(code, url, meta)
            }
        }
        return messages
    }

    private fun parseTopLevelArrays(text: String): List<JSONArray> {
        runCatching { return listOf(JSONArray(text)) }
        val result = mutableListOf<JSONArray>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        for (index in text.indices) {
            val ch = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '[' -> {
                    if (depth == 0) start = index
                    depth++
                }
                ']' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) {
                            runCatching { result += JSONArray(text.substring(start, index + 1)) }
                            start = -1
                        }
                    }
                }
            }
        }
        return result
    }

    private fun buildMedia(messages: List<Message>): GalleryMedia? {
        val images = mutableListOf<String>()
        val videos = mutableListOf<String>()
        val audio = mutableListOf<String>()
        var title: String? = null
        var ext: String? = null
        for (message in messages) {
            if (message.code != CODE_URL || message.url.isNullOrBlank()) continue
            val meta = message.meta
            val type = meta?.optString("type").orEmpty().lowercase()
            val rawExt = meta?.optString("extension").orEmpty().lowercase()
            val pathExt = runCatching {
                java.net.URI(message.url).path.substringAfterLast('.', "").lowercase()
            }.getOrDefault("").take(5)
            val extension = rawExt.ifBlank { pathExt }
            if (title.isNullOrBlank()) {
                title = listOf("title", "desc", "description")
                    .mapNotNull { meta?.optString(it)?.takeIf(String::isNotBlank) }
                    .firstOrNull()
            }
            when {
                type == "audio" || extension in AUDIO_EXTENSIONS -> audio += message.url
                type == "image" || (type.isBlank() && extension in IMAGE_EXTENSIONS) -> images += message.url
                type == "video" || extension in VIDEO_EXTENSIONS -> {
                    videos += message.url
                    if (ext.isNullOrBlank()) ext = extension.ifBlank { "mp4" }
                }
                else -> {
                    // Unclassified URLs from gallery-dl are usually images; accept by extension only.
                    if (extension in IMAGE_EXTENSIONS) images += message.url
                }
            }
        }
        if (images.isEmpty() && videos.isEmpty() && audio.isEmpty()) return null
        return GalleryMedia(
            title = title?.trim()?.takeIf { it.isNotBlank() },
            images = images.distinct(),
            videos = videos.distinct(),
            audio = audio.distinct(),
            ext = ext,
        )
    }

    private const val CODE_URL = 3
    private const val CODE_QUEUE = 6
}
