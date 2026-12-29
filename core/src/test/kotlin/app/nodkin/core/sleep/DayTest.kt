package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val day = Day(LocalDate.of(2030, 5, 1), zone)

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun sleep(id: String, start: String, end: String?) =
        Sleep(id, at(start), zone, end?.let(::at), end?.let { zone })

    @Test
    fun `gaps are the stretches between sleeps, up to now`() {
        val now = at("2030-05-01T14:00")
        val parts = day.parts(
            listOf(
                sleep("night", "2030-04-30T21:00", "2030-05-01T06:00"),
                sleep("nap", "2030-05-01T08:00", "2030-05-01T09:00"),
            ),
            now,
        )
        assertEquals(
            listOf(
                Gap(at("2030-05-01T06:00"), at("2030-05-01T08:00")),
                Gap(at("2030-05-01T09:00"), now),
            ),
            day.gaps(parts, now),
        )
    }

    @Test
    fun `there is no gap after a running sleep, or in the future`() {
        val now = at("2030-05-01T14:00")
        val parts = day.parts(listOf(sleep("nap", "2030-05-01T13:00", null)), now)
        assertEquals(listOf(Gap(day.start, at("2030-05-01T13:00"))), day.gaps(parts, now))
        assertTrue(Day(LocalDate.of(2030, 5, 2), zone).gaps(emptyList(), now).isEmpty())
    }

    @Test
    fun `an empty past day is one gap`() {
        assertEquals(listOf(Gap(day.start, day.end)), day.gaps(emptyList(), at("2030-05-03T00:00")))
    }

    @Test
    fun `days are 23 and 25 hours long when clocks change`() {
        val spring = Day(LocalDate.of(2030, 3, 10), zone)
        val autumn = Day(LocalDate.of(2030, 11, 3), zone)
        assertEquals(Duration.ofHours(23), Duration.between(spring.start, spring.end))
        assertEquals(Duration.ofHours(25), Duration.between(autumn.start, autumn.end))
    }

    @Test
    fun `a tap offers half an hour from the nearest five minutes before it`() {
        val gap = Gap(at("2030-05-01T09:00"), at("2030-05-01T12:00"))
        assertEquals(
            Gap(at("2030-05-01T10:10"), at("2030-05-01T10:40")),
            Day.suggest(gap, at("2030-05-01T10:13")),
        )
    }

    @Test
    fun `an offered sleep always fits its gap`() {
        val gap = Gap(at("2030-05-01T09:02"), at("2030-05-01T10:00"))
        assertEquals(Gap(gap.from, at("2030-05-01T09:32")), Day.suggest(gap, at("2030-05-01T09:03")))
        assertEquals(Gap(at("2030-05-01T09:30"), gap.to), Day.suggest(gap, at("2030-05-01T09:58")))
        val short = Gap(at("2030-05-01T09:00"), at("2030-05-01T09:12"))
        assertEquals(short, Day.suggest(short, at("2030-05-01T09:10")))
    }
}
