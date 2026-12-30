package app.nodkin.core.predict

import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.clockLength
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.floor

/** What the prediction needs to know about the baby. */
data class BabyFacts(
    val birthDate: LocalDate,
    val dueDate: LocalDate? = null,
    val bornBefore37Weeks: Boolean = false,
    val usualBedtime: LocalTime? = null,
) {
    /** Completed months, from the due date for a baby born before 37 weeks. */
    fun months(on: LocalDate): Int = ChronoUnit.MONTHS.between(countFrom, on).toInt()

    /** The first day [months] gives this age. A baby born on the 31st turns a month older on the 1st where a month is shorter. */
    fun firstDayAt(months: Int): LocalDate =
        countFrom.plusMonths(months.toLong()).let { if (months(it) < months) it.plusDays(1) else it }

    private val countFrom: LocalDate get() = dueDate.takeIf { bornBefore37Weeks } ?: birthDate
}

/** What to tell the parent about the next sleep. */
sealed interface Outlook {
    data object NothingLogged : Outlook
    data object Asleep : Outlook
    data object TooYoung : Outlook
    data object NeedsManualWindow : Outlook

    /** Woke at night. No estimate until the parent says the baby is [up for the day][Sleep.upForDay]. */
    data class NightWaking(val after: Sleep) : Outlook

    data class Bedtime(val woke: Instant, val at: Instant) : Outlook

    data class Nap(
        /** The sleep the baby woke from. */
        val after: Sleep,
        val woke: Instant,
        val window: Duration,
        val margin: Duration,
        /** What the estimate would be from age alone, for Reports. Null when there is no typical window. */
        val ageOnlyWindow: Duration?,
        val basis: Basis,
    ) : Outlook {
        val at: Instant get() = woke.plus(window)
        /** Never before the baby woke, which only a very short window of the parent's own could cause. */
        val from: Instant get() = maxOf(woke, at.minus(margin))
        val to: Instant get() = at.plus(margin)
    }
}

/** Why the estimate is what it is. */
data class Basis(
    val periods: Int,
    val medianMinutes: Double?,
    val afterShortNap: Boolean,
    val manual: Boolean,
)

/** A stretch awake between two logged sleeps. */
data class AwakePeriod(val after: Sleep, val woke: Instant, val next: Sleep) {
    val length: Duration = clockLength(woke, next.start)
}

private enum class Position { BEFORE_FIRST_NAP, BETWEEN_NAPS, BEFORE_BEDTIME }

class Predictor(private val baby: BabyFacts, private val config: PredictionConfig = PredictionConfig()) {

    /** The outlook after the latest of [sleeps], in any order. */
    fun outlook(sleeps: List<Sleep>): Outlook {
        val sorted = sleeps.sortedBy { it.start }
        val last = sorted.lastOrNull() ?: return Outlook.NothingLogged
        val woke = last.end ?: return Outlook.Asleep
        return after(last, woke, periods(sorted))
    }

    /** All awake periods between finished sleeps, oldest first. */
    fun periods(sleeps: List<Sleep>): List<AwakePeriod> =
        sleeps.sortedBy { it.start }.zipWithNext().mapNotNull { (sleep, next) ->
            sleep.end?.let { AwakePeriod(sleep, it, next) }
        }

    /** The outlook after waking from [last] at [woke], using only [history] from before then. */
    fun after(last: Sleep, woke: Instant, history: List<AwakePeriod>): Outlook {
        val zone = last.endZone ?: last.startZone
        val date = woke.atZone(zone).toLocalDate()
        if (baby.months(date) < WakeWindows.FIRST_MONTH) return Outlook.TooYoung
        if (!isDaytime(last, woke)) return Outlook.NightWaking(last)
        val typical = WakeWindows.on(date, baby)
        val manual = config.manualWindow
        val nap = when {
            manual != null -> Outlook.Nap(
                last, woke, manual, config.margin, typical?.let { Duration.ofMinutes(roundHalfUp(it.start)) },
                Basis(periods = 0, medianMinutes = null, afterShortNap = false, manual = true),
            )
            typical != null -> calculate(last, woke, history, typical)
            else -> return Outlook.NeedsManualWindow
        }
        val bedtime = baby.usualBedtime?.let { bedtime(it, woke, zone) }
        return if (bedtime != null && nap.at >= bedtime.minus(config.bedtimeMargin)) Outlook.Bedtime(woke, bedtime) else nap
    }

    /** Whether [period] is one to learn from, for a baby whose [longest] usual window is this many minutes. */
    fun counts(period: AwakePeriod, longest: Number): Boolean =
        isDaytime(period.after, period.woke) &&
            period.length >= config.shortestPeriod &&
            period.length.toMinutes() <= longest.toDouble() * config.longestPeriodFactor

    private fun calculate(last: Sleep, woke: Instant, history: List<AwakePeriod>, typical: WindowOnDate): Outlook.Nap {
        val oldest = woke.minus(config.history)
        val position = if (last.typeForEstimates == SleepType.NIGHT) Position.BEFORE_FIRST_NAP else Position.BETWEEN_NAPS
        val lengths = history
            .filter { it.woke >= oldest && it.woke < woke && counts(it, typical.longest) }
            .filter { baby.usualBedtime == null || positionOf(it) == position }
            .map { it.length.toMinutes() }
        val median = median(lengths)
        val weight = lengths.size.toDouble() / (lengths.size + config.ageWeight)
        val short = clockLength(last.start, woke) < config.shortNap
        var minutes = weight * (median ?: 0.0) + (1 - weight) * typical.start
        if (short) minutes *= config.shortNapFactor
        minutes = minutes.coerceIn(typical.shortest, typical.longest)
        return Outlook.Nap(
            after = last,
            woke = woke,
            window = Duration.ofMinutes(roundHalfUp(minutes)),
            margin = config.margin,
            ageOnlyWindow = Duration.ofMinutes(roundHalfUp(typical.start)),
            basis = Basis(lengths.size, median, short, manual = false),
        )
    }

    private fun isDaytime(sleep: Sleep, woke: Instant): Boolean {
        if (sleep.upForDay) return true
        val time = woke.atZone(sleep.endZone ?: sleep.startZone).toLocalTime()
        return time >= config.dayStarts && time < config.dayEnds
    }

    private fun positionOf(period: AwakePeriod) = when {
        period.next.typeForEstimates == SleepType.NIGHT -> Position.BEFORE_BEDTIME
        period.after.typeForEstimates == SleepType.NIGHT -> Position.BEFORE_FIRST_NAP
        else -> Position.BETWEEN_NAPS
    }

    private fun bedtime(time: LocalTime, woke: Instant, zone: ZoneId): Instant {
        val date = woke.atZone(zone).toLocalDate()
        // A bedtime such as 12:30 AM belongs to the night after this day.
        return (if (time < LocalTime.NOON) date.plusDays(1) else date).atTime(time).atZone(zone).toInstant()
    }

    companion object {
        fun median(values: List<Long>): Double? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[middle].toDouble() else (sorted[middle - 1] + sorted[middle]) / 2.0
        }

        /** The tiny addition keeps halves going up when floating point lands just below them. */
        private fun roundHalfUp(value: Double): Long = floor(value + 0.5 + 1e-9).toLong()
    }
}
