package app.nodkin.ui.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.core.sleep.DayPage
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.night.nightSummary
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

private val WeekHeight = 528.dp

/** Seven days side by side, to show the pattern. Tap a day to open it. */
@Composable
fun WeekView(days: List<DayPage>, sleeps: List<Sleep>, filter: CalendarFilter, today: LocalDate, now: Instant, onOpenDay: (LocalDate) -> Unit) {
    val words = LocalTimeText.current
    // Measured in small text, because the largest text sizes scale less.
    val axisWidth = with(LocalDensity.current) { NodkinText.Small.fontSize.toDp() } * 3.4f
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Row {
            Column(Modifier.width(axisWidth).clearAndSetSemantics {}) {
                Text(" ", style = NodkinText.Small)
                Box(Modifier.height(WeekHeight)) {
                    val top = days.first().start.atZone(days.first().zone).toLocalTime()
                    listOf(0L, 6L, 12L, 18L).forEach { hour ->
                        Text(
                            words.hour(top.plusHours(hour)),
                            Modifier.offset(y = WeekHeight * hour.toInt() / 24),
                            style = NodkinText.Small,
                            color = NodkinColors.Quiet,
                            maxLines = 1,
                        )
                    }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                days.forEach { day ->
                    DayColumn(day, sleeps, filter, now, day.date == today, Modifier.weight(1f)) { onOpenDay(day.date) }
                }
            }
        }
    }
}

@Composable
private fun DayColumn(day: DayPage, sleeps: List<Sleep>, filter: CalendarFilter, now: Instant, isToday: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val words = LocalTimeText.current
    val parts = day.parts(sleeps, now).filter { filter.shows(it.sleep.type) }
    val naps = day.counted(sleeps).count { it.type == SleepType.NAP }
    val nights = day.nights(sleeps, now).map { nightSummary(it, spoken = true) }
    val napSummary = if (naps == 0) {
        stringResource(R.string.no_naps)
    } else {
        pluralStringResource(R.plurals.naps_total, naps, naps, words.spokenLength(day.asleep(sleeps, SleepType.NAP, now)))
    }
    val nightText = if (nights.isEmpty()) stringResource(R.string.no_night) else nights.joinToString()
    val spoken = listOfNotNull(words.fullDay(day.date), napSummary.takeIf { filter.naps }, nightText.takeIf { filter.nights }).joinToString()
    Column(
        modifier
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            words.dayLetter(day.date),
            style = NodkinText.Small,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (isToday) NodkinColors.Awake else NodkinColors.Quiet,
        )
        Canvas(Modifier.fillMaxWidth().height(WeekHeight).clip(RoundedCornerShape(8.dp)).background(NodkinColors.Panel)) {
            val dayMillis = Duration.between(day.start, day.end).toMillis().toFloat()
            fun y(at: Instant) = Duration.between(day.start, at).toMillis() / dayMillis * size.height
            parts.forEach { part ->
                val top = y(part.from)
                drawRect(
                    color = if (part.sleep.type == SleepType.NIGHT) NodkinColors.Night else NodkinColors.Sleep,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, (y(part.to) - top).coerceAtLeast(2.dp.toPx())),
                )
            }
        }
    }
}
