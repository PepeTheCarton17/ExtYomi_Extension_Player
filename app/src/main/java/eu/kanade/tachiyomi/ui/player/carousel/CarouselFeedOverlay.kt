package eu.kanade.tachiyomi.ui.player.carousel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.tachiyomi.animesource.CarouselFeedItem
import eu.kanade.tachiyomi.animesource.CarouselRailAction
import eu.kanade.tachiyomi.util.system.DeviceCapabilities
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import mihon.core.designsystem.utils.isMediumWidthWindow
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.icons.MaterialSymbols
import kotlin.math.abs

private const val LONG_PRESS_TIMEOUT_MS = 450L
private const val CENTER_PAUSE_VISIBLE_MS = 2_000L

private enum class TapSide {
    Left,
    Right,
}

private data class PendingSideTap(
    val time: Long,
    val side: TapSide,
)

@Composable
internal fun CarouselFeedOverlay(
    state: CarouselUiState,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    if (state.items.isEmpty()) {
        val feedState = if (state.feedState == CarouselFeedState.Ready) {
            CarouselFeedState.Empty
        } else {
            state.feedState
        }
        CarouselFeedStateView(
            feedState = feedState,
            onRetry = callbacks::onRetry,
            modifier = modifier,
        )
        return
    }

    CarouselFeedPager(
        state = state,
        callbacks = callbacks,
        modifier = modifier,
    )
}

@Composable
private fun CarouselFeedStateView(
    feedState: CarouselFeedState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(MaterialTheme.padding.large),
        contentAlignment = Alignment.Center,
    ) {
        when (feedState) {
            CarouselFeedState.Loading -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
            ) {
                CircularProgressIndicator()
                Text(
                    text = stringResource(AYMR.strings.carousel_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
            CarouselFeedState.Empty, CarouselFeedState.Ready -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
            ) {
                Text(
                    text = stringResource(AYMR.strings.carousel_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = onRetry) {
                    Text(text = stringResource(AYMR.strings.carousel_retry))
                }
            }
            is CarouselFeedState.Error -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Text(
                    text = stringResource(AYMR.strings.carousel_error),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                feedState.message?.takeIf { it.isNotBlank() }?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                Button(onClick = onRetry) {
                    Text(text = stringResource(AYMR.strings.carousel_retry))
                }
            }
        }
    }
}

@Composable
private fun CarouselFeedPager(
    state: CarouselUiState,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    var showQuickActions by remember { mutableStateOf(false) }
    val latestCurrentIndex by rememberUpdatedState(state.currentIndex)
    val latestCallbacks by rememberUpdatedState(callbacks)

    val itemCount = state.items.size
    val initialPage = state.currentIndex.coerceIn(0, (itemCount - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { state.items.size },
    )

    LaunchedEffect(state.currentIndex, itemCount) {
        if (itemCount == 0) return@LaunchedEffect
        val target = state.currentIndex.coerceIn(0, itemCount - 1)
        // Wait for an in-progress swipe or refresh replacement to settle before snapping the
        // pager, otherwise a reload during a gesture can leave the feed on an invalid page.
        snapshotFlow { pagerState.isScrollInProgress }.first { !it }
        if (pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { settledPage ->
                if (settledPage != latestCurrentIndex) {
                    latestCallbacks.onPageSettled(settledPage)
                }
            }
    }

    LaunchedEffect(pagerState.settledPage, state.hasNextPage, itemCount) {
        if (state.hasNextPage && state.items.isNotEmpty() && pagerState.settledPage >= state.items.lastIndex) {
            latestCallbacks.onLoadMore()
        }
    }

    // The UI chrome stays fixed above the pager. Only the real mpv surface is translated with
    // the active page offset, so swiping moves the video while the overlay does not slide away.
    LaunchedEffect(state.currentIndex) {
        latestCallbacks.onVideoDragOffset(0f)
    }
    DisposableEffect(Unit) {
        onDispose { latestCallbacks.onVideoDragOffset(0f) }
    }
    LaunchedEffect(pagerState, state.currentIndex) {
        snapshotFlow {
            val page = pagerState.layoutInfo.visiblePagesInfo
                .firstOrNull { it.index == state.currentIndex }
            page?.offset ?: 0
        }
            .distinctUntilChanged()
            .collect { offset ->
                latestCallbacks.onVideoDragOffset(offset.toFloat())
            }
    }

    Box(modifier = modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            key = { index -> state.items.getOrNull(index)?.carouselStableKey() ?: index },
        ) { page ->
            val item = state.items.getOrNull(page) ?: return@VerticalPager
            if (page == state.currentIndex) {
                // Transparent active page: the single mpv surface renders underneath it. Keeping
                // the gesture surface inside the pager page lets vertical drags reach the pager;
                // the visible chrome is composed once above the pager and never slides.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .carouselPlaybackGestures(
                            callbacks = callbacks,
                            onShowQuickActions = { showQuickActions = true },
                        ),
                )
            } else {
                CarouselInactivePage(
                    item = item,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val activeItem = state.items.getOrNull(state.currentIndex) ?: state.items.firstOrNull()
        if (activeItem != null) {
            CarouselActivePage(
                state = state,
                item = activeItem,
                callbacks = callbacks,
                onOpenQuickActions = { showQuickActions = true },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (state.isLoadingMore) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = MaterialTheme.padding.large)
                    .size(24.dp),
                color = Color.White,
                strokeWidth = 2.dp,
            )
        }

        if (showQuickActions) {
            CarouselQuickActionsSheet(
                isOnlineSource = state.isOnlineSource,
                currentQuality = carouselQualityLabel(state.currentQualityTitle),
                showNotInterested = !state.isEntryPlaylistMode,
                onDismissRequest = { showQuickActions = false },
                onOpenSheet = { sheet ->
                    showQuickActions = false
                    callbacks.onOpenSheet(sheet)
                },
                onNotInterestedChannel = {
                    showQuickActions = false
                    callbacks.onNotInterestedChannel()
                },
                onNotInterestedVideo = {
                    showQuickActions = false
                    callbacks.onNotInterestedVideo()
                },
            )
        }
    }
}

@Composable
private fun CarouselInactivePage(
    item: CarouselFeedItem,
    modifier: Modifier = Modifier,
) {
    val showFullCover = !isMediumWidthWindow() && !DeviceCapabilities.isWindowsSubsystemForAndroid
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        val coverUrl = item.thumbnailUrl ?: item.coverUrl
        if (showFullCover && coverUrl != null) {
            ItemCover.Book(
                data = coverUrl,
                modifier = Modifier.fillMaxSize(),
                contentDescription = item.title,
                shape = RectangleShape,
            )
        } else if (showFullCover) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(64.dp),
                )
            }
        }
    }
}

@Composable
private fun CarouselActivePage(
    state: CarouselUiState,
    item: CarouselFeedItem,
    callbacks: CarouselUiCallbacks,
    onOpenQuickActions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cleanView = state.holdSpeed != null
    Box(modifier = modifier.fillMaxSize()) {
        if (!cleanView) {
            // Soft scrims for legibility over the real video surface.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.58f),
                            0.22f to Color.Transparent,
                            0.68f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.74f),
                        ),
                    ),
            )
        }

        CompositionLocalProvider(LocalContentColor provides Color.White) {
            if (cleanView) {
                // Speed-boost gesture: keep the video clean and leave only the subtitle.
                if (state.subtitleText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(
                                horizontal = MaterialTheme.padding.medium,
                                vertical = MaterialTheme.padding.medium,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        CarouselSubtitle(text = state.subtitleText)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding(),
                ) {
                    CarouselTopBar(
                        state = state,
                        callbacks = callbacks,
                        onOpenQuickActions = onOpenQuickActions,
                    )
                    if (state.search.showingResultsInFeed) {
                        CarouselSearchResultsBar(
                            query = state.search.query,
                            onExit = callbacks::onExitSearchResults,
                        )
                    }
                }

                CarouselCenterContent(
                    state = state,
                    callbacks = callbacks,
                    modifier = Modifier.fillMaxSize(),
                )

                CarouselActionRail(
                    state = state,
                    item = item,
                    callbacks = callbacks,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = MaterialTheme.padding.small),
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MaterialTheme.padding.medium),
                    ) {
                        if (state.subtitleText.isNotBlank()) {
                            CarouselSubtitle(
                                text = state.subtitleText,
                                modifier = Modifier.padding(bottom = MaterialTheme.padding.small),
                            )
                        }
                        CarouselCaption(
                            state = state,
                            item = item,
                            callbacks = callbacks,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = RailClearance),
                        )
                        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
                        CarouselSeekBar(
                            position = state.playbackPosition,
                            duration = state.playbackDuration,
                            buffered = state.bufferedPosition,
                            onSeek = callbacks::onSeek,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    CarouselBottomNav(
                        destination = CarouselDestination.Feed,
                        onSelect = callbacks::onDestinationSelected,
                        overVideo = true,
                    )
                }
            }
        }
    }
}

private val RailClearance = 72.dp

@Composable
private fun CarouselTopBar(
    state: CarouselUiState,
    callbacks: CarouselUiCallbacks,
    onOpenQuickActions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.extraSmall, vertical = MaterialTheme.padding.extraSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = callbacks::onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(MR.strings.action_back),
            )
        }
        Text(
            text = state.sourceName,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = MaterialTheme.padding.extraSmall),
            style = MaterialTheme.typography.titleMedium,
            color = LocalContentColor.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val qualityLabel = carouselQualityLabel(state.currentQualityTitle)
        if (qualityLabel != null && state.isOnlineSource) {
            val qualityDescription = stringResource(AYMR.strings.carousel_current_quality, qualityLabel)
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp, max = MaterialTheme.padding.extraLarge * 5)
                    .padding(horizontal = MaterialTheme.padding.extraSmall)
                    .clip(MaterialTheme.shapes.small)
                    .background(Color.Black.copy(alpha = 0.34f))
                    .clickable(
                        role = Role.Button,
                        onClick = { callbacks.onOpenSheet(CarouselPlayerSheet.Quality) },
                    )
                    .semantics { contentDescription = qualityDescription }
                    .padding(horizontal = MaterialTheme.padding.small),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = qualityLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = LocalContentColor.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(AYMR.strings.carousel_more),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(AYMR.strings.carousel_quick_actions),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onOpenQuickActions()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(AYMR.strings.carousel_back_to_normal),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        callbacks.onSwitchToClassic()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(AYMR.strings.carousel_view_entry),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        callbacks.onOpenEntry()
                    },
                )
            }
        }
    }
}

@Composable
private fun CarouselSearchResultsBar(
    query: String,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (query.isBlank()) {
        stringResource(AYMR.strings.carousel_search_results)
    } else {
        stringResource(AYMR.strings.carousel_search_results_for, query)
    }
    Surface(
        modifier = modifier
            .padding(horizontal = MaterialTheme.padding.medium)
            .fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = Color.Black.copy(alpha = 0.48f),
        contentColor = Color.White,
    ) {
        Row(
            modifier = Modifier.padding(start = MaterialTheme.padding.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onExit) {
                Text(
                    text = stringResource(AYMR.strings.carousel_search_exit),
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun CarouselCenterContent(
    state: CarouselUiState,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    val loading = state.itemLoading || state.isLoading
    val error = state.itemError
    var introFeedbackDone by remember { mutableStateOf(false) }
    var introFeedbackVisible by remember { mutableStateOf(false) }
    var pauseFeedbackVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.paused, loading, error) {
        if (loading || error != null) {
            pauseFeedbackVisible = false
            return@LaunchedEffect
        }
        if (state.paused) {
            // Wait a moment so the internal pause while switching chapters never flashes the
            // play button; only a pause that stays active is shown.
            delay(250)
            pauseFeedbackVisible = true
            return@LaunchedEffect
        }
        pauseFeedbackVisible = false
        if (!introFeedbackDone) {
            introFeedbackDone = true
            introFeedbackVisible = true
            delay(CENTER_PAUSE_VISIBLE_MS)
            introFeedbackVisible = false
        }
    }
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> Column(
                modifier = Modifier.padding(MaterialTheme.padding.large),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
            ) {
                CircularProgressIndicator(color = Color.White)
                Text(
                    text = stringResource(AYMR.strings.carousel_chapter_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current,
                    textAlign = TextAlign.Center,
                )
            }
            error != null -> Column(
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.large),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Text(
                    text = stringResource(AYMR.strings.carousel_chapter_error),
                    style = MaterialTheme.typography.titleMedium,
                    color = LocalContentColor.current,
                    textAlign = TextAlign.Center,
                )
                if (error.isNotBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.82f),
                        textAlign = TextAlign.Center,
                    )
                }
                Button(onClick = callbacks::onRetry) {
                    Text(text = stringResource(AYMR.strings.carousel_retry))
                }
            }
            else -> if ((state.paused && pauseFeedbackVisible) || introFeedbackVisible) {
                val toggleDescription = if (state.paused) {
                    stringResource(AYMR.strings.action_play)
                } else {
                    stringResource(MR.strings.action_pause)
                }
                IconButton(
                    onClick = callbacks::onTogglePause,
                    modifier = Modifier
                        .size(64.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape),
                ) {
                    Icon(
                        imageVector = if (state.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = toggleDescription,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CarouselActionRail(
    state: CarouselUiState,
    item: CarouselFeedItem,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    if (state.config.actions.isEmpty()) return
    Column(
        modifier = modifier.padding(vertical = MaterialTheme.padding.extraSmall),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        state.config.actions.forEach { action ->
            when (action) {
                CarouselRailAction.Profile -> CarouselProfileRailButton(
                    state = state,
                    item = item,
                    callbacks = callbacks,
                )
                CarouselRailAction.Library -> CarouselRailButton(
                    icon = if (state.isFavorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    contentDescription = if (state.isFavorite) {
                        stringResource(AYMR.strings.carousel_favorited)
                    } else {
                        stringResource(AYMR.strings.carousel_favorite)
                    },
                    onClick = callbacks::onToggleLibrary,
                    highlighted = state.isFavorite,
                )
                CarouselRailAction.Download -> CarouselDownloadButton(
                    state = state,
                    onClick = callbacks::onDownload,
                )
                CarouselRailAction.Share -> CarouselRailButton(
                    icon = Icons.Default.Share,
                    contentDescription = stringResource(MR.strings.action_share),
                    onClick = callbacks::onShare,
                )
            }
        }
    }
}

@Composable
private fun CarouselProfileRailButton(
    state: CarouselUiState,
    item: CarouselFeedItem,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(54.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = callbacks::onOpenEntry),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.coverUrl.isNullOrBlank()) {
                ItemCover.Square(
                    data = item.coverUrl,
                    modifier = Modifier.size(40.dp),
                    contentDescription = item.entryTitle,
                    shape = CircleShape,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = item.entryTitle,
                    tint = LocalContentColor.current,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        if (state.config.supportsFollow) {
            val followDescription = if (state.followEnabled) {
                stringResource(AYMR.strings.carousel_following)
            } else {
                stringResource(AYMR.strings.carousel_follow)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = callbacks::onToggleFollow)
                    .semantics { contentDescription = followDescription },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (state.followEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    contentColor = if (state.followEnabled) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onError
                    },
                    modifier = Modifier.size(20.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.padding(MaterialTheme.padding.extraSmall),
                    )
                }
            }
        }
    }
}

@Composable
private fun CarouselRailButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(48.dp)
            .then(
                if (highlighted) {
                    Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                } else {
                    Modifier
                },
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (highlighted) MaterialTheme.colorScheme.onPrimary else LocalContentColor.current,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun CarouselDownloadButton(
    state: CarouselUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = when (state.downloadState) {
        CarouselDownloadUiState.NotDownloaded, CarouselDownloadUiState.Failed -> {
            stringResource(AYMR.strings.carousel_download)
        }
        CarouselDownloadUiState.Queued, CarouselDownloadUiState.Downloading -> {
            stringResource(AYMR.strings.carousel_downloading)
        }
        CarouselDownloadUiState.Downloaded -> {
            stringResource(AYMR.strings.carousel_downloaded)
        }
    }
    IconButton(
        onClick = onClick,
        modifier = modifier.size(48.dp),
    ) {
        when (state.downloadState) {
            CarouselDownloadUiState.Downloaded -> Icon(
                imageVector = Icons.Default.DownloadDone,
                contentDescription = description,
                tint = LocalContentColor.current,
                modifier = Modifier.size(24.dp),
            )
            CarouselDownloadUiState.Downloading, CarouselDownloadUiState.Queued -> {
                val downloadProgress = state.downloadProgress
                if (state.downloadState == CarouselDownloadUiState.Downloading && downloadProgress in 1..99) {
                    CircularProgressIndicator(
                        progress = { downloadProgress / 100f },
                        modifier = Modifier
                            .size(24.dp)
                            .semantics { contentDescription = description },
                        color = LocalContentColor.current,
                        trackColor = LocalContentColor.current.copy(alpha = 0.24f),
                        strokeWidth = 2.dp,
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .semantics { contentDescription = description },
                        color = LocalContentColor.current,
                        strokeWidth = 2.dp,
                    )
                }
            }
            CarouselDownloadUiState.NotDownloaded, CarouselDownloadUiState.Failed -> Icon(
                imageVector = MaterialSymbols.Rounded.Download,
                contentDescription = description,
                tint = LocalContentColor.current,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun CarouselSubtitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        // A plain Box instead of Surface: Surface adds an empty pointerInput that swallows
        // long-press events aimed at the quick-actions zone underneath.
        Box(
            modifier = Modifier
                .widthIn(max = MaterialTheme.padding.extraLarge * 10)
                .clip(MaterialTheme.shapes.small)
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(
                    horizontal = MaterialTheme.padding.small,
                    vertical = MaterialTheme.padding.extraSmall,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun carouselQualityLabel(title: String?): String? =
    title
        ?.substringBefore('·')
        ?.trim()
        ?.trimEnd('Â', '\uFFFD')
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

@Composable
private fun CarouselCaption(
    state: CarouselUiState,
    item: CarouselFeedItem,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    // The entry title is a clickable row to the entry; the video title and description can be
    // expanded when they overflow the two-line preview, showing "Show more / Show less".
    var expanded by remember(item.feedItemId) { mutableStateOf(false) }
    var titleTruncated by remember(item.feedItemId) { mutableStateOf(false) }
    var descriptionTruncated by remember(item.feedItemId) { mutableStateOf(false) }
    val description = item.description?.takeIf { it.isNotBlank() }
    val textMaxLines = if (expanded) Int.MAX_VALUE else 2
    val textOverflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        Text(
            text = item.entryTitle,
            style = MaterialTheme.typography.titleSmall,
            color = LocalContentColor.current,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = callbacks::onOpenEntry)
                .padding(vertical = MaterialTheme.padding.extraSmall),
        )
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = LocalContentColor.current,
            maxLines = textMaxLines,
            overflow = textOverflow,
            onTextLayout = { result ->
                if (!expanded) titleTruncated = result.hasVisualOverflow
            },
        )
        description?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = LocalContentColor.current.copy(alpha = 0.78f),
                maxLines = textMaxLines,
                overflow = textOverflow,
                onTextLayout = { result ->
                    if (!expanded) descriptionTruncated = result.hasVisualOverflow
                },
            )
        }
        if (expanded || titleTruncated || descriptionTruncated) {
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(
                        if (expanded) AYMR.strings.carousel_show_less else AYMR.strings.carousel_show_more,
                    ),
                    color = LocalContentColor.current,
                )
            }
        }
    }
}

@Composable
private fun CarouselSeekBar(
    position: Float,
    duration: Float,
    buffered: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnSeek by rememberUpdatedState(onSeek)
    val safeDuration = if (duration.isFinite()) duration.coerceAtLeast(0f) else 0f
    val safePosition = if (position.isFinite()) position.coerceAtLeast(0f) else 0f
    val safeBuffered = if (buffered.isFinite()) buffered.coerceAtLeast(0f) else 0f
    val progress = if (safeDuration > 0f) (safePosition / safeDuration).coerceIn(0f, 1f) else 0f
    val bufferedProgress = if (safeDuration > 0f) (safeBuffered / safeDuration).coerceIn(0f, 1f) else 0f
    val progressColor = MaterialTheme.colorScheme.primary
    val trackColor = LocalContentColor.current.copy(alpha = 0.28f)
    val bufferColor = LocalContentColor.current.copy(alpha = 0.48f)
    val timesColor = LocalContentColor.current.copy(alpha = 0.9f)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        Text(
            text = formatPlaybackTime(safePosition),
            style = MaterialTheme.typography.labelSmall,
            color = timesColor,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        if (safeDuration > 0f && size.width > 0) {
                            val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                            currentOnSeek(fraction * safeDuration)
                        }
                    }
                }
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackHeight = 4.dp.toPx()
                val top = (size.height - trackHeight) / 2f
                val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, trackHeight),
                    cornerRadius = corner,
                )
                if (bufferedProgress > 0f) {
                    drawRoundRect(
                        color = bufferColor,
                        topLeft = Offset(0f, top),
                        size = Size(size.width * bufferedProgress, trackHeight),
                        cornerRadius = corner,
                    )
                }
                if (progress > 0f) {
                    drawRoundRect(
                        color = progressColor,
                        topLeft = Offset(0f, top),
                        size = Size(size.width * progress, trackHeight),
                        cornerRadius = corner,
                    )
                }
            }
        }
        Text(
            text = formatPlaybackTime(safeDuration),
            style = MaterialTheme.typography.labelSmall,
            color = timesColor,
        )
    }
}

private fun formatPlaybackTime(seconds: Float): String {
    val totalSeconds = seconds.coerceAtLeast(0f).toInt()
    val minutes = totalSeconds / 60
    val remainder = totalSeconds % 60
    return "$minutes:${remainder.toString().padStart(2, '0')}"
}

@Composable
private fun Modifier.carouselPlaybackGestures(
    callbacks: CarouselUiCallbacks,
    onShowQuickActions: () -> Unit,
): Modifier {
    val currentCallbacks by rememberUpdatedState(callbacks)
    val currentShowQuickActions by rememberUpdatedState(onShowQuickActions)
    val swipeThresholdPx = with(LocalDensity.current) { 80.dp.toPx() }

    return pointerInput(swipeThresholdPx) {
        var pendingSideTap: PendingSideTap? = null

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointerId = down.id
            val downPosition = down.position
            val downTime = down.uptimeMillis
            val width = size.width.toFloat()
            val height = size.height.toFloat()
            val centerTap = isCenterTapZone(downPosition, width, height)
            val downSide = tapSideOf(downPosition.x, width)
            val previousTap = pendingSideTap
            val secondSideTap = previousTap != null &&
                downTime - previousTap.time <= viewConfiguration.doubleTapTimeoutMillis &&
                previousTap.side == downSide &&
                !centerTap
            pendingSideTap = null

            var holdingSpeed = false
            try {
                var lastEventTime = downTime
                var totalDx = 0f
                var totalDy = 0f
                var horizontalDrag = false
                var horizontalStartChange: PointerInputChange? = null
                var longPress = false
                var upChange: PointerInputChange? = null
                var cancelled = false
                val touchSlop = viewConfiguration.touchSlop

                // Phase 1: wait for up / touch slop / long-press timeout without consuming anything
                // so VerticalPager keeps full control of vertical drags.
                while (true) {
                    val remaining = downTime + LONG_PRESS_TIMEOUT_MS - lastEventTime
                    if (remaining <= 0L) {
                        longPress = true
                        break
                    }
                    val event = withTimeoutOrNull(remaining) { awaitPointerEvent() }
                    if (event == null) {
                        longPress = true
                        break
                    }
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null || change.isConsumed) {
                        cancelled = true
                        break
                    }
                    lastEventTime = change.uptimeMillis
                    totalDx = change.position.x - downPosition.x
                    totalDy = change.position.y - downPosition.y
                    if (!change.pressed) {
                        upChange = change
                        break
                    }
                    val absDx = abs(totalDx)
                    val absDy = abs(totalDy)
                    if (absDy > touchSlop && absDy >= absDx) {
                        // Vertical movement belongs to the VerticalPager.
                        cancelled = true
                        break
                    }
                    if (absDx > touchSlop && absDx > absDy) {
                        horizontalDrag = true
                        horizontalStartChange = change
                        break
                    }
                }

                if (cancelled) {
                    // Nothing to do; finally has no hold speed to release.
                } else if (horizontalDrag) {
                    horizontalStartChange?.consume()
                    var dragCancelled = false
                    var dragUp: PointerInputChange? = null
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                        if (change == null) {
                            dragCancelled = true
                            break
                        }
                        totalDx = change.position.x - downPosition.x
                        if (!change.pressed) {
                            dragUp = change
                            break
                        }
                        if (change.isConsumed) {
                            dragCancelled = true
                            break
                        }
                        change.consume()
                    }
                    if (!dragCancelled && dragUp != null && totalDx <= -swipeThresholdPx) {
                        currentCallbacks.onOpenEntry()
                    }
                } else if (longPress) {
                    if (isQuickActionsZone(downPosition, width, height)) {
                        currentShowQuickActions()
                        // Swallow the rest of the press so the release cannot trigger a swipe/tap.
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            val pressed = change.pressed
                            change.consume()
                            if (!pressed) break
                        }
                    } else {
                        holdingSpeed = true
                        currentCallbacks.onHoldSpeedStart()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            val dx = change.position.x - change.previousPosition.x
                            if (dx != 0f) {
                                currentCallbacks.onHoldSpeedDrag(dx)
                            }
                            val pressed = change.pressed
                            change.consume()
                            if (!pressed) break
                        }
                    }
                } else if (upChange != null) {
                    if (centerTap) {
                        currentCallbacks.onTogglePause()
                    } else if (secondSideTap) {
                        currentCallbacks.onSeekBy(if (downSide == TapSide.Left) -10 else 10)
                    } else {
                        pendingSideTap = PendingSideTap(time = upChange.uptimeMillis, side = downSide)
                    }
                }
            } finally {
                if (holdingSpeed) {
                    holdingSpeed = false
                    currentCallbacks.onHoldSpeedEnd()
                }
            }
        }
    }
}

private fun isCenterTapZone(position: Offset, width: Float, height: Float): Boolean {
    if (width <= 0f || height <= 0f) return false
    val x = position.x / width
    val y = position.y / height
    return x in 0.18f..0.82f && y in 0.30f..0.72f
}

private fun isQuickActionsZone(position: Offset, width: Float, height: Float): Boolean {
    if (width <= 0f || height <= 0f) return false
    val x = position.x / width
    val y = position.y / height
    return y > 0.62f && x in 0.12f..0.88f
}

private fun tapSideOf(x: Float, width: Float): TapSide {
    return if (x < width / 2f) TapSide.Left else TapSide.Right
}
