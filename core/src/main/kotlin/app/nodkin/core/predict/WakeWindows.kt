package app.nodkin.core.predict

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** How long a baby of one age is usually awake between sleeps, in minutes. */
data class WakeWindow(val shortest: Int, val start: Int, val longest: Int)

/** The same on one date, in minutes with fractions, because it moves a little each day around a change of age. */
data class WindowOnDate(val shortest: Double, val start: Double, val longest: Double)

/** Every number the prediction uses that isn't measured from the baby's own sleeps. */
object WakeWindows {
    /** Below this age there is no prediction. */
    const val FIRST_MONTH = 2

    /** From this age the parent has to set a window. */
    const val MANUAL_FROM_MONTH = 13

    /** The typical window for a baby this many completed months old, or null outside the range. */
    fun forMonths(months: Int): WakeWindow? = when (months) {
        2 -> WakeWindow(45, 75, 105)
        3 -> WakeWindow(60, 90, 120)
        4, 5 -> WakeWindow(90, 120, 150)
        6 -> WakeWindow(120, 150, 180)
        in 7..9 -> WakeWindow(150, 180, 210)
        in 10..12 -> WakeWindow(180, 210, 240)
        else -> null
    }

    /**
     * The typical window for [baby] on [date], or null outside the range. A change of age starts
     * 7 days before its birthday and is complete 7 days after, so the typical window never jumps overnight.
     * The first window and the switch to a manual one have nothing to change from or to, so they don't ease.
     */
    fun on(date: LocalDate, baby: BabyFacts): WindowOnDate? {
        val months = baby.months(date)
        val now = forMonths(months) ?: return null
        val since = ChronoUnit.DAYS.between(baby.firstDayAt(months), date)
        val until = ChronoUnit.DAYS.between(date, baby.firstDayAt(months + 1))
        val before = forMonths(months - 1)
        val after = forMonths(months + 1)
        return when {
            since < EASE_DAYS && before != null -> ease(before, now, since)
            until <= EASE_DAYS && after != null -> ease(now, after, -until)
            else -> ease(now, now, 0)
        }
    }

    /** From [old] to [new], [days] after the birthday, or before it when negative. */
    private fun ease(old: WakeWindow, new: WakeWindow, days: Long): WindowOnDate {
        val share = ((days + EASE_DAYS) / (2.0 * EASE_DAYS)).coerceIn(0.0, 1.0)
        fun between(from: Int, to: Int) = from + share * (to - from)
        return WindowOnDate(between(old.shortest, new.shortest), between(old.start, new.start), between(old.longest, new.longest))
    }

    private const val EASE_DAYS = 7L
}

data class PredictionConfig(
    /** The parent's own wake window. When set, it replaces all the arithmetic. */
    val manualWindow: Duration? = null,
    /** Wakings from here until [dayEnds] count as daytime. */
    val dayStarts: LocalTime = LocalTime.of(6, 0),
    val dayEnds: LocalTime = LocalTime.of(20, 0),
    val history: Duration = Duration.ofDays(14),
    val shortestPeriod: Duration = Duration.ofMinutes(20),
    /** Periods longer than this many times the longest window are ignored as gaps in logging. */
    val longestPeriodFactor: Double = 1.5,
    /** The baby's own median counts for n / (n + this). */
    val ageWeight: Int = 5,
    /** An assumption, not a measured value: after a short nap the next one comes sooner. */
    val shortNapFactor: Double = 0.9,
    val shortNap: Duration = Duration.ofMinutes(30),
    /** The nap is shown as a range this far either side of the estimate, or further if [NapRecord] says so. */
    val margin: Duration = Duration.ofMinutes(15),
    val widestMargin: Duration = Duration.ofMinutes(45),
    /** With fewer scored naps than this, the range stays at [margin]. */
    val fewestScores: Int = 20,
    /** The range is wide enough for this share of recent naps. */
    val insidePercent: Int = 80,
    /** An estimate this close to bedtime, or after it, becomes bedtime. */
    val bedtimeMargin: Duration = Duration.ofMinutes(90),
    val usualNap: Duration = Duration.ofMinutes(60),
    val fewestNapsForLength: Int = 3,
)
