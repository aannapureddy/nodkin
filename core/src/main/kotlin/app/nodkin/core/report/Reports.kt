package app.nodkin.core.report

import app.nodkin.core.predict.AwakePeriod
import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.Predictor
import app.nodkin.core.predict.WakeWindows
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.DayPart
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One day's sleep. Sleeps across midnight count toward both days, each with its own part. */
data class DayTotal(
    val date: LocalDate,
    /** How many naps began this day. */
    val naps: Int,
    val napTime: Duration,
    val nightTime: Duration,
) {
    val asleep: Duration get() = napTime + nightTime
}

/** How close the estimates were, in minutes. */
data class Accuracy(
    /** Sleeps judged. Includes the first sleep of the night, which was predicted like a nap. */
    val sleeps: Int,
    val medianError: Double,
    /** The same sleeps judged from age alone. Null when the age has no typical window. */
    val ageOnlyMedianError: Double?,
    /** Sleeps that began inside the range shown on Home. */
    val insideRange: Int,
)

data class Report(
    /** Every day in the range, oldest first, today included. */
    val days: List<DayTotal>,
    /** Averages use full days with something logged. Null when there are none. */
    val sleepPerDay: Duration?,
    val napTimePerDay: Duration?,
    val nightTimePerDay: Duration?,
    val napsPerDay: Double?,
    val napLength: Duration?,
    val accuracy: Accuracy?,
)

/** An estimate as it was shown at the time. */
data class ShownEstimate(val napAt: Instant, val ageOnlyAt: Instant?)

class Reports(private val baby: BabyFacts, private val config: PredictionConfig = PredictionConfig()) {
    /** Leaves out the parent's own window, which says nothing about sleeps from before it was set. */
    private val automatic = Predictor(baby, config.copy(manualWindow = null))

    /**
     * The [length] days up to [today]. Where an estimate was [shown] at the time, by the id of the
     * sleep before it, that is what gets judged. Imported history never had one, so it is worked
     * out as it would have been, using only what came before.
     */
    fun report(
        sleeps: List<Sleep>,
        shown: Map<String, ShownEstimate>,
        today: LocalDate,
        length: Int,
        zone: ZoneId,
        now: Instant,
    ): Report {
        val sorted = sleeps.sortedBy { it.start }
        val days = (length - 1L downTo 0L).map { Day(today.minusDays(it), zone) }
        val totals = days.map { total(it, sorted, now) }
        // Today isn't over, and logging probably began partway through its first day.
        val firstDay = sorted.firstOrNull()?.start?.atZone(zone)?.toLocalDate()
        val full = totals.filter { it.date != today && it.date != firstDay && !it.asleep.isZero }
        val naps = sorted.filter { it.type == SleepType.NAP && !it.isRunning && it.start >= days.first().start && it.start < days.last().end }
        return Report(
            days = totals,
            sleepPerDay = full.average { it.asleep },
            napTimePerDay = full.average { it.napTime },
            nightTimePerDay = full.average { it.nightTime },
            napsPerDay = full.takeIf { it.isNotEmpty() }?.map { it.naps }?.average(),
            napLength = naps.average { it.clockLength(now) },
            accuracy = accuracy(sorted, shown, days.first().start),
        )
    }

    private fun total(day: Day, sleeps: List<Sleep>, now: Instant): DayTotal {
        val (napParts, nightParts) = day.parts(sleeps, now).partition { it.sleep.type == SleepType.NAP }
        val naps = sleeps.count { it.type == SleepType.NAP && it.start >= day.start && it.start < day.end }
        return DayTotal(day.date, naps, napParts.asleep(), nightParts.asleep())
    }

    private fun List<DayPart>.asleep() = fold(Duration.ZERO) { sum, part -> sum + part.length }

    private fun accuracy(sleeps: List<Sleep>, shown: Map<String, ShownEstimate>, from: Instant): Accuracy? {
        val periods = automatic.periods(sleeps)
        val errors = mutableListOf<Long>()
        val ageOnlyErrors = mutableListOf<Long>()
        periods.forEachIndexed { index, period ->
            if (period.woke < from || !believable(period)) return@forEachIndexed
            val estimate = shown[period.after.id] ?: estimate(period, periods.take(index)) ?: return@forEachIndexed
            errors += error(estimate.napAt, period)
            estimate.ageOnlyAt?.let { ageOnlyErrors += error(it, period) }
        }
        val median = Predictor.median(errors) ?: return null
        val inside = errors.count { it <= config.margin.toMinutes() }
        return Accuracy(errors.size, median, Predictor.median(ageOnlyErrors), inside)
    }

    private fun estimate(period: AwakePeriod, before: List<AwakePeriod>): ShownEstimate? {
        val nap = automatic.after(period.after, period.woke, before) as? Outlook.Nap ?: return null
        return ShownEstimate(nap.at, nap.ageOnlyWindow?.let { nap.woke.plus(it) })
    }

    /** Leaves out nights and gaps in logging, by the same rule the prediction learns from. */
    private fun believable(period: AwakePeriod): Boolean {
        val zone = period.after.endZone ?: period.after.startZone
        val typical = WakeWindows.forMonths(baby.months(period.woke.atZone(zone).toLocalDate()))
        val longest = typical?.longest?.toLong() ?: config.manualWindow?.toMinutes() ?: return false
        return automatic.counts(period, longest)
    }

    private fun error(estimate: Instant, period: AwakePeriod): Long =
        Duration.between(period.woke.plus(period.length), estimate).abs().toMinutes()

    private fun <T> List<T>.average(length: (T) -> Duration): Duration? =
        if (isEmpty()) null else Duration.ofMinutes(Math.round(map { length(it).toMinutes() }.average()))
}
