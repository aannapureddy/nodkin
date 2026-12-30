package app.nodkin.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.predict.PlannedNap
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.DayPage
import app.nodkin.core.sleep.DayPart
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Prediction
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

internal val HourHeight = 72.dp
private val LabelWidth = 68.dp
private val ReadableHeight = 26.dp

internal fun heightOf(length: Duration): Dp = HourHeight * (length.toMillis() / 3_600_000f)

/** One day from one morning to the next. Tap a sleep to edit it, or an empty stretch to add one. */
@Composable
fun DayView(
    day: DayPage,
    isToday: Boolean,
    sleeps: List<Sleep>,
    /** Null when the parent has turned feeds off. */
    feeds: List<Feed>?,
    prediction: Prediction?,
    now: Instant,
    onOpenSleep: (Sleep) -> Unit,
    onOpenFeed: (Feed) -> Unit,
    onAdd: (Gap) -> Unit,
) {
    val words = LocalTimeText.current
    val parts = day.parts(sleeps, now)
    val naps = day.counted(sleeps).filter { it.type == SleepType.NAP }
    val minute = now.truncatedTo(ChronoUnit.MINUTES)
    val planned = remember(prediction, minute, isToday) { if (isToday) prediction?.restOfDay(minute).orEmpty() else emptyList() }

    Column(Modifier.fillMaxSize()) {
        val total = naps.fold(Duration.ZERO) { sum, nap -> sum + nap.clockLength(now) }
        Text(
            if (naps.isEmpty()) {
                stringResource(if (parts.isEmpty()) R.string.nothing_that_day else R.string.no_naps)
            } else {
                pluralStringResource(R.plurals.naps_total, naps.size, naps.size, words.length(total))
            },
            Modifier.padding(bottom = 12.dp),
            style = NodkinText.Small,
            color = NodkinColors.Quiet,
        )
        // Room on the right for the feeds.
        val end = if (feeds == null) 0.dp else FeedLaneWidth + 10.dp
        if (feeds != null) {
            Row(Modifier.fillMaxWidth().padding(start = LabelWidth, bottom = 8.dp)) {
                Text(stringResource(R.string.lane_sleep), Modifier.weight(1f), style = NodkinText.Small, color = NodkinColors.Sleep)
                Text(stringResource(R.string.feeds), Modifier.width(FeedLaneWidth), style = NodkinText.Small, color = NodkinColors.Feed, textAlign = TextAlign.Center)
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val scroll = rememberScrollState()
            val density = LocalDensity.current
            val view = maxHeight
            LaunchedEffect(day.date, day.start) {
                // Open on the morning, or on the present once it is after midnight.
                val afterMidnight = isToday && now.atZone(day.zone).toLocalDate() > day.date
                val focus = if (afterMidnight) heightOf(Duration.between(day.start, now)) - view * 0.65f else 0.dp
                scroll.scrollTo(with(density) { focus.coerceAtLeast(0.dp).roundToPx() })
            }
            Box(
                Modifier.fillMaxWidth().verticalScroll(scroll).height(heightOf(Duration.between(day.start, day.end)) + 24.dp),
            ) {
                Hours(day)
                day.gaps(parts, now).forEach { gap -> GapArea(day, gap, end, onAdd) }
                planned.forEach { PlannedBlock(day, it, end) }
                day.woke?.let { WakeUp(day, it, end) }
                // Behind the sleeps, so it never crosses the text of one that is running.
                if (isToday) NowLine(day, now)
                parts.forEachIndexed { index, part ->
                    // Parts run newest first, so the one before this in the list comes after it in the day.
                    val room = parts.getOrNull(index - 1)?.from ?: day.end
                    SleepBlock(day, part, room, end) { onOpenSleep(part.sleep) }
                }
                // Over the night, which would hide it.
                day.midnight?.let { Midnight(day, it) }
                feeds?.let { FeedLane(day, it, now, onOpenFeed) }
            }
        }
    }
}

@Composable
private fun Hours(day: DayPage) {
    val words = LocalTimeText.current
    // Stepping through real hours keeps the labels right on days when the clocks change.
    val hours = Duration.between(day.start, day.end).toHours()
    for (hour in 0 until hours) {
        val at = day.start.plus(Duration.ofHours(hour))
        Column(Modifier.offset(y = HourHeight * hour.toInt()).fillMaxWidth().clearAndSetSemantics {}) {
            HorizontalDivider(color = NodkinColors.Line)
            if (at != day.midnight) Text(words.hour(at), Modifier.padding(top = 2.dp), style = NodkinText.Small, color = NodkinColors.Quiet)
        }
    }
}

/** "Up 6:50", where the night ends. */
@Composable
private fun WakeUp(day: DayPage, woke: Instant, end: Dp) {
    val words = LocalTimeText.current
    val spoken = stringResource(R.string.up_at, words.time(woke))
    Text(
        stringResource(R.string.up_at, words.shortTime(woke)),
        Modifier
            .offset(y = heightOf(Duration.between(day.start, woke)))
            .padding(start = LabelWidth + 14.dp, end = end)
            .semantics { contentDescription = spoken },
        style = NodkinText.Small,
        fontWeight = FontWeight.Bold,
        color = NodkinColors.Awake,
        maxLines = 1,
    )
}

/** Where the date changes, partway down the page. */
@Composable
private fun Midnight(day: DayPage, midnight: Instant) {
    val words = LocalTimeText.current
    val date = midnight.atZone(day.zone).toLocalDate()
    val spoken = words.fullDay(date)
    Column(Modifier.offset(y = heightOf(Duration.between(day.start, midnight)) - 1.dp).fillMaxWidth().semantics { contentDescription = spoken }) {
        HorizontalDivider(thickness = 2.dp, color = NodkinColors.Text)
        Text(
            words.shortDate(date),
            Modifier.padding(top = 2.dp).width(LabelWidth - 4.dp).clearAndSetSemantics {},
            style = NodkinText.Small,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun GapArea(day: DayPage, gap: Gap, end: Dp, onAdd: (Gap) -> Unit) {
    val words = LocalTimeText.current
    val spoken = stringResource(R.string.add_between, words.range(gap.from, gap.to))
    Box(
        Modifier
            .offset(y = heightOf(Duration.between(day.start, gap.from)))
            .padding(start = LabelWidth, end = end)
            .fillMaxWidth()
            .height(heightOf(Duration.between(gap.from, gap.to)))
            .pointerInput(gap.from) {
                detectTapGestures { tap ->
                    val into = (tap.y / HourHeight.toPx() * 3_600_000).toLong()
                    onAdd(Day.suggest(gap, gap.from.plusMillis(into)))
                }
            }
            .semantics {
                contentDescription = spoken
                role = Role.Button
                onClick {
                    onAdd(Day.suggest(gap, gap.from))
                    true
                }
            },
    )
}

@Composable
private fun SleepBlock(day: DayPage, part: DayPart, room: Instant, end: Dp, onClick: () -> Unit) {
    val words = LocalTimeText.current
    val sleep = part.sleep
    val night = sleep.type == SleepType.NIGHT
    val trueHeight = heightOf(Duration.between(part.from, part.to))
    // Short naps are drawn taller so they can be read and tapped, but never over the next sleep.
    val height = trueHeight.coerceAtLeast(minOf(ReadableHeight, heightOf(Duration.between(part.from, room)) - 2.dp))
        .coerceAtLeast(4.dp)
    val length = words.length(sleep.clockLength(part.to))
    val kind = stringResource(if (night) R.string.night_sleep else R.string.type_nap)
    val spoken = "$kind, ${words.span(sleep)}, ${words.spokenLength(sleep.clockLength(part.to))}"
    val textColor = if (night) NodkinColors.Text else NodkinColors.OnSleep
    Row(
        Modifier
            .offset(y = heightOf(Duration.between(day.start, part.from)))
            .padding(start = LabelWidth, end = end)
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(minOf(10.dp, height / 3)))
            .background(if (night) NodkinColors.Night else NodkinColors.Sleep)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val lineHeight = with(LocalDensity.current) { NodkinText.Small.lineHeight.toDp() }
        val large = LocalDensity.current.fontScale > 1.3f
        val bold = NodkinText.Small.copy(fontWeight = FontWeight.Bold)
        if (end > 0.dp) {
            // Beside the feeds there is only room for one of them. The scale already shows the time.
            Column {
                if (height >= lineHeight * 2 && !large) Text(words.span(sleep), style = NodkinText.Small, color = textColor, maxLines = 1)
                if (height >= lineHeight * 0.8f) Text(length, style = bold, color = textColor, maxLines = 1)
            }
        } else if (large) {
            // Large text doesn't fit side by side. The length goes underneath when there is room.
            Column {
                if (height >= lineHeight * 0.8f) Text(words.span(sleep), style = NodkinText.Small, color = textColor, maxLines = 1)
                if (height >= lineHeight * 2) Text(length, style = bold, color = textColor, maxLines = 1)
            }
        } else if (height >= lineHeight * 0.8f) {
            Text(
                words.span(sleep),
                Modifier.weight(1f),
                style = NodkinText.Small,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(length, style = bold, color = textColor, maxLines = 1)
        }
    }
}

/** A nap that may come later. Dashed, because it is only an estimate. */
@Composable
private fun PlannedBlock(day: DayPage, nap: PlannedNap, end: Dp) {
    val words = LocalTimeText.current
    val dash = with(LocalDensity.current) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) }
    Box(
        Modifier
            .offset(y = heightOf(Duration.between(day.start, nap.at)))
            .padding(start = LabelWidth, end = end)
            .fillMaxWidth()
            .height(heightOf(nap.length).coerceAtLeast(ReadableHeight))
            .background(NodkinColors.Ground, RoundedCornerShape(10.dp))
            .drawBehind {
                val stroke = 2.dp.toPx()
                drawRoundRect(
                    color = NodkinColors.Sleep,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(stroke, pathEffect = dash),
                )
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val text = if (end > 0.dp) stringResource(R.string.likely, words.shortTime(nap.at)) else stringResource(R.string.likely_around, words.time(nap.at))
        Text(text, style = NodkinText.Small, color = NodkinColors.Sleep, maxLines = 1)
    }
}

@Composable
private fun NowLine(day: DayPage, now: Instant) {
    val words = LocalTimeText.current
    val y = heightOf(Duration.between(day.start, now))
    Row(
        Modifier.offset(y = y - 11.dp).fillMaxWidth().clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            words.shortTime(now),
            Modifier.width(LabelWidth - 4.dp).background(NodkinColors.Ground),
            style = NodkinText.Small,
            fontWeight = FontWeight.Bold,
            color = NodkinColors.Awake,
            maxLines = 1,
        )
        HorizontalDivider(thickness = 3.dp, color = NodkinColors.Awake)
    }
}
