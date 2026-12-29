package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class SleepType {
    NAP,
    NIGHT;

    companion object {
        val NIGHT_STARTS: LocalTime = LocalTime.of(20, 0)
        val NIGHT_ENDS: LocalTime = LocalTime.of(6, 0)

        /** A first guess from the clock. The parent can change it. */
        fun guess(start: Instant, zone: ZoneId): SleepType {
            val time = start.atZone(zone).toLocalTime()
            return if (time >= NIGHT_STARTS || time < NIGHT_ENDS) NIGHT else NAP
        }
    }
}

enum class Place { CRIB, STROLLER, CAR, IN_ARMS }

enum class Mood { HAPPY, CALM, FUSSY }

/**
 * The time between two clock readings, ignoring seconds, so 12:55 to 1:40 is always 45 minutes.
 * Use it wherever a length is shown beside its times.
 */
fun clockLength(from: Instant, to: Instant): Duration =
    Duration.between(from.truncatedTo(ChronoUnit.MINUTES), to.truncatedTo(ChronoUnit.MINUTES)).coerceAtLeast(Duration.ZERO)

/**
 * One sleep. [end] is null while it is running.
 *
 * Times are instants, so lengths stay right across time zones and clock changes. The zones record
 * where the baby was, for showing local times later.
 */
data class Sleep(
    val id: String,
    val start: Instant,
    val startZone: ZoneId,
    val end: Instant? = null,
    val endZone: ZoneId? = null,
    val type: SleepType = SleepType.guess(start, startZone),
    val place: Place? = null,
    val mood: Mood? = null,
    val notes: String = "",
    val createdAt: Instant = start,
    val updatedAt: Instant = createdAt,
    /** The parent said this waking began the day, even though it was before the usual morning. */
    val upForDay: Boolean = false,
    /** The import this came from, so that import can be undone. */
    val importId: String? = null,
) {
    val isRunning: Boolean get() = end == null

    /** Time asleep so far, or in total. Never negative, even if the phone's clock was moved back. */
    fun length(now: Instant): Duration =
        Duration.between(start, end ?: now).coerceAtLeast(Duration.ZERO)

    fun clockLength(now: Instant): Duration = clockLength(start, end ?: now)

    /** True when a running sleep is long enough to ask whether it is still going. */
    fun isUnusuallyLong(now: Instant): Boolean = isRunning && length(now) >= askAfter(type)

    companion object {
        fun askAfter(type: SleepType): Duration = when (type) {
            SleepType.NAP -> Duration.ofHours(4)
            SleepType.NIGHT -> Duration.ofHours(14)
        }
    }
}
