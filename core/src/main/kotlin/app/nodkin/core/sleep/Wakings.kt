package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Time awake between two night sleeps in the same night. It is worked out from them, never stored. */
data class Waking(val before: Sleep, val after: Sleep) {
    val from: Instant get() = checkNotNull(before.end)
    val to: Instant get() = after.start
    val length: Duration get() = clockLength(from, to)
}

/** One whole night, listed under the [date] it began. */
data class Night(val date: LocalDate, val asleep: Duration, val wakings: List<Waking>) {
    val awake: Duration get() = wakings.fold(Duration.ZERO) { sum, waking -> sum + waking.length }
}

object Wakings {
    /** Every waking among [sleeps], oldest first. The last wake-up of a night isn't one, because no night sleep follows it. */
    fun among(sleeps: List<Sleep>): List<Waking> =
        nights(sleeps).flatMap { night -> night.zipWithNext { before, after -> Waking(before, after) } }.filter { it.length >= Shortest }

    /** The night sleeps among [sleeps], those of one night together. */
    fun nights(sleeps: List<Sleep>): List<List<Sleep>> {
        val nights = mutableListOf<MutableList<Sleep>>()
        var last: Sleep? = null
        for (sleep in sleeps.sortedBy { it.start }) {
            if (sleep.type == SleepType.NIGHT) {
                val goesOn = last?.type == SleepType.NIGHT && last.end != null && !last.upForDay && isSameNight(nights.last(), sleep)
                if (goesOn) nights.last() += sleep else nights += mutableListOf(sleep)
            }
            last = sleep
        }
        return nights
    }

    /** The same sleeps with each night as one, from its first moment to its last, so wakings can't change where a day begins. */
    fun wholeNights(sleeps: List<Sleep>): List<Sleep> = sleeps.filter { it.type != SleepType.NIGHT } +
        nights(sleeps).map { it.first().copy(end = it.last().end, endZone = it.last().endZone, upForDay = it.last().upForDay) }

    /**
     * Whether night sleep [next] belongs to the [night] before it. Both are judged by when they began, on
     * the clock where [next] did: the first bedtime after a flight can still be morning where the night
     * began. That clock counts too when the baby was awake only [Briefly], because the phone may have
     * changed its time zone in the middle of a night. After [LongestAwake] it is always another night.
     */
    fun isSameNight(night: List<Sleep>, next: Sleep): Boolean {
        val first = night.first()
        val awake = night.last().end?.let { clockLength(it, next.start) } ?: Duration.ZERO
        fun agrees(zone: ZoneId) = nightOf(first, zone) == nightOf(next, zone)
        return awake < LongestAwake && (agrees(next.startZone) || (awake < Briefly && agrees(first.startZone)))
    }

    /** The date of the evening before [sleep] by the clock in [zone]. A night runs from noon to noon. */
    fun nightOf(sleep: Sleep, zone: ZoneId): LocalDate {
        val local = sleep.start.atZone(zone)
        return if (local.toLocalTime() < LocalTime.NOON) local.toLocalDate().minusDays(1) else local.toLocalDate()
    }

    /**
     * Splits [sleep] around time awake [from] one moment [to] another, or returns null if that isn't
     * inside it. The notes stay with the first part. The second keeps the id, because the morning
     * wake-up is its own, and so are the estimate and the alert made then.
     */
    fun split(sleep: Sleep, from: Instant, to: Instant, newId: String): Waking? {
        if (!fits(sleep.start, from, to, sleep.end)) return null
        val zone = sleep.startZone
        val first = sleep.copy(id = newId, end = from, endZone = zone, mood = null, upForDay = false)
        val second = sleep.copy(start = to, notes = "", wakingAdded = true)
        return Waking(first, second)
    }

    /**
     * The sleeps as they were before any waking was added by hand, for estimates: noting one down later
     * can't move them. A waking logged as it happened stays, because the estimates have always seen those.
     */
    fun asLogged(sleeps: List<Sleep>): List<Sleep> = sleeps.sortedBy { it.start }.fold(mutableListOf()) { logged, sleep ->
        val added = if (sleep.wakingAdded) logged.lastOrNull()?.let { among(listOf(it, sleep)).singleOrNull() } else null
        if (added == null) logged += sleep else logged[logged.lastIndex] = join(added)
        logged
    }

    /** Times to offer for a waking the parent wants to add: 20 minutes in the middle, for them to change. */
    fun suggest(start: Instant, end: Instant): Gap {
        val middle = start.epochSecond + Duration.between(start, end).seconds / 2
        val from = Instant.ofEpochSecond(middle / STEP_SECONDS * STEP_SECONDS)
        return Gap(from, from.plus(Duration.ofMinutes(20)))
    }

    /** The first moment from [start] on when a clock in [zone] shows [time]. */
    fun timeAfter(start: Instant, time: LocalTime, zone: ZoneId): Instant {
        val local = start.atZone(zone).truncatedTo(ChronoUnit.MINUTES)
        val date = if (time < local.toLocalTime()) local.toLocalDate().plusDays(1) else local.toLocalDate()
        return date.atTime(time).atZone(zone).toInstant()
    }

    /** The waking moved to other times, or null if they don't fit between its two sleeps. */
    fun move(waking: Waking, from: Instant, to: Instant): Waking? =
        if (fits(waking.before.start, from, to, waking.after.end)) {
            Waking(waking.before.copy(end = from), waking.after.copy(start = to))
        } else {
            null
        }

    /** The one sleep left when the waking is removed. It keeps both notes, and the id of the later part. */
    fun join(waking: Waking): Sleep {
        val (before, after) = waking
        return after.copy(
            start = before.start,
            startZone = before.startZone,
            // [Sleep.clockType] stays the later part's, because the estimate that morning came after it.
            place = before.place ?: after.place,
            mood = after.mood ?: before.mood,
            notes = listOf(before.notes, after.notes).filter { it.isNotBlank() }.joinToString("\n"),
            createdAt = before.createdAt,
            wakingAdded = before.wakingAdded,
            // Undoing an import must never take a sleep the parent logged with it.
            importId = after.importId.takeIf { it == before.importId },
        )
    }

    /** At least a minute asleep, awake and asleep again, and not awake so long that it would be two nights. A running sleep has no [end] to stay inside. */
    private fun fits(start: Instant, from: Instant, to: Instant, end: Instant?): Boolean =
        clockLength(start, from) >= Shortest && clockLength(from, to) >= Shortest && clockLength(from, to) < LongestAwake && (end == null || clockLength(to, end) >= Shortest)

    private val Shortest: Duration = Duration.ofMinutes(1)
    private val Briefly: Duration = Duration.ofHours(2)

    /** Awake for this long, the baby is up, not waking in the night. */
    val LongestAwake: Duration = Duration.ofHours(6)
    private const val STEP_SECONDS = 300L
}
