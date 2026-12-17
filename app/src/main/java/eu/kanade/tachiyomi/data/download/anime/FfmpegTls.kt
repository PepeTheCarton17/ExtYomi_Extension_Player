package eu.kanade.tachiyomi.data.download.anime

import android.content.Context
import java.io.File

/**
 * ffmpeg-kit-next bundles OpenSSL built without Android's CA store path (its compiled-in
 * OPENSSLDIR doesn't exist on the device), so every HTTPS input fails certificate validation
 * ("unable to get local issuer certificate") unless it is given a CA bundle. Android stores its
 * system roots as individual PEM files in these directories, so concatenate them once into a
 * bundle the downloader can pass with `-ca_file`.
 */
internal object FfmpegTls {
    private const val BUNDLE_NAME = "ffmpeg-ca-bundle.pem"

    private val CA_DIRS = listOf(
        "/apex/com.android.conscrypt/cacerts",
        "/system/etc/security/cacerts",
        "/data/misc/keychain/cacerts-added",
    )

    @Synchronized
    fun caBundleFile(context: Context): File? {
        val target = File(context.cacheDir, BUNDLE_NAME)
        if (target.isFile && target.length() > 0L) return target

        return try {
            val pem = StringBuilder()
            val seen = HashSet<String>()
            for (dirPath in CA_DIRS) {
                val dir = File(dirPath)
                if (!dir.isDirectory) continue
                val files = dir.listFiles()?.sortedBy { it.name } ?: continue
                for (file in files) {
                    if (!file.isFile) continue
                    val content = runCatching { file.readText() }.getOrNull() ?: continue
                    if ("BEGIN CERTIFICATE" in content && seen.add(content)) {
                        pem.append(content.trim()).append('\n')
                    }
                }
            }
            if (pem.isEmpty()) return null

            val tmp = File(context.cacheDir, "$BUNDLE_NAME.tmp")
            tmp.writeText(pem.toString())
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
            target.takeIf { it.isFile && it.length() > 0L }
        } catch (e: Exception) {
            null
        }
    }
}
