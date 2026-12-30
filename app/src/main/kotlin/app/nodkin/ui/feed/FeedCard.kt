package app.nodkin.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.LastSides
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.SideRow
import app.nodkin.data.FeedSettings
import app.nodkin.ui.BigNumber
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.TimeText
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Instant

/** What Home and the feed screens need to know. [recent] holds breast feeds, including a running one. */
data class FeedsState(
    val running: Feed? = null,
    val recent: List<Feed> = emptyList(),
    val lastBottle: Feed? = null,
    val settings: FeedSettings = FeedSettings(),
) {
    /** Turning feeds off hides them, but never a timer that is still running. */
    val shown: Boolean get() = settings.onHome || running != null
}

class FeedActions(
    val onStart: (Side) -> Unit,
    val onTime: (Feed, Side) -> Unit,
    val onDone: (Feed) -> Unit,
    val onBottle: () -> Unit,
    val onAddPast: () -> Unit,
    /** Opens a finished feed to edit, or a running one's timer. */
    val onOpen: (Feed) -> Unit,
)

/** Answers one question first: which side was last, for how long, and how long ago. */
@Composable
fun FeedCard(feeds: FeedsState, now: Instant, actions: FeedActions, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(NodkinColors.Panel).padding(horizontal = 16.dp).padding(top = 16.dp),
    ) {
        val running = feeds.running
        if (running != null) Running(running, feeds, now, actions) else Resting(feeds, now, actions)
        TextButton(
            actions.onAddPast,
            Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = NodkinColors.Feed),
        ) { Text(stringResource(R.string.add_past_feed), style = NodkinText.Body) }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun Resting(feeds: FeedsState, now: Instant, actions: FeedActions) {
    val rows = LastSides.of(feeds.recent, 3, now)
    val bottle = feeds.lastBottle
    val large = isTextLarge()
    if (rows.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) {
            Text(stringResource(R.string.last_side), style = NodkinText.Small, color = NodkinColors.Quiet)
            if (!large) Text(stringResource(R.string.feed_started), style = NodkinText.Small, color = NodkinColors.Quiet)
        }
        rows.forEachIndexed { index, row -> SideLine(row, rows.getOrNull(index - 1), index == 0, now, actions) }
        if (bottle != null) HorizontalDivider(color = NodkinColors.Line)
    }
    bottle?.let { BottleLine(it, now, actions) }
    if (rows.isEmpty()) {
        if (bottle == null) Text(stringResource(R.string.no_feeds_title), style = NodkinText.BodyBold)
        Text(stringResource(R.string.no_feeds_text), Modifier.padding(top = 4.dp), style = NodkinText.Small, color = NodkinColors.Quiet)
    }
    Spacer(Modifier.height(12.dp))
    val words = LocalTimeText.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        for (side in Side.entries) {
            FeedButton(
                words.sideName(side),
                { actions.onStart(side) },
                Modifier.weight(1f),
                spoken = stringResource(R.string.start_side_spoken, words.side(side)),
            )
        }
        if (!large) FeedButton(stringResource(R.string.bottle), actions.onBottle, Modifier.weight(1f), FeedButtonStyle.OUTLINE)
    }
    if (large) {
        FeedButton(stringResource(R.string.bottle), actions.onBottle, Modifier.fillMaxWidth().padding(top = 10.dp), FeedButtonStyle.OUTLINE)
    }
}

@Composable
private fun Running(feed: Feed, feeds: FeedsState, now: Instant, actions: FeedActions) {
    val words = LocalTimeText.current
    val side = feed.currentSide ?: return
    val length = feed.time(side, now)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        val title = if (feed.isPaused) R.string.paused_last_on else R.string.feeding_side
        Text(
            stringResource(title, words.side(side)),
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = NodkinColors.Feed,
        )
        Text(stringResource(R.string.feed_total, words.stopwatch(feed.total(now))), style = NodkinText.Small, color = NodkinColors.Quiet)
    }
    BigNumber(
        words.stopwatch(length),
        stringResource(R.string.open_feed_timer, words.spokenFeedLength(length)),
        NodkinColors.Feed,
        48.sp,
        Modifier.clickable(role = Role.Button) { actions.onOpen(feed) }.heightIn(min = 56.dp),
    )
    // The side being timed is shown above. It isn't always the newest: a feed with only a side can start after it.
    val rows = LastSides.of(feeds.recent, 3, now)
    val timed = rows.indexOfFirst { it.feed.id == feed.id }
    val before = rows.filterIndexed { index, _ -> index != timed }
    if (before.isNotEmpty()) HorizontalDivider(Modifier.padding(top = 8.dp), color = NodkinColors.Line)
    before.forEachIndexed { index, row -> SideLine(row, before.getOrNull(index - 1), false, now, actions) }
    Spacer(Modifier.height(12.dp))
    val next = if (feed.isPaused) side else side.other
    val label = stringResource(if (feed.isPaused) R.string.feed_resume else R.string.feed_switch, words.side(next))
    val done = stringResource(R.string.done)
    if (isTextLarge()) {
        FeedButton(label, { actions.onTime(feed, next) }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        FeedButton(done, { actions.onDone(feed) }, Modifier.fillMaxWidth(), FeedButtonStyle.SOLID)
    } else {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            FeedButton(label, { actions.onTime(feed, next) }, Modifier.weight(3f))
            FeedButton(done, { actions.onDone(feed) }, Modifier.weight(2f), FeedButtonStyle.SOLID)
        }
    }
}

@Composable
private fun SideLine(row: SideRow, above: SideRow?, first: Boolean, now: Instant, actions: FeedActions) {
    val words = LocalTimeText.current
    val feed = row.feed
    val ago = words.ago(feed.start, feed.zone, now)
    val spokenAgo = words.spokenAgo(feed.start, feed.zone, now)
    val what = when (row) {
        is SideRow.Known -> stringResource(R.string.side_and_length, words.sideName(row.side), row.length?.let(words::feedLength) ?: stringResource(R.string.time_not_recorded))
        is SideRow.OrderNotRecorded -> stringResource(R.string.both_sides, feed.left.toMinutes().toInt(), feed.right.toMinutes().toInt())
        is SideRow.SideNotRecorded -> stringResource(R.string.side_not_recorded)
    }
    val spoken = when (row) {
        is SideRow.Known -> {
            val length = row.length?.let(words::spokenFeedLength) ?: stringResource(R.string.time_not_recorded)
            when {
                feed.isRunning -> stringResource(R.string.side_this_feed_spoken, words.sideName(row.side), length)
                first -> stringResource(R.string.last_side_spoken, words.side(row.side), length, spokenAgo)
                else -> stringResource(R.string.side_spoken, words.sideName(row.side), length, spokenAgo)
            }
        }
        is SideRow.OrderNotRecorded ->
            stringResource(R.string.both_sides_spoken, words.spokenFeedLength(feed.left), words.spokenFeedLength(feed.right), spokenAgo)
        is SideRow.SideNotRecorded -> stringResource(R.string.side_not_recorded_spoken, spokenAgo)
    }
    val detail = if (row is SideRow.OrderNotRecorded) stringResource(R.string.order_not_recorded) else null
    val time = when {
        feed.isRunning -> stringResource(R.string.this_feed)
        !isTextLarge() -> ago
        first -> stringResource(R.string.feed_started_ago, ago)
        above?.feed?.id == feed.id -> stringResource(R.string.same_feed)
        else -> ago
    }
    Line(what, detail, time, spoken, first) { actions.onOpen(feed) }
}

@Composable
private fun BottleLine(bottle: Feed, now: Instant, actions: FeedActions) {
    val words = LocalTimeText.current
    val what = bottleText(bottle, words)
    val spoken = stringResource(R.string.bottle_spoken, what, words.spokenAgo(bottle.start, bottle.zone, now))
    Line(what, null, words.ago(bottle.start, bottle.zone, now), spoken, first = false) { actions.onOpen(bottle) }
}

@Composable
private fun bottleText(bottle: Feed, words: TimeText): String =
    bottle.amount?.let { stringResource(R.string.bottle_amount, words.amount(it)) } ?: stringResource(R.string.bottle_no_amount)

@Composable
private fun Line(what: String, detail: String?, time: String, spoken: String, first: Boolean, onOpen: () -> Unit) {
    val style = if (first) NodkinText.Title.copy(fontSize = 34.sp, lineHeight = 38.sp) else NodkinText.Body
    val color = if (first) NodkinColors.Feed else NodkinColors.Text
    val timeColor = if (first) NodkinColors.Text else NodkinColors.Quiet
    val row = Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 48.dp).padding(vertical = 4.dp).clearAndSetSemantics {
        contentDescription = spoken
        role = Role.Button
        onClick {
            onOpen()
            true
        }
    }
    if (isTextLarge()) {
        Column(row) {
            Text(what, style = style, color = color)
            detail?.let { Text(it, style = NodkinText.Small, color = NodkinColors.Quiet) }
            Text(time, style = NodkinText.Small, color = NodkinColors.Quiet)
        }
    } else {
        Row(row, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(what, style = style, color = color)
                detail?.let { Text(it, style = NodkinText.Small, color = NodkinColors.Quiet) }
            }
            Text(time, color = timeColor)
        }
    }
}
