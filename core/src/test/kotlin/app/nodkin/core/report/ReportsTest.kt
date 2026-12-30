package app.nodkin.core.report

import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.core.huckleberry.Csv
import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.ShownEstimate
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
import org.junit.Assert.assertTrue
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
        // Naps and nights split the same totals.
        assertEquals(listOf(0L, 0, 0, 0, 90, 120, 60), days.map { it.napTime.toMinutes() })
        assertEquals(listOf(0L, 0, 0, 120, 480, 390, 0), days.map { it.nightTime.toMinutes() })
        // The 18th and 19th are the only full days.
        assertEquals(105L to 435L, report(sleeps).napTimePerDay?.toMinutes() to report(sleeps).nightTimePerDay?.toMinutes())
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
        val shown = mapOf("n18" to ShownEstimate(at(19, "07:20"), at(19, "07:45"), Duration.ofMinutes(15)))
        val accuracy = checkNotNull(report(sleeps, shown).accuracy)
        // Errors are now 0, 15 and 40.
        assertEquals(15.0, accuracy.medianError, 0.0)
        assertEquals(2, accuracy.insideRange)
    }

    @Test
    fun `only naps in the chosen days are judged`() {
        val old = sleeps.map { it.copy(id = "old ${it.id}", start = it.start.minus(Duration.ofDays(14)), end = it.end?.minus(Duration.ofDays(14))) }
        // Old enough to have had estimates then too.
        val older = Reports(BabyFacts(today.minusMonths(4).minusDays(20)))
        fun judged(length: Int) = checkNotNull(older.report(old + sleeps, emptyMap(), today, length, zone, now).accuracy).sleeps
        assertTrue(judged(7) > 0)
        assertEquals(judged(7) * 2, judged(21))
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
        val rows = Csv.rows(RecordsCsv.write(listOf(running, noted, sleeps[0]), emptyList(), now))
        val feedColumns = listOf("Left minutes", "Right minutes", "Last side", "Amount", "Unit", "Contents")
        val none = feedColumns.map { "" }
        assertEquals(listOf("Type", "Start", "End", "Minutes", "Start zone", "End zone", "Place", "Mood", "Notes") + feedColumns, rows[0])
        assertEquals(listOf("Night", "2030-06-17 22:00", "2030-06-18 06:00", "480", zone.id, zone.id, "", "", "") + none, rows[1])
        assertEquals(listOf("Nap", "2030-06-18 07:15", "2030-06-18 11:15", "60", zone.id, "America/New_York", "In arms", "Happy", noted.notes) + none, rows[2])
        assertEquals(listOf("Nap", "2030-06-20 14:30", "", "", zone.id, "", "", "", "") + none, rows[3])
        assertEquals(4, rows.size)
    }

    @Test
    fun `an exported file has feeds in between, and leaves what isn't known empty`() {
        fun min(minutes: Long) = Duration.ofMinutes(minutes)
        val both = Feed("a", FeedKind.BREAST, at(18, "06:30"), zone, at(18, "06:50"), min(12), min(8), Side.RIGHT, notes = "sleepy")
        val unknown = Feed("b", FeedKind.BREAST, at(18, "06:55"), zone)
        val bottle = Feed("c", FeedKind.BOTTLE, at(18, "07:00"), zone, amount = Amount(3.5, VolumeUnit.OZ), contents = Contents.BREAST_MILK)
        val running = FeedTimer.start("d", Side.LEFT, at(18, "07:05"), zone)
        val rows = Csv.rows(RecordsCsv.write(sleeps.take(2), listOf(running, bottle, unknown, both), now))
        assertEquals(listOf("Night", "Breast feed", "Breast feed", "Bottle", "Breast feed", "Nap"), rows.drop(1).map { it[0] })
        assertEquals(
            listOf("Breast feed", "2030-06-18 06:30", "2030-06-18 06:50", "20", zone.id, zone.id, "", "", "sleepy", "12", "8", "Right", "", "", ""),
            rows[2],
        )
        assertEquals(listOf("", "", "", ""), rows[3].slice(listOf(2, 3, 9, 10)))
        assertEquals(listOf("", "", "", "3.5", "oz", "Breast milk"), rows[4].drop(9))
        assertEquals(listOf("", "", "", "", "", ""), rows[5].drop(9))
        val sideOnly = FeedRules.typed("e", at(18, "09:00"), zone, Duration.ZERO, Duration.ZERO, Side.RIGHT, now)
        val row = Csv.rows(RecordsCsv.write(emptyList(), listOf(sideOnly), now))[1]
        assertEquals(listOf("2030-06-18 09:00", "", "", "", "", "", "Right"), row.slice(listOf(1, 2, 3, 5, 9, 10, 11)))
    }
}
