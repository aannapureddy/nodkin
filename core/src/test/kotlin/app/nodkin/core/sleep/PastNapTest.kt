package app.nodkin.core.sleep

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** The times "Add a past nap" offers. */
class PastNapTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.of(2026, 12, 7)
    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun sleep(from: String, to: String?) = Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, SleepType.guess(at(from), zone))
    private val lastNight = sleep("06T20:00", "07T06:50")
    private val tonight = sleep("07T19:50", "08T06:30").copy(type = SleepType.NIGHT)

    private fun offered(now: String, vararg sleeps: Sleep, bedtime: LocalTime? = null): Gap {
        val all = sleeps.toList()
        val day = CalendarPages(all, zone, null, at(now)).page(monday)
        return Day.suggestNap(day.gaps(day.parts(all, at(now)), at(now)), monday, zone, bedtime, at(now))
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
        assertEquals(Gap(at("07T17:45"), at("07T18:15")), offered("08T05:00", lastNight, sleep("07T08:30", "07T12:00"), sleep("07T14:00", "07T16:00")))
    }

    @Test
    fun `a stretch under half an hour is offered whole`() {
        assertEquals(Gap(at("07T06:50"), at("07T07:02")), offered("07T07:02", lastNight))
    }

    @Test
    fun `not where her own bedtime makes it a night`() {
        // Asleep all day until 6:40 PM. With a 7 PM bedtime, a sleep from 6:30 PM on is a night.
        val sleeps = arrayOf(lastNight, sleep("07T06:55", "07T18:40"))
        assertEquals(Gap(at("07T19:05"), at("07T19:35")), offered("07T20:30", *sleeps))
        assertEquals(Gap(at("07T20:00"), at("07T20:30")), offered("07T20:30", *sleeps, bedtime = LocalTime.of(19, 0)))
    }

    @Test
    fun `with nothing to go by, the last half hour`() {
        assertEquals(Gap(at("07T04:30"), at("07T05:00")), Day.suggestNap(emptyList(), monday, zone, null, at("07T05:00").plusSeconds(20)))
    }
}
