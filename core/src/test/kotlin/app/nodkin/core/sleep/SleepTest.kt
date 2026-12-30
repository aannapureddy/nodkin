package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTest {
    private val la = ZoneId.of("America/Los_Angeles")
    private val ny = ZoneId.of("America/New_York")

    private fun at(text: String, zone: ZoneId = la): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun sleep(start: Instant, end: Instant?, startZone: ZoneId = la, endZone: ZoneId? = la) =
        Sleep(id = "a", start = start, startZone = startZone, end = end, endZone = endZone)

    @Test
    fun `a nap started 10 minutes ago shows 10 minutes`() {
        val start = at("2030-05-01T10:00")
        assertEquals(Duration.ofMinutes(10), sleep(start, null).length(start.plusSeconds(600)))
    }

    @Test
    fun `shown lengths match the shown times, whatever the seconds`() {
        val s = sleep(at("2030-05-01T12:55:50"), at("2030-05-01T13:40:05"))
        assertEquals(Duration.ofMinutes(45), s.clockLength(Instant.MAX))
    }

    @Test
    fun `length is never negative if the clock moves back`() {
        val start = at("2030-05-01T10:00")
        assertEquals(Duration.ZERO, sleep(start, null).length(start.minusSeconds(60)))
    }

    @Test
    fun `length is right across midnight`() {
        val s = sleep(at("2030-05-01T22:30"), at("2030-05-02T01:15"))
        assertEquals(Duration.ofMinutes(165), s.length(Instant.MAX))
    }

    @Test
    fun `length is right when clocks go forward`() {
        // 02:00 becomes 03:00 on March 10, 2030, so 01:00 to 04:00 is two hours.
        val s = sleep(at("2030-03-10T01:00"), at("2030-03-10T04:00"))
        assertEquals(Duration.ofHours(2), s.length(Instant.MAX))
    }

    @Test
    fun `length is right when clocks go back`() {
        // 02:00 becomes 01:00 on November 3, 2030, so 00:00 to 04:00 is five hours.
        val s = sleep(at("2030-11-03T00:00"), at("2030-11-03T04:00"))
        assertEquals(Duration.ofHours(5), s.length(Instant.MAX))
    }

    @Test
    fun `length is right when the time zone changes mid-sleep`() {
        val s = sleep(at("2030-05-01T10:00", la), at("2030-05-01T15:00", ny), la, ny)
        assertEquals(Duration.ofHours(2), s.length(Instant.MAX))
    }

    @Test
    fun `sleeps starting from 20-00 to 05-59 are guessed as night`() {
        fun guess(time: String) = SleepType.guess(at("2030-05-01T$time"), la)
        assertEquals(SleepType.NAP, guess("19:59"))
        assertEquals(SleepType.NIGHT, guess("20:00"))
        assertEquals(SleepType.NIGHT, guess("05:59"))
        assertEquals(SleepType.NAP, guess("06:00"))
    }

    @Test
    fun `with a usual bedtime, night begins 30 minutes before it`() {
        fun guess(time: String, bedtime: String?) = SleepType.guess(at("2030-05-01T$time"), la, bedtime?.let(LocalTime::parse))
        val expected = mapOf(
            ("19:05" to "19:30") to SleepType.NIGHT,
            ("18:50" to "19:30") to SleepType.NAP,
            ("19:00" to "19:30") to SleepType.NIGHT,
            ("18:59" to "19:30") to SleepType.NAP,
            ("23:59" to "19:30") to SleepType.NIGHT,
            ("05:59" to "19:30") to SleepType.NIGHT,
            ("06:00" to "19:30") to SleepType.NAP,
            ("11:59" to "19:30") to SleepType.NAP,
            // Later than the usual 8 PM.
            ("20:29" to "21:00") to SleepType.NAP,
            ("20:30" to "21:00") to SleepType.NIGHT,
            // After midnight.
            ("23:44" to "00:15") to SleepType.NAP,
            ("23:45" to "00:15") to SleepType.NIGHT,
            ("00:20" to "01:00") to SleepType.NIGHT,
            // Morning chosen by mistake: naps stay naps.
            ("08:00" to "07:30") to SleepType.NAP,
            ("14:00" to "07:30") to SleepType.NAP,
            ("19:59" to null) to SleepType.NAP,
            ("20:00" to null) to SleepType.NIGHT,
        )
        assertEquals(expected, expected.mapValues { (case, _) -> guess(case.first, case.second) })
    }

    @Test
    fun `a label from bedtime keeps what the clock says, and the parent's choice replaces both`() {
        val bedtime = LocalTime.of(19, 30)
        val evening = sleep(at("2030-05-01T19:05"), null).labelled(bedtime)
        assertEquals(SleepType.NIGHT to SleepType.NAP, evening.type to evening.typeForEstimates)
        assertEquals(null, sleep(at("2030-05-01T21:00"), null).labelled(bedtime).clockType)
        val chosen = evening.chosen(SleepType.NIGHT)
        assertEquals(SleepType.NIGHT to SleepType.NIGHT, chosen.type to chosen.typeForEstimates)
        assertEquals("asked about like any night", listOf(false, true), listOf("09:04", "09:05").map { evening.isUnusuallyLong(at("2030-05-02T$it")) })
        assertTrue(evening.chosen(SleepType.NAP).isUnusuallyLong(at("2030-05-01T23:05")))
    }

    @Test
    fun `asks about naps after 4 hours and nights after 14`() {
        val nap = sleep(at("2030-05-01T10:00"), null)
        assertFalse(nap.isUnusuallyLong(at("2030-05-01T13:59")))
        assertTrue(nap.isUnusuallyLong(at("2030-05-01T14:00")))
        assertFalse(nap.copy(end = at("2030-05-01T15:00")).isUnusuallyLong(at("2030-05-01T16:00")))

        val night = sleep(at("2030-05-01T20:00"), null)
        assertFalse(night.isUnusuallyLong(at("2030-05-02T09:59")))
        assertTrue(night.isUnusuallyLong(at("2030-05-02T10:00")))
    }

    @Test
    fun `asks after 14 hours about any sleep begun from 8 PM to 5 59 AM, whatever its label`() {
        val bedtime = LocalTime.of(21, 0)
        val evening = sleep(at("2030-05-01T20:10"), null).labelled(bedtime)
        assertEquals("more than 30 minutes before bedtime", SleepType.NAP, evening.type)
        assertFalse(evening.isUnusuallyLong(at("2030-05-02T00:10")))
        assertEquals(listOf(false, true), listOf("10:09", "10:10").map { evening.isUnusuallyLong(at("2030-05-02T$it")) })
        val nap = sleep(at("2030-05-01T13:00"), null).labelled(bedtime)
        assertEquals(listOf(false, true), listOf("16:59", "17:00").map { nap.isUnusuallyLong(at("2030-05-01T$it")) })

        fun hours(time: String, type: SleepType) = sleep(at("2030-05-01T$time"), null).chosen(type).askAfter.toHours()
        assertEquals(listOf(4L, 14L, 14L, 14L, 4L), listOf("19:59", "20:00", "03:00", "05:59", "06:00").map { hours(it, SleepType.NAP) })
        // 1 PM where the baby fell asleep, whatever the time is elsewhere.
        val away = ZoneId.of("Asia/Tokyo")
        assertEquals(4L, Sleep("away", LocalDateTime.parse("2030-05-01T13:00").atZone(away).toInstant(), away).askAfter.toHours())
        assertEquals(14L, Sleep("away", LocalDateTime.parse("2030-05-01T21:00").atZone(away).toInstant(), away).askAfter.toHours())
        assertEquals("labeled night at any hour", listOf(14L, 14L, 14L), listOf("13:00", "18:30", "20:00").map { hours(it, SleepType.NIGHT) })
    }

    @Test
    fun `a sleep across midnight is split for display and stays one record`() {
        val s = sleep(at("2030-05-01T22:30"), at("2030-05-02T01:15"))
        val first = Day(LocalDate.of(2030, 5, 1), la).parts(listOf(s), Instant.MAX).single()
        val second = Day(LocalDate.of(2030, 5, 2), la).parts(listOf(s), Instant.MAX).single()
        assertEquals(Duration.ofMinutes(90), first.length)
        assertEquals(Duration.ofMinutes(75), second.length)
        assertEquals(s, first.sleep)
        assertEquals(s, second.sleep)
        assertTrue(Day(LocalDate.of(2030, 5, 3), la).parts(listOf(s), Instant.MAX).isEmpty())
    }

    @Test
    fun `age is shown in days, then weeks, then months`() {
        val birth = LocalDate.of(2030, 1, 15)
        assertEquals(Age.NotBornYet, Age.of(birth, birth.minusDays(1)))
        assertEquals(Age.Days(13), Age.of(birth, birth.plusDays(13)))
        assertEquals(Age.Weeks(2), Age.of(birth, birth.plusDays(14)))
        assertEquals(Age.Weeks(10), Age.of(birth, birth.plusDays(76)))
        assertEquals(Age.Weeks(17), Age.of(birth, LocalDate.of(2030, 5, 14)))
        assertEquals(Age.Months(4), Age.of(birth, LocalDate.of(2030, 5, 15)))
    }
}
