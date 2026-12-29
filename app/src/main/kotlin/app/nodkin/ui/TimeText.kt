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
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.core.sleep.Age
import app.nodkin.core.sleep.Sleep
import app.nodkin.data.ClockFormat
import java.text.NumberFormat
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
    private val weekdayFormat = DateTimeFormatter.ofPattern("EEE", locale)
    private val weekdayNameFormat = DateTimeFormatter.ofPattern("EEEE", locale)
    private val dayLetterFormat = DateTimeFormatter.ofPattern("EEEEE", locale)

    fun inZone(other: ZoneId) = if (other == zone) this else TimeText(res, is24Hour, locale, other)

    fun hour(time: LocalTime): String = hourFormat.format(time)

    fun hour(at: Instant): String = hour(at.atZone(zone).toLocalTime())

    fun shortTime(at: Instant): String = shortTimeFormat.format(at.atZone(zone))

    fun shortDate(date: LocalDate): String = shortDateFormat.format(date)

    fun fullDay(date: LocalDate): String = fullDayFormat.format(date)

    /** "Mon" */
    fun weekday(date: LocalDate): String = weekdayFormat.format(date)

    /** "Monday" */
    fun weekdayName(date: LocalDate): String = weekdayNameFormat.format(date)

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

    /** "December 7" or "December 1 to 12", in the short form used in lists. */
    fun dates(from: LocalDate, to: LocalDate): String =
        if (from == to) shortDate(from) else res.getString(R.string.range, shortDate(from), shortDate(to))

    fun dayAndTime(at: Instant, zone: ZoneId): String {
        val local = at.atZone(zone)
        return res.getString(R.string.day_and_time, shortDate(local.toLocalDate()), time(local.toLocalTime()))
    }

    /** "48 sleeps and 84 feeds", leaving out what there is none of. */
    fun records(sleeps: Int, feeds: Int): String {
        val sleepText = res.getQuantityString(R.plurals.import_sleep_count, sleeps, sleeps)
        val feedText = res.getQuantityString(R.plurals.import_feed_count, feeds, feeds)
        return when {
            feeds == 0 -> sleepText
            sleeps == 0 -> feedText
            else -> res.getString(R.string.import_both_counts, sleepText, feedText)
        }
    }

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

    /** Feeds round down, and say so when that would be nothing. */
    fun feedLength(length: Duration): String =
        if (length < Duration.ofMinutes(1)) res.getString(R.string.under_a_minute) else length(length)

    fun spokenFeedLength(length: Duration): String =
        if (length < Duration.ofMinutes(1)) res.getString(R.string.under_a_minute_spoken) else spokenLength(length)

    /** "2 h 10 min ago". After a day, the date and time where the feed was logged. */
    fun ago(at: Instant, zone: ZoneId, now: Instant): String = ago(at, zone, now, ::length)

    fun spokenAgo(at: Instant, zone: ZoneId, now: Instant): String = ago(at, zone, now, ::spokenLength)

    private fun ago(at: Instant, zone: ZoneId, now: Instant, words: (Duration) -> String): String {
        val since = Duration.between(at, now)
        return when {
            since < Duration.ofMinutes(1) -> res.getString(R.string.just_now)
            since < Duration.ofDays(1) -> res.getString(R.string.ago, words(since))
            else -> at.atZone(zone).let { res.getString(R.string.day_and_time, shortDate(it.toLocalDate()), time(it.toLocalTime())) }
        }
    }

    /** "left", for the middle of a sentence. */
    fun side(side: Side): String = res.getString(if (side == Side.LEFT) R.string.left_lower else R.string.right_lower)

    fun sideName(side: Side): String = res.getString(if (side == Side.LEFT) R.string.left else R.string.right)

    /** "90 ml" or "3.5 oz". */
    fun amount(amount: Amount): String = res.getString(if (amount.unit == VolumeUnit.ML) R.string.amount_ml else R.string.amount_oz, number(amount.value))

    fun number(value: Double): String = NumberFormat.getInstance(locale).apply {
        maximumFractionDigits = 2
        isGroupingUsed = false
    }.format(value)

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
