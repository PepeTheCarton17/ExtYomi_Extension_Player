package eu.kanade.domain.ui.model

/**
 * Controls which of the Manga/Anime/Novel sub-tabs are shown in the split home sections
 * (Updates, History) and their default selection.
 */
enum class HomeTabsMode {
    /** All tabs, anime selected first. */
    ALL,

    /** All tabs, manga selected first. */
    MANGA_FIRST,

    /** All tabs, novels selected first. */
    NOVEL_FIRST,

    /** Anime and manga tabs. */
    ANIME_MANGA,

    /** Anime and novel tabs. */
    ANIME_NOVEL,

    /** Manga and novel tabs. */
    MANGA_NOVEL,

    /** Only the Anime tab. */
    ANIME_ONLY,

    /** Only the Manga tab. */
    MANGA_ONLY,

    /** Only the Novel tab. */
    NOVEL_ONLY,

    // Legacy value kept for preference deserialization compatibility.
    /** @deprecated Legacy alias for [ALL]. */
    ANIME_FIRST,
    ;

    val showAnime: Boolean get() = when (this) {
        MANGA_ONLY, MANGA_NOVEL, NOVEL_ONLY -> false
        else -> true
    }

    val showManga: Boolean get() = when (this) {
        ANIME_ONLY, ANIME_NOVEL, NOVEL_ONLY -> false
        else -> true
    }

    val showNovel: Boolean get() = when (this) {
        ALL, MANGA_FIRST, NOVEL_FIRST, ANIME_NOVEL, MANGA_NOVEL, NOVEL_ONLY, ANIME_FIRST -> true
        else -> false
    }

    /** Index to select first in the resulting tab list. */
    val defaultIndex: Int get() = when (this) {
        MANGA_FIRST -> 1
        NOVEL_FIRST -> 2
        else -> 0
    }
}
