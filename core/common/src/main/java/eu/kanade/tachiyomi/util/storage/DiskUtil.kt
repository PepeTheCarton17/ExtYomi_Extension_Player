package eu.kanade.tachiyomi.util.storage

import android.content.ContentResolver
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.lang.Hash
import java.io.File

object DiskUtil {

    /**
     * Returns the root folders of all the available external storages.
     */
    fun getExternalStorages(context: Context): List<File> {
        return ContextCompat.getExternalFilesDirs(context, null)
            .filterNotNull()
            .mapNotNull {
                val file = File(it.absolutePath.substringBefore("/Android/"))
                val state = Environment.getExternalStorageState(file)
                if (state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY) {
                    file
                } else {
                    null
                }
            }
    }

    fun hashKeyForDisk(key: String): String {
        return Hash.md5(key)
    }

    fun getDirectorySize(f: File): Long {
        var size: Long = 0
        if (f.isDirectory) {
            for (file in f.listFiles().orEmpty()) {
                size += getDirectorySize(file)
            }
        } else {
            size = f.length()
        }
        return size
    }

    /**
     * Resolves a storage URI to a real filesystem location so StatFs can inspect its volume.
     * File URIs map directly; Android's external-storage DocumentsProvider exposes
     * `primary:Foo` or `<card-uuid>:Foo` as a portable mount path.
     */
    fun resolveStorageFile(uri: Uri): File? {
        if (uri.scheme == null || uri.scheme == ContentResolver.SCHEME_FILE) {
            return uri.path?.takeIf { it.isNotBlank() }?.let(::File)
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?.takeIf { it.contains(':') }
            ?: runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            ?: return null
        val separator = documentId.indexOf(':')
        if (separator <= 0) return null
        val volume = documentId.substring(0, separator)
        val relative = documentId.substring(separator + 1)
        return when {
            volume.equals("primary", ignoreCase = true) -> {
                File(Environment.getExternalStorageDirectory(), relative)
            }
            volume.equals("raw", ignoreCase = true) -> {
                relative.takeIf { it.startsWith("/") }?.let(::File)
            }
            volume.equals("home", ignoreCase = true) -> {
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), relative)
            }
            else -> {
                val mount = File("/storage", volume)
                if (relative.isBlank()) mount else File(mount, relative)
            }
        }
    }

    fun resolveStorageFile(file: UniFile): File? {
        file.filePath?.takeIf { it.isNotBlank() }?.let { return File(it) }
        return resolveStorageFile(file.uri)
    }

    private fun existingAncestor(file: File): File? {
        var current: File? = file
        while (current != null) {
            if (current.exists()) return current
            current = current.parentFile
        }
        return null
    }

    /**
     * Gets the total space for the disk that a file path points to, in bytes.
     */
    fun getTotalStorageSpace(file: File): Long {
        return try {
            val target = existingAncestor(file) ?: return -1L
            val stat = StatFs(target.absolutePath)
            stat.blockCountLong * stat.blockSizeLong
        } catch (_: Exception) {
            -1L
        }
    }

    /**
     * Gets the available space for the disk that a file path points to, in bytes.
     */
    fun getAvailableStorageSpace(file: File): Long {
        return try {
            val target = existingAncestor(file) ?: return -1L
            val stat = StatFs(target.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (_: Exception) {
            -1L
        }
    }

    fun getTotalStorageSpace(f: UniFile): Long {
        val file = resolveStorageFile(f) ?: Environment.getExternalStorageDirectory()
        return getTotalStorageSpace(file)
    }

    /**
     * Gets the available space for the disk that a SAF document/tree points to, in bytes.
     */
    fun getAvailableStorageSpace(f: UniFile): Long {
        val file = resolveStorageFile(f) ?: Environment.getExternalStorageDirectory()
        return getAvailableStorageSpace(file)
    }

    /**
     * Don't display downloaded chapters in gallery apps creating `.nomedia`.
     */
    fun createNoMediaFile(dir: UniFile?, context: Context?) {
        if (dir != null && dir.exists()) {
            val nomedia = dir.findFile(NOMEDIA_FILE)
            if (nomedia == null) {
                dir.createFile(NOMEDIA_FILE)
                context?.let { scanMedia(it, dir.uri) }
            }
        }
    }

    /**
     * Scans the given file so that it can be shown in gallery apps, for example.
     */
    fun scanMedia(context: Context, uri: Uri) {
        MediaScannerConnection.scanFile(context, arrayOf(uri.path), null, null)
    }

    /**
     * Mutate the given filename to make it valid for a FAT filesystem,
     * replacing any invalid characters with "_". This method doesn't allow hidden files (starting
     * with a dot), but you can manually add it later.
     */
    fun buildValidFilename(origName: String): String {
        val name = origName.trim('.', ' ')
        if (name.isEmpty()) {
            return "(invalid)"
        }
        val sb = StringBuilder(name.length)
        name.forEach { c ->
            if (isValidFatFilenameChar(c)) {
                sb.append(c)
            } else {
                sb.append('_')
            }
        }
        // Even though vfat allows 255 UCS-2 chars, we might eventually write to
        // ext4 through a FUSE layer, so use that limit minus 15 reserved characters.
        return sb.toString().take(240)
    }

    /**
     * Returns true if the given character is a valid filename character, false otherwise.
     */
    private fun isValidFatFilenameChar(c: Char): Boolean {
        if (0x00.toChar() <= c && c <= 0x1f.toChar()) {
            return false
        }
        return when (c) {
            '"', '*', '/', ':', '<', '>', '?', '\\', '|', 0x7f.toChar() -> false
            else -> true
        }
    }

    const val NOMEDIA_FILE = ".nomedia"

    // Safe theoretical max filename size is 255 bytes and 1 char = 2-4 bytes (UTF-8)
    const val MAX_FILE_NAME_BYTES = 250
}
