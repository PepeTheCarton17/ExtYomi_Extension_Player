package eu.kanade.tachiyomi.ui.player.external

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/** In-app state of a share-sheet link while it is being prepared and opened. */
sealed interface ExternalShareUiState {
    data object Idle : ExternalShareUiState
    data class Resolving(val label: String? = null) : ExternalShareUiState
    data class Error(val message: String, val label: String? = null) : ExternalShareUiState
    data class Choose(
        val label: String?,
        val mixed: ExternalShareTarget.Mixed,
    ) : ExternalShareUiState
}

/**
 * Blocking dialog shown over MainActivity while a shared URL is resolved or a shared file is
 * copied. It cannot be dismissed by tapping outside; Cancel aborts the work explicitly and only
 * then is playback abandoned. Errors can be retried without sharing again.
 */
@Composable
fun ExternalShareStatusDialog(
    state: ExternalShareUiState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onOpenImages: () -> Unit = {},
    onOpenVideo: () -> Unit = {},
) {
    when (state) {
        ExternalShareUiState.Idle -> Unit
        is ExternalShareUiState.Choose -> {
            val label = state.label?.takeIf { it.isNotBlank() }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(AYMR.strings.external_share_mixed_title)) },
                text = {
                    if (label != null) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                        TextButton(onClick = onOpenImages) {
                            Text(stringResource(AYMR.strings.external_share_open_images))
                        }
                        TextButton(onClick = onOpenVideo) {
                            Text(stringResource(AYMR.strings.external_share_open_video))
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
        is ExternalShareUiState.Resolving -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(AYMR.strings.external_share_resolving_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(MaterialTheme.padding.large),
                        )
                        Text(
                            text = stringResource(AYMR.strings.external_share_resolving),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    state.label?.let { label ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onCancel) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
        is ExternalShareUiState.Error -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(AYMR.strings.external_share_error_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    state.label?.let { label ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onRetry) {
                    Text(stringResource(MR.strings.action_retry))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(MR.strings.action_close))
                }
            },
        )
    }
}
