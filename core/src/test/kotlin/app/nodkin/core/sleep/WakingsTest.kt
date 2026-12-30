package app.nodkin.core.sleep

import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.NapRecord
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.Predictor
import app.nodkin.core.report.Reports
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented nights around Monday, December 7, 2026. */
class WakingsTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.of(2026, 12, 7)
    private val now = at("08T12:00")

    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun night(from: String, to: String?, up: Boolean = false) =
        Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, SleepType.NIGHT, upForDay = up)

    private fun nap(from: String, to: String) = night(from, to).copy(type = SleepType.NAP)
    private fun minutes(count: Long) = Duration.ofMinutes(count)
    private fun monday(vararg sleeps: Sleep) = CalendarPages(sleeps.toList(), zone, null, now).page(monday).night(sleeps.toList(), now)

    private val whole = night("07T20:30", "08T06:40")

    @Test
    fun `two gaps in one night are two wakings`() {
        val night = checkNotNull(monday(night("07T20:30", "08T01:10"), night("08T01:35", "08T04:20"), night("08T04:40", "08T06:50")))
        assertEquals(minutes(9 * 60 + 35), night.asleep)
        assertEquals(listOf(25L, 20L), night.wakings.map { it.length.toMinutes() })
        assertEquals(minutes(45), night.awake)
    }

    @Test
    fun `up for the day isn't a waking, even if the baby sleeps again`() {
        assertEquals(0, monday(night("07T20:30", "08T05:30", up = true))?.wakings?.size)
        assertEquals(0, monday(night("07T20:30", "08T05:30", up = true), night("08T06:10", "08T06:50"))?.wakings?.size)
        assertEquals(1, monday(night("07T20:30", "08T05:30"), night("08T05:50", "08T06:50"))?.wakings?.size)
    }

    @Test
    fun `only night sleeps of the same night make a waking`() {
        assertTrue(Wakings.among(listOf(night("06T20:00", "07T06:40"), night("07T20:30", "08T06:40"))).isEmpty())
        assertTrue(Wakings.among(listOf(nap("07T17:00", "07T17:40"), whole)).isEmpty())
        assertTrue(Wakings.among(listOf(whole, nap("08T08:30", "08T09:30"))).isEmpty())
        assertTrue(Wakings.among(listOf(night("07T20:30", "08T01:00"), nap("08T01:30", "08T02:00"), night("08T03:00", "08T06:40"))).isEmpty())
        assertTrue("no time between them", Wakings.among(listOf(night("07T20:30", "08T01:00"), night("08T01:00", "08T06:40"))).isEmpty())
        assertEquals(1, Wakings.among(listOf(night("08T02:20", null), night("07T20:30", "08T02:00"))).size)
    }

    @Test
    fun `a late waking stays in the night, and the day begins at the last wake-up`() {
        val sleeps = listOf(night("07T20:30", "08T06:10"), night("08T06:30", "08T07:00"))
        assertEquals(at("08T07:00"), morningWakeUp(sleeps, monday.plusDays(1), zone))
        assertEquals(1, monday(*sleeps.toTypedArray())?.wakings?.size)
    }

    @Test
    fun `adding 20 minutes splits the night and removing it brings the night back`() {
        val noted = whole.copy(notes = "New blanket", mood = Mood.HAPPY, place = Place.CRIB, upForDay = true)
        val waking = checkNotNull(Wakings.split(noted, at("08T02:00"), at("08T02:20"), "new"))
        assertEquals(listOf("New blanket", ""), listOf(waking.before.notes, waking.after.notes))
        assertEquals("the morning is the later part's", listOf(null to false, Mood.HAPPY to true), listOf(waking.before, waking.after).map { it.mood to it.upForDay })
        assertEquals(listOf("new", noted.id), listOf(waking.before.id, waking.after.id))
        val night = checkNotNull(monday(waking.before, waking.after))
        assertEquals(minutes(9 * 60 + 50) to 1, night.asleep to night.wakings.size)

        val joined = Wakings.join(waking)
        assertEquals(noted, joined)
        assertEquals(minutes(10 * 60 + 10), joined.clockLength(now))
    }

    @Test
    fun `removing keeps both notes, and an import can't take a sleep she logged`() {
        val before = night("07T20:30", "08T02:00").copy(notes = "First", importId = "import")
        val after = night("08T02:20", "08T06:40").copy(notes = "Second")
        assertEquals("First\nSecond", Wakings.join(Waking(before, after)).notes)
        assertEquals("Second", Wakings.join(Waking(before.copy(notes = " "), after)).notes)
        assertNull(Wakings.join(Waking(before, after)).importId)
        assertEquals("import", Wakings.join(Waking(before, after.copy(importId = "import"))).importId)
    }

    @Test
    fun `times must be inside the sleep, in order`() {
        fun fits(from: String, to: String) = Wakings.split(whole, at(from), at(to), "new") != null
        assertTrue(fits("07T20:31", "08T06:39"))
        listOf(
            "07T20:30" to "07T21:00", "07T20:00" to "07T21:00", "08T06:00" to "08T06:40", "08T06:00" to "08T07:00",
            "08T02:20" to "08T02:00", "08T02:00" to "08T02:00", "08T08:00" to "08T08:20",
        ).forEach { (from, to) -> assertTrue("$from to $to", !fits(from, to)) }
    }

    @Test
    fun `a waking can move only between its two sleeps`() {
        val waking = Waking(night("07T20:30", "08T02:00"), night("08T02:20", "08T06:40"))
        val moved = checkNotNull(Wakings.move(waking, at("08T01:50"), at("08T02:30")))
        assertEquals(minutes(40), moved.length)
        assertNull(Wakings.move(waking, at("07T20:30"), at("08T02:20")))
        assertNull(Wakings.move(waking, at("08T02:00"), at("08T06:40")))
        val asleepNow = Waking(waking.before, night("08T02:20", null))
        assertEquals(at("08T02:40"), Wakings.move(asleepNow, at("08T02:00"), at("08T02:40"))?.to)
    }

    @Test
    fun `a picked time is the first one after the sleep began`() {
        assertEquals(at("08T02:00"), Wakings.timeAfter(at("07T20:30"), LocalTime.of(2, 0), zone))
        assertEquals(at("07T23:00"), Wakings.timeAfter(at("07T20:30"), LocalTime.of(23, 0), zone))
        assertEquals(at("07T20:30"), Wakings.timeAfter(at("07T20:30").plusSeconds(40), LocalTime.of(20, 30), zone))
        assertEquals(at("08T20:00"), Wakings.timeAfter(at("07T20:30"), LocalTime.of(20, 0), zone))
        val offered = Wakings.suggest(whole.start, checkNotNull(whole.end))
        assertEquals(at("08T01:35") to at("08T01:55"), offered.from to offered.to)
    }

    /** Two weeks of three naps a day, with nights that begin at [bedtime]. */
    private fun history(bedtime: String, clockType: SleepType?): List<Sleep> = (1L..16L).flatMap { day ->
        fun on(date: LocalDate, time: String) = date.atTime(LocalTime.parse(time)).atZone(zone).toInstant()
        fun sleep(from: Instant, to: Instant, type: SleepType) = Sleep("$from", from, zone, to, zone, type)
        val date = LocalDate.of(2026, 11, 20).plusDays(day)
        val late = day % 4 * 10
        listOf("08:30", "11:30", "14:45").map { sleep(on(date, it).plusSeconds(late * 60), on(date, it).plusSeconds(late * 60 + 3600), SleepType.NAP) } +
            sleep(on(date, bedtime), on(date.plusDays(1), "06:40"), SleepType.NIGHT).copy(clockType = clockType)
    }

    @Test
    fun `adding and removing wakings leaves the estimate and its range alone`() {
        for (usual in listOf(null, LocalTime.of(19, 30))) {
            // A sleep labelled night by the usual bedtime counts as a nap in estimates.
            val sleeps = if (usual == null) history("20:30", null) else history("19:10", SleepType.NAP)
            val baby = BabyFacts(LocalDate.of(2026, 7, 1), usualBedtime = usual)
            fun shown(all: List<Sleep>): List<Any?> {
                val nap = Predictor(baby).outlook(all) as Outlook.Nap
                val config = PredictionConfig()
                return listOf(nap.woke, nap.at, nap.basis, NapRecord(baby, config, all, emptyMap(), NapRecord.since(nap.woke)).marginAt(nap.woke))
            }
            val split = sleeps.flatMap { sleep ->
                if (sleep.type == SleepType.NAP) return@flatMap listOf(sleep)
                val two = sleep.start.atZone(zone).toLocalDate().plusDays(1).atTime(2, 0).atZone(zone).toInstant()
                Wakings.split(sleep, two, two.plusSeconds(1500), "new $two")!!.let { listOf(it.before, it.after) }
            }
            assertEquals(16, Wakings.among(split).size)
            assertEquals("bedtime $usual", shown(sleeps), shown(split))
            val joined = split.filter { it.type == SleepType.NAP } + Wakings.among(split).map(Wakings::join)
            assertEquals(sleeps.toSet(), joined.toSet())
        }
    }

    @Test
    fun `the report counts each night whole, with its wakings`() {
        val sleeps = listOf(night("06T20:30", "07T06:40"), nap("07T09:00", "07T10:00"), night("07T20:30", "08T01:10"), night("08T01:35", "08T06:50"))
        val nights = Reports(BabyFacts(LocalDate.of(2026, 7, 1))).report(sleeps, emptyMap(), monday.plusDays(1), 7, zone, now).nights
        assertEquals(listOf(monday.minusDays(1), monday), nights.map { it.date })
        assertEquals(listOf(0 to 610L, 1 to 595L), nights.map { it.wakings.size to it.asleep.toMinutes() })
        assertEquals(minutes(25), nights.last().awake)
    }
}
