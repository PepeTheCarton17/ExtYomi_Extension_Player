package eu.kanade.presentation.entries.anime

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import eu.kanade.tachiyomi.ui.player.settings.SubtitlePreferences
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.SettingsItemsPaddings
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Per-series automatic subtitle override for the episode/season settings dialogs. The checkbox
 * follows the global setting until the user overrides it for this series.
 */
@Composable
fun ColumnScope.AutoSubtitlesSettingsPage(anime: Anime?) {
    val preferences = remember { Injekt.get<SubtitlePreferences>() }
    val global by preferences.autoSubtitles().collectAsState()
    val enabledSeries by preferences.autoSubtitlesSeriesEnabled().collectAsState()
    val disabledSeries by preferences.autoSubtitlesSeriesDisabled().collectAsState()

    val seriesKey = remember(anime?.id, anime?.url) {
        preferences.seriesKey(anime?.id, anime?.url)
    }
    val hasSeries = seriesKey.isNotBlank()
    val effective = when {
        !hasSeries -> global
        seriesKey in enabledSeries -> true
        seriesKey in disabledSeries -> false
        else -> global
    }

    CheckboxItem(
        label = stringResource(AYMR.strings.player_auto_subtitles_series),
        checked = effective,
        onClick = {
            if (hasSeries) {
                preferences.setAutoSubtitlesForSeries(seriesKey, !effective)
            }
        },
    )

    val globalState = stringResource(
        if (global) AYMR.strings.player_auto_subtitles_on else AYMR.strings.player_auto_subtitles_off,
    )
    Text(
        text = stringResource(AYMR.strings.player_auto_subtitles_global_state, globalState),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            horizontal = SettingsItemsPaddings.Horizontal,
            vertical = MaterialTheme.padding.small,
        ),
    )
}
