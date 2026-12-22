package com.pepethecarton17.extyomi.resolver

internal enum class ResolverErrorCode(val wire: String) {
    EXTENSION_UPDATE("extension_update"),
    UNSUPPORTED_URL("unsupported_url"),
    GENERIC("error"),
}

internal data class ResolverFailure(
    val code: ResolverErrorCode,
    val message: String,
)

/**
 * Converts extractor/library failures into stable error codes and short user-facing messages.
 * Raw yt-dlp output (cookies, login prompts, format dumps) must never be sent back to ExtYomi.
 */
internal object ResolverErrors {
    const val UPDATE_MESSAGE = "Se necesita actualizar la extensión"
    const val UNSUPPORTED_MESSAGE = "URL sin soporte"
    const val GENERIC_MESSAGE = "No se pudo resolver el enlace"

    fun fromThrowable(error: Throwable?): ResolverFailure = fromRaw(error?.message)

    fun fromRaw(raw: String?): ResolverFailure {
        val text = raw.orEmpty()
            .lineSequence()
            .filterNot { it.trimStart().startsWith("WARNING: ffmpeg-location", ignoreCase = true) }
            .joinToString("\n")
            .trim()
            .lowercase()
        if (text.isEmpty()) return ResolverFailure(ResolverErrorCode.GENERIC, GENERIC_MESSAGE)
        if (OUTDATED_MARKERS.any { text.contains(it) }) {
            return ResolverFailure(ResolverErrorCode.EXTENSION_UPDATE, UPDATE_MESSAGE)
        }
        if (UNSUPPORTED_MARKERS.any { text.contains(it) }) {
            return ResolverFailure(ResolverErrorCode.UNSUPPORTED_URL, UNSUPPORTED_MESSAGE)
        }
        return ResolverFailure(ResolverErrorCode.GENERIC, GENERIC_MESSAGE)
    }

    fun unsupported(message: String = UNSUPPORTED_MESSAGE): ResolverFailure =
        ResolverFailure(ResolverErrorCode.UNSUPPORTED_URL, message)

    fun generic(message: String = GENERIC_MESSAGE): ResolverFailure =
        ResolverFailure(ResolverErrorCode.GENERIC, message)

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
        "no devolvió datos",
        "no devolvio datos",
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
}
