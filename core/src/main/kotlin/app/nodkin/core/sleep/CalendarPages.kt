package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The "Up for the day" tap, or the end of the first night that ends at 6:00 AM or later. A night with
 * wakings is one sleep here, from its first moment to its last.
 * Sleeps from the afternoon on belong to the coming night, so they can't be this morning's.
 */
fun morningWakeUp(sleeps: List<Sleep>, date: LocalDate, zone: ZoneId): Instant? {
    val noon = date.atTime(LocalTime.NOON).atZone(zone).toInstant()
    // Two days hold every night that could end on this date. What comes after it can only be more of the same night.
    val near = noon.minus(Duration.ofDays(2))..noon.plus(Duration.ofDays(1))
    val ended = Wakings.wholeNights(sleeps.filter { it.start in near }).filter { it.end?.atZone(zone)?.toLocalDate() == date && it.start < noon }.sortedBy { it.end }
    val tapped = ended.lastOrNull { it.upForDay && it.end!! < noon }
    val slept = ended.firstOrNull { it.type == SleepType.NIGHT && it.end!!.atZone(zone).toLocalTime() >= SleepType.NIGHT_ENDS }
    return (tapped ?: slept)?.end
}

/** One day in the calendar, from one morning to the next. Only the calendar uses it: reports keep to midnight. */
data class DayPage(
    val date: LocalDate,
    val zone: ZoneId,
    override val start: Instant,
    override val end: Instant,
    /** The logged wake-up this day began with, or null if there isn't one. */
    val woke: Instant?,
    private val countFrom: Instant,
    private val countTo: Instant,
    private val nightsFrom: Instant,
    private val nightsTo: Instant,
) : Stretch {
    /**
     * The sleeps that count toward this day's totals, whole. Each counts on one page only, so the
     * end of the previous night, drawn at the top of this one, belongs to the page before. A night
     * with wakings counts where its first part does.
     */
    fun counted(sleeps: List<Sleep>): List<Sleep> {
        val nights = countedNights(sleeps).flatten().toSet()
        return sleeps.filter { if (it.type == SleepType.NIGHT) it in nights else it.start >= countFrom && it.start < countTo }
    }

    private fun countedNights(sleeps: List<Sleep>): List<List<Sleep>> =
        Wakings.nights(near(sleeps)).filter { night ->
            val start = night.first().start
            if (isEndOfNight(night)) start >= nightsFrom && start < nightsTo else start >= countFrom && start < countTo
        }

    /**
     * Sleep that began in the morning and was over the same day is the end of a night whose beginning
     * wasn't logged. Without a logged wake-up it counts toward the page before until noon.
     */
    private fun isEndOfNight(night: List<Sleep>): Boolean {
        val first = night.first()
        val end = night.last().end
        return first.start.atZone(first.startZone).toLocalTime() < LocalTime.NOON &&
            (end == null || end.atZone(zone).toLocalDate() == first.start.atZone(zone).toLocalDate())
    }

    /** Only for speed: enough sleeps to hold every night that could count here. */
    private fun near(sleeps: List<Sleep>): List<Sleep> {
        val near = date.minusDays(2).atStartOfDay(zone).toInstant()..date.plusDays(4).atStartOfDay(zone).toInstant()
        return sleeps.filter { it.start in near }
    }

    /** Time asleep in the sleeps of one [type] that count toward this day. Time awake between them is left out. */
    fun asleep(sleeps: List<Sleep>, type: SleepType, now: Instant): Duration =
        counted(sleeps).filter { it.type == type }.fold(Duration.ZERO) { sum, sleep -> sum + sleep.clockLength(now) }

    /**
     * The night that counts toward this day, whole, or none if it hasn't begun. After a long trip two
     * can begin on one page. They are listed one by one, never added together.
     */
    fun nights(sleeps: List<Sleep>, now: Instant): List<Night> {
        val nights = mutableListOf<List<Sleep>>()
        for (night in countedNights(sleeps)) {
            val before = nights.lastOrNull()
            if (before != null && isSameNight(before, night.first())) nights[nights.lastIndex] = before + night else nights += night
        }
        val wakings = Wakings.among(near(sleeps))
        return nights.map { parts ->
            Night(date, parts.fold(Duration.ZERO) { sum, part -> sum + part.clockLength(now) }, wakings.filter { it.before in parts })
        }
    }

    /** A nap can come between two parts of a night. Sleeping again after the wake-up counts with the coming night. */
    private fun isSameNight(night: List<Sleep>, next: Sleep): Boolean {
        val first = night.first()
        val again = woke != null && first.start >= woke && clockLength(woke, first.start) < Wakings.LongestAwake
        return if (again) Wakings.nightOf(next, first.startZone) <= first.start.atZone(first.startZone).toLocalDate() else Wakings.isSameNight(night, next)
    }

    /** The first moment of the next date, when this page runs past it. */
    val midnight: Instant? get() = date.plusDays(1).atStartOfDay(zone).toInstant().takeIf { it > start && it < end }
}

/**
 * Divides [sleeps] into days that begin around the morning wake-up. [sleeps] must reach at least
 * two days either side of any date asked for.
 */
class CalendarPages(
    private val sleeps: List<Sleep>,
    private val zone: ZoneId,
    private val usualWake: LocalTime?,
    private val now: Instant,
) {
    /** The page that contains the current time. Before the morning, that is still yesterday's. */
    val today: LocalDate = now.atZone(zone).toLocalDate().let { date ->
        if (now < start(date) || (wakeUp(date) == null && now < dayAfter(start(date.minusDays(1))))) date.minusDays(1) else date
    }

    fun wakeUp(date: LocalDate): Instant? = morningWakeUp(sleeps, date, zone)

    fun page(date: LocalDate): DayPage = page(date, start(date), end(date))

    /** The seven days up to [last], all starting at the hour of the earliest, so the columns line up. */
    fun week(last: LocalDate): List<DayPage> {
        val dates = (6L downTo 0L).map { last.minusDays(it) }
        val earliest = dates.minOf { Duration.between(it.atStartOfDay(), start(it).atZone(zone).toLocalDateTime()) }
        fun top(date: LocalDate) = date.atStartOfDay().plus(earliest).atZone(zone).toInstant()
        return dates.map { page(it, top(it), top(it.plusDays(1))) }
    }

    private fun page(date: LocalDate, start: Instant, end: Instant): DayPage {
        val next = date.plusDays(1)
        val woke = wakeUp(date)
        val wakes = wakeUp(next)
        // Today's page can run past the start of tomorrow's. What it holds doesn't count there too.
        return DayPage(date, zone, start, end, woke, woke ?: end(date.minusDays(1)), wakes ?: end(date), woke ?: noon(date), wakes ?: noon(next))
    }

    private fun noon(date: LocalDate) = date.atTime(LocalTime.NOON).atZone(zone).toInstant()

    /** The last full hour at least 30 minutes before the wake-up. */
    private fun start(date: LocalDate): Instant {
        val woke = wakeUp(date)?.atZone(zone)?.toLocalDateTime() ?: usualWake?.let(date::atTime)
        return (woke?.minus(BEFORE_WAKING)?.truncatedTo(ChronoUnit.HOURS) ?: date.atTime(NO_WAKE_UP)).atZone(zone).toInstant()
    }

    /**
     * Where the next page starts, so every moment is on exactly one page. Today's lasts 24 hours,
     * or until tomorrow's would start if that is later: the next wake-up isn't known yet.
     */
    private fun end(date: LocalDate): Instant {
        val next = start(date.plusDays(1))
        return if (date == today) maxOf(next, dayAfter(start(date))) else next
    }

    /** The same clock time on the next date, which is 23 or 25 hours later when the clocks change. */
    private fun dayAfter(at: Instant): Instant = at.atZone(zone).plusDays(1).toInstant()

    private companion object {
        val BEFORE_WAKING: Duration = Duration.ofMinutes(30)
        val NO_WAKE_UP: LocalTime = LocalTime.of(6, 0)
    }
}
