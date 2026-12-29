package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The part of a sleep that falls on one day. The sleep itself stays whole. */
data class DayPart(val sleep: Sleep, val from: Instant, val to: Instant) {
    val length: Duration get() = clockLength(from, to)
}

object Day {
    /** Sleeps touching [date] in [zone], cut at midnight for display, newest first. */
    fun parts(sleeps: List<Sleep>, date: LocalDate, zone: ZoneId, now: Instant): List<DayPart> {
        val dayStart = date.atStartOfDay(zone).toInstant()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
        return sleeps.mapNotNull { sleep ->
            val from = maxOf(sleep.start, dayStart)
            val to = minOf(sleep.end ?: maxOf(now, sleep.start), dayEnd)
            if (to > from) DayPart(sleep, from, to) else null
        }.sortedByDescending { it.from }
    }
}
