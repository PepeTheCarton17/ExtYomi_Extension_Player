package is.xyz.mpv;

import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Compatibility facade over {@link MPV} that keeps the static MPVLib API the player was written
 * against. It is Java on purpose: the old library exposed Java platform types, so Kotlin call
 * sites can keep treating getters as non-null without changes.
 */
public final class MPVLib {

    private static volatile MPV current;
    private static MPV attached;

    private static final CopyOnWriteArrayList<EventObserver> observers = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<LogObserver> logObservers = new CopyOnWriteArrayList<>();

    private static final MPV.EventObserver EVENT_ADAPTER = new MPV.EventObserver() {
        @Override
        public void eventProperty(String property) {
            for (EventObserver observer : observers) {
                observer.eventProperty(property);
            }
        }

        @Override
        public void eventProperty(String property, long value) {
            for (EventObserver observer : observers) {
                observer.eventProperty(property, value);
            }
        }

        @Override
        public void eventProperty(String property, boolean value) {
            for (EventObserver observer : observers) {
                observer.eventProperty(property, value);
            }
        }

        @Override
        public void eventProperty(String property, String value) {
            for (EventObserver observer : observers) {
                observer.eventProperty(property, value);
            }
        }

        @Override
        public void eventProperty(String property, double value) {
            for (EventObserver observer : observers) {
                observer.eventProperty(property, value);
            }
        }

        @Override
        public void eventProperty(String property, MPVNode value) {
            for (EventObserver observer : observers) {
                observer.eventProperty(property);
            }
        }

        @Override
        public void event(int eventId, MPVNode event) {
            // mpv only adds file_error to the END_FILE node when it ended with an error.
            try {
                Map<String, MPVNode> data = event.asMap();
                if (data != null) {
                    MPVNode fileError = data.get("file_error");
                    if (fileError != null) {
                        String message = fileError.asString();
                        if (message == null) {
                            message = "Error: File ended";
                        }
                        for (EventObserver observer : observers) {
                            observer.efEvent(message);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            for (EventObserver observer : observers) {
                observer.event(eventId);
            }
        }
    };

    private static final MPV.LogObserver LOG_ADAPTER = new MPV.LogObserver() {
        @Override
        public void logMessage(String prefix, int level, String text) {
            for (LogObserver observer : logObservers) {
                observer.logMessage(prefix, level, text);
            }
        }
    };

    private MPVLib() {
    }

    /** Makes {@code instance} the target of the static calls and starts forwarding its events. */
    public static synchronized void attach(MPV instance) {
        if (current == instance) return;
        if (attached != null) {
            try {
                attached.removeObserver(EVENT_ADAPTER);
            } catch (Exception ignored) {
            }
            try {
                attached.removeLogObserver(LOG_ADAPTER);
            } catch (Exception ignored) {
            }
        }
        current = instance;
        attached = instance;
        instance.addObserver(EVENT_ADAPTER);
        instance.addLogObserver(LOG_ADAPTER);
    }

    /** Stops forwarding events from {@code instance}; other instances are left untouched. */
    public static synchronized void detach(MPV instance) {
        if (attached != instance) return;
        try {
            attached.removeObserver(EVENT_ADAPTER);
        } catch (Exception ignored) {
        }
        try {
            attached.removeLogObserver(LOG_ADAPTER);
        } catch (Exception ignored) {
        }
        attached = null;
        current = null;
    }

    public static void command(String[] args) {
        MPV mpv = current;
        if (mpv != null) mpv.command(args);
    }

    public static int setOptionString(String name, String value) {
        MPV mpv = current;
        return mpv != null ? mpv.setOptionString(name, value) : -1;
    }

    public static Integer getPropertyInt(String name) {
        MPV mpv = current;
        return mpv != null ? mpv.getPropertyInt(name) : null;
    }

    public static void setPropertyInt(String name, int value) {
        MPV mpv = current;
        if (mpv != null) mpv.setPropertyInt(name, value);
    }

    public static Double getPropertyDouble(String name) {
        MPV mpv = current;
        return mpv != null ? mpv.getPropertyDouble(name) : null;
    }

    public static void setPropertyDouble(String name, double value) {
        MPV mpv = current;
        if (mpv != null) mpv.setPropertyDouble(name, value);
    }

    public static Boolean getPropertyBoolean(String name) {
        MPV mpv = current;
        return mpv != null ? mpv.getPropertyBoolean(name) : null;
    }

    public static void setPropertyBoolean(String name, boolean value) {
        MPV mpv = current;
        if (mpv != null) mpv.setPropertyBoolean(name, value);
    }

    public static String getPropertyString(String name) {
        MPV mpv = current;
        return mpv != null ? mpv.getPropertyString(name) : null;
    }

    public static void setPropertyString(String name, String value) {
        MPV mpv = current;
        if (mpv != null) mpv.setPropertyString(name, value);
    }

    public static void observeProperty(String name, int format) {
        MPV mpv = current;
        if (mpv != null) mpv.observeProperty(name, format);
    }

    public static void addObserver(EventObserver observer) {
        observers.addIfAbsent(observer);
    }

    public static void removeObserver(EventObserver observer) {
        observers.remove(observer);
    }

    public static void addLogObserver(LogObserver observer) {
        logObservers.addIfAbsent(observer);
    }

    public static void removeLogObserver(LogObserver observer) {
        logObservers.remove(observer);
    }

    public interface EventObserver {
        void eventProperty(String property);

        void eventProperty(String property, long value);

        void eventProperty(String property, boolean value);

        void eventProperty(String property, String value);

        void eventProperty(String property, double value);

        void event(int eventId);

        void efEvent(String err);
    }

    public interface LogObserver {
        void logMessage(String prefix, int level, String text);
    }

    public static final class mpvFormat {
        public static final int MPV_FORMAT_NONE = 0;
        public static final int MPV_FORMAT_STRING = 1;
        public static final int MPV_FORMAT_OSD_STRING = 2;
        public static final int MPV_FORMAT_FLAG = 3;
        public static final int MPV_FORMAT_INT64 = 4;
        public static final int MPV_FORMAT_DOUBLE = 5;
        public static final int MPV_FORMAT_NODE = 6;
        public static final int MPV_FORMAT_NODE_ARRAY = 7;
        public static final int MPV_FORMAT_NODE_MAP = 8;
        public static final int MPV_FORMAT_BYTE_ARRAY = 9;
    }

    public static final class mpvEventId {
        public static final int MPV_EVENT_NONE = 0;
        public static final int MPV_EVENT_SHUTDOWN = 1;
        public static final int MPV_EVENT_LOG_MESSAGE = 2;
        public static final int MPV_EVENT_GET_PROPERTY_REPLY = 3;
        public static final int MPV_EVENT_SET_PROPERTY_REPLY = 4;
        public static final int MPV_EVENT_COMMAND_REPLY = 5;
        public static final int MPV_EVENT_START_FILE = 6;
        public static final int MPV_EVENT_END_FILE = 7;
        public static final int MPV_EVENT_FILE_LOADED = 8;
        public static final int MPV_EVENT_IDLE = 11;
        public static final int MPV_EVENT_TICK = 14;
        public static final int MPV_EVENT_CLIENT_MESSAGE = 16;
        public static final int MPV_EVENT_VIDEO_RECONFIG = 17;
        public static final int MPV_EVENT_AUDIO_RECONFIG = 18;
        public static final int MPV_EVENT_SEEK = 20;
        public static final int MPV_EVENT_PLAYBACK_RESTART = 21;
        public static final int MPV_EVENT_PROPERTY_CHANGE = 22;
        public static final int MPV_EVENT_QUEUE_OVERFLOW = 24;
        public static final int MPV_EVENT_HOOK = 25;
    }

    public static final class mpvLogLevel {
        public static final int MPV_LOG_LEVEL_NONE = 0;
        public static final int MPV_LOG_LEVEL_FATAL = 10;
        public static final int MPV_LOG_LEVEL_ERROR = 20;
        public static final int MPV_LOG_LEVEL_WARN = 30;
        public static final int MPV_LOG_LEVEL_INFO = 40;
        public static final int MPV_LOG_LEVEL_V = 50;
        public static final int MPV_LOG_LEVEL_DEBUG = 60;
        public static final int MPV_LOG_LEVEL_TRACE = 70;
    }
}
