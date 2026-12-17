package eu.kanade.tachiyomi.ui.player.carousel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.tachiyomi.animesource.CarouselFeedItem
import eu.kanade.tachiyomi.animesource.CarouselSection
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.SourceFilterAnimeDialog
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.runOnEnterKeyPressed

@Composable
internal fun CarouselSearchOverlay(
    search: CarouselSearchUiState,
    callbacks: CarouselUiCallbacks,
    modifier: Modifier = Modifier,
) {
    var showFilterDialog by remember { mutableStateOf(false) }
    val filters = search.filters
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }
    DisposableEffect(Unit) {
        onDispose { keyboardController?.hide() }
    }
    LaunchedEffect(filters == null) {
        if (filters == null) {
            showFilterDialog = false
        }
    }

    val contentMaxWidth = MaterialTheme.padding.extraLarge * 32f
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .imePadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = contentMaxWidth)
                    .fillMaxWidth()
                    .fillMaxHeight(),
            ) {
                val submitSearch = {
                    keyboardController?.hide()
                    callbacks.onSearchSubmit()
                }
                CarouselSearchBar(
                    query = search.query,
                    onQueryChange = callbacks::onSearchQueryChange,
                    onClose = callbacks::onCloseSearch,
                    onSubmit = submitSearch,
                    focusRequester = focusRequester,
                )

                CarouselSearchFilterBar(
                    sections = search.sections,
                    selectedSectionIds = search.selectedSectionIds,
                    showFilterButton = search.sections.isNotEmpty() || filters != null,
                    onOpenFilters = {
                        if (filters != null) {
                            showFilterDialog = true
                        }
                    },
                    onSectionChange = callbacks::onSearchSectionChange,
                )

                if (search.query.isBlank() && search.recentQueries.isNotEmpty()) {
                    CarouselSearchRecentQueries(
                        recentQueries = search.recentQueries,
                        onRecentClick = { recent ->
                            keyboardController?.hide()
                            callbacks.onSearchRecentClick(recent)
                        },
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = MaterialTheme.padding.small),
                ) {
                    when {
                        search.error != null && !search.isLoading -> CarouselSearchError(
                            message = search.error,
                            onRetry = callbacks::onSearchSubmit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        search.items.isNotEmpty() -> CarouselSearchGrid(
                            items = search.items,
                            enabled = !search.isLoading,
                            onItemClick = callbacks::onSearchResultClick,
                            modifier = Modifier.fillMaxSize(),
                        )
                        search.hasSearched && !search.isLoading -> CarouselSearchMessage(
                            text = stringResource(AYMR.strings.carousel_search_empty),
                            modifier = Modifier.fillMaxSize(),
                        )
                        else -> Unit
                    }

                    if (search.isLoading) {
                        CarouselSearchLoadingOverlay(
                            hasResults = search.items.isNotEmpty(),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        CarouselBottomNav(
            destination = CarouselDestination.Search,
            onSelect = callbacks::onDestinationSelected,
        )
    }

    if (showFilterDialog && filters != null) {
        SourceFilterAnimeDialog(
            onDismissRequest = { showFilterDialog = false },
            filters = filters,
            onReset = {
                showFilterDialog = false
                callbacks.onSearchFilterReset()
            },
            onFilter = {
                showFilterDialog = false
                callbacks.onSearchFiltersChange(filters)
            },
            onUpdate = { updatedFilters ->
                callbacks.onSearchFiltersChange(updatedFilters)
            },
        )
    }
}

@Composable
private fun CarouselSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = MaterialTheme.padding.extraSmall,
                end = MaterialTheme.padding.medium,
                top = MaterialTheme.padding.small,
                bottom = MaterialTheme.padding.extraSmall,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(MR.strings.action_back),
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .runOnEnterKeyPressed(onSubmit),
            placeholder = {
                Text(text = stringResource(AYMR.strings.carousel_search_hint))
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(MR.strings.action_close),
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun CarouselSearchFilterBar(
    sections: List<CarouselSection>,
    selectedSectionIds: Set<String>,
    showFilterButton: Boolean,
    onOpenFilters: () -> Unit,
    onSectionChange: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (sections.isEmpty() && !showFilterButton) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = MaterialTheme.padding.extraSmall),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        if (sections.isNotEmpty()) {
            Text(
                text = stringResource(AYMR.strings.carousel_search_sections),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
            )
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.padding.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            if (showFilterButton) {
                FilterChip(
                    selected = false,
                    onClick = onOpenFilters,
                    label = {
                        Text(text = stringResource(AYMR.strings.carousel_search_filters))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        )
                    },
                )
            }
            if (sections.isNotEmpty()) {
                FilterChip(
                    selected = selectedSectionIds.isEmpty(),
                    onClick = {
                        if (selectedSectionIds.isNotEmpty()) {
                            onSectionChange(emptySet())
                        }
                    },
                    label = {
                        Text(text = stringResource(MR.strings.standalone_feed_all))
                    },
                )
                sections.forEach { section ->
                    val selected = section.id in selectedSectionIds
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val updatedSelection = if (selected) {
                                selectedSectionIds - section.id
                            } else {
                                selectedSectionIds + section.id
                            }
                            onSectionChange(updatedSelection)
                        },
                        label = {
                            Text(text = section.title)
                        },
                    )
                }
            }
        }
        if (selectedSectionIds.isNotEmpty()) {
            TextButton(
                onClick = { onSectionChange(emptySet()) },
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.small),
            ) {
                Text(text = stringResource(AYMR.strings.carousel_search_clear_filters))
            }
        }
    }
}

@Composable
private fun CarouselSearchRecentQueries(
    recentQueries: List<String>,
    onRecentClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = MaterialTheme.padding.small),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        Text(
            text = stringResource(AYMR.strings.carousel_search_recent),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.padding.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            recentQueries.forEach { recent ->
                AssistChip(
                    onClick = { onRecentClick(recent) },
                    label = { Text(text = recent) },
                )
            }
        }
    }
}

@Composable
private fun CarouselSearchGrid(
    items: List<CarouselFeedItem>,
    enabled: Boolean,
    onItemClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val minCardWidth = MaterialTheme.padding.extraLarge * 4f
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = minCardWidth),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = MaterialTheme.padding.medium,
            end = MaterialTheme.padding.medium,
            top = MaterialTheme.padding.small,
            bottom = MaterialTheme.padding.large,
        ),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
    ) {
        itemsIndexed(
            items = items,
            key = { index, item -> "${item.feedItemId}_$index" },
        ) { index, item ->
            CarouselSearchResultCard(
                item = item,
                enabled = enabled,
                onClick = { onItemClick(index) },
            )
        }
    }
}

@Composable
private fun CarouselSearchResultCard(
    item: CarouselFeedItem,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        ItemCover.Book(
            data = item.thumbnailUrl ?: item.coverUrl,
            modifier = Modifier.fillMaxWidth(),
            contentDescription = item.title,
            shape = MaterialTheme.shapes.medium,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.entryTitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CarouselSearchMessage(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(MaterialTheme.padding.large),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CarouselSearchError(
    message: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val errorMessage = message?.takeIf { it.isNotBlank() }
        ?: stringResource(AYMR.strings.carousel_error)
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(MaterialTheme.padding.large),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRetry) {
                Text(text = stringResource(AYMR.strings.carousel_retry))
            }
        }
    }
}

@Composable
private fun CarouselSearchLoadingOverlay(
    hasResults: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.background.copy(
                    alpha = if (hasResults) 0.72f else 1f,
                ),
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}
