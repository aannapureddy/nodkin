package app.nodkin.core.sleep

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The times "Add a past nap" offers. */
class PastNapTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.of(2026, 12, 7)
    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun sleep(from: String, to: String?) = Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, SleepType.guess(at(from), zone))
    private val lastNight = sleep("06T20:00", "07T06:50")
    private val tonight = sleep("07T19:50", "08T06:30").copy(type = SleepType.NIGHT)

    private fun offered(now: String, vararg sleeps: Sleep, bedtime: LocalTime? = null): Gap? {
        val all = sleeps.toList()
        val day = CalendarPages(all, zone, null, at(now)).page(monday)
        return Day.suggestNap(day.gaps(day.parts(all, at(now)), at(now)), monday, zone, bedtime)
    }

    @Test
    fun `half an hour in the middle of the longest stretch with nothing logged`() {
        // Awake 6:50 to 9:00, 10:00 to 3:00, and 4:00 to 5:30.
        assertEquals(Gap(at("07T12:15"), at("07T12:45")), offered("07T17:30", lastNight, sleep("07T09:00", "07T10:00"), sleep("07T15:00", "07T16:00")))
        assertEquals("the same day, seen later", Gap(at("07T12:15"), at("07T12:45")), offered("09T12:00", lastNight, sleep("07T09:00", "07T10:00"), sleep("07T15:00", "07T16:00"), tonight))
    }

    @Test
    fun `never at night, even if that is the longest stretch`() {
        // Nothing logged from 4 PM until the next morning, so only 4 to 8 PM counts.
        for (bedtime in listOf(null, LocalTime.of(22, 0), LocalTime.of(0, 30))) {
            assertEquals("$bedtime", Gap(at("07T17:45"), at("07T18:15")), offered("08T05:00", lastNight, sleep("07T08:30", "07T12:00"), sleep("07T14:00", "07T16:00"), bedtime = bedtime))
        }
        val up = sleep("06T20:00", "07T03:30").copy(upForDay = true)
        assertEquals("nor before 6 AM", Gap(at("07T07:30"), at("07T08:00")), offered("07T09:30", up))
    }

    @Test
    fun `a stretch under half an hour is offered whole`() {
        assertEquals(Gap(at("07T06:50"), at("07T07:02")), offered("07T07:02", lastNight))
    }

    @Test
    fun `an early bedtime of her own ends the day sooner, and the day shown stays the day offered`() {
        val day = arrayOf(
            lastNight, sleep("07T08:30", "07T10:00"), sleep("07T11:45", "07T13:15"), sleep("07T15:00", "07T16:00"), sleep("07T17:20", "07T17:55"),
            sleep("07T19:55", "08T06:40").copy(type = SleepType.NIGHT),
        )
        // 5:55 to 7:55 PM is the longest, but with a 7 PM bedtime it ends at 6:30. Then 10:00 to 11:45 AM and 1:15 to 3:00 PM are.
        assertEquals(Gap(at("07T18:40"), at("07T19:10")), offered("08T10:00", *day))
        assertEquals(Gap(at("07T10:35"), at("07T11:05")), offered("08T10:00", *day, bedtime = LocalTime.of(19, 0)))
        assertEquals("one after midnight changes nothing", Gap(at("07T18:40"), at("07T19:10")), offered("08T10:00", *day, bedtime = LocalTime.of(0, 30)))
    }

    @Test
    fun `without a daytime stretch it is the longest of the others`() {
        val sleeps = arrayOf(lastNight, sleep("07T06:55", "07T18:40"))
        assertEquals("a night with a 7 PM bedtime", Gap(at("07T19:20"), at("07T19:50")), offered("07T20:30", *sleeps, bedtime = LocalTime.of(19, 0)))
        val up = sleep("06T20:00", "07T05:30").copy(upForDay = true)
        assertEquals("up at 5:30 AM", Gap(at("07T05:30"), at("07T05:50")), offered("07T05:50", up))
    }

    @Test
    fun `nothing to offer while the baby has slept all along`() {
        assertNull(offered("07T07:30", sleep("06T20:00", null)))
        assertNull("woke less than a minute ago", offered("07T06:50", lastNight))
    }

    @Test
    fun `always inside a stretch with nothing logged on the page shown`() {
        val random = Random(1)
        repeat(3000) {
            var from = at("06T19:00").plusSeconds(random.nextLong(0, 120) * 60)
            val sleeps = mutableListOf<Sleep>()
            while (from < at("09T12:00")) {
                val to = from.plusSeconds(random.nextLong(1, if (SleepType.guess(from, zone) == SleepType.NIGHT) 600 else 120) * 60)
                sleeps += Sleep("$from", from, zone, to, zone, SleepType.guess(from, zone))
                from = to.plusSeconds(random.nextLong(0, 240) * 60)
            }
            val now = at("07T12:00").plusSeconds(random.nextLong(0, 40 * 60) * 60)
            val logged = sleeps.filter { it.start < now }.map { if (it.end!! > now) it.copy(end = null, endZone = null) else it }
            val pages = CalendarPages(logged, zone, null, now)
            val page = pages.page(pages.today.minusDays(random.nextLong(0, 2)))
            val gaps = page.gaps(page.parts(logged, now), now)
            val bedtime = listOf(null, LocalTime.of(18, 0), LocalTime.of(19, 0), LocalTime.of(22, 0), LocalTime.of(0, 30)).random(random)
            val offer = Day.suggestNap(gaps, page.date, zone, bedtime)
            assertEquals(gaps.isEmpty(), offer == null)
            if (offer != null) assertTrue("$offer in $gaps", offer.from < offer.to && gaps.any { offer.from >= it.from && offer.to <= it.to })
        }
    }
}
