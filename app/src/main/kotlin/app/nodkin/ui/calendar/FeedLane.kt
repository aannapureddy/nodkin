package app.nodkin.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.startingTogether
import app.nodkin.core.sleep.DayPage
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.TimeText
import app.nodkin.ui.feed.isTextLarge
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant

val FeedLaneWidth = 104.dp

/** Each feed at its start time, beside the sleeps. Ones too close together to read share a label. */
@Composable
fun BoxScope.FeedLane(day: DayPage, feeds: List<Feed>, now: Instant, onOpen: (Feed) -> Unit) {
    val words = LocalTimeText.current
    val lines = if (isTextLarge()) 2 else 1
    val label = with(LocalDensity.current) { NodkinText.Small.lineHeight.toDp() } * lines + 8.dp
    val apart = Duration.ofMinutes(((label + 2.dp) / HourHeight * 60).toLong() + 1)
    val lowest = heightOf(Duration.between(day.start, day.end)) + 24.dp - label
    var listed by remember { mutableStateOf<List<Feed>?>(null) }

    feeds.startingTogether(apart).forEach { group ->
        val single = group.singleOrNull()
        val text = single?.let { shortText(it, now, words) } ?: pluralStringResource(R.plurals.feeds_together, group.size, group.size)
        val spoken = single?.let { fullText(it, now, words, spoken = true) }
            ?: stringResource(R.string.feeds_together_spoken, group.size, words.time(group.first().start))
        val open = { if (single != null) onOpen(single) else listed = group }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(y = heightOf(Duration.between(day.start, group.first().start)).coerceAtMost(lowest))
                .width(FeedLaneWidth)
                .clickable(onClick = open)
                .heightIn(min = 48.dp)
                .clearAndSetSemantics {
                    contentDescription = spoken
                    role = Role.Button
                    onClick {
                        open()
                        true
                    }
                },
        ) {
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.fillMaxWidth().height(label).background(NodkinColors.FeedTint, shape).border(2.dp, NodkinColors.Feed, shape),
                contentAlignment = Alignment.Center,
            ) { Text(text, style = NodkinText.Small, textAlign = TextAlign.Center, maxLines = lines) }
        }
    }

    listed?.let { group ->
        AlertDialog(
            onDismissRequest = { listed = null },
            title = { Text(pluralStringResource(R.plurals.feeds_together, group.size, group.size)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    group.forEach { feed ->
                        HorizontalDivider(color = NodkinColors.Line)
                        Box(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                listed = null
                                onOpen(feed)
                            }.heightIn(min = 56.dp).padding(vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) { Text(fullText(feed, now, words, spoken = false), color = NodkinColors.Text) }
                    }
                }
            },
            confirmButton = { TextButton({ listed = null }) { Text(stringResource(R.string.close), style = NodkinText.BodyBold) } },
        )
    }
}

/** "L 14, R 9", "L 11", "R" when only the side is known, or "90 ml". */
@Composable
private fun shortText(feed: Feed, now: Instant, words: TimeText): String {
    if (feed.kind == FeedKind.BOTTLE) return feed.amount?.let(words::amount) ?: stringResource(R.string.bottle)
    if (feed.hasNoMinutes && feed.lastSide != null) return stringResource(if (feed.lastSide == Side.LEFT) R.string.lane_only_left else R.string.lane_only_right)
    val sides = usedSides(feed, now).map { side ->
        val minutes = feed.time(side, now).toMinutes()
        val shown = if (minutes == 0L) stringResource(R.string.lane_under_a_minute) else minutes.toString()
        stringResource(if (side == Side.LEFT) R.string.lane_left else R.string.lane_right, shown)
    }
    return sides.joinToString().ifEmpty { stringResource(R.string.lane_no_side) }
}

/** "12:37 PM, left 14 min, right 9 min", with whole words when it is [spoken]. */
@Composable
private fun fullText(feed: Feed, now: Instant, words: TimeText, spoken: Boolean): String {
    val parts = if (feed.kind == FeedKind.BOTTLE) {
        listOf(feed.amount?.let { stringResource(R.string.bottle_amount, words.amount(it)) } ?: stringResource(R.string.bottle_no_amount))
    } else {
        usedSides(feed, now).map { side ->
            val length = feed.time(side, now)
            val shown = if (spoken) words.spokenFeedLength(length) else words.feedLength(length)
            when {
                feed.hasNoMinutes -> stringResource(R.string.side_and_length, words.sideName(side), stringResource(R.string.time_not_recorded))
                // "Left, under 1 minute" reads better aloud than "left under 1 minute".
                length < Duration.ofMinutes(1) -> stringResource(R.string.side_and_length, words.sideName(side), shown)
                else -> stringResource(R.string.lane_side_length, words.side(side), shown)
            }
        }
            .ifEmpty { listOf(stringResource(R.string.side_not_recorded)) }
    }
    return (listOf(words.time(feed.start.atZone(feed.zone).toLocalTime())) + parts).joinToString()
}

/** Left first, as everywhere. A side with no minutes counts only when it is the only one. */
private fun usedSides(feed: Feed, now: Instant): List<Side> {
    val used = Side.entries.filter { !feed.time(it, now).isZero }
    return used.ifEmpty { listOfNotNull(feed.currentSide ?: feed.lastSide) }
}
