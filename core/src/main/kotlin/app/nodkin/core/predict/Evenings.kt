package app.nodkin.core.predict

import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.clockLength
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToLong

/** When tonight's sleep is likely to begin. */
data class BedtimeEstimate(
    val at: Instant,
    /** The parent chose the usual bedtime, instead of the app learning it. */
    val isSet: Boolean,
) {
    val from: Instant get() = at.minus(EitherSide)
    val to: Instant get() = at.plus(EitherSide)

    /** Hours later it says nothing any more: the night went unlogged, and by morning it would be wrong. */
    fun isOver(now: Instant): Boolean = now >= at.plus(Lasts)

    companion object {
        /** The range, and how far a wake-up can move the estimate from the usual bedtime. */
        val EitherSide: Duration = Duration.ofMinutes(30)
        private val Lasts = Duration.ofHours(6)
    }
}

/** What the evenings in [sleeps] say about bedtime. An evening runs from 6 PM to 2:59 AM and goes by its first date. */
class Evenings(sleeps: List<Sleep>) {
    private val sleeps = sleeps.sortedBy { it.start }

    /** When each night began, by the clock where the baby slept. */
    private val bedtimes: Map<LocalDate, LocalTime> = buildMap {
        for (block in joined()) {
            val asleep = block.fold(Duration.ZERO) { sum, sleep -> sum + clockLength(sleep.start, sleep.end ?: sleep.start) }
            val start = block.first().start.atZone(block.first().startZone)
            val time = start.toLocalTime()
            if (asleep >= NightAsleep && (time >= STARTS || time < ENDS)) putIfAbsent(of(start.toInstant(), start.zone), time)
        }
    }

    /** The median bedtime of the 14 days before [evening], or null when fewer than 3 nights are known. */
    fun usual(evening: LocalDate): LocalTime? {
        // Counted from noon, so that times after midnight are later than those before it.
        val minutes = (1L..DAYS).mapNotNull { bedtimes[evening.minusDays(it)] }.map { (it.toSecondOfDay() / 60 + HALF_DAY) % (2 * HALF_DAY) }
        if (minutes.size < FEWEST_NIGHTS) return null
        return Predictor.median(minutes.map(Int::toLong))?.let { LocalTime.NOON.plusMinutes(it.roundToLong()) }
    }

    /**
     * Whether the night has begun by the end of [last]: with an hour of sleep around [bedtime] or after
     * it, or with two hours of night sleep earlier that evening.
     */
    fun nightBegan(last: Sleep, bedtime: Instant): Boolean {
        val afternoon = bedtime.minus(Duration.ofHours(12))
        return (sleeps.filter { it.start < last.start } + last).any { sleep ->
            val length = clockLength(sleep.start, sleep.end ?: sleep.start)
            sleep.start >= bedtime.minus(Near) && length >= ShortestNight ||
                sleep.start >= afternoon && sleep.typeForEstimates == SleepType.NIGHT && length >= NightAsleep
        }
    }

    /** Sleeps less than 20 minutes apart are one. One still going on has no length yet. */
    private fun joined(): List<List<Sleep>> {
        val blocks = mutableListOf<MutableList<Sleep>>()
        for (sleep in sleeps) {
            val before = blocks.lastOrNull()?.last()?.end
            if (before != null && clockLength(before, sleep.start) < Joined) blocks.last() += sleep else blocks += mutableListOf(sleep)
        }
        return blocks
    }

    companion object {
        val ENDS: LocalTime = LocalTime.of(3, 0)
        private val STARTS = LocalTime.of(18, 0)
        private val Joined = Duration.ofMinutes(20)
        private val NightAsleep = Duration.ofHours(2)
        private val ShortestNight = Duration.ofHours(1)
        private const val DAYS = 14L
        private const val FEWEST_NIGHTS = 3
        private const val HALF_DAY = 12 * 60

        /** A sleep from this long before bedtime on is the night, unless it turns out short. */
        val Near: Duration = PredictionConfig().bedtimeMargin

        /** The evening that [time] belongs to, or the one ahead of it. */
        fun of(time: Instant, zone: ZoneId): LocalDate = time.atZone(zone).let { if (it.toLocalTime() < ENDS) it.toLocalDate().minusDays(1) else it.toLocalDate() }
    }
}
