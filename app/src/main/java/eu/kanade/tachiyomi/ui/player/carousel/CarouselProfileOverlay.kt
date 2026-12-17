package eu.kanade.tachiyomi.ui.player.carousel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.entries.components.ItemCover
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Source profile opened from the bottom navigation bar: real library/downloads/bookmarks and
 * the extension's playback history, with the same four tabs and stats as the design mock.
 */
@Composable
internal fun CarouselProfileOverlay(
    state: CarouselUiState,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    val profile = state.profile
    val tabs = CarouselProfileTab.entries
    val selectedTab = profile.selectedTab
    val entries = profile.entriesFor(selectedTab)
    val version = profile.packageVersion.removePrefix("v").ifBlank { "?" }
    val sourceMeta = buildString {
        append(stringResource(AYMR.strings.carousel_source_profile, version))
        profile.language.takeIf { it.isNotBlank() }?.let { language ->
            append(" · ")
            append(language)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = MaterialTheme.padding.medium,
                    end = MaterialTheme.padding.small,
                    top = MaterialTheme.padding.medium,
                    bottom = MaterialTheme.padding.small,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.mediumSmall),
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .padding(MaterialTheme.padding.small),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = profile.sourceName.trim().firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.sourceName.ifBlank { state.sourceName },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sourceMeta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = callbacks::onRefreshProfile) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(AYMR.strings.carousel_profile_refresh),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.padding.medium,
                    vertical = MaterialTheme.padding.small,
                ),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            ProfileStat(
                value = profile.myList.size,
                label = stringResource(AYMR.strings.carousel_tab_my_list),
                modifier = Modifier.weight(1f),
            )
            ProfileStat(
                value = profile.downloads.size,
                label = stringResource(AYMR.strings.carousel_tab_downloads),
                modifier = Modifier.weight(1f),
            )
            ProfileStat(
                value = profile.bookmarked.size,
                label = stringResource(AYMR.strings.carousel_tab_bookmarked),
                modifier = Modifier.weight(1f),
            )
            ProfileStat(
                value = profile.history.size,
                label = stringResource(AYMR.strings.carousel_tab_history),
                modifier = Modifier.weight(1f),
            )
        }

        TabRow(
            selectedTabIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            tabs.forEach { tab ->
                Tab(
                    selected = tab == selectedTab,
                    onClick = { callbacks.onSelectProfileTab(tab) },
                    text = {
                        Text(
                            text = profileTabLabel(tab),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                profile.isLoading && entries.isEmpty() -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = stringResource(AYMR.strings.carousel_profile_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                profile.error != null && entries.isEmpty() -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = MaterialTheme.padding.large),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                ) {
                    Text(
                        text = stringResource(AYMR.strings.carousel_profile_error),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    profile.error.takeIf { it.isNotBlank() }?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Button(onClick = callbacks::onRefreshProfile) {
                        Text(text = stringResource(AYMR.strings.carousel_retry))
                    }
                }

                entries.isEmpty() -> Text(
                    text = profileEmptyText(selectedTab),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(
                            horizontal = MaterialTheme.padding.large,
                            vertical = MaterialTheme.padding.extraLarge,
                        ),
                )

                else -> Column(modifier = Modifier.fillMaxSize()) {
                    if (profile.isLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = MaterialTheme.padding.medium),
                        contentPadding = PaddingValues(vertical = MaterialTheme.padding.small),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                    ) {
                        items(
                            items = entries,
                            key = { it.animeId },
                        ) { entry ->
                            CarouselProfileEntryCard(
                                entry = entry,
                                onClick = { callbacks.onOpenProfileEntry(entry.animeId) },
                            )
                        }
                    }
                }
            }
        }

        CarouselBottomNav(
            destination = CarouselDestination.Profile,
            onSelect = callbacks::onDestinationSelected,
        )
    }
}

@Composable
private fun profileTabLabel(tab: CarouselProfileTab): String = when (tab) {
    CarouselProfileTab.MyList -> stringResource(AYMR.strings.carousel_tab_my_list)
    CarouselProfileTab.Downloads -> stringResource(AYMR.strings.carousel_tab_downloads)
    CarouselProfileTab.Bookmarked -> stringResource(AYMR.strings.carousel_tab_bookmarked)
    CarouselProfileTab.History -> stringResource(AYMR.strings.carousel_tab_history)
}

@Composable
private fun profileEmptyText(tab: CarouselProfileTab): String = when (tab) {
    CarouselProfileTab.MyList -> stringResource(AYMR.strings.carousel_profile_empty_my_list)
    CarouselProfileTab.Downloads -> stringResource(AYMR.strings.carousel_profile_empty_downloads)
    CarouselProfileTab.Bookmarked -> stringResource(AYMR.strings.carousel_profile_empty_bookmarked)
    CarouselProfileTab.History -> stringResource(AYMR.strings.carousel_profile_empty_history)
}

@Composable
private fun ProfileStat(
    value: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CarouselProfileEntryCard(
    entry: CarouselProfileEntry,
    onClick: () -> Unit,
) {
    val downloadedLabel = stringResource(AYMR.strings.carousel_downloaded)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
        ) {
            ItemCover.Book(
                data = entry.coverUrl,
                modifier = Modifier.fillMaxSize(),
                contentDescription = entry.title,
                shape = MaterialTheme.shapes.small,
            )
            entry.progress?.coerceIn(0f, 1f)?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                )
            }
            if (entry.downloaded) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.62f),
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(MaterialTheme.padding.extraSmall)
                        .size(24.dp)
                        .semantics {
                            contentDescription = downloadedLabel
                        },
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.padding(MaterialTheme.padding.extraSmall),
                    )
                }
            }
        }
        Text(
            text = entry.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        entry.totalEpisodes?.let { total ->
            Text(
                text = stringResource(AYMR.strings.carousel_episode_count, total),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
