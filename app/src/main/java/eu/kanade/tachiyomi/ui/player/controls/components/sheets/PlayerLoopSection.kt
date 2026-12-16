package eu.kanade.tachiyomi.ui.player.controls.components.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import `is`.xyz.mpv.MPVLib
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale
import kotlin.math.roundToLong

private const val MAX_SECONDS_INPUT_LENGTH = 12

@Composable
fun PlayerLoopSection(modifier: Modifier = Modifier) {
    val initialA = remember { readLoopSeconds("ab-loop-a")?.let(::formatSeconds).orEmpty() }
    val initialB = remember { readLoopSeconds("ab-loop-b")?.let(::formatSeconds).orEmpty() }
    var repeatEpisode by remember { mutableStateOf(readRepeatEpisode()) }
    var loopA by rememberSaveable { mutableStateOf(initialA) }
    var loopB by rememberSaveable { mutableStateOf(initialB) }
    var isInvalid by remember { mutableStateOf(false) }
    var activeRange by remember { mutableStateOf(readActiveRange()) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        Text(
            text = stringResource(AYMR.strings.player_loop_section_title),
            style = MaterialTheme.typography.titleMedium,
        )
        FilterChip(
            selected = repeatEpisode,
            onClick = {
                val newValue = !repeatEpisode
                runCatching {
                    MPVLib.setPropertyString("loop-file", if (newValue) "inf" else "no")
                }
                repeatEpisode = newValue
            },
            label = { Text(text = stringResource(AYMR.strings.player_loop_repeat_episode)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(AYMR.strings.player_loop_ab_title),
            style = MaterialTheme.typography.titleSmall,
        )
        OutlinedTextField(
            value = loopA,
            onValueChange = { newValue ->
                if (isAllowedSecondsInput(newValue)) {
                    loopA = newValue
                    isInvalid = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = stringResource(AYMR.strings.player_loop_a)) },
            singleLine = true,
            isError = isInvalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        OutlinedTextField(
            value = loopB,
            onValueChange = { newValue ->
                if (isAllowedSecondsInput(newValue)) {
                    loopB = newValue
                    isInvalid = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = stringResource(AYMR.strings.player_loop_b)) },
            singleLine = true,
            isError = isInvalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            OutlinedButton(
                onClick = {
                    val position = runCatching { MPVLib.getPropertyDouble("time-pos") }.getOrNull()
                    if (position != null && position.isFinite() && position >= 0.0) {
                        loopA = formatSeconds(position)
                        isInvalid = false
                    }
                },
            ) {
                Text(text = stringResource(AYMR.strings.player_loop_set_a_here))
            }
            OutlinedButton(
                onClick = {
                    val position = runCatching { MPVLib.getPropertyDouble("time-pos") }.getOrNull()
                    if (position != null && position.isFinite() && position >= 0.0) {
                        loopB = formatSeconds(position)
                        isInvalid = false
                    }
                },
            ) {
                Text(text = stringResource(AYMR.strings.player_loop_set_b_here))
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            Button(
                onClick = {
                    val applied = applyAbLoop(loopA, loopB)
                    if (applied == null) {
                        isInvalid = true
                    } else {
                        loopA = applied.first
                        loopB = applied.second
                        activeRange = applied
                        isInvalid = false
                    }
                },
            ) {
                Text(text = stringResource(AYMR.strings.player_loop_apply))
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        MPVLib.setPropertyString("ab-loop-a", "no")
                        MPVLib.setPropertyString("ab-loop-b", "no")
                    }
                    loopA = ""
                    loopB = ""
                    activeRange = null
                    isInvalid = false
                },
            ) {
                Text(text = stringResource(AYMR.strings.player_loop_reset))
            }
        }
        if (isInvalid) {
            Text(
                text = stringResource(AYMR.strings.player_loop_invalid),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        activeRange?.let { (start, end) ->
            Text(
                text = stringResource(AYMR.strings.player_loop_active, start, end),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun isAllowedSecondsInput(text: String): Boolean =
    text.length <= MAX_SECONDS_INPUT_LENGTH &&
        text.all { it.isDigit() || it == '.' || it == ',' }

private fun parseSeconds(text: String): Double? {
    val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return value.takeIf { it.isFinite() && it >= 0.0 }
}

private fun roundSeconds(value: Double): Double = (value * 1000.0).roundToLong() / 1000.0

private fun formatSeconds(value: Double): String {
    if (!value.isFinite() || value < 0.0) return ""
    val rounded = roundSeconds(value)
    if (rounded == 0.0) return "0"
    return String.format(Locale.US, "%.3f", rounded).trimEnd('0').trimEnd('.')
}

private fun readRepeatEpisode(): Boolean =
    runCatching { MPVLib.getPropertyString("loop-file") }
        .getOrNull()
        ?.trim()
        ?.equals("inf", ignoreCase = true) == true

private fun readLoopSeconds(property: String): Double? {
    val raw = runCatching { MPVLib.getPropertyString(property) }.getOrNull() ?: return null
    if (raw.isBlank() || raw.trim().equals("no", ignoreCase = true)) return null
    return parseSeconds(raw)
}

private fun readActiveRange(): Pair<String, String>? {
    val start = readLoopSeconds("ab-loop-a") ?: return null
    val end = readLoopSeconds("ab-loop-b") ?: return null
    if (end <= start) return null
    val startText = formatSeconds(start)
    val endText = formatSeconds(end)
    if (startText.isEmpty() || endText.isEmpty() || startText == endText) return null
    return startText to endText
}

private fun applyAbLoop(inputA: String, inputB: String): Pair<String, String>? {
    val rawStart = parseSeconds(inputA) ?: return null
    val rawEnd = parseSeconds(inputB) ?: return null
    val duration = runCatching { MPVLib.getPropertyDouble("duration") }.getOrNull()
    val clampedEnd = if (duration != null && duration.isFinite() && duration > 0.0 && rawEnd > duration) {
        duration
    } else {
        rawEnd
    }
    val start = roundSeconds(rawStart)
    val end = roundSeconds(clampedEnd)
    if (end <= start) return null
    val startText = formatSeconds(start)
    val endText = formatSeconds(end)
    if (startText.isEmpty() || endText.isEmpty() || startText == endText) return null
    runCatching {
        // Clear both bounds first so mpv does not keep/misinterpret a stale bound.
        MPVLib.setPropertyString("ab-loop-a", "no")
        MPVLib.setPropertyString("ab-loop-b", "no")
        MPVLib.setPropertyString("ab-loop-a", startText)
        MPVLib.setPropertyString("ab-loop-b", endText)
    }
    return startText to endText
}
