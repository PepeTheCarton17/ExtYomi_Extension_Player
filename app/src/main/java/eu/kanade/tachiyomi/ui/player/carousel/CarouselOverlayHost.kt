package eu.kanade.tachiyomi.ui.player.carousel

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.player.PlayerActivity
import eu.kanade.tachiyomi.ui.player.PlayerViewModel
import eu.kanade.tachiyomi.ui.player.Sheets

@Composable
fun CarouselOverlayHost(
    viewModel: PlayerViewModel,
    activity: PlayerActivity,
    onBack: () -> Unit,
    onSwitchToClassic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.carouselState.collectAsState()
    val currentOnBack = rememberUpdatedState(onBack)
    val currentOnSwitchToClassic = rememberUpdatedState(onSwitchToClassic)

    val callbacks = remember(viewModel, activity) {
        object : CarouselUiCallbacks {
            override fun onBack() {
                currentOnBack.value()
            }

            override fun onSwitchToClassic() {
                currentOnSwitchToClassic.value()
            }

            override fun onOpenEntry() {
                val animeId = viewModel.carouselState.value.entryAnimeId ?: return
                viewModel.onCarouselExternalProfileOpen()
                MainActivity.openAnimeScreen(activity, animeId, fromCarousel = true)
            }

            override fun onOpenProfileEntry(animeId: Long) {
                viewModel.onCarouselExternalProfileOpen()
                MainActivity.openAnimeScreen(activity, animeId, fromCarousel = true)
            }

            override fun onDestinationSelected(destination: CarouselDestination) {
                when (destination) {
                    CarouselDestination.Feed -> {
                        viewModel.onCarouselSearchClose()
                        viewModel.onCarouselProfileClose()
                        viewModel.onCarouselExitSearchResults()
                    }
                    CarouselDestination.Search -> viewModel.onCarouselSearchOpen()
                    CarouselDestination.Profile -> viewModel.onCarouselProfileOpen()
                }
            }

            override fun onCloseProfile() {
                viewModel.onCarouselProfileClose()
            }

            override fun onSelectProfileTab(tab: CarouselProfileTab) {
                viewModel.onCarouselSelectProfileTab(tab)
            }

            override fun onRefreshProfile() {
                viewModel.onCarouselRefreshProfile()
            }

            override fun onUnfollowProfile(entryUrl: String) {
                viewModel.onCarouselUnfollowProfile(entryUrl)
            }

            override fun onLongPressProfileEntry(animeId: Long) {
                viewModel.onCarouselProfileEntryLongPress(animeId)
            }

            override fun onDismissProfileCategoryDialog() {
                viewModel.onCarouselDismissProfileCategoryDialog()
            }

            override fun onConfirmProfileCategories(categoryIds: List<Long>) {
                viewModel.onCarouselConfirmProfileCategories(categoryIds)
            }

            override fun onResetProfileRecommendations() {
                viewModel.onCarouselResetRecommendations()
            }

            override fun onNotInterestedChannel() {
                viewModel.onCarouselNotInterested(muteChannel = true)
            }

            override fun onNotInterestedVideo() {
                viewModel.onCarouselNotInterested(muteChannel = false)
            }

            override fun onVideoDragOffset(offsetY: Float) {
                activity.setCarouselVideoTranslationY(offsetY)
            }

            override fun onToggleLibrary() {
                viewModel.onCarouselToggleLibrary()
            }

            override fun onDownload() {
                viewModel.onCarouselDownload()
            }

            override fun onShare() {
                val snapshot = viewModel.carouselState.value
                val item = snapshot.items.getOrNull(snapshot.currentIndex) ?: return
                val shareText = if (item.entryUrl.isBlank()) {
                    item.title
                } else {
                    "${item.title}\n${item.entryUrl}"
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, item.title)
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                runCatching {
                    activity.startActivity(Intent.createChooser(intent, null))
                }
            }

            override fun onToggleFollow() {
                viewModel.onCarouselToggleFollow()
            }

            override fun onTogglePause() {
                viewModel.pauseUnpause()
            }

            override fun onSeek(position: Float) {
                viewModel.seekTo(position.toInt(), true)
            }

            override fun onSeekBy(seconds: Int) {
                viewModel.seekBy(seconds)
            }

            override fun onOpenSheet(sheet: CarouselPlayerSheet) {
                val target = when (sheet) {
                    CarouselPlayerSheet.Speed -> Sheets.PlaybackSpeed
                    CarouselPlayerSheet.Subtitles -> Sheets.SubtitleTracks
                    CarouselPlayerSheet.Audio -> Sheets.AudioTracks
                    CarouselPlayerSheet.Quality -> {
                        if (!viewModel.carouselState.value.isOnlineSource) return
                        Sheets.QualityTracks
                    }
                    CarouselPlayerSheet.More -> Sheets.More
                }
                viewModel.showSheet(target)
            }

            override fun onOpenQuickActions() {
                viewModel.showSheet(Sheets.More)
            }

            override fun onOpenSearch() {
                viewModel.onCarouselSearchOpen()
            }

            override fun onCloseSearch() {
                viewModel.onCarouselSearchClose()
            }

            override fun onExitSearchResults() {
                viewModel.onCarouselExitSearchResults()
            }

            override fun onSearchQueryChange(query: String) {
                viewModel.onCarouselSearchQueryChange(query)
            }

            override fun onSearchSubmit() {
                viewModel.onCarouselSearchSubmit()
            }

            override fun onSearchRecentClick(query: String) {
                viewModel.onCarouselSearchRecentClick(query)
            }

            override fun onSearchResultClick(index: Int) {
                viewModel.onCarouselSearchResultClick(index)
            }

            override fun onSearchSectionChange(sectionIds: Set<String>) {
                viewModel.onCarouselSearchSectionChange(sectionIds)
            }

            override fun onSearchFiltersChange(filters: AnimeFilterList) {
                viewModel.onCarouselSearchFiltersChange(filters)
            }

            override fun onSearchFilterReset() {
                viewModel.onCarouselSearchFilterReset()
            }

            override fun onSelectFeedSection(sectionId: String?) {
                viewModel.onCarouselSelectFeedSection(sectionId)
            }

            override fun onPageSettled(index: Int) {
                viewModel.onCarouselPageSettled(index)
            }

            override fun onLoadMore() {
                viewModel.onCarouselLoadMore()
            }

            override fun onRetry() {
                viewModel.onCarouselRetry()
            }

            override fun onRefreshFeed() {
                viewModel.onCarouselRefresh()
            }

            override fun onHoldSpeedStart() {
                viewModel.carouselHoldSpeedStart()
            }

            override fun onHoldSpeedDrag(delta: Float) {
                viewModel.carouselHoldSpeedChange(delta)
            }

            override fun onHoldSpeedEnd() {
                viewModel.carouselHoldSpeedEnd()
            }
        }
    }

    CarouselPlayerOverlay(
        state = state,
        callbacks = callbacks,
        modifier = modifier,
    )
}
