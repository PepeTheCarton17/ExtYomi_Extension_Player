package eu.kanade.tachiyomi.ui.player.external

/** Normalized user-facing categories for failures returned by the optional resolver extension. */
enum class ResolverErrorKind {
    EXTENSION_UPDATE,
    UNSUPPORTED_URL,
    GENERIC,
}

class ResolverProtocolException(
    message: String,
    val kind: ResolverErrorKind = ResolverErrorKind.GENERIC,
) : IllegalStateException(message)

internal fun resolverErrorKind(error: Throwable?): ResolverErrorKind = when (error) {
    is ResolverProtocolException -> error.kind
    is ResolverUnavailableException, is SecurityException -> ResolverErrorKind.EXTENSION_UPDATE
    else -> classifyResolverError(code = null, message = error?.message)
}

/**
 * Maps extension error codes and raw extractor messages from older extension builds to one of a
 * few user-facing categories. Raw cookies/auth/version text must never reach the UI.
 */
internal fun classifyResolverError(code: String?, message: String?): ResolverErrorKind {
    when (code?.trim()?.lowercase()) {
        "extension_update", "update_extension", "outdated", "needs_update" -> {
            return ResolverErrorKind.EXTENSION_UPDATE
        }
        "unsupported_url", "unsupported", "no_support" -> {
            return ResolverErrorKind.UNSUPPORTED_URL
        }
    }
    val text = message.orEmpty().trim().lowercase()
    if (text.isEmpty()) return ResolverErrorKind.GENERIC
    if (OUTDATED_MARKERS.any { text.contains(it) }) return ResolverErrorKind.EXTENSION_UPDATE
    if (UNSUPPORTED_MARKERS.any { text.contains(it) }) return ResolverErrorKind.UNSUPPORTED_URL
    return ResolverErrorKind.GENERIC
}

private val OUTDATED_MARKERS = listOf(
    "outdated",
    "out of date",
    "update yt-dlp",
    "update ytdlp",
    "update youtube-dl",
    "upgrade yt-dlp",
    "please update",
    "yt-dlp version",
    "youtube-dl version",
    "unsupported version",
    "version is too old",
    "version too old",
    "requires a newer version",
    "actualizar yt-dlp",
    "actualiza yt-dlp",
    "actualizar ytdlp",
)

private val UNSUPPORTED_MARKERS = listOf(
    "unsupported url",
    "unsupported",
    "not supported",
    "sin soporte",
    "no suitable extractor",
    "no video formats",
    "requested format is not available",
    "unable to extract",
    "no downloadable",
    "no media",
    "invalid url",
    "not a valid url",
    "no se pudo resolver",
    "no se pudo descargar",
    "no devolvió una url reproducible",
    "no devolvio una url reproducible",
    "devolvió una respuesta no válida",
    "devolvio una respuesta no valida",
    "error de resolución",
    "error de resolucion",
    "url vacía",
    "url vacia",
    "cookie",
    "cookies",
    "sign in",
    "signin",
    "log in",
    "login",
    "not a bot",
    "captcha",
    "age-restricted",
    "age restricted",
    "private video",
    "members-only",
    "members only",
    "registered users",
    "authentication",
    "authorization",
    "unauthorized",
    "inicia sesión",
    "iniciar sesión",
    "inicia sesion",
    "iniciar sesion",
    "video unavailable",
    "this video is unavailable",
)
