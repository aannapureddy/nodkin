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
import app.nodkin.core.sleep.DayPart
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

private val WeekHeight = 528.dp

/** Seven days side by side, to show the pattern. Tap a day to open it. */
@Composable
fun WeekView(days: List<DayPage>, sleeps: List<Sleep>, today: LocalDate, now: Instant, onOpenDay: (LocalDate) -> Unit) {
    val words = LocalTimeText.current
    // Measured in small text, because the largest text sizes scale less.
    val axisWidth = with(LocalDensity.current) { NodkinText.Small.fontSize.toDp() } * 3.4f
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Key(stringResource(R.string.type_nap), NodkinColors.Sleep)
            Key(stringResource(R.string.type_night), NodkinColors.Night)
        }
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
                    DayColumn(day, day.parts(sleeps, now), day.counted(sleeps), now, day.date == today, Modifier.weight(1f)) { onOpenDay(day.date) }
                }
            }
        }
    }
}

@Composable
private fun DayColumn(day: DayPage, parts: List<DayPart>, counted: List<Sleep>, now: Instant, isToday: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val words = LocalTimeText.current
    val naps = counted.filter { it.type == SleepType.NAP }
    val napLength = naps.fold(Duration.ZERO) { sum, nap -> sum + nap.clockLength(now) }
    val summary = if (naps.isEmpty()) {
        stringResource(R.string.no_naps)
    } else {
        pluralStringResource(R.plurals.naps_total, naps.size, naps.size, words.spokenLength(napLength))
    }
    val spoken = "${words.fullDay(day.date)}, $summary"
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

@Composable
private fun Key(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(text, style = NodkinText.Small, color = NodkinColors.Quiet)
    }
}
