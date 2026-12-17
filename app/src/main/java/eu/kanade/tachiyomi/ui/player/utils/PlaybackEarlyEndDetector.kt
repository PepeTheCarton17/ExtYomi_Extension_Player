package eu.kanade.tachiyomi.ui.player.utils

/**
 * Tells a video that really ended from one whose stream broke. When the demuxer hits a broken or
 * truncated stream it reports end of file, and with keep-open mpv then jumps to the last frame by
 * itself: without this the player would save that jump as progress, mark the episode seen and
 * autoplay the next one.
 *
 * Driven by the player: [start] when a video is handed to mpv, [onStartPosition] once its start
 * position is set, [onSeekRequested] for every seek the app asks for, [onPlaybackRestart] and
 * [onPosition] from mpv, and [endedEarly] once mpv reports the end of the file.
 */
class PlaybackEarlyEndDetector(
    private val maxJumpSeconds: Float = 30f,
    private val endMarginSeconds: Float = 60f,
) {

    private var lastPosition: Float? = null
    private var seekRequested = false
    private var jumpedFrom: Float? = null

    @Synchronized
    fun start() {
        lastPosition = null
        seekRequested = false
        jumpedFrom = null
    }

    /**
     * The video will start playing from [position]. mpv's events arrive late, so the position read
     * at the first playback restart can already be the jump: the start is the reference until then.
     */
    @Synchronized
    fun onStartPosition(position: Float) {
        lastPosition = position
        jumpedFrom = null
    }

    /** The app asked mpv to seek, so the next position change is expected. */
    @Synchronized
    fun onSeekRequested() {
        seekRequested = true
        // A false unasked jump must not poison every later seek: the user may have dragged the
        // seekbar before the request was registered.
        jumpedFrom = null
    }

    /** mpv is ready to play from [position], after loading the file or a seek. */
    @Synchronized
    fun onPlaybackRestart(position: Float, duration: Float? = null) {
        if (isUnaskedJump(position, duration)) {
            if (jumpedFrom == null) jumpedFrom = lastPosition
            return
        }
        seekRequested = false
        jumpedFrom = null
        lastPosition = position
    }

    /**
     * mpv reached [position]. Returns false for a jump nobody asked for, which must not count as
     * watched time. A later normal position update is accepted again, so a detector false positive
     * can't freeze progress and chapter skipping for the rest of the video.
     */
    @Synchronized
    fun onPosition(position: Float, duration: Float? = null): Boolean {
        if (isUnaskedJump(position, duration)) {
            if (jumpedFrom == null) jumpedFrom = lastPosition
            return false
        }
        val last = lastPosition
        if (jumpedFrom != null && (last == null || position - last <= maxJumpSeconds)) {
            // Playback resumed normally after a rejected jump.
            jumpedFrom = null
        }
        if (lastPosition != null) lastPosition = position
        return true
    }

    // mpv's jump to the last frame comes with a playback restart of its own, before or after the
    // position change, so both paths check it. Only a jump that lands near the end of the video
    // (when the duration is known) is the broken-stream jump; an internal forward jump in the
    // middle of the video is ordinary playback and must keep updating progress and chapters.
    private fun isUnaskedJump(position: Float, duration: Float?): Boolean {
        if (jumpedFrom != null) {
            val last = lastPosition
            if (last == null || position - last > maxJumpSeconds) return true
            if (seekRequested) return false
            return false
        }
        val last = lastPosition ?: return false
        if (seekRequested || position - last <= maxJumpSeconds) return false
        if (duration != null && duration > 0f && duration - position > endMarginSeconds) {
            return false
        }
        return true
    }

    /** Whether the end of file mpv reported came before the video's last [endMarginSeconds]. */
    @Synchronized
    fun endedEarly(duration: Float): Boolean {
        if (jumpedFrom != null) return true
        val last = lastPosition ?: return false
        return duration > 0 && duration - last > endMarginSeconds
    }
}
