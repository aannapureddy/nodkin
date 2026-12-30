package app.nodkin.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.predict.BedtimeEstimate
import app.nodkin.core.predict.PlannedNap
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.DayPage
import app.nodkin.core.sleep.DayPart
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.Waking
import app.nodkin.core.sleep.Wakings
import app.nodkin.data.Prediction
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.night.nightSummary
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs

internal val HourHeight = 72.dp
private val LabelWidth = 68.dp
private val ReadableHeight = 26.dp
private val TappableHeight = 40.dp

/** About 10 minutes. Anything shorter has no room for text, but can still be tapped. */
private val LowestLabel = 12.dp

/** With less than this for the totals and the day, "Add a past nap" is a "+" over the day. */
private val RoomForButton = 400.dp
private val PlusSize = 48.dp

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
    filter: CalendarFilter = CalendarFilter(),
    /** Off when space is short. The buttons above already say which color is which. */
    headings: Boolean = true,
    onOpenWaking: (Waking) -> Unit = {},
    beside: @Composable RowScope.() -> Unit = {},
) {
    val words = LocalTimeText.current
    val parts = day.parts(sleeps, now)
    val wakings = if (filter.nights) Wakings.among(sleeps).filter { it.from < day.end && it.to > day.start } else emptyList()
    val minute = now.truncatedTo(ChronoUnit.MINUTES)
    val planned = remember(prediction, minute, isToday, filter.naps) { if (isToday && filter.naps) prediction?.restOfDay(minute).orEmpty() else emptyList() }

    val gaps = day.gaps(parts, now).filter { gap -> wakings.none { it.from < gap.to && it.to > gap.from } }
    val pastNap = stringResource(R.string.add_past_nap)
    val missing = Day.suggestNap(gaps, day.date, day.zone, prediction?.baby?.usualBedtime)
    val addPastNap = { missing?.let(onAdd) ?: Unit }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Split screen or large text can leave no room for a row of its own.
        val floating = maxHeight < RoomForButton
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                Totals(day, isToday, sleeps, parts.isEmpty(), filter, now, Modifier.weight(1f))
                beside()
            }
            // Room on the right for the feeds.
            val end = if (feeds == null) 0.dp else FeedLaneWidth + 10.dp
            if (feeds != null && headings) {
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
                    val focus = if (afterMidnight) heightOf(Duration.between(day.start, now)) - view * 0.75f else 0.dp
                    scroll.scrollTo(with(density) { focus.coerceAtLeast(0.dp).roundToPx() })
                }
                // Enough below the day to scroll a feed at its very end clear of the "+".
                Box(
                    Modifier.fillMaxWidth().verticalScroll(scroll).height(heightOf(Duration.between(day.start, day.end)) + if (floating) PlusSize * 2 else 24.dp),
                ) {
                    Hours(day)
                    gaps.forEach { gap -> GapArea(day, gap, end, onAdd) }
                    planned.forEachIndexed { index, nap -> PlannedNapBlock(day, nap, end, isNext = index == 0) }
                    if (isToday && filter.nights) prediction?.bedtime(now)?.let { PlannedBedtime(day, it, minute, end) }
                    // Before the current time, which covers it when they are close.
                    day.midnight?.let { NewDate(day, it) }
                    // Behind the sleeps, so it never crosses the text of one that is running.
                    if (isToday) NowLine(day, now)
                    parts.forEachIndexed { index, part ->
                        if (!filter.shows(part.sleep.type)) return@forEachIndexed
                        // Parts run newest first, so the one before this in the list comes after it in the day.
                        // A wake-up or waking needs its own room below the sleep that ended with it.
                        val room = if (part.to == day.woke || wakings.any { it.from == part.to }) part.to else parts.getOrNull(index - 1)?.from ?: day.end
                        SleepBlock(day, part, room, end) { onOpenSleep(part.sleep) }
                    }
                    // Over the sleeps, which would hide them.
                    day.woke?.let { WakeUp(day, it, end) }
                    day.midnight?.let {
                        HorizontalDivider(Modifier.offset(y = heightOf(Duration.between(day.start, it)) - 1.dp), thickness = 2.dp, color = NodkinColors.Text)
                    }
                    // Over the midnight line, which would cross the text.
                    wakings.forEach { WakingArea(day, it, now, end) { onOpenWaking(it) } }
                    feeds?.let { FeedLane(day, it, now, onOpenFeed) }
                }
                if (floating) {
                    TextButton(
                        addPastNap,
                        Modifier.align(Alignment.BottomEnd).size(PlusSize).semantics { contentDescription = pastNap },
                        enabled = missing != null,
                        colors = ButtonDefaults.textButtonColors(containerColor = NodkinColors.Panel, contentColor = NodkinColors.Sleep),
                        contentPadding = PaddingValues(0.dp),
                    ) { Text("+", style = NodkinText.BodyBold) }
                }
            }
            if (!floating) {
                TextButton(
                    addPastNap,
                    Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
                    enabled = missing != null,
                    colors = ButtonDefaults.textButtonColors(contentColor = NodkinColors.Sleep),
                ) { Text(pastNap, style = NodkinText.Body) }
            }
        }
    }
}

/** Naps and night sleep, added up separately. Each sleep counts whole, on one page only. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Totals(day: DayPage, isToday: Boolean, sleeps: List<Sleep>, empty: Boolean, filter: CalendarFilter, now: Instant, modifier: Modifier) {
    val words = LocalTimeText.current
    // Side by side, or one under the other when the text is large.
    FlowRow(modifier.padding(top = 4.dp, bottom = 12.dp), Arrangement.spacedBy(20.dp)) {
        if (empty) {
            Total(stringResource(R.string.nothing_that_day))
            return@FlowRow
        }
        if (filter.naps) {
            val naps = day.counted(sleeps).count { it.type == SleepType.NAP }
            val asleep = day.asleep(sleeps, SleepType.NAP, now)
            if (naps == 0) {
                Total(stringResource(R.string.no_naps))
            } else {
                Total(
                    pluralStringResource(R.plurals.naps_total, naps, naps, words.length(asleep)),
                    pluralStringResource(R.plurals.naps_total, naps, naps, words.spokenLength(asleep)),
                )
            }
        }
        if (filter.nights) {
            val nights = day.nights(sleeps, now)
            nights.forEach { Total(nightSummary(it, spoken = false), nightSummary(it, spoken = true)) }
            when {
                nights.isNotEmpty() -> Unit
                isToday -> Total(stringResource(R.string.no_night_yet))
                else -> Total(stringResource(R.string.no_night))
            }
        }
    }
}

@Composable
private fun Total(text: String, spoken: String = text) {
    Text(text, Modifier.semantics { contentDescription = spoken }, style = NodkinText.Small, color = NodkinColors.Quiet)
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
            if (at != day.midnight) SideLabel(words.hour(at), Modifier.padding(top = 2.dp), NodkinColors.Quiet)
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
            .padding(start = LabelWidth + 10.dp, end = end)
            .background(NodkinColors.Ground)
            .padding(horizontal = 4.dp)
            .semantics { contentDescription = spoken },
        style = NodkinText.Small,
        fontWeight = FontWeight.Bold,
        color = NodkinColors.Awake,
        maxLines = 1,
    )
}

/** "Awake 25 min", between two night sleeps. A short one is easier to tap than it looks: its area reaches a little over them. */
@Composable
private fun WakingArea(day: DayPage, waking: Waking, now: Instant, end: Dp, onClick: () -> Unit) {
    val words = LocalTimeText.current
    val from = maxOf(waking.from, day.start)
    val to = minOf(waking.to, day.end)
    val height = heightOf(Duration.between(from, to))
    fun reach(sleep: Duration) = ((TappableHeight - height) / 2).coerceIn(0.dp, heightOf(sleep) / 3)
    val above = reach(Duration.between(maxOf(waking.before.start, day.start), from).coerceAtLeast(Duration.ZERO))
    val below = reach(Duration.between(to, waking.after.end ?: now).coerceAtLeast(Duration.ZERO))
    val spoken = stringResource(R.string.waking_spoken, words.spokenLength(waking.length), words.range(waking.from, waking.to))
    Box(
        Modifier
            .offset(y = heightOf(Duration.between(day.start, from)) - above)
            .padding(start = LabelWidth, end = end)
            .fillMaxWidth()
            .height(above + height + below)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(top = above, bottom = below, start = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (height < LowestLabel) return@Box
        Text(
            stringResource(R.string.awake_for, words.length(waking.length)),
            Modifier.background(NodkinColors.Ground).padding(horizontal = 4.dp),
            style = NodkinText.Small.copy(lineHeight = 1.2.em),
            fontWeight = FontWeight.Bold,
            color = NodkinColors.Awake,
            autoSize = TextAutoSize.StepBased(minFontSize = 5.sp, maxFontSize = NodkinText.Small.fontSize),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** The date that begins at midnight, partway down the page. */
@Composable
private fun NewDate(day: DayPage, midnight: Instant) {
    val words = LocalTimeText.current
    val date = midnight.atZone(day.zone).toLocalDate()
    val spoken = words.fullDay(date)
    SideLabel(
        words.shortDate(date),
        Modifier.offset(y = heightOf(Duration.between(day.start, midnight)) + 2.dp).semantics { contentDescription = spoken },
        NodkinColors.Text,
        FontWeight.Bold,
    )
}

/** A time or date in the column on the left. At the largest text sizes it shrinks to fit rather than lose its end. */
@Composable
private fun SideLabel(text: String, modifier: Modifier, color: Color, weight: FontWeight = FontWeight.Normal) {
    Text(
        text,
        modifier.width(LabelWidth - 4.dp),
        style = NodkinText.Small,
        fontWeight = weight,
        color = color,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = NodkinText.Small.fontSize),
        maxLines = 1,
        softWrap = false,
    )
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
private fun SleepBlock(day: DayPage, part: DayPart, until: Instant, end: Dp, onClick: () -> Unit) {
    val words = LocalTimeText.current
    val sleep = part.sleep
    val night = sleep.type == SleepType.NIGHT
    val trueHeight = heightOf(Duration.between(part.from, part.to))
    // Short naps are drawn taller so they can be read and tapped, but never over the next sleep.
    val height = trueHeight.coerceAtLeast(minOf(ReadableHeight, heightOf(Duration.between(part.from, until)) - 2.dp))
        .coerceAtLeast(4.dp)
    val length = words.length(sleep.clockLength(part.to))
    val kind = stringResource(if (night) R.string.night_sleep else R.string.type_nap)
    val spoken = "$kind, ${words.span(sleep)}, ${words.spokenLength(sleep.clockLength(part.to))}"
    val lineHeight = with(LocalDensity.current) { NodkinText.Small.lineHeight.toDp() }
    val clear = clearOfMidnight(day, part, height, lineHeight)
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
            .padding(clear)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val room = height - clear.calculateTopPadding() - clear.calculateBottomPadding()
        val large = LocalDensity.current.fontScale > 1.3f
        val bold = NodkinText.Small.copy(fontWeight = FontWeight.Bold)
        if (end > 0.dp) {
            // Beside the feeds there is only room for one of them. The scale already shows the time.
            Column {
                if (room >= lineHeight * 2 && !large) Text(words.span(sleep), style = NodkinText.Small, color = textColor, maxLines = 1)
                if (room >= lineHeight * 0.8f) Text(length, style = bold, color = textColor, maxLines = 1)
            }
        } else if (large) {
            // Large text doesn't fit side by side. The length goes underneath when there is room.
            Column {
                if (room >= lineHeight * 0.8f) Text(words.span(sleep), style = NodkinText.Small, color = textColor, maxLines = 1)
                if (room >= lineHeight * 2) Text(length, style = bold, color = textColor, maxLines = 1)
            }
        } else if (room >= lineHeight * 0.8f) {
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

/** Moves the text of a sleep into its larger half when the midnight line would cross it in the middle. */
private fun clearOfMidnight(day: DayPage, part: DayPart, height: Dp, lineHeight: Dp): PaddingValues {
    val midnight = day.midnight?.takeIf { it > part.from && it < part.to } ?: return PaddingValues()
    val before = heightOf(Duration.between(part.from, midnight))
    val after = height - before
    // Two lines of text, centered.
    if (abs((before - height / 2).value) > lineHeight.value * 1.2f) return PaddingValues()
    return if (before >= after) PaddingValues(bottom = after) else PaddingValues(top = before)
}

/** A nap that may come later. Dashed, because it is only an estimate. */
@Composable
private fun PlannedNapBlock(day: DayPage, nap: PlannedNap, end: Dp, isNext: Boolean) {
    val words = LocalTimeText.current
    // Each later nap builds on the guesses before it.
    val spoken = stringResource(if (isNext) R.string.likely_around else R.string.rough_guess_around, words.time(nap.at))
    val text = if (end > 0.dp) stringResource(if (isNext) R.string.likely else R.string.rough_guess, words.shortTime(nap.at)) else spoken
    PlannedBlock(day, nap.at, nap.length, text, end, spoken)
}

/** Where the day's plan ends. Like an overdue nap, a bedtime that has passed could be any time now. */
@Composable
private fun PlannedBedtime(day: DayPage, bedtime: BedtimeEstimate, now: Instant, end: Dp) {
    val words = LocalTimeText.current
    val spoken = if (now > bedtime.to) stringResource(R.string.bedtime_now) else stringResource(R.string.bedtime_around, words.time(bedtime.at))
    val text = if (end > 0.dp && now <= bedtime.to) stringResource(R.string.bedtime_range, words.shortTime(bedtime.at)) else spoken
    PlannedBlock(day, maxOf(bedtime.at, now), Duration.ZERO, text, end, spoken)
}

@Composable
private fun PlannedBlock(day: DayPage, at: Instant, length: Duration, text: String, end: Dp, spoken: String = text) {
    val dash = with(LocalDensity.current) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) }
    Box(
        Modifier
            .offset(y = heightOf(Duration.between(day.start, at)))
            .padding(start = LabelWidth, end = end)
            .fillMaxWidth()
            .height(heightOf(length).coerceAtLeast(ReadableHeight))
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
        Text(
            text,
            Modifier.semantics { contentDescription = spoken },
            style = NodkinText.Small,
            color = NodkinColors.Sleep,
            // Whole at large text sizes too.
            autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = NodkinText.Small.fontSize),
            maxLines = 1,
            softWrap = false,
        )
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
        SideLabel(words.shortTime(now), Modifier.background(NodkinColors.Ground), NodkinColors.Awake, FontWeight.Bold)
        HorizontalDivider(thickness = 3.dp, color = NodkinColors.Awake)
    }
}
