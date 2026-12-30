package app.nodkin.ui.night

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Night
import app.nodkin.core.sleep.Waking
import app.nodkin.core.sleep.Wakings
import app.nodkin.core.sleep.clockLength
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.PickTime
import app.nodkin.ui.ValueBox
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant

/** "Night, 9 h 35 min asleep, 2 wakings, 45 min awake." With none logged, only the time asleep: one may have been missed. */
@Composable
fun nightSummary(night: Night, spoken: Boolean): String {
    val words = LocalTimeText.current
    fun length(length: Duration) = if (spoken) words.spokenLength(length) else words.length(length)
    val count = night.wakings.size
    return if (count == 0) {
        stringResource(R.string.night_total, length(night.asleep))
    } else {
        pluralStringResource(R.plurals.night_total_wakings, count, length(night.asleep), count, length(night.awake))
    }
}

/** When a waking started and ended. Only times are asked for: the date follows from the sleep that began at [sleepStart]. */
@Composable
fun WakingTimes(waking: Gap, sleepStart: Instant, outside: Boolean, onChange: (Gap) -> Unit) {
    val words = LocalTimeText.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Time(stringResource(R.string.awake_from), waking.from, sleepStart, Modifier.weight(1f)) { onChange(waking.copy(from = it)) }
            Time(stringResource(R.string.asleep_again), waking.to, sleepStart, Modifier.weight(1f)) { onChange(waking.copy(to = it)) }
        }
        if (outside) {
            Text(
                stringResource(R.string.waking_outside),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = NodkinText.BodyBold,
                color = NodkinColors.Awake,
            )
        } else if (waking.to > waking.from) {
            Text(stringResource(R.string.awake_for, words.length(clockLength(waking.from, waking.to))), style = NodkinText.Small, color = NodkinColors.Quiet)
        }
    }
}

@Composable
private fun Time(label: String, at: Instant, sleepStart: Instant, modifier: Modifier, onChange: (Instant) -> Unit) {
    val words = LocalTimeText.current
    var picking by remember { mutableStateOf(false) }
    val time = words.time(at)
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        Text(label, style = NodkinText.Small, color = NodkinColors.Quiet)
        ValueBox(time, "$label, $time", { picking = true }, Modifier.fillMaxWidth())
    }
    if (picking) {
        PickTime(
            title = label,
            initial = at.atZone(words.zone).toLocalTime(),
            onPick = {
                picking = false
                onChange(Wakings.timeAfter(sleepStart, it, words.zone))
            },
            onDismiss = { picking = false },
        )
    }
}

/** What to do with a waking tapped in the calendar. [onMove] answers whether the new times fit. */
@Composable
fun WakingDialog(waking: Waking, onMove: (Gap, (Boolean) -> Unit) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    val words = LocalTimeText.current
    var edited by remember { mutableStateOf<Gap?>(null) }
    var outside by remember { mutableStateOf(false) }
    val times = edited
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.awake_for, words.length(waking.length))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                if (times == null) {
                    Text(words.range(waking.from, waking.to), style = NodkinText.Body)
                    OutlineButton(stringResource(R.string.edit_waking), { edited = Gap(waking.from, waking.to) }, Modifier.fillMaxWidth())
                    OutlineButton(stringResource(R.string.remove_waking), onRemove, Modifier.fillMaxWidth())
                } else {
                    WakingTimes(times, waking.before.start, outside) {
                        edited = it
                        outside = false
                    }
                }
            }
        },
        confirmButton = {
            if (times != null) {
                TextButton(onClick = { onMove(times) { fits -> if (fits) onDismiss() else outside = true } }) {
                    Text(stringResource(R.string.save), style = NodkinText.BodyBold)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) } },
    )
}
