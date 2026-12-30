package app.nodkin.core.predict

import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An invented baby born full term on June 1, 2026, who is 4 months old on October 1. */
class AgeChangeTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val baby = BabyFacts(LocalDate.of(2026, 6, 1))
    private val birthday = LocalDate.of(2026, 10, 1)

    private fun at(date: LocalDate, time: String): Instant = date.atTime(LocalTime.parse(time)).atZone(zone).toInstant()
    private fun nap(from: Instant, to: Instant) = Sleep("$from", from, zone, to, zone, SleepType.NAP)
    private fun lastNap(date: LocalDate) = nap(at(date, "09:00"), at(date, "10:00"))

    /** The estimate after an hour's nap on [date], with these awake periods already logged. */
    private fun estimate(date: LocalDate, minutes: List<Long> = emptyList(), config: PredictionConfig = PredictionConfig(), of: BabyFacts = baby): Outlook.Nap {
        val history = minutes.mapIndexed { index, length ->
            // Spread over the days before, all in the daytime.
            val woke = at(date.minusDays(1L + index % 13), "10:00").plusSeconds(3600L * (index / 13))
            val after = nap(woke.minusSeconds(1800), woke)
            AwakePeriod(after, woke, nap(woke.plusSeconds(length * 60), woke.plusSeconds(length * 60 + 1800)))
        }
        return Predictor(of, config).after(lastNap(date), at(date, "10:00"), history) as Outlook.Nap
    }

    private fun window(date: LocalDate, minutes: List<Long> = emptyList(), of: BabyFacts = baby) = estimate(date, minutes, of = of).window.toMinutes()
    private fun september(day: Int) = LocalDate.of(2026, 9, day)
    private fun october(day: Int) = LocalDate.of(2026, 10, day)

    /** 57 periods with a median of 81 minutes. */
    private val usual = List(28) { 75L } + 81L + List(28) { 90L }

    @Test
    fun `with no history the estimate moves from 90 to 120 minutes over two weeks`() {
        assertEquals(listOf(90L, 105L, 120L), listOf(september(24), october(1), october(8)).map { window(it) })
        assertEquals("nothing changes sooner or later", listOf(90L, 90L, 120L, 120L), listOf(september(10), september(23), october(9), october(20)).map { window(it) })
        assertEquals(
            (0..14).map { Math.floor(90 + 30 * it / 14.0 + 0.5).toLong() },
            (0L..14L).map { window(september(24).plusDays(it)) },
        )
    }

    @Test
    fun `with 57 periods at a median of 81 it goes 82, 83, 86, 90`() {
        val days = listOf(september(24), october(1), october(6), october(8))
        assertEquals(listOf(57 to 81.0), days.map { estimate(it, usual).basis }.map { it.periods to it.medianMinutes }.distinct())
        assertEquals(listOf(82L, 83L, 86L, 90L), days.map { window(it, usual) })
    }

    @Test
    fun `in that case no two days differ by more than 2 minutes`() {
        val windows = (0L..40L).map { window(september(10).plusDays(it), usual) }
        windows.zipWithNext().forEach { (one, next) -> assertTrue("$windows", abs(next - one) <= 2) }
    }

    @Test
    fun `fractions are kept until the end`() {
        val window = checkNotNull(WakeWindows.on(september(25), baby))
        assertEquals(60 + 30 / 14.0, window.shortest, 1e-9)
        assertEquals(90 + 30 / 14.0, window.start, 1e-9)
        assertEquals(120 + 30 / 14.0, window.longest, 1e-9)
    }

    @Test
    fun `the parent's own window never moves`() {
        val config = PredictionConfig(manualWindow = Duration.ofMinutes(100))
        assertEquals(listOf(100L), (0L..30L).map { estimate(september(15).plusDays(it), usual, config).window.toMinutes() }.distinct())
        assertEquals(100L, estimate(LocalDate.of(2027, 7, 1), config = config).window.toMinutes())
    }

    @Test
    fun `the first estimate and the switch to a manual window don't ease`() {
        assertNull(WakeWindows.on(LocalDate.of(2026, 7, 31), baby))
        assertEquals(75L, window(LocalDate.of(2026, 8, 1)))
        assertEquals(210L, window(LocalDate.of(2027, 6, 30)))
        assertNull(WakeWindows.on(LocalDate.of(2027, 7, 1), baby))
    }

    @Test
    fun `away from a change every day is exactly as before`() {
        generateSequence(LocalDate.of(2026, 8, 1)) { it.plusDays(1) }.takeWhile { it < LocalDate.of(2027, 7, 1) }.forEach { date ->
            val months = baby.months(date)
            val table = checkNotNull(WakeWindows.forMonths(months))
            val eased = checkNotNull(WakeWindows.on(date, baby))
            val near = (0..13).map { baby.firstDayAt(it) }.any { abs(ChronoUnit.DAYS.between(it, date)) < 7 }
            if (!near) assertEquals("$date", listOf(table.shortest, table.start, table.longest).map { it.toDouble() }, listOf(eased.shortest, eased.start, eased.longest))
        }
        // Months 4 and 5 share a window, so nothing moves between them.
        assertEquals(listOf(120L), (0L..20L).map { window(LocalDate.of(2026, 10, 22).plusDays(it)) }.distinct())
    }

    @Test
    fun `every birthday is where the age rule puts it, and no day jumps`() {
        for (born in listOf("2026-06-01", "2026-08-31", "2026-12-31", "2026-11-30", "2028-02-29").map(LocalDate::parse)) {
            val child = BabyFacts(born)
            for (months in 1..13) {
                assertEquals("$born at $months", months, child.months(child.firstDayAt(months)))
                assertEquals("$born at $months", months - 1, child.months(child.firstDayAt(months).minusDays(1)))
            }
            val starts = generateSequence(child.firstDayAt(2)) { it.plusDays(1) }.takeWhile { it < child.firstDayAt(13) }
                .map { checkNotNull(WakeWindows.on(it, child)).start }.toList()
            starts.zipWithNext().forEach { (one, next) -> assertTrue("$born: $one, $next", next - one in -1e-9..30 / 14.0 + 1e-9) }
        }
    }

    @Test
    fun `a baby born early changes around the due date's months`() {
        val early = BabyFacts(LocalDate.of(2026, 4, 1), dueDate = LocalDate.of(2026, 6, 1), bornBefore37Weeks = true)
        assertEquals(listOf(90L, 105L, 120L), listOf(september(24), october(1), october(8)).map { window(it, of = early) })
    }

    @Test
    fun `the date is the baby's own, not another zone's`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val woke = at(september(30), "19:00") // Already October 1 in Tokyo.
        fun window(zone: ZoneId) = (Predictor(baby).after(Sleep("s", woke.minusSeconds(3600), zone, woke, zone, SleepType.NAP), woke, emptyList()) as Outlook.Nap).window.toMinutes()
        assertEquals(103L to 105L, window(zone) to window(tokyo))

        fun after(sleep: Sleep) = (Predictor(baby).after(sleep, sleep.end!!, emptyList()) as Outlook.Nap).window.toMinutes()
        assertEquals("the zone it woke in", 103L, after(Sleep("s", woke.minusSeconds(3600), tokyo, woke, zone, SleepType.NAP)))
        assertEquals("the day it woke", 105L, after(Sleep("n", at(september(30), "21:00"), zone, at(october(1), "07:00"), zone, SleepType.NIGHT)))
    }

    @Test
    fun `the age-only comparison moves too, with or without the parent's own window`() {
        val manual = PredictionConfig(manualWindow = Duration.ofMinutes(100))
        // 92.14, 105 and 117.86 minutes.
        val days = listOf(september(25) to 92L, october(1) to 105L, october(7) to 118L)
        for ((date, minutes) in days) for (config in listOf(PredictionConfig(), manual)) {
            assertEquals("$date", minutes, estimate(date, usual, config).ageOnlyWindow?.toMinutes())
        }
    }

    @Test
    fun `an estimate stays under the moving longest window`() {
        val long = List(57) { 175L }
        assertEquals(listOf(120L, 135L, 150L), listOf(september(24), october(1), october(8)).map { window(it, long) })
    }

    /** The longest period that still counts is 1.5 times the longest window: 180 minutes before, 202.5 on the birthday, 225 after. */
    @Test
    fun `learning and scoring use the same moving limit`() {
        fun learned(date: LocalDate, minutes: Long) = estimate(date, listOf(minutes)).basis.periods
        assertEquals(listOf(1, 0), listOf(180L, 181L).map { learned(september(24), it) })
        assertEquals(listOf(1, 0), listOf(202L, 203L).map { learned(october(1), it) })
        assertEquals(listOf(1, 0), listOf(225L, 226L).map { learned(october(8), it) })
        // 1.5 times 130.71 is 196.07. Dropping the fraction first would give 195.
        assertEquals(listOf(1, 0), listOf(196L, 197L).map { learned(september(29), it) })

        fun scored(date: LocalDate, minutes: Long, woke: String = "10:00"): Int {
            val first = at(date, woke).let { nap(it.minusSeconds(3600), it) }
            val second = first.end!!.plusSeconds(minutes * 60)
            val sleeps = listOf(first, nap(second, second.plusSeconds(3600)))
            return NapRecord(baby, PredictionConfig(), sleeps, emptyMap(), Instant.EPOCH).scores.size
        }
        assertEquals(listOf(1, 0), listOf(180L, 181L).map { scored(september(24), it) })
        assertEquals(listOf(1, 0), listOf(202L, 203L).map { scored(october(1), it) })
        assertEquals(listOf(1, 0), listOf(225L, 226L).map { scored(october(8), it) })
        assertEquals(listOf(1, 0), listOf(196L, 197L).map { scored(september(29), it) })
        assertEquals("still September 30 for the baby, though October 1 in UTC", listOf(1, 0), listOf(199L, 201L).map { scored(september(30), it, "18:00") })
    }
}
