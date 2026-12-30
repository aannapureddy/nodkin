package app.nodkin.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.predict.BedtimeEstimate
import app.nodkin.core.sleep.Age
import app.nodkin.core.sleep.LongestBelievableAwakeTime
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.clockLength
import app.nodkin.ui.BigButton
import app.nodkin.ui.BigNumber
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.feed.FeedActions
import app.nodkin.ui.feed.FeedCard
import app.nodkin.ui.rememberNow
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Instant


@Composable
fun HomeScreen(
    state: MainState,
    onStart: () -> Unit,
    onStop: (Sleep) -> Unit,
    onOpenTimer: () -> Unit,
    onUpForDay: (Sleep) -> Unit,
    onSetWindow: () -> Unit,
    onImport: () -> Unit,
    onAddPastSleep: () -> Unit,
    feedActions: FeedActions,
) {
    val now by rememberNow()
    val words = LocalTimeText.current
    val running = state.running

    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f)) {
            // The feed card sits just above the big button, in thumb reach, unless there is too much to fit.
            Column(
                Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.padding(horizontal = 24.dp).padding(top = 24.dp, bottom = 16.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(stringResource(R.string.app_name), style = NodkinText.BodyBold)
                        state.baby?.let {
                            Text(
                                words.age(Age.of(it.birthDate, state.today.date)),
                                style = NodkinText.Small,
                                color = NodkinColors.Quiet,
                            )
                        }
                    }
                    if (running != null) {
                        Spacer(Modifier.height(24.dp))
                        Asleep(running, now, state.prediction?.bedtime(now), feeding = state.feeds.running != null, onOpenTimer)
                    } else {
                        Spacer(Modifier.height(16.dp))
                        Awake(state.lastEnded, now, state, onUpForDay, onSetWindow, onImport, onAddPastSleep)
                    }
                }
                if (state.feeds.shown) FeedCard(state.feeds, now, feedActions, Modifier.padding(horizontal = 16.dp))
            }
        }
        val button = Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 14.dp)
        if (running != null) {
            BigButton(stringResource(R.string.baby_awake), NodkinColors.Sleep, NodkinColors.OnSleep, { onStop(running) }, button, 80.dp)
        } else {
            val label = when (SleepType.guess(now, state.today.zone, state.baby?.usualBedtime)) {
                SleepType.NAP -> R.string.start_nap
                SleepType.NIGHT -> R.string.start_night
            }
            BigButton(stringResource(label), NodkinColors.Awake, NodkinColors.OnAwake, onStart, button, 80.dp)
        }
    }
}

@Composable
private fun Asleep(running: Sleep, now: Instant, bedtime: BedtimeEstimate?, feeding: Boolean, onOpenTimer: () -> Unit) {
    val words = LocalTimeText.current
    val length = running.length(now)
    Text(
        stringResource(R.string.asleep_since, words.time(running.start)),
        color = NodkinColors.Sleep,
    )
    BigNumber(words.stopwatch(length), words.spokenLength(length), NodkinColors.Sleep, 84.sp)
    bedtime?.let { BedtimeLine(it, now) }
    if (feeding) Text(stringResource(R.string.timed_separately), style = NodkinText.Small, color = NodkinColors.Quiet)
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
    onAddPastSleep: () -> Unit,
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
            BigNumber(words.length(awake), words.spokenLength(awake), NodkinColors.Text, 68.sp)
            state.prediction?.let {
                Spacer(Modifier.height(12.dp))
                NextNap(it.outlook, it.bedtime(now), state.alerts, now, onUpForDay, onSetWindow)
            }
        } else {
            Text(stringResource(R.string.last_sleep_ended), color = NodkinColors.Quiet)
            Text(words.day(woke.atZone(words.zone).toLocalDate(), state.today.date), style = NodkinText.Title)
            Text(words.time(woke), style = NodkinText.Title)
        }
        if (state.prediction?.outlook?.sleepMayBeMissing(now) == true) {
            Spacer(Modifier.height(12.dp))
            MissingSleep(onAddPastSleep)
        }
    }
}
