package app.nodkin.core.report

import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.NapRecord
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.Predictor
import app.nodkin.core.predict.ShownEstimate
import app.nodkin.core.sleep.CalendarPages
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.DayPart
import app.nodkin.core.sleep.Night
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.Wakings
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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
    /** Sleeps that began inside the range Home showed at the time, or would have shown. */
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
    /** Each logged night, whole, oldest first. The days above split nights at midnight. */
    val nights: List<Night> = emptyList(),
)

class Reports(private val baby: BabyFacts, private val config: PredictionConfig = PredictionConfig()) {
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
        usualWake: LocalTime? = null,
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
            nights = CalendarPages(sorted, zone, usualWake, now).let { pages -> days.mapNotNull { pages.page(it.date).night(sorted, now) } },
        )
    }

    private fun total(day: Day, sleeps: List<Sleep>, now: Instant): DayTotal {
        val (napParts, nightParts) = day.parts(sleeps, now).partition { it.sleep.type == SleepType.NAP }
        val naps = sleeps.count { it.type == SleepType.NAP && it.start >= day.start && it.start < day.end }
        return DayTotal(day.date, naps, napParts.asleep(), nightParts.asleep())
    }

    private fun List<DayPart>.asleep() = fold(Duration.ZERO) { sum, part -> sum + part.length }

    private fun accuracy(sleeps: List<Sleep>, shown: Map<String, ShownEstimate>, from: Instant): Accuracy? {
        val record = NapRecord(baby, config, Wakings.asLogged(sleeps), shown, NapRecord.since(from, config))
        val scores = record.scores.filter { it.period.woke >= from }
        val median = Predictor.median(scores.map { it.miss }) ?: return null
        return Accuracy(scores.size, median, Predictor.median(scores.mapNotNull { it.ageOnlyMiss }), scores.count(record::inRange))
    }

    private fun <T> List<T>.average(length: (T) -> Duration): Duration? =
        if (isEmpty()) null else Duration.ofMinutes(Math.round(map { length(it).toMinutes() }.average()))
}
