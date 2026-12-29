package app.nodkin.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import app.nodkin.data.StartChange
import app.nodkin.ui.BigNumber
import app.nodkin.ui.ConfirmDialog
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.PickTime
import app.nodkin.ui.QuietButton
import app.nodkin.ui.rememberNow
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import app.nodkin.ui.timer.latestBefore
import java.time.Duration
import java.time.Instant

@Composable
fun FeedTimerScreen(
    feed: Feed,
    onBack: () -> Unit,
    onTime: (Side) -> Unit,
    onPause: () -> Unit,
    onDone: () -> Unit,
    onDiscard: () -> Unit,
    onWrongSide: (Side) -> Unit,
    onChangeStart: (Instant, (StartChange) -> Unit) -> Unit,
) {
    val now by rememberNow()
    val words = LocalTimeText.current
    val side = feed.currentSide ?: return
    var pickingStart by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }
    var startProblem by remember { mutableStateOf<StartChange?>(null) }

    FeedScreen(
        title = if (feed.isPaused) stringResource(R.string.paused) else stringResource(R.string.feeding_side, words.side(side)),
        back = stringResource(R.string.back_to_home),
        onBack = onBack,
        announceTitle = true,
        buttons = {
            val main = if (feed.isPaused) R.string.feed_resume to side else R.string.feed_switch to side.other
            FeedButton(stringResource(main.first, words.side(main.second)), { onTime(main.second) }, Modifier.fillMaxWidth(), height = 80.dp, size = 26.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val half = Modifier.weight(1f)
                if (feed.isPaused) {
                    FeedButton(stringResource(R.string.feed_start_side, words.side(side.other)), { onTime(side.other) }, half, FeedButtonStyle.OUTLINE, 72.dp, 22.sp)
                } else {
                    FeedButton(stringResource(R.string.pause), onPause, half, FeedButtonStyle.OUTLINE, 72.dp, 22.sp)
                }
                FeedButton(stringResource(R.string.done), onDone, half, FeedButtonStyle.SOLID, 72.dp, 22.sp)
            }
            QuietButton(stringResource(R.string.discard_feed), { discarding = true })
        },
    ) {
        val pausedAt = feed.spans.last().to
        val note = if (pausedAt != null) {
            stringResource(R.string.paused_for, words.feedLength(Duration.between(pausedAt, now).coerceAtLeast(Duration.ZERO)))
        } else {
            stringResource(R.string.saved_as_you_go)
        }
        Text(note, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = NodkinColors.Quiet)
        Row(Modifier.padding(horizontal = 16.dp).padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
            // Left is always on the left.
            Side.entries.forEach { SideTile(feed, it, now, Modifier.weight(1f)) }
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 20.dp)) {
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
                Text(stringResource(R.string.total), fontSize = 20.sp)
                val total = feed.total(now)
                val spoken = words.spokenFeedLength(total)
                Text(words.stopwatch(total), Modifier.semantics { contentDescription = spoken }, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.padding(top = 12.dp)) {
                FeedRow(stringResource(R.string.started), words.time(feed.start.atZone(feed.zone).toLocalTime())) { pickingStart = true }
                val problem = when (val change = startProblem) {
                    StartChange.AfterSwitch -> stringResource(R.string.start_after_switch)
                    is StartChange.Overlaps -> stringResource(R.string.start_overlaps, words.time(change.other.start.atZone(change.other.zone).toLocalTime()))
                    else -> null
                }
                problem?.let {
                    Text(it, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = NodkinColors.Danger)
                }
                val moving = words.feedLength(FeedTimer.stretchLength(feed, now))
                FeedRow(stringResource(R.string.wrong_side), stringResource(R.string.move_to_side, moving, words.side(side.other))) { onWrongSide(side.other) }
            }
        }
    }

    if (pickingStart) {
        PickTime(
            title = stringResource(R.string.started),
            initial = feed.start.atZone(feed.zone).toLocalTime(),
            onPick = { time ->
                pickingStart = false
                onChangeStart(latestBefore(now, time, feed.zone)) { startProblem = it.takeIf { result -> result != StartChange.Done } }
            },
            onDismiss = { pickingStart = false },
        )
    }
    if (discarding) {
        ConfirmDialog(
            title = stringResource(R.string.discard_feed_question),
            text = stringResource(R.string.discard_text),
            confirm = stringResource(R.string.discard),
            dismiss = stringResource(R.string.keep_feed),
            onConfirm = {
                discarding = false
                onDiscard()
            },
            onDismiss = { discarding = false },
        )
    }
}

@Composable
private fun SideTile(feed: Feed, side: Side, now: Instant, modifier: Modifier) {
    val words = LocalTimeText.current
    val current = side == feed.currentSide
    val timing = current && !feed.isPaused
    val length = feed.time(side, now)
    val state = when {
        timing -> R.string.timing_now
        current -> R.string.used_last
        length.isZero -> R.string.not_used
        feed.spans.first().side == side -> R.string.used_first
        else -> R.string.used_earlier
    }
    val stateText = stringResource(state)
    val spoken = listOfNotNull(words.sideName(side), words.spokenFeedLength(length).takeUnless { length.isZero }, stateText).joinToString(", ")
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .background(if (timing) NodkinColors.FeedTint else NodkinColors.Panel, shape)
            .border(3.dp, if (current) NodkinColors.Feed else NodkinColors.Panel, shape)
            .heightIn(min = 176.dp)
            .padding(horizontal = 16.dp, vertical = 20.dp)
            .clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(words.sideName(side), fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.padding(top = 24.dp)) {
            BigNumber(words.stopwatch(length), spoken, if (timing) NodkinColors.Feed else NodkinColors.Text, 50.sp)
            Text(stateText, color = if (timing) NodkinColors.Text else NodkinColors.Quiet)
        }
    }
}

private val Lengths = listOf(5, 10, 15, 20, 30)

/** Asks how long a side really was, when it has been timing for an hour or more. */
@Composable
fun ForgottenFeedScreen(feed: Feed, onBack: () -> Unit, onStillFeeding: () -> Unit, onEnd: (Duration) -> Unit, onKeepAll: () -> Unit) {
    val now by rememberNow()
    val words = LocalTimeText.current
    val side = feed.currentSide ?: return
    val length = FeedTimer.stretchLength(feed, now)
    val since = FeedTimer.stretch(feed).first().from.atZone(feed.zone).toLocalTime()
    var typing by rememberSaveable { mutableStateOf(false) }

    FeedScreen(
        title = stringResource(R.string.still_feeding),
        back = stringResource(R.string.back_to_home),
        onBack = onBack,
        buttons = {
            FeedButton(stringResource(R.string.length_is_right, words.feedLength(length)), onKeepAll, Modifier.fillMaxWidth(), FeedButtonStyle.OUTLINE, 72.dp, 22.sp)
            FeedButton(stringResource(R.string.still_feeding_yes), onStillFeeding, Modifier.fillMaxWidth(), FeedButtonStyle.SOLID, 80.dp, 26.sp)
        },
    ) {
        Text(
            stringResource(R.string.feed_forgotten, words.side(side), words.feedLength(length), words.time(since)),
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            fontSize = 20.sp,
            lineHeight = 28.sp,
        )
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.how_long_was, words.side(side)), Modifier.padding(horizontal = 8.dp), color = NodkinColors.Quiet)
            val choices = Lengths.map { stringResource(R.string.length_min, it) to { onEnd(Duration.ofMinutes(it.toLong())) } } +
                (stringResource(R.string.other_length) to { typing = true })
            choices.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (text, onClick) -> FeedButton(text, onClick, Modifier.weight(1f), FeedButtonStyle.OUTLINE) }
                }
            }
        }
        val other = feed.time(side.other, now)
        val note = if (other.isZero) {
            stringResource(R.string.picking_ends)
        } else {
            stringResource(R.string.picking_ends_other, words.sideName(side.other), words.feedLength(other))
        }
        Text(note, Modifier.padding(horizontal = 24.dp, vertical = 20.dp), color = NodkinColors.Quiet)
    }

    if (typing) {
        val most = length.toMinutes().toInt()
        var text by rememberSaveable { mutableStateOf("") }
        var wrong by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { typing = false },
            title = { Text(stringResource(R.string.minutes_on_side, words.side(side))) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it.filter(Char::isDigit).take(4)
                        wrong = false
                    },
                    singleLine = true,
                    isError = wrong,
                    supportingText = { Text(stringResource(R.string.minutes_range, most), style = NodkinText.Small) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val minutes = text.toIntOrNull()
                    if (minutes != null && minutes in 1..most) {
                        typing = false
                        onEnd(Duration.ofMinutes(minutes.toLong()))
                    } else {
                        wrong = true
                    }
                }) { Text(stringResource(R.string.ok), style = NodkinText.BodyBold) }
            },
            dismissButton = { TextButton({ typing = false }) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) } },
        )
    }
}
