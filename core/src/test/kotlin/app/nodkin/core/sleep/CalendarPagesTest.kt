package app.nodkin.core.sleep

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Invented sleeps around Monday, December 7, 2026. */
class CalendarPagesTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.of(2026, 12, 7)
    private val tuesday = monday.plusDays(1)

    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun night(from: String, to: String?, up: Boolean = false) =
        Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, SleepType.NIGHT, upForDay = up)

    private fun nap(from: String, to: String?) = night(from, to).copy(type = SleepType.NAP)
    private fun pages(vararg sleeps: Sleep, now: String = "20T12:00", usualWake: String? = null) =
        CalendarPages(sleeps.toList(), zone, usualWake?.let(LocalTime::parse), at(now))

    @Test
    fun `the page starts at the last full hour at least 30 minutes before the wake-up`() {
        listOf("06:50" to "06:00", "06:20" to "05:00", "06:30" to "06:00", "06:29" to "05:00", "08:10" to "07:00").forEach { (woke, starts) ->
            assertEquals("woke at $woke", at("07T$starts"), pages(night("06T20:00", "07T$woke")).page(monday).start)
        }
    }

    @Test
    fun `up for the day starts the page earlier than 6`() {
        val page = pages(night("06T20:00", "07T05:20", up = true), night("07T05:50", "07T06:40")).page(monday)
        assertEquals(at("07T04:00") to at("07T05:20"), page.start to page.woke)
    }

    @Test
    fun `a waking before 6 without the tap is not the morning`() {
        val page = pages(night("06T20:00", "07T05:20"), night("07T05:40", "07T06:50")).page(monday)
        assertEquals(at("07T06:50"), page.woke)
    }

    @Test
    fun `an evening waking is never the morning`() {
        val evening = night("07T19:00", "07T21:00", up = true)
        assertNull(pages(evening).wakeUp(monday))
        assertEquals(at("07T06:50"), pages(night("06T20:00", "07T06:50"), evening).wakeUp(monday))
    }

    @Test
    fun `without a wake-up the page uses the usual time, or 6 AM`() {
        assertEquals(at("07T06:00"), pages(usualWake = "07:00").page(monday).start)
        assertEquals(at("07T07:00"), pages(usualWake = "08:15").page(monday).start)
        assertEquals(at("07T06:00"), pages().page(monday).start)
        assertNull(pages(usualWake = "07:00").page(monday).woke)
    }

    @Test
    fun `the night is one piece at the bottom of the day it began`() {
        val night = night("07T20:30", "08T06:40")
        val page = pages(night("06T20:00", "07T06:50"), night).page(monday)
        assertEquals(at("07T06:00") to at("08T06:00"), page.start to page.end)
        val shown = page.parts(listOf(night), at("20T12:00")).single()
        assertEquals(at("07T20:30") to page.end, shown.from to shown.to)
        assertEquals(at("08T00:00"), page.midnight)
    }

    @Test
    fun `today after midnight is still yesterday's page until the morning`() {
        val slept = arrayOf(night("06T20:00", "07T06:50"), night("07T20:30", null))
        assertEquals(monday, pages(*slept, now = "08T02:05").today)
        assertEquals(monday, pages(*slept, now = "08T05:59").today)
        assertEquals(tuesday, pages(*slept, now = "08T06:00").today)
        assertEquals(tuesday, pages(night("07T20:30", "08T05:20", up = true), now = "08T05:21").today)
    }

    @Test
    fun `today always holds the present and past pages meet exactly`() {
        for (woke in listOf("04:10", "05:20", "06:50", "09:40")) {
            for (usual in listOf(null, "05:15", "08:00")) {
                val sleeps = arrayOf(night("06T20:00", "07T$woke", up = true), night("07T20:30", null))
                for (quarter in 0L until 24 * 4) {
                    val now = at("08T00:00").plus(Duration.ofMinutes(15 * quarter))
                    val pages = CalendarPages(sleeps.toList(), zone, usual?.let(LocalTime::parse), now)
                    val page = pages.page(pages.today)
                    val case = "woke $woke, usual $usual, now $now"
                    assertEquals(case, true, now >= page.start && now < page.end)
                    assertEquals(case, page.start, pages.page(pages.today.minusDays(1)).end)
                }
            }
        }
    }

    @Test
    fun `today lasts 24 hours when no later wake-up is known`() {
        val late = pages(night("06T21:00", "07T08:30"), now = "07T12:00")
        assertEquals(at("07T08:00") to at("08T08:00"), late.page(monday).let { it.start to it.end })
    }

    @Test
    fun `each sleep counts on one page, and the end of the night on the page before`() {
        // The second half of the night starts after Tuesday's page does.
        val sleeps = listOf(
            night("06T20:00", "07T06:50"), nap("07T09:00", "07T10:00"),
            night("07T20:30", "08T05:10"), night("08T05:25", "08T06:20"), nap("08T08:00", "08T09:00"),
        )
        val pages = CalendarPages(sleeps, zone, null, at("20T12:00"))
        assertEquals(at("08T05:00"), pages.page(tuesday).start)
        assertEquals(sleeps.subList(1, 4), pages.page(monday).counted(sleeps))
        assertEquals(sleeps.subList(4, 5), pages.page(tuesday).counted(sleeps))
        assertEquals(sleeps, (-1L..1L).flatMap { pages.page(monday.plusDays(it)).counted(sleeps) })
    }

    @Test
    fun `the week lines up on the earliest start`() {
        val pages = pages(night("06T20:00", "07T05:20", up = true), night("07T20:30", "08T07:45"))
        val week = pages.week(tuesday)
        assertEquals((2..8).map { LocalDate.of(2026, 12, it) }, week.map { it.date })
        week.forEach { assertEquals(LocalTime.of(4, 0), it.start.atZone(zone).toLocalTime()) }
        week.zipWithNext { a, b -> assertEquals(a.end, b.start) }
        // Counting still follows each day's own wake-up.
        assertEquals(at("08T07:45"), week.last().woke)
    }

    @Test
    fun `a gap after midnight offers the real date`() {
        val page = pages(night("06T20:00", "07T06:50"), night("07T20:30", "08T01:00"), night("08T03:00", "08T06:40")).page(monday)
        val sleeps = listOf(night("07T20:30", "08T01:00"), night("08T03:00", "08T06:40"))
        val gap = page.gaps(page.parts(sleeps, at("20T12:00")), at("20T12:00")).last()
        assertEquals(Gap(at("08T01:30"), at("08T02:00")), Day.suggest(gap, at("08T01:32")))
    }

    @Test
    fun `the clocks changing does not move the start`() {
        // Clocks go forward on March 14, 2027 in Los Angeles.
        val pages = CalendarPages(emptyList(), zone, null, Instant.parse("2027-03-20T12:00:00Z"))
        val before = pages.page(LocalDate.of(2027, 3, 13))
        assertEquals(Duration.ofHours(23), Duration.between(before.start, before.end))
        assertEquals(before.end, pages.page(LocalDate.of(2027, 3, 14)).start)
    }
}
