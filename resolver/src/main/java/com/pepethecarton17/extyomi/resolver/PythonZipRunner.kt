package com.pepethecarton17.extyomi.resolver

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Executes a Python zipapp with the CPython runtime bundled by youtubedl-android. The library
 * only exposes yt-dlp's wrapper, so this mirrors its ProcessBuilder environment to run the
 * bundled gallery-dl and raw yt-dlp JSON queries with extra flags.
 */
object PythonZipRunner {

    private const val TAG = "ExtYomiResolver"

    data class Result(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    )

    /** The yt-dlp zipapp updated/managed by [YtDlpMaintenance]. */
    fun ytDlpZip(context: Context): File =
        File(File(context.noBackupFilesDir, "youtubedl-android/yt-dlp"), "yt-dlp")

    fun run(
        context: Context,
        zip: File,
        args: List<String>,
        timeoutSeconds: Long,
        cancellation: ResolveCancellation? = null,
    ): Result? {
        cancellation?.throwIfCancelled()
        val appContext = context.applicationContext
        val noBackup = File(appContext.noBackupFilesDir, "youtubedl-android")
        val packages = File(noBackup, "packages")
        val pythonDir = File(packages, "python")
        val ffmpegDir = File(packages, "ffmpeg")
        val aria2cDir = File(packages, "aria2c")
        val nativeDir = File(appContext.applicationInfo.nativeLibraryDir)
        val python = File(nativeDir, "libpython.so")
        if (!python.isFile || !zip.isFile) {
            Log.w(TAG, "python runner skipped: missing runtime or ${zip.name}")
            return null
        }
        val pythonHome = "${pythonDir.absolutePath}/usr"
        val command = mutableListOf(python.absolutePath, zip.absolutePath)
        command += args
        val process = try {
            ProcessBuilder(command).apply {
                directory(appContext.filesDir)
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
                    put("TMPDIR", appContext.cacheDir.absolutePath)
                    put("PYTHONIOENCODING", "utf-8")
                    put(
                        "PATH",
                        (System.getenv("PATH") ?: "") + File.pathSeparator + nativeDir.absolutePath,
                    )
                }
            }.start()
        } catch (e: Throwable) {
            Log.e(TAG, "python zipapp could not start", e)
            return null
        }
        cancellation?.attachProcess(process)
        try {
            return runProcess(process, zip, timeoutSeconds, cancellation)
        } finally {
            cancellation?.detachProcess(process)
        }
    }

    private fun runProcess(
        process: Process,
        zip: File,
        timeoutSeconds: Long,
        cancellation: ResolveCancellation?,
    ): Result? {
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
        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        var finished = false
        while (System.nanoTime() < deadlineNanos) {
            if (cancellation?.isCancelled == true) {
                runCatching { process.destroyForcibly() }
                return null
            }
            val exited = runCatching { process.waitFor(100, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (exited) {
                finished = true
                break
            }
        }
        if (!finished) {
            runCatching { process.destroyForcibly() }
            Log.w(TAG, "python zipapp timed out: ${zip.name}")
            return null
        }
        if (cancellation?.isCancelled == true) return null
        runCatching { outThread.join(2_000) }
        runCatching { errThread.join(2_000) }
        val errorText = stderr.toString().trim()
        if (errorText.isNotEmpty()) {
            Log.d(TAG, "${zip.name} stderr: ${errorText.takeLast(800)}")
        }
        return Result(process.exitValue(), stdout.toString(), errorText)
    }
}
