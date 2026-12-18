package eu.kanade.tachiyomi.ui.player.carousel

import eu.kanade.tachiyomi.animesource.CarouselConfig
import eu.kanade.tachiyomi.animesource.CarouselFeedItem
import eu.kanade.tachiyomi.animesource.CarouselFollowedProfile
import eu.kanade.tachiyomi.animesource.CarouselSection
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import tachiyomi.domain.category.model.Category

sealed interface CarouselFeedState {
    data object Loading : CarouselFeedState
    data object Ready : CarouselFeedState
    data object Empty : CarouselFeedState
    data class Error(val message: String? = null) : CarouselFeedState
}

enum class CarouselPlayerSheet {
    Speed,
    Subtitles,
    Audio,
    Quality,
    More,
}

enum class CarouselDownloadUiState {
    NotDownloaded,
    Queued,
    Downloading,
    Downloaded,
    Failed,
}

enum class CarouselDestination {
    Feed,
    Search,
    Profile,
}

enum class CarouselProfileTab {
    MyList,
    Following,
    Downloads,
    Bookmarked,
    History,
}

data class CarouselProfileEntry(
    val animeId: Long,
    val title: String,
    val coverUrl: String?,
    val totalEpisodes: Int? = null,
    val downloaded: Boolean = false,
    val bookmarked: Boolean = false,
    val progress: Float? = null,
)

data class CarouselProfileCategoryDialog(
    val animeId: Long,
    val categories: List<Category>,
    val selectedIds: Set<Long>,
)

data class CarouselSourceProfile(
    val sourceId: Long = -1L,
    val sourceName: String = "",
    val packageVersion: String = "",
    val language: String = "",
    val selectedTab: CarouselProfileTab = CarouselProfileTab.MyList,
    val isLoading: Boolean = false,
    val error: String? = null,
    val myList: List<CarouselProfileEntry> = emptyList(),
    val downloads: List<CarouselProfileEntry> = emptyList(),
    val bookmarked: List<CarouselProfileEntry> = emptyList(),
    val history: List<CarouselProfileEntry> = emptyList(),
    val following: List<CarouselFollowedProfile> = emptyList(),
    val categoryDialog: CarouselProfileCategoryDialog? = null,
    val mutedRecommendationCount: Int = 0,
) {
    fun entriesFor(tab: CarouselProfileTab): List<CarouselProfileEntry> = when (tab) {
        CarouselProfileTab.MyList -> myList
        CarouselProfileTab.Downloads -> downloads
        CarouselProfileTab.Bookmarked -> bookmarked
        CarouselProfileTab.History -> history
        CarouselProfileTab.Following -> emptyList()
    }
}

data class CarouselWatchedItem(
    val sourceId: Long,
    val entryUrl: String,
    val episodeUrl: String,
    val feedItemId: String,
    val title: String,
    val entryTitle: String,
    val thumbnailUrl: String?,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watchedAt: Long = 0L,
)

data class CarouselSearchUiState(
    val visible: Boolean = false,
    // True after opening a search result into the feed: swiping now navigates only those results.
    val showingResultsInFeed: Boolean = false,
    val query: String = "",
    val isLoading: Boolean = false,
    val hasSearched: Boolean = false,
    val items: List<CarouselFeedItem> = emptyList(),
    val error: String? = null,
    val sections: List<CarouselSection> = emptyList(),
    val selectedSectionIds: Set<String> = emptySet(),
    val filters: AnimeFilterList? = null,
    val recentQueries: List<String> = emptyList(),
)

data class CarouselUiState(
    val sourceId: Long = -1L,
    val sourceName: String = "",
    val config: CarouselConfig = CarouselConfig(),
    val items: List<CarouselFeedItem> = emptyList(),
    val currentIndex: Int = 0,
    val feedState: CarouselFeedState = CarouselFeedState.Loading,
    val itemLoading: Boolean = false,
    val itemError: String? = null,
    val entryAnimeId: Long? = null,
    val episodeId: Long? = null,
    val isFavorite: Boolean = false,
    val downloadState: CarouselDownloadUiState = CarouselDownloadUiState.NotDownloaded,
    val downloadProgress: Int = 0,
    val followEnabled: Boolean = false,
    val paused: Boolean = false,
    val isLoading: Boolean = false,
    val playbackSpeed: Float = 1f,
    val holdSpeed: Float? = null,
    val isOnlineSource: Boolean = true,
    val currentQualityTitle: String? = null,
    val subtitleText: String = "",
    val playbackPosition: Float = 0f,
    val playbackDuration: Float = 0f,
    val bufferedPosition: Float = 0f,
    val search: CarouselSearchUiState = CarouselSearchUiState(),
    val availableSections: List<CarouselSection> = emptyList(),
    val selectedFeedSectionId: String? = null,
    val hasNextPage: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isEntryPlaylistMode: Boolean = false,
    val profileVisible: Boolean = false,
    val profile: CarouselSourceProfile = CarouselSourceProfile(),
)

interface CarouselUiCallbacks {
    fun onBack()
    fun onSwitchToClassic()
    fun onOpenEntry()
    fun onOpenProfileEntry(animeId: Long)
    fun onDestinationSelected(destination: CarouselDestination)
    fun onCloseProfile()
    fun onSelectProfileTab(tab: CarouselProfileTab)
    fun onRefreshProfile()
    fun onUnfollowProfile(entryUrl: String)
    fun onLongPressProfileEntry(animeId: Long)
    fun onDismissProfileCategoryDialog()
    fun onConfirmProfileCategories(categoryIds: List<Long>)
    fun onResetProfileRecommendations()
    fun onNotInterestedChannel()
    fun onNotInterestedVideo()
    fun onVideoDragOffset(offsetY: Float)
    fun onToggleLibrary()
    fun onDownload()
    fun onShare()
    fun onToggleFollow()
    fun onTogglePause()
    fun onSeek(position: Float)
    fun onSeekBy(seconds: Int)
    fun onOpenSheet(sheet: CarouselPlayerSheet)
    fun onOpenQuickActions()
    fun onOpenSearch()
    fun onCloseSearch()
    fun onExitSearchResults()
    fun onSearchQueryChange(query: String)
    fun onSearchSubmit()
    fun onSearchRecentClick(query: String)
    fun onSearchResultClick(index: Int)
    fun onSearchSectionChange(sectionIds: Set<String>)
    fun onSearchFiltersChange(filters: AnimeFilterList)
    fun onSearchFilterReset()
    fun onSelectFeedSection(sectionId: String?)
    fun onPageSettled(index: Int)
    fun onLoadMore()
    fun onRetry()
    fun onRefreshFeed()
    fun onHoldSpeedStart()
    fun onHoldSpeedDrag(delta: Float)
    fun onHoldSpeedEnd()
}

/** Stable identifier even when an extension leaves [CarouselFeedItem.feedItemId] blank. */
internal fun CarouselFeedItem.carouselStableKey(): String =
    feedItemId.ifBlank { "$entryUrl|$episodeUrl" }
