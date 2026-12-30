package app.nodkin.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.feed.FeedDay
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.TimeText
import app.nodkin.ui.feed.isTextLarge
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.LocalDate

private val DayWidth = 40.dp
private val SideWidth = 92.dp

/** A shorter bar has its number beside it instead of inside. */
private val RoomForNumber = 38.dp

/** Seven days of what was logged, and nothing else: no averages, targets or comparisons. */
@Composable
fun FeedReportView(days: List<FeedDay>, unit: VolumeUnit, today: LocalDate) {
    val words = LocalTimeText.current
    val unitName = stringResource(if (unit == VolumeUnit.ML) R.string.unit_ml else R.string.unit_oz)
    Column {
        Text(stringResource(R.string.last_7_days), Modifier.padding(bottom = 16.dp).semantics { heading() }, style = NodkinText.Title, fontSize = 24.sp)
        val large = isTextLarge()
        if (!large) {
            val left = stringResource(R.string.column_minutes, words.sideName(Side.LEFT))
            val right = stringResource(R.string.column_minutes, words.sideName(Side.RIGHT))
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clearAndSetSemantics {}, Arrangement.spacedBy(3.dp), Alignment.Bottom) {
                Box(Modifier.width(DayWidth))
                Name(left, TextAlign.End, Modifier.width(SideWidth).padding(end = 6.dp))
                Name(right, TextAlign.Start, Modifier.width(SideWidth).padding(start = 6.dp))
                Name(stringResource(R.string.feeds), TextAlign.End, Modifier.weight(1f))
                Name(stringResource(R.string.column_bottle, unitName), TextAlign.End, Modifier.weight(1.2f))
            }
        }
        val longest = days.maxOf { maxOf(it.left, it.right) }
        days.forEach { day ->
            HorizontalDivider(color = NodkinColors.Line)
            val spoken = "${words.fullDay(day.date)}: ${if (day.feeds == 0) stringResource(R.string.nothing_logged) else inWords(day, words)}"
            val row = Modifier.fillMaxWidth().heightIn(min = 48.dp).clearAndSetSemantics { contentDescription = spoken }
            if (large) {
                Column(row.padding(vertical = 8.dp)) {
                    Text(words.weekday(day.date), style = NodkinText.BodyBold)
                    Text(if (day.feeds == 0) stringResource(R.string.nothing_logged) else inWords(day, words), color = NodkinColors.Quiet)
                }
            } else {
                Row(row, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                    Text(words.weekday(day.date), Modifier.width(DayWidth), style = NodkinText.Small, color = NodkinColors.Quiet, maxLines = 1)
                    if (day.feeds == 0) {
                        Text(stringResource(R.string.nothing_logged), Modifier.width(SideWidth * 2 + 3.dp), style = NodkinText.Small, color = NodkinColors.Quiet, textAlign = TextAlign.Center)
                    } else {
                        Bar(day.left, longest, Side.LEFT)
                        Bar(day.right, longest, Side.RIGHT)
                        Text(day.feeds.toString(), Modifier.weight(1f), textAlign = TextAlign.End)
                        Text(day.bottle?.let { words.number(it.value) } ?: "–", Modifier.weight(1.2f), textAlign = TextAlign.End)
                    }
                }
            }
        }
        HorizontalDivider(color = NodkinColors.Line)
        val missing = days.sumOf { it.bottlesWithoutAmount }
        val withoutMinutes = days.sumOf { it.feedsWithoutMinutes }
        val notes = listOfNotNull(
            stringResource(R.string.feed_report_note),
            if (days.last().date == today && days.last().feeds > 0) stringResource(R.string.feed_report_today, words.weekdayName(today)) else null,
            if (withoutMinutes > 0) pluralStringResource(R.plurals.feed_report_no_minutes, withoutMinutes, withoutMinutes) else null,
            if (missing > 0) pluralStringResource(R.plurals.feed_report_missing, missing, missing) else null,
        )
        Text(notes.joinToString(" "), Modifier.padding(top = 16.dp), style = NodkinText.Small, color = NodkinColors.Quiet)
    }
}

@Composable
private fun Name(text: String, align: TextAlign, modifier: Modifier) =
    Text(text, modifier, style = NodkinText.Small, color = NodkinColors.Quiet, textAlign = align)

/** Left grows to the left and right to the right, from a shared middle. Nothing is drawn for a side that wasn't used. */
@Composable
private fun Bar(length: Duration, longest: Duration, side: Side) {
    val left = side == Side.LEFT
    Row(
        Modifier.width(SideWidth),
        Arrangement.spacedBy(6.dp, if (left) Alignment.End else Alignment.Start),
        Alignment.CenterVertically,
    ) {
        if (length.isZero) return@Row
        val width = (SideWidth * (length.seconds.toFloat() / longest.seconds)).coerceAtLeast(4.dp)
        val number: @Composable (Boolean) -> Unit = { inside ->
            Text(
                length.toMinutes().toString(),
                style = NodkinText.Small,
                fontWeight = FontWeight.Bold,
                color = if (inside && left) NodkinColors.OnFeed else NodkinColors.Text,
                maxLines = 1,
                softWrap = false,
            )
        }
        val shape = if (left) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp) else RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
        val fits = width >= RoomForNumber
        if (left && !fits) number(false)
        Box(
            Modifier.width(width).height(32.dp)
                .background(if (left) NodkinColors.Feed else NodkinColors.FeedTint, shape)
                .border(2.dp, NodkinColors.Feed, shape)
                .padding(horizontal = if (fits) 7.dp else 0.dp),
            contentAlignment = if (left) Alignment.CenterStart else Alignment.CenterEnd,
        ) { if (fits) number(true) }
        if (!left && !fits) number(false)
    }
}

/** "6 feeds, left 58 min, right 49 min, 180 ml in bottles". */
@Composable
private fun inWords(day: FeedDay, words: TimeText): String = listOfNotNull(
    pluralStringResource(R.plurals.feeds_together, day.feeds, day.feeds),
    day.left.takeUnless { it.isZero }?.let { stringResource(R.string.lane_side_length, words.side(Side.LEFT), minutes(it)) },
    day.right.takeUnless { it.isZero }?.let { stringResource(R.string.lane_side_length, words.side(Side.RIGHT), minutes(it)) },
    day.feedsWithoutMinutes.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.without_minutes, it, it) },
    day.bottle?.let { stringResource(R.string.in_bottles, words.amount(it)) },
).joinToString()

/** Minutes, not hours, to match the columns. */
@Composable
private fun minutes(length: Duration): String = length.toMinutes().toInt().let { pluralStringResource(R.plurals.spoken_minutes, it, it) }
