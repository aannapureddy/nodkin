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

        /** The same, for a baby with a [usualBedtime]: night begins up to 30 minutes before it. */
        fun guess(start: Instant, zone: ZoneId, usualBedtime: LocalTime?): SleepType {
            if (usualBedtime == null) return guess(start, zone)
            val time = start.atZone(zone).toLocalTime()
            // Counted from noon, so a bedtime after midnight comes after one before it.
            fun sinceNoon(at: LocalTime) = Math.floorMod(at.toSecondOfDay() - LocalTime.NOON.toSecondOfDay(), DAY_SECONDS)
            val evening = sinceNoon(time) >= sinceNoon(usualBedtime) - BEFORE_BEDTIME_SECONDS && sinceNoon(time) < sinceNoon(NIGHT_ENDS)
            return if (evening || time < NIGHT_ENDS) NIGHT else NAP
        }

        private const val DAY_SECONDS = 24 * 60 * 60
        internal const val BEFORE_BEDTIME_SECONDS = 30 * 60
    }
}

enum class Place { CRIB, STROLLER, CAR, IN_ARMS }

enum class Mood { HAPPY, CALM, FUSSY }

/** After this long without a sleep, one was probably not logged, so nothing says how long the baby has been awake. */
val LongestBelievableAwakeTime: Duration = Duration.ofHours(12)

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
    /** What the clock alone calls this sleep, kept only when the usual bedtime made [type] differ. */
    val clockType: SleepType? = null,
    /** The waking before this sleep was added by hand. Estimates still see one sleep: [Wakings.asLogged]. */
    val wakingAdded: Boolean = false,
) {
    /** Estimates and alerts use this, so labelling by bedtime can't move them. */
    val typeForEstimates: SleepType get() = clockType ?: type

    /** Nap or night by the clock and the [usualBedtime], for a sleep the parent hasn't labelled. */
    fun labelled(usualBedtime: LocalTime?): Sleep {
        val clock = SleepType.guess(start, startZone)
        val label = SleepType.guess(start, startZone, usualBedtime)
        return copy(type = label, clockType = clock.takeIf { it != label })
    }

    /** The parent's own choice, which counts everywhere. */
    fun chosen(type: SleepType): Sleep = copy(type = type, clockType = null)

    val isRunning: Boolean get() = end == null

    /** Time asleep so far, or in total. Never negative, even if the phone's clock was moved back. */
    fun length(now: Instant): Duration =
        Duration.between(start, end ?: now).coerceAtLeast(Duration.ZERO)

    fun clockLength(now: Instant): Duration = clockLength(start, end ?: now)

    /** True when a running sleep is long enough to ask whether it is still going. */
    fun isUnusuallyLong(now: Instant): Boolean = isRunning && length(now) >= askAfter

    /** Anything labelled night, or begun at an hour that is night by the clock, may well be the whole night. */
    val askAfter: Duration
        get() = Duration.ofHours(if (type == SleepType.NIGHT || SleepType.guess(start, startZone) == SleepType.NIGHT) 14 else 4)
}
