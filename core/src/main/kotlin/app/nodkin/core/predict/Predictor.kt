package app.nodkin.core.predict

import app.nodkin.core.sleep.LongestBelievableAwakeTime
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
    data class NightWaking(
        val after: Sleep,
        /** False from 13 months on without a wake window of the parent's own: then no waking gets an estimate. */
        val hasWindow: Boolean = true,
    ) : Outlook

    /** Bedtime comes next, not another nap. */
    data class Bedtime(val after: Sleep, val woke: Instant, val estimate: BedtimeEstimate) : Outlook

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

    /**
     * Whether there is no estimate any more only because the last wake-up is too long ago, so a sleep
     * since then was probably not logged. Never where adding one wouldn't bring an estimate.
     */
    fun sleepMayBeMissing(now: Instant): Boolean {
        val woke = when (this) {
            is Nap -> woke
            is Bedtime -> if (estimate.isOver(now)) return true else woke
            is NightWaking -> after.end?.takeIf { hasWindow } ?: return false
            NothingLogged, Asleep, TooYoung, NeedsManualWindow -> return false
        }
        return clockLength(woke, now) >= LongestBelievableAwakeTime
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
        return after(last, woke, periods(sorted), Evenings(sorted))
    }

    /**
     * Tonight's bedtime after the latest of [sleeps], or null when there is nothing to go by or the
     * night has begun. Until bedtime comes next, and while the baby naps, it is the usual one.
     */
    fun bedtime(sleeps: List<Sleep>): BedtimeEstimate? {
        val sorted = sleeps.sortedBy { it.start }
        val last = sorted.lastOrNull() ?: return null
        val evenings = Evenings(sorted)
        return when (val outlook = outlook(sorted)) {
            is Outlook.Bedtime -> outlook.estimate
            is Outlook.Nap -> usualBedtime(Evenings.of(outlook.woke, last.endZone ?: last.startZone, last), last.endZone ?: last.startZone, evenings)
            Outlook.Asleep -> {
                val start = last.start.atZone(last.startZone)
                val evening = Evenings.of(last.start, last.startZone)
                val tonight = usualBedtime(evening, last.startZone, evenings)
                val stillNight = last.typeForEstimates == SleepType.NIGHT && start.toLocalTime() < LocalTime.NOON
                tonight?.takeIf { baby.months(start.toLocalDate()) >= WakeWindows.FIRST_MONTH && !stillNight && last.start < it.at.minus(config.bedtimeMargin) && !evenings.nightBegan(last, evening, it.at) }
            }
            else -> null
        }
    }

    /** The bedtime of recent nights, whether or not the parent has set one. */
    fun recentBedtime(sleeps: List<Sleep>): LocalTime? {
        val last = sleeps.maxByOrNull { it.start } ?: return null
        val evening = last.end?.let { Evenings.of(it, last.endZone ?: last.startZone, last) } ?: Evenings.of(last.start, last.startZone)
        return Evenings(sleeps).usual(evening)
    }

    /** All awake periods between finished sleeps, oldest first. */
    fun periods(sleeps: List<Sleep>): List<AwakePeriod> =
        sleeps.sortedBy { it.start }.zipWithNext().mapNotNull { (sleep, next) ->
            sleep.end?.let { AwakePeriod(sleep, it, next) }
        }

    /**
     * The outlook after waking from [last] at [woke], using only [history] from before then. Without a
     * bedtime of the parent's own, [evenings] say when it usually is.
     */
    fun after(last: Sleep, woke: Instant, history: List<AwakePeriod>, evenings: Evenings = Evenings(emptyList())): Outlook {
        val zone = last.endZone ?: last.startZone
        val date = woke.atZone(zone).toLocalDate()
        if (baby.months(date) < WakeWindows.FIRST_MONTH) return Outlook.TooYoung
        val typical = WakeWindows.on(date, baby)
        val manual = config.manualWindow
        val waking = Outlook.NightWaking(last, hasWindow = typical != null || manual != null)
        val evening = Evenings.of(woke, zone, last)
        val bedtime = usualBedtime(evening, zone, evenings)
        val daytime = isDaytime(last, woke)
        // From the evening on, there is only something to say while bedtime is still ahead.
        val time = woke.atZone(zone).toLocalTime()
        if (!daytime && (bedtime == null || (time >= Evenings.ENDS && time < config.dayStarts))) return waking
        if (bedtime != null && !last.upForDay && evenings.nightBegan(last, evening, bedtime.at)) return waking
        val nap = when {
            manual != null -> Outlook.Nap(
                last, woke, manual, config.margin, typical?.let { Duration.ofMinutes(roundHalfUp(it.start)) },
                Basis(periods = 0, medianMinutes = null, afterShortNap = false, manual = true),
            )
            typical != null -> calculate(last, woke, history, typical, daytime)
            else -> return if (daytime) Outlook.NeedsManualWindow else waking
        }
        if (bedtime == null || nap.at < bedtime.at.minus(config.bedtimeMargin)) return nap
        return Outlook.Bedtime(last, woke, bedtime.copy(at = nap.at.coerceIn(bedtime.from, bedtime.to)))
    }

    /** Whether [period] is one to learn from, for a baby whose [longest] usual window is this many minutes. */
    fun counts(period: AwakePeriod, longest: Number): Boolean =
        isDaytime(period.after, period.woke) &&
            period.length >= config.shortestPeriod &&
            period.length.toMinutes() <= longest.toDouble() * config.longestPeriodFactor

    private fun calculate(last: Sleep, woke: Instant, history: List<AwakePeriod>, typical: WindowOnDate, daytime: Boolean): Outlook.Nap {
        val oldest = woke.minus(config.history)
        // A short sleep in the evening is a nap here, though the clock calls it night.
        val position = if (last.typeForEstimates == SleepType.NIGHT && daytime) Position.BEFORE_FIRST_NAP else Position.BETWEEN_NAPS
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

    /** The parent's own bedtime, or the learned one, on [evening]. */
    internal fun usualBedtime(evening: LocalDate, zone: ZoneId, evenings: Evenings): BedtimeEstimate? {
        val time = baby.usualBedtime ?: evenings.usual(evening) ?: return null
        // A bedtime such as 12:30 AM belongs to the night after this day.
        val at = (if (time < LocalTime.NOON) evening.plusDays(1) else evening).atTime(time).atZone(zone).toInstant()
        return BedtimeEstimate(at, isSet = baby.usualBedtime != null)
    }

    /** The evening ahead after waking from [last]. The parent's "Up for the day" begins a new day at any hour. */
    private fun Evenings.Companion.of(woke: Instant, zone: ZoneId, last: Sleep): LocalDate =
        if (last.upForDay) woke.atZone(zone).toLocalDate() else of(woke, zone)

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
