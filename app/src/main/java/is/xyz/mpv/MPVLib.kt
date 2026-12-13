package `is`.xyz.mpv

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Compatibility facade over [MPV] that keeps the static `MPVLib` API the player was written
 * against. Newer mpv-android builds (with FFmpeg 9) removed the static singleton, but the player
 * still has hundreds of call sites; this routes them to the instance currently attached by
 * [AniyomiMPVView].
 */
object MPVLib {

    @Volatile
    private var current: MPV? = null

    private val observers = CopyOnWriteArrayList<EventObserver>()
    private val logObservers = CopyOnWriteArrayList<LogObserver>()

    private var attached: MPV? = null

    private val eventAdapter = object : MPV.EventObserver {
        override fun eventProperty(property: String) {
            observers.forEach { it.eventProperty(property) }
        }

        override fun eventProperty(property: String, value: Long) {
            observers.forEach { it.eventProperty(property, value) }
        }

        override fun eventProperty(property: String, value: Boolean) {
            observers.forEach { it.eventProperty(property, value) }
        }

        override fun eventProperty(property: String, value: String) {
            observers.forEach { it.eventProperty(property, value) }
        }

        override fun eventProperty(property: String, value: Double) {
            observers.forEach { it.eventProperty(property, value) }
        }

        override fun eventProperty(property: String, value: MPVNode) {
            observers.forEach { it.eventProperty(property) }
        }

        override fun event(eventId: Int, event: MPVNode) {
            // mpv only includes file_error when the file ended because of an error.
            val fileError = runCatching { event.asMap()?.get("file_error") }.getOrNull()
            if (fileError != null) {
                val message = fileError.asString() ?: "Error: File ended"
                observers.forEach { it.efEvent(message) }
            }
            observers.forEach { it.event(eventId) }
        }
    }

    private val logAdapter = object : MPV.LogObserver {
        override fun logMessage(prefix: String, level: Int, text: String) {
            logObservers.forEach { it.logMessage(prefix, level, text) }
        }
    }

    /** Makes [instance] the target of the static calls and starts forwarding its events. */
    @Synchronized
    fun attach(instance: MPV) {
        if (current === instance) return
        attached?.let { previous ->
            runCatching { previous.removeObserver(eventAdapter) }
            runCatching { previous.removeLogObserver(logAdapter) }
        }
        current = instance
        attached = instance
        instance.addObserver(eventAdapter)
        instance.addLogObserver(logAdapter)
    }

    /** Stops forwarding events; call before destroying the instance. */
    @Synchronized
    fun detach() {
        attached?.let { previous ->
            runCatching { previous.removeObserver(eventAdapter) }
            runCatching { previous.removeLogObserver(logAdapter) }
        }
        attached = null
        current = null
    }

    fun command(args: Array<String>) {
        current?.command(*args)
    }

    fun setOptionString(name: String, value: String): Int =
        current?.setOptionString(name, value) ?: -1

    fun getPropertyInt(name: String): Int? = current?.getPropertyInt(name)

    fun setPropertyInt(name: String, value: Int) {
        current?.setPropertyInt(name, value)
    }

    fun getPropertyDouble(name: String): Double? = current?.getPropertyDouble(name)

    fun setPropertyDouble(name: String, value: Double) {
        current?.setPropertyDouble(name, value)
    }

    fun getPropertyBoolean(name: String): Boolean? = current?.getPropertyBoolean(name)

    fun setPropertyBoolean(name: String, value: Boolean) {
        current?.setPropertyBoolean(name, value)
    }

    fun getPropertyString(name: String): String? = current?.getPropertyString(name)

    fun setPropertyString(name: String, value: String) {
        current?.setPropertyString(name, value)
    }

    fun observeProperty(name: String, format: Int) {
        current?.observeProperty(name, format)
    }

    fun addObserver(observer: EventObserver) {
        observers.addIfAbsent(observer)
    }

    fun removeObserver(observer: EventObserver) {
        observers.remove(observer)
    }

    fun addLogObserver(observer: LogObserver) {
        logObservers.addIfAbsent(observer)
    }

    fun removeLogObserver(observer: LogObserver) {
        logObservers.remove(observer)
    }

    interface EventObserver {
        fun eventProperty(property: String)
        fun eventProperty(property: String, value: Long)
        fun eventProperty(property: String, value: Boolean)
        fun eventProperty(property: String, value: String)
        fun eventProperty(property: String, value: Double)
        fun event(eventId: Int)
        fun efEvent(err: String?)
    }

    interface LogObserver {
        fun logMessage(prefix: String, level: Int, text: String)
    }

    object mpvFormat {
        const val MPV_FORMAT_NONE = 0
        const val MPV_FORMAT_STRING = 1
        const val MPV_FORMAT_OSD_STRING = 2
        const val MPV_FORMAT_FLAG = 3
        const val MPV_FORMAT_INT64 = 4
        const val MPV_FORMAT_DOUBLE = 5
        const val MPV_FORMAT_NODE = 6
        const val MPV_FORMAT_NODE_ARRAY = 7
        const val MPV_FORMAT_NODE_MAP = 8
        const val MPV_FORMAT_BYTE_ARRAY = 9
    }

    object mpvEventId {
        const val MPV_EVENT_NONE = 0
        const val MPV_EVENT_SHUTDOWN = 1
        const val MPV_EVENT_LOG_MESSAGE = 2
        const val MPV_EVENT_GET_PROPERTY_REPLY = 3
        const val MPV_EVENT_SET_PROPERTY_REPLY = 4
        const val MPV_EVENT_COMMAND_REPLY = 5
        const val MPV_EVENT_START_FILE = 6
        const val MPV_EVENT_END_FILE = 7
        const val MPV_EVENT_FILE_LOADED = 8
        const val MPV_EVENT_IDLE = 11
        const val MPV_EVENT_TICK = 14
        const val MPV_EVENT_CLIENT_MESSAGE = 16
        const val MPV_EVENT_VIDEO_RECONFIG = 17
        const val MPV_EVENT_AUDIO_RECONFIG = 18
        const val MPV_EVENT_SEEK = 20
        const val MPV_EVENT_PLAYBACK_RESTART = 21
        const val MPV_EVENT_PROPERTY_CHANGE = 22
        const val MPV_EVENT_QUEUE_OVERFLOW = 24
        const val MPV_EVENT_HOOK = 25
    }

    object mpvLogLevel {
        const val MPV_LOG_LEVEL_NONE = 0
        const val MPV_LOG_LEVEL_FATAL = 10
        const val MPV_LOG_LEVEL_ERROR = 20
        const val MPV_LOG_LEVEL_WARN = 30
        const val MPV_LOG_LEVEL_INFO = 40
        const val MPV_LOG_LEVEL_V = 50
        const val MPV_LOG_LEVEL_DEBUG = 60
        const val MPV_LOG_LEVEL_TRACE = 70
    }
}
