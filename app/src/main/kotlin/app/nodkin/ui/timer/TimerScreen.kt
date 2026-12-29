package app.nodkin.ui.timer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepProblem
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.SaveResult
import app.nodkin.ui.BigButton
import app.nodkin.ui.BigNumber
import app.nodkin.ui.ConfirmDialog
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.PickTime
import app.nodkin.ui.ProblemCard
import app.nodkin.ui.QuietButton
import app.nodkin.ui.rememberNow
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

@Composable
fun TimerScreen(
    state: MainState,
    running: Sleep,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
    onSave: (Sleep, (SaveResult) -> Unit) -> Unit,
    onOpenSleep: (Sleep) -> Unit,
    onSetWakeTime: () -> Unit,
) {
    val now by rememberNow()
    val words = LocalTimeText.current
    val length = running.length(now)
    var choosingTime by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Pair<Sleep, SleepProblem>?>(null) }
    // Asks once, then again only after as long again.
    var askedAtHours by rememberSaveable(running.id) { mutableLongStateOf(0L) }

    fun moveStart(sleep: Sleep) = onSave(sleep) { result ->
        problem = (result as? SaveResult.Rejected)?.let { sleep to it.problem }
    }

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
                val which = when (running.type) {
                    SleepType.NIGHT -> stringResource(R.string.night_sleep)
                    SleepType.NAP -> {
                        val earlier = state.today.sleeps.count { it.type == SleepType.NAP && it.start < running.start }
                        stringResource(R.string.nap_number, earlier + 1)
                    }
                }
                Text(which, style = NodkinText.Small, color = NodkinColors.Quiet)
            }
            Spacer(Modifier.height(72.dp))
            Text(
                stringResource(R.string.asleep_since, words.time(running.start, running.startZone)),
                color = NodkinColors.Sleep,
            )
            BigNumber(words.stopwatch(length), words.spokenLength(length), NodkinColors.Sleep, 112.sp)
            Spacer(Modifier.height(24.dp))

            val threshold = Sleep.askAfter(running.type)
            if (running.isUnusuallyLong(now) && length >= Duration.ofHours(askedAtHours) + threshold) {
                StillAsleep(words.length(length), onYes = { askedAtHours = length.toHours() }, onSetWakeTime)
                Spacer(Modifier.height(24.dp))
            }

            Text(stringResource(R.string.started_earlier))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(5, 10).forEach { minutes ->
                    OutlineButton(
                        stringResource(R.string.earlier_by, minutes),
                        onClick = { moveStart(running.copy(start = running.start.minus(Duration.ofMinutes(minutes.toLong())))) },
                        modifier = Modifier.weight(1f),
                        spoken = pluralStringResource(R.plurals.earlier_by_spoken, minutes, minutes),
                    )
                }
                OutlineButton(stringResource(R.string.set_time), { choosingTime = true }, Modifier.weight(1f))
            }
            problem?.let { (tried, what) ->
                Spacer(Modifier.height(16.dp))
                ProblemCard(what, tried, onUse = ::moveStart, onOpen = onOpenSleep)
            }
            Spacer(Modifier.height(24.dp))
        }
        Column(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.keeps_counting),
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                style = NodkinText.Small,
                color = NodkinColors.Quiet,
            )
            BigButton(stringResource(R.string.baby_awake), NodkinColors.Sleep, NodkinColors.OnSleep, onStop)
            val discard = if (running.type == SleepType.NAP) R.string.discard_nap else R.string.discard_night
            QuietButton(stringResource(discard), { discarding = true }, Modifier.padding(top = 8.dp))
        }
    }

    if (choosingTime) {
        PickTime(
            title = stringResource(R.string.fell_asleep),
            initial = running.start.atZone(running.startZone).toLocalTime(),
            onPick = {
                choosingTime = false
                moveStart(running.copy(start = latestBefore(now, it, running)))
            },
            onDismiss = { choosingTime = false },
        )
    }
    if (discarding) {
        ConfirmDialog(
            title = stringResource(R.string.discard_question),
            text = stringResource(R.string.discard_text),
            confirm = stringResource(R.string.discard),
            dismiss = stringResource(R.string.keep),
            onConfirm = {
                discarding = false
                onDiscard()
            },
            onDismiss = { discarding = false },
        )
    }
}

/** The most recent moment the clock showed [time]. At 12:10 AM, "11:50 PM" means yesterday. */
internal fun latestBefore(now: Instant, time: LocalTime, sleep: Sleep): Instant {
    val today = now.atZone(sleep.startZone).toLocalDate()
    val candidate = today.atTime(time).atZone(sleep.startZone).toInstant()
    return if (candidate <= now) candidate else today.minusDays(1).atTime(time).atZone(sleep.startZone).toInstant()
}

@Composable
private fun StillAsleep(length: String, onYes: () -> Unit, onSetWakeTime: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(NodkinColors.Panel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.still_asleep_question), style = NodkinText.BodyBold)
        Text(stringResource(R.string.still_asleep_text, length))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlineButton(stringResource(R.string.still_asleep_yes), onYes, Modifier.weight(1f))
            OutlineButton(stringResource(R.string.set_wake_time), onSetWakeTime, Modifier.weight(1f))
        }
    }
}
