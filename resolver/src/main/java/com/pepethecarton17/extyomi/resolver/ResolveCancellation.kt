package com.pepethecarton17.extyomi.resolver

import com.yausername.youtubedl_android.YoutubeDL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Thrown when ExtYomi cancels an in-flight resolve request. */
class ResolveCancelledException : RuntimeException("Resolución cancelada")

/**
 * Cancellation handle shared by the resolver worker, its fallback tasks and the Python/yt-dlp
 * children. Cancelling destroys any running processes so the single worker thread is freed quickly
 * and a retry does not have to wait for the abandoned extraction to time out.
 */
class ResolveCancellation {

    private val cancelled = AtomicBoolean(false)
    private val children = CopyOnWriteArrayList<ResolveCancellation>()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var ytDlpProcessId: String? = null

    val isCancelled: Boolean get() = cancelled.get()

    fun child(): ResolveCancellation {
        val child = ResolveCancellation()
        if (cancelled.get()) {
            child.cancel()
        } else {
            children += child
            if (cancelled.get()) child.cancel()
        }
        return child
    }

    fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        process?.let { runCatching { it.destroyForcibly() } }
        ytDlpProcessId?.let { id ->
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        children.forEach { it.cancel() }
        children.clear()
    }

    fun attachProcess(target: Process) {
        process = target
        if (cancelled.get()) runCatching { target.destroyForcibly() }
    }

    fun detachProcess(target: Process) {
        if (process === target) process = null
    }

    fun attachYtDlp(id: String) {
        ytDlpProcessId = id
        if (cancelled.get()) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
    }

    fun detachYtDlp(id: String) {
        if (ytDlpProcessId == id) ytDlpProcessId = null
    }

    fun throwIfCancelled() {
        if (cancelled.get()) throw ResolveCancelledException()
    }
}
