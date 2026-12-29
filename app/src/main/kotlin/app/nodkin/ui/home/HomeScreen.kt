package app.nodkin.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.sleep.Age
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.DayPart
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.clockLength
import app.nodkin.ui.BigButton
import app.nodkin.ui.BigNumber
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.QuietButton
import app.nodkin.ui.rememberNow
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant

/** After this long with nothing logged, the gap says more about logging than about the baby. */
private val LongestBelievableAwakeTime: Duration = Duration.ofHours(12)

@Composable
fun HomeScreen(
    state: MainState,
    onStart: () -> Unit,
    onStop: (Sleep) -> Unit,
    onOpenTimer: () -> Unit,
    onOpenSleep: (Sleep) -> Unit,
    onAddPast: () -> Unit,
    onUpForDay: (Sleep) -> Unit,
    onSetWindow: () -> Unit,
    onImport: () -> Unit,
) {
    val now by rememberNow()
    val words = LocalTimeText.current
    val running = state.running

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.app_name), style = NodkinText.BodyBold)
                state.baby?.let {
                    Text(
                        words.age(Age.of(it.birthDate, state.today.date)),
                        style = NodkinText.Small,
                        color = NodkinColors.Quiet,
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
            if (running != null) Asleep(running, now, onOpenTimer) else Awake(state.lastEnded, now, state, onUpForDay, onSetWindow, onImport)
            Spacer(Modifier.height(28.dp))
            TodayList(Day(state.today.date, state.today.zone).parts(state.today.sleeps, now), state, onOpenTimer, onOpenSleep)
            QuietButton(stringResource(R.string.add_past), onAddPast, Modifier.align(Alignment.CenterHorizontally))
        }
        val button = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp)
        if (running != null) {
            BigButton(stringResource(R.string.baby_awake), NodkinColors.Sleep, NodkinColors.OnSleep, { onStop(running) }, button)
        } else {
            val label = when (SleepType.guess(now, state.today.zone)) {
                SleepType.NAP -> R.string.start_nap
                SleepType.NIGHT -> R.string.start_night
            }
            BigButton(stringResource(label), NodkinColors.Awake, NodkinColors.OnAwake, onStart, button)
        }
    }
}

@Composable
private fun Asleep(running: Sleep, now: Instant, onOpenTimer: () -> Unit) {
    val words = LocalTimeText.current
    val length = running.clockLength(now)
    Text(
        stringResource(R.string.asleep_since, words.time(running.start)),
        color = NodkinColors.Sleep,
    )
    BigNumber(words.length(length), words.spokenLength(length), NodkinColors.Sleep, 84.sp)
    Spacer(Modifier.height(16.dp))
    OutlineButton(stringResource(R.string.open_timer), onOpenTimer, Modifier.fillMaxWidth())
}

@Composable
private fun Awake(
    last: Sleep?,
    now: Instant,
    state: MainState,
    onUpForDay: (Sleep) -> Unit,
    onSetWindow: () -> Unit,
    onImport: () -> Unit,
) {
    val words = LocalTimeText.current
    val woke = last?.end
    if (woke == null) {
        Text(stringResource(R.string.no_sleeps_title), style = NodkinText.Title)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.no_sleeps_text), color = NodkinColors.Quiet)
        Spacer(Modifier.height(16.dp))
        OutlineButton(stringResource(R.string.import_huckleberry), onImport, Modifier.fillMaxWidth())
    } else {
        val awake = clockLength(woke, now)
        if (awake < LongestBelievableAwakeTime) {
            Text(stringResource(R.string.awake_since, words.time(woke)), color = NodkinColors.Awake)
            BigNumber(words.length(awake), words.spokenLength(awake), NodkinColors.Text, 84.sp)
            state.prediction?.let {
                Spacer(Modifier.height(16.dp))
                NextNap(it.outlook, state.alerts, now, onUpForDay, onSetWindow)
            }
        } else {
            Text(stringResource(R.string.last_sleep_ended), color = NodkinColors.Quiet)
            Text(words.day(woke.atZone(words.zone).toLocalDate(), state.today.date), style = NodkinText.Title)
            Text(words.time(woke), style = NodkinText.Title)
        }
    }
}

@Composable
private fun TodayList(parts: List<DayPart>, state: MainState, onOpenTimer: () -> Unit, onOpenSleep: (Sleep) -> Unit) {
    val words = LocalTimeText.current
    val naps = parts.filter { it.sleep.type == SleepType.NAP }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.today), Modifier.semantics { heading() }, style = NodkinText.BodyBold)
        if (naps.isNotEmpty()) {
            val total = naps.fold(Duration.ZERO) { sum, part -> sum + part.length }
            Text(
                pluralStringResource(R.plurals.naps_total, naps.size, naps.size, words.length(total)),
                style = NodkinText.Small,
                color = NodkinColors.Quiet,
            )
        }
    }
    if (parts.isEmpty()) {
        Text(stringResource(R.string.nothing_today), style = NodkinText.Small, color = NodkinColors.Quiet)
    }
    parts.forEach { part ->
        val sleep = part.sleep
        // The whole sleep is shown, even when part of it was yesterday.
        val length = if (sleep.isRunning) part.length else sleep.clockLength(part.to)
        val night = if (sleep.type == SleepType.NIGHT) stringResource(R.string.row_night) else null
        val spoken = listOfNotNull(night, words.span(sleep), words.spokenLength(length)).joinToString(", ")
        HorizontalDivider(color = NodkinColors.Line)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { if (sleep.isRunning) onOpenTimer() else onOpenSleep(sleep) }
                .heightIn(min = 52.dp)
                .padding(vertical = 8.dp)
                .semantics(mergeDescendants = true) { contentDescription = spoken },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(words.span(sleep))
                night?.let { Text(it, style = NodkinText.Small, color = NodkinColors.Quiet) }
            }
            Text(words.length(length), style = NodkinText.BodyBold, color = NodkinColors.Sleep)
        }
    }
}
