package app.nodkin.ui

import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import app.nodkin.R
import app.nodkin.core.sleep.Age
import app.nodkin.core.sleep.Sleep
import app.nodkin.data.ClockFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Turns times and lengths into words, following the clock setting. Every time is shown in [zone], the
 * phone's current one, so after travelling all screens still agree with the clock on the phone.
 */
class TimeText(private val res: Resources, val is24Hour: Boolean, private val locale: Locale, val zone: ZoneId) {
    private val timeFormat = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale)
    private val shortTimeFormat = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm", locale)
    private val dayFormat = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEE MMM d"), locale)
    private val dateFormat = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMM d yyyy"), locale)

    private val hourFormat = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h a", locale)
    private val shortDateFormat = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMM d"), locale)
    private val fullDayFormat = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEE MMMM d"), locale)
    private val dayLetterFormat = DateTimeFormatter.ofPattern("EEEEE", locale)

    fun inZone(other: ZoneId) = if (other == zone) this else TimeText(res, is24Hour, locale, other)

    fun hour(time: LocalTime): String = hourFormat.format(time)

    fun hour(at: Instant): String = hour(at.atZone(zone).toLocalTime())

    fun shortTime(at: Instant): String = shortTimeFormat.format(at.atZone(zone))

    fun shortDate(date: LocalDate): String = shortDateFormat.format(date)

    fun fullDay(date: LocalDate): String = fullDayFormat.format(date)

    fun dayLetter(date: LocalDate): String = dayLetterFormat.format(date)

    fun time(time: LocalTime): String = timeFormat.format(time)

    fun time(at: Instant): String = time(at.atZone(zone).toLocalTime())

    /** "12:50 to 2:05 PM", or "11:30 AM to 12:10 PM" when the halves of the day differ. */
    fun range(from: Instant, to: Instant): String {
        val start = from.atZone(zone).toLocalTime()
        val end = to.atZone(zone).toLocalTime()
        val sameHalf = (start.hour < 12) == (end.hour < 12)
        val first = if (sameHalf) shortTimeFormat.format(start) else time(start)
        return res.getString(R.string.range, first, time(end))
    }

    fun span(sleep: Sleep): String {
        val end = sleep.end ?: return res.getString(R.string.since_now, time(sleep.start))
        return range(sleep.start, end)
    }

    fun day(date: LocalDate, today: LocalDate): String = when (date) {
        today -> res.getString(R.string.today)
        today.minusDays(1) -> res.getString(R.string.yesterday)
        else -> dayFormat.format(date)
    }

    fun date(date: LocalDate): String = dateFormat.format(date)

    fun length(length: Duration): String = length(res, length)

    /** The same length in full words, for screen readers. */
    fun spokenLength(length: Duration): String {
        val hours = length.toHours().toInt()
        val minutes = length.toMinutesPart()
        val spokenMinutes = res.getQuantityString(R.plurals.spoken_minutes, minutes, minutes)
        if (hours == 0) return spokenMinutes
        val spokenHours = res.getQuantityString(R.plurals.spoken_hours, hours, hours)
        return if (minutes == 0) spokenHours else "$spokenHours $spokenMinutes"
    }

    /** "34:12", or "1:04:12" from an hour. */
    fun stopwatch(length: Duration): String {
        val hours = length.toHours()
        val minutes = length.toMinutesPart()
        val seconds = length.toSecondsPart()
        return if (hours == 0L) {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        }
    }

    fun age(age: Age): String = when (age) {
        Age.NotBornYet -> res.getString(R.string.age_not_born)
        is Age.Days -> res.getQuantityString(R.plurals.age_days, age.count, age.count)
        is Age.Weeks -> res.getQuantityString(R.plurals.age_weeks, age.count, age.count)
        is Age.Months -> res.getQuantityString(R.plurals.age_months, age.count, age.count)
    }

    companion object {
        fun length(res: Resources, length: Duration): String {
            val hours = length.toHours().toInt()
            val minutes = length.toMinutesPart()
            return when {
                hours == 0 -> res.getString(R.string.length_min, minutes)
                minutes == 0 -> res.getString(R.string.length_h, hours)
                else -> res.getString(R.string.length_h_min, hours, minutes)
            }
        }

        /** The same words outside a screen, for notifications. */
        fun of(context: Context, format: ClockFormat, zone: ZoneId = ZoneId.systemDefault()): TimeText {
            val locale = context.resources.configuration.locales[0]
            return TimeText(context.resources, is24Hour(context, format), locale, zone)
        }

        fun is24Hour(context: Context, format: ClockFormat): Boolean = when (format) {
            ClockFormat.PHONE -> DateFormat.is24HourFormat(context)
            ClockFormat.HOURS_12 -> false
            ClockFormat.HOURS_24 -> true
        }
    }
}

val LocalTimeText = compositionLocalOf<TimeText> { error("No TimeText") }

@Composable
fun rememberTimeText(format: ClockFormat, zone: ZoneId): TimeText {
    val context = LocalContext.current
    val res = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = TimeText.is24Hour(context, format)
    return remember(res, is24Hour, locale, zone) { TimeText(res, is24Hour, locale, zone) }
}
