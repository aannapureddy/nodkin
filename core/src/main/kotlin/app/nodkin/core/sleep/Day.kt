package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The part of a sleep that falls on one day. The sleep itself stays whole. */
data class DayPart(val sleep: Sleep, val from: Instant, val to: Instant) {
    val length: Duration get() = clockLength(from, to)
}

/** A stretch of a day with nothing logged. */
data class Gap(val from: Instant, val to: Instant)

/** A stretch of time shown together, such as a day. */
interface Stretch {
    val start: Instant
    val end: Instant

    /** Sleeps touching this stretch, cut at its ends for display, newest first. */
    fun parts(sleeps: List<Sleep>, now: Instant): List<DayPart> =
        sleeps.mapNotNull { sleep ->
            val from = maxOf(sleep.start, start)
            val to = minOf(sleep.end ?: maxOf(now, sleep.start), end)
            if (to > from) DayPart(sleep, from, to) else null
        }.sortedByDescending { it.from }

    /** The empty parts of this stretch up to [now], oldest first. Anything under a minute is ignored. */
    fun gaps(parts: List<DayPart>, now: Instant): List<Gap> {
        val limit = minOf(end, now)
        val gaps = mutableListOf<Gap>()
        var from = start
        parts.sortedBy { it.from }.forEach { part ->
            if (part.from > from) gaps += Gap(from, part.from)
            from = maxOf(from, part.to)
        }
        if (limit > from) gaps += Gap(from, limit)
        return gaps.filter { Duration.between(it.from, it.to) >= Duration.ofMinutes(1) }
    }
}

/** One calendar day in one time zone. It is 23 or 25 hours long when the clocks change. */
data class Day(val date: LocalDate, val zone: ZoneId) : Stretch {
    override val start: Instant = date.atStartOfDay(zone).toInstant()
    override val end: Instant = date.plusDays(1).atStartOfDay(zone).toInstant()

    companion object {
        private val SuggestedNap = Duration.ofMinutes(30)
        private const val STEP_SECONDS = 300L

        /** The times to offer when the parent taps [at] inside [gap]: half an hour, trimmed to fit. */
        fun suggest(gap: Gap, at: Instant): Gap {
            val rounded = Instant.ofEpochSecond(at.epochSecond / STEP_SECONDS * STEP_SECONDS)
            val latestStart = maxOf(gap.from, gap.to.minus(SuggestedNap))
            val from = rounded.coerceIn(gap.from, latestStart)
            return Gap(from, minOf(from.plus(SuggestedNap), gap.to))
        }

        /**
         * The times to offer for a nap that was forgotten on [date]: the middle of the longest daytime
         * stretch with nothing logged, because that is where one is most likely missing. Without half an
         * hour of that it is the longest stretch of any kind, and null when the baby slept all along. Always inside
         * [gaps], so never in the future, on another page or over a sleep.
         */
        fun suggestNap(gaps: List<Gap>, date: LocalDate, zone: ZoneId, usualBedtime: LocalTime?): Gap? {
            val morning = date.atTime(SleepType.NIGHT_ENDS).atZone(zone).toInstant()
            val evening = date.atTime(SleepType.NIGHT_STARTS).atZone(zone).toInstant()
            // With an early bedtime of her own, a sleep is called a night before 8 PM.
            val night = usualBedtime?.takeIf { it >= LocalTime.NOON }?.let { date.atTime(it).atZone(zone).toInstant().minusSeconds(SleepType.BEFORE_BEDTIME_SECONDS.toLong()) }
            val dayEnds = if (night == null) evening else minOf(evening, night)
            val daytime = gaps.map { Gap(maxOf(it.from, morning), minOf(it.to, dayEnds)) }.filter { Duration.between(it.from, it.to) >= SuggestedNap }
            val longest = daytime.ifEmpty { gaps }.maxByOrNull { Duration.between(it.from, it.to) } ?: return null
            return suggest(longest, longest.from.plus(Duration.between(longest.from, longest.to).minus(SuggestedNap).dividedBy(2)))
        }
    }
}
