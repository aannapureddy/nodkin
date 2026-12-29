package app.nodkin.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.core.report.DayTotal
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.LocalDate
import kotlin.math.ceil

private val ChartHeight = 180.dp
private const val AXIS_STEP = 6

/**
 * One bar for each day. A week has room for a number on every bar. Longer ranges get an axis
 * instead, and tapping a bar shows that day above the chart.
 */
@Composable
fun SleepChart(days: List<DayTotal>, average: Duration?, today: LocalDate) {
    val words = LocalTimeText.current
    var chosen by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val selected = days.find { it.date == chosen }
    val numbered = days.size <= 7 && LocalDensity.current.fontScale <= 1.3f
    val most = days.maxOf { it.hours }
    val top = if (numbered) most.coerceAtLeast(1.0) else (ceil(most / AXIS_STEP) * AXIS_STEP).coerceAtLeast(AXIS_STEP.toDouble())

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when {
                selected != null -> stringResource(R.string.day_and_time, words.day(selected.date, today), summary(selected, spoken = false))
                average != null -> stringResource(R.string.average_a_day, words.length(average))
                else -> stringResource(R.string.no_average_yet)
            },
            style = NodkinText.Small,
            color = NodkinColors.Quiet,
        )
        Box(Modifier.fillMaxWidth().padding(top = if (numbered) 24.dp else 12.dp)) {
            if (!numbered) Axis(top.toInt())
            Row(
                Modifier.fillMaxWidth().height(ChartHeight).padding(start = if (numbered) 0.dp else axisWidth()),
                Arrangement.spacedBy(if (days.size > 14) 2.dp else 4.dp),
            ) {
                days.forEach { day ->
                    Bar(day, day.hours / top, numbered, day.date == today, day == selected, Modifier.weight(1f)) {
                        chosen = day.date.takeIf { it != chosen }
                    }
                }
            }
            if (numbered) HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = NodkinColors.Line)
        }
        Row(
            Modifier.fillMaxWidth().padding(start = if (numbered) 0.dp else axisWidth()).clearAndSetSemantics {},
            if (days.size <= 7) Arrangement.spacedBy(4.dp) else Arrangement.SpaceBetween,
        ) {
            if (days.size <= 7) {
                days.forEach { day ->
                    Box(Modifier.weight(1f), Alignment.Center) {
                        val strong = day == selected || (selected == null && day.date == today)
                        Text(
                            words.dayLetter(day.date),
                            style = NodkinText.Small,
                            fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
                            color = if (strong) NodkinColors.Text else NodkinColors.Quiet,
                        )
                    }
                }
            } else {
                listOf(days.first(), days.last()).forEach {
                    Text(words.shortDate(it.date), style = NodkinText.Small, color = NodkinColors.Quiet)
                }
            }
        }
    }
}

@Composable
private fun axisWidth() = with(LocalDensity.current) { (NodkinText.Small.fontSize * 2.6f).toDp() }

@Composable
private fun Axis(top: Int) {
    Box(Modifier.fillMaxWidth().height(ChartHeight).clearAndSetSemantics {}) {
        for (hour in 0..top step AXIS_STEP) {
            val y = ChartHeight * (top - hour) / top
            HorizontalDivider(Modifier.offset(y = y).padding(start = axisWidth()), color = NodkinColors.Line)
            // Centered on its line.
            val half = with(LocalDensity.current) { NodkinText.Small.lineHeight.toDp() / 2 }
            Text(
                stringResource(R.string.length_h, hour),
                Modifier.offset(y = y - half),
                style = NodkinText.Small,
                color = NodkinColors.Quiet,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Bar(
    day: DayTotal,
    fraction: Double,
    numbered: Boolean,
    isToday: Boolean,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val spoken = LocalTimeText.current.fullDay(day.date) + ", " + summary(day, spoken = true)
    Box(
        modifier
            .fillMaxHeight()
            .selectable(selected = selected, onClick = onClick)
            .semantics { contentDescription = spoken },
        Alignment.BottomCenter,
    ) {
        if (day.asleep.isZero) return@Box
        Box(
            Modifier
                .widthIn(max = 24.dp)
                .fillMaxWidth()
                .fillMaxHeight(fraction.toFloat())
                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                // Today isn't over, so its bar is fainter.
                .alpha(if (isToday) 0.5f else 1f)
                .background(if (selected) NodkinColors.Text else NodkinColors.Sleep),
        )
        if (numbered) {
            Text(
                stringResource(R.string.one_decimal, day.hours),
                Modifier.align(Alignment.BottomCenter).offset(y = -(ChartHeight * fraction.toFloat()) - 2.dp).clearAndSetSemantics {},
                style = NodkinText.Small,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun summary(day: DayTotal, spoken: Boolean): String {
    if (day.asleep.isZero) return stringResource(R.string.nothing_logged_day)
    val words = LocalTimeText.current
    val asleep = if (spoken) words.spokenLength(day.asleep) else words.length(day.asleep)
    return if (day.naps == 0) asleep else pluralStringResource(R.plurals.total_and_naps, day.naps, asleep, day.naps)
}
