package eu.kanade.tachiyomi.ui.player.carousel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.player.components.PlayerSheet
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Local quick actions sheet opened from the feed page. Rows open the real player sheets that
 * PlayerControls keeps mounted while carousel mode is active.
 */
@Composable
internal fun CarouselQuickActionsSheet(
    isOnlineSource: Boolean,
    currentQuality: String? = null,
    showNotInterested: Boolean = true,
    onDismissRequest: () -> Unit,
    onOpenSheet: (CarouselPlayerSheet) -> Unit,
    onNotInterestedChannel: () -> Unit = {},
    onNotInterestedVideo: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    PlayerSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            Text(
                text = stringResource(AYMR.strings.carousel_quick_actions),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(
                    horizontal = MaterialTheme.padding.medium,
                    vertical = MaterialTheme.padding.small,
                ),
            )
            CarouselQuickActionRow(
                icon = Icons.Default.Speed,
                label = stringResource(AYMR.strings.carousel_speed),
                onClick = { onOpenSheet(CarouselPlayerSheet.Speed) },
            )
            CarouselQuickActionRow(
                icon = Icons.Default.Subtitles,
                label = stringResource(AYMR.strings.carousel_subtitles),
                onClick = { onOpenSheet(CarouselPlayerSheet.Subtitles) },
            )
            CarouselQuickActionRow(
                icon = Icons.Default.Headphones,
                label = stringResource(AYMR.strings.carousel_audio),
                onClick = { onOpenSheet(CarouselPlayerSheet.Audio) },
            )
            if (isOnlineSource) {
                CarouselQuickActionRow(
                    icon = Icons.Default.HighQuality,
                    label = stringResource(AYMR.strings.carousel_quality),
                    value = currentQuality,
                    onClick = { onOpenSheet(CarouselPlayerSheet.Quality) },
                )
            }
            if (showNotInterested) {
                CarouselQuickActionRow(
                    icon = Icons.Outlined.Block,
                    label = stringResource(AYMR.strings.carousel_not_interested_channel),
                    onClick = onNotInterestedChannel,
                )
                CarouselQuickActionRow(
                    icon = Icons.Outlined.VisibilityOff,
                    label = stringResource(AYMR.strings.carousel_not_interested_video),
                    onClick = onNotInterestedVideo,
                )
            }
            CarouselQuickActionRow(
                icon = Icons.Default.MoreVert,
                label = stringResource(AYMR.strings.carousel_more),
                onClick = { onOpenSheet(CarouselPlayerSheet.More) },
            )
        }
    }
}

@Composable
private fun CarouselQuickActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    value: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(max = MaterialTheme.padding.extraLarge * 5),
            )
        }
    }
}
