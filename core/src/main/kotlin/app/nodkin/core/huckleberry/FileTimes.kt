package app.nodkin.core.huckleberry

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Ties the file's clock times to a time zone. */
internal object FileTimes {
    /** Start and end, or null if either is missing or was skipped by a clock change. */
    fun of(start: LocalDateTime?, end: LocalDateTime?, logged: Duration?, zone: ZoneId): Pair<Instant, Instant>? {
        val starts = start?.let { instants(it, zone) }.orEmpty()
        val ends = end?.let { instants(it, zone) }.orEmpty()
        val options = starts.flatMap { from -> ends.map { to -> from to to } }
        if (options.size <= 1) return options.firstOrNull()
        // A time that happened twice, as the clocks went back. The logged duration says which was meant.
        return options.filter { it.second >= it.first }.minByOrNull { (from, to) ->
            if (logged == null) 0L else Duration.between(from, to).minus(logged).abs().toMinutes()
        } ?: options.first()
    }

    /** One moment normally, two when the clocks went back over it, none when they skipped it. */
    fun instants(time: LocalDateTime, zone: ZoneId): List<Instant> = zone.rules.getValidOffsets(time).map { time.toInstant(it) }
}
