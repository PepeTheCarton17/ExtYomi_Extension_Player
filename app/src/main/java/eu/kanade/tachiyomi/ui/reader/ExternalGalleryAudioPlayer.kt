package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat

/**
 * Loops the music attached to an external image gallery while its chapter is open. It is owned
 * by [ReaderActivity] (no background service): pausing the reader or leaving it pauses playback.
 */
class ExternalGalleryAudioPlayer(context: Context) {

    private val audioManager = context.applicationContext
        .getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var player: MediaPlayer? = null
    private var prepared = false
    private var userPaused = false
    private var pausedForBackground = false
    private var pausedForFocusLoss = false
    private var focusRequest: AudioFocusRequestCompat? = null

    var currentUrl: String? = null
        private set
    var isPlaying: Boolean = false
        private set

    /** Called on the main thread whenever playback starts or stops. */
    var onPlayingChanged: ((Boolean) -> Unit)? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> {
                if (isPlaying) {
                    pausedForFocusLoss = true
                    pauseInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                val mp = player ?: return@OnAudioFocusChangeListener
                if (prepared) runCatching { mp.setVolume(DUCK_VOLUME, DUCK_VOLUME) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                val mp = player ?: return@OnAudioFocusChangeListener
                if (prepared) runCatching { mp.setVolume(1f, 1f) }
                if (pausedForFocusLoss && !userPaused && !pausedForBackground && currentUrl != null) {
                    pausedForFocusLoss = false
                    startInternal()
                }
            }
        }
    }

    /** Starts [url] unless it is already the current prepared track. */
    fun play(url: String) {
        if (url == currentUrl && player != null) {
            userPaused = false
            pausedForBackground = false
            if (prepared) startInternal()
            return
        }
        releaseInternal()
        currentUrl = url
        userPaused = false
        pausedForBackground = false
        pausedForFocusLoss = false
        prepared = false
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            mp.isLooping = true
            mp.setDataSource(url)
            mp.setOnPreparedListener { ready ->
                if (player !== ready) return@setOnPreparedListener
                prepared = true
                if (!userPaused && !pausedForBackground) {
                    startInternal()
                } else {
                    notifyPlaying(false)
                }
            }
            mp.setOnErrorListener { failed, what, extra ->
                Log.w(TAG, "gallery audio error what=$what extra=$extra")
                if (player === failed) {
                    releaseInternal()
                    notifyPlaying(false)
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Throwable) {
            Log.w(TAG, "gallery audio could not start", e)
            releaseInternal()
            notifyPlaying(false)
        }
    }

    /** Toggles playback for [url]; recreates the player if it was released after an error. */
    fun toggle(url: String) {
        if (url != currentUrl || player == null) {
            play(url)
            return
        }
        if (isPlaying) {
            userPaused = true
            pauseInternal()
        } else {
            userPaused = false
            pausedForBackground = false
            if (prepared) {
                startInternal()
            } else {
                notifyPlaying(false)
            }
        }
    }

    fun pauseForBackground() {
        if (isPlaying) {
            pausedForBackground = true
            pauseInternal()
        }
    }

    fun resumeAfterBackground() {
        if (!pausedForBackground) return
        pausedForBackground = false
        if (!userPaused && prepared && currentUrl != null) {
            startInternal()
        }
    }

    fun release() {
        releaseInternal()
        currentUrl = null
        notifyPlaying(false)
    }

    private fun startInternal() {
        val mp = player ?: return
        if (!prepared) return
        if (!requestAudioFocus()) return
        runCatching {
            if (!mp.isPlaying) mp.start()
            notifyPlaying(true)
        }.onFailure {
            Log.w(TAG, "gallery audio start failed", it)
            releaseInternal()
            notifyPlaying(false)
        }
    }

    private fun pauseInternal() {
        val mp = player ?: return
        if (prepared) runCatching { if (mp.isPlaying) mp.pause() }
        abandonAudioFocus()
        notifyPlaying(false)
    }

    private fun releaseInternal() {
        abandonAudioFocus()
        val mp = player
        player = null
        prepared = false
        pausedForFocusLoss = false
        runCatching {
            mp?.reset()
            mp?.release()
        }
    }

    private fun notifyPlaying(playing: Boolean) {
        if (isPlaying == playing) return
        isPlaying = playing
        onPlayingChanged?.invoke(playing)
    }

    private fun requestAudioFocus(): Boolean {
        if (focusRequest != null) return true
        val request = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN).also {
            it.setAudioAttributes(
                AudioAttributesCompat.Builder()
                    .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                    .setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            it.setOnAudioFocusChangeListener(focusListener)
        }.build()
        val result = AudioManagerCompat.requestAudioFocus(audioManager, request)
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focusRequest = request
        return true
    }

    private fun abandonAudioFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        runCatching { AudioManagerCompat.abandonAudioFocusRequest(audioManager, request) }
    }

    private companion object {
        const val TAG = "GalleryAudio"
        const val DUCK_VOLUME = 0.3f
    }
}
