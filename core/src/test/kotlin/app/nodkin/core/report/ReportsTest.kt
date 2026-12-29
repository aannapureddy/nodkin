package app.nodkin.core.report

import app.nodkin.core.huckleberry.Csv
import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportsTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val today = LocalDate.of(2030, 6, 20)
    private val now = at(20, "15:00")
    private val reports = Reports(BabyFacts(today.minusMonths(2).minusDays(10)))

    private fun at(day: Int, time: String): Instant = LocalDateTime.parse("2030-06-%02dT$time".format(day)).atZone(zone).toInstant()

    private fun sleep(id: String, startDay: Int, start: String, endDay: Int, end: String) = Sleep(id, at(startDay, start), zone, at(endDay, end), zone)

    private fun report(sleeps: List<Sleep>, shown: Map<String, ShownEstimate> = emptyMap()) = reports.report(sleeps, shown, today, 7, zone, now)

    /**
     * Worked by hand:
     * 17th (first day logged): 22:00 to midnight, 2 h.
     * 18th: midnight to 06:00, naps 07:15 to 08:15 and 09:45 to 10:15, 22:00 to midnight: 9 h 30.
     * 19th: midnight to 06:30, nap 08:00 to 10:00: 8 h 30.
     * 20th (today): nap 09:00 to 10:00.
     */
    private val sleeps = listOf(
        sleep("n17", 17, "22:00", 18, "06:00"),
        sleep("a18", 18, "07:15", 18, "08:15"),
        sleep("b18", 18, "09:45", 18, "10:15"),
        sleep("n18", 18, "22:00", 19, "06:30"),
        sleep("a19", 19, "08:00", 19, "10:00"),
        sleep("a20", 20, "09:00", 20, "10:00"),
    )

    @Test
    fun `days split sleeps at midnight and include empty ones`() {
        val days = report(sleeps).days
        assertEquals((14..20).map { LocalDate.of(2030, 6, it) }, days.map { it.date })
        assertEquals(listOf(0L, 0, 0, 120, 570, 510, 60), days.map { it.asleep.toMinutes() })
        assertEquals(listOf(0, 0, 0, 0, 2, 1, 1), days.map { it.naps })
    }

    @Test
    fun `averages leave out today, empty days and the first day`() {
        val report = report(sleeps)
        assertEquals(Duration.ofMinutes(540), report.sleepPerDay)
        assertEquals(1.5, report.napsPerDay)
        // Every finished nap counts, today's too: 60, 30, 120 and 60.
        assertEquals(Duration.ofMinutes(68), report.napLength)
    }

    @Test
    fun `estimates are judged against when the next sleep began`() {
        // Awake 75 after n17 (age says 75), 90 after a18, 90 after n18. The rest are too long.
        // After n17: 0 periods, 75, error 0.
        // After a18: periods {75}, still 75, error 15.
        // After n18: periods {75, 90}, median 82.5, 2/7 x 82.5 + 5/7 x 75 = 77.1, so 77, error 13.
        val accuracy = checkNotNull(report(sleeps).accuracy)
        assertEquals(3, accuracy.sleeps)
        assertEquals(13.0, accuracy.medianError, 0.0)
        assertEquals(15.0, accuracy.ageOnlyMedianError)
        assertEquals(3, accuracy.insideRange)
    }

    @Test
    fun `what was shown at the time is what gets judged`() {
        val shown = mapOf("n18" to ShownEstimate(at(19, "07:20"), at(19, "07:45")))
        val accuracy = checkNotNull(report(sleeps, shown).accuracy)
        // Errors are now 0, 15 and 40.
        assertEquals(15.0, accuracy.medianError, 0.0)
        assertEquals(2, accuracy.insideRange)
    }

    @Test
    fun `the parent's own window doesn't change how old sleeps are judged`() {
        val manual = Reports(BabyFacts(today.minusMonths(2).minusDays(10)), PredictionConfig(manualWindow = Duration.ofMinutes(200)))
        assertEquals(report(sleeps).accuracy, manual.report(sleeps, emptyMap(), today, 7, zone, now).accuracy)
    }

    @Test
    fun `nothing logged gives no averages`() {
        val report = report(emptyList())
        assertEquals(7, report.days.size)
        assertNull(report.sleepPerDay)
        assertNull(report.napsPerDay)
        assertNull(report.napLength)
        assertNull(report.accuracy)
    }

    @Test
    fun `an exported file matches the records`() {
        val noted = sleeps[1].copy(place = Place.IN_ARMS, mood = Mood.HAPPY, notes = "a \"quote\", and\na second line", endZone = ZoneId.of("America/New_York"))
        val running = Sleep("r", at(20, "14:30"), zone)
        val rows = Csv.rows(SleepCsv.write(listOf(running, noted, sleeps[0]), now))
        assertEquals(listOf("Type", "Start", "End", "Minutes", "Start zone", "End zone", "Place", "Mood", "Notes"), rows[0])
        assertEquals(listOf("Night", "2030-06-17 22:00", "2030-06-18 06:00", "480", zone.id, zone.id, "", "", ""), rows[1])
        assertEquals(listOf("Nap", "2030-06-18 07:15", "2030-06-18 11:15", "60", zone.id, "America/New_York", "In arms", "Happy", noted.notes), rows[2])
        assertEquals(listOf("Nap", "2030-06-20 14:30", "", "", zone.id, "", "", "", ""), rows[3])
        assertEquals(4, rows.size)
    }
}
