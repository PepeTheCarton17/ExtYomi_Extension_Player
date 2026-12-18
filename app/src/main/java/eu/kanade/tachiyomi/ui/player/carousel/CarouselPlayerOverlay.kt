package eu.kanade.tachiyomi.ui.player.carousel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex

/**
 * Compose overlay for the carousel player.
 *
 * The real video surface stays underneath this overlay: the active feed page is fully transparent
 * so mpv keeps rendering behind it, while inactive pages and the search screen are opaque.
 */
@Composable
fun CarouselPlayerOverlay(
    state: CarouselUiState,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    // Intercept Back while the in-player search/profile screen is visible or while the feed is
    // showing search results, so Back first returns to the normal feed. Sheets and the normal feed
    // leave Back to the activity.
    BackHandler(
        enabled = state.profileVisible || state.search.visible || state.search.showingResultsInFeed,
    ) {
        when {
            state.profileVisible -> callbacks.onCloseProfile()
            state.search.visible -> callbacks.onCloseSearch()
            else -> callbacks.onExitSearchResults()
        }
    }

    // PlayerControls is composed before this overlay and still hosts the real PlayerSheets in
    // carousel mode. Keep this overlay just below those sheets (while staying above the video
    // surface, which lives in a separate Android view) so the sheets remain visible and clickable.
    Box(modifier = modifier.fillMaxSize().zIndex(-1f)) {
        when {
            state.profileVisible -> {
                CarouselProfileOverlay(
                    state = state,
                    callbacks = callbacks,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            state.search.visible -> {
                CarouselSearchOverlay(
                    search = state.search,
                    callbacks = callbacks,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                CarouselFeedOverlay(
                    state = state,
                    callbacks = callbacks,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
