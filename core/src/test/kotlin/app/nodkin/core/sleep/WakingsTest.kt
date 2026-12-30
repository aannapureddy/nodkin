package app.nodkin.core.sleep

import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.DayPlanner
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

    @Test
    fun `estimates join only wakings that were added by hand`() {
        val live = listOf(night("07T20:30", "08T01:10"), night("08T01:35", "08T06:40"))
        assertEquals(live, Wakings.asLogged(live))
        val once = Wakings.split(whole, at("08T02:00"), at("08T02:20"), "a")!!
        val twice = Wakings.split(once.after, at("08T04:00"), at("08T04:10"), "b")!!
        assertEquals("two in one night", listOf(whole), Wakings.asLogged(listOf(twice.after, once.before, twice.before)))
        val mixed = Wakings.split(live[1], at("08T04:00"), at("08T04:10"), "c")!!
        assertEquals("one of each", live, Wakings.asLogged(listOf(live[0], mixed.before, mixed.after)))
        assertEquals("the first part was deleted", listOf(once.after), Wakings.asLogged(listOf(once.after)))
        val renamed = once.after.copy(type = SleepType.NAP)
        assertEquals("no longer one night", listOf(once.before, renamed), Wakings.asLogged(listOf(once.before, renamed)))
    }

    @Test
    fun `nights slept far away stay whole, each on the date it began`() {
        val cities = listOf("America/Los_Angeles", "America/Chicago", "America/New_York", "Europe/London", "Europe/Paris", "Asia/Kolkata", "Asia/Tokyo", "Pacific/Auckland", "Pacific/Honolulu")
        val broken = listOf("20:30" to "01:10", "01:35" to "04:20", "04:40" to "06:50")
        val unbroken = listOf("20:30" to "06:50")
        val late = listOf("00:30" to "06:50")
        val weeks = listOf(List(3) { broken }, listOf(broken, unbroken, broken), listOf(unbroken, broken, unbroken), listOf(broken, late, broken), List(3) { unbroken })
        for (slept in cities) for (viewed in cities) for (week in weeks) {
            val there = ZoneId.of(slept)
            val sleeps = week.flatMapIndexed { index, night ->
                val date = monday.plusDays(index.toLong())
                fun at(time: String) = date.plusDays(if (time < "12:00") 1 else 0).atTime(LocalTime.parse(time)).atZone(there).toInstant()
                night.map { (from, to) -> Sleep("$date $from", at(from), there, at(to), there, SleepType.NIGHT) }
            }
            val here = ZoneId.of(viewed)
            val pages = CalendarPages(sleeps, here, null, monday.plusDays(6).atStartOfDay(here).toInstant())
            val expected = week.mapIndexed { index, night ->
                Triple(monday.plusDays(index.toLong()), mapOf(broken to 575L, unbroken to 620L, late to 380L).getValue(night), night.size - 1)
            }
            val nights = (-2L..4L).mapNotNull { pages.page(monday.plusDays(it)).night(sleeps, now) }
            assertEquals("$slept from $viewed", expected, nights.map { Triple(it.date, it.asleep.toMinutes(), it.wakings.size) })
        }
    }

    @Test
    fun `sleeping again after up for the day belongs to the new day far away too`() {
        for (slept in listOf("Europe/Paris", "Asia/Kolkata", "Asia/Tokyo", "Pacific/Auckland")) {
            val there = ZoneId.of(slept)
            fun part(from: String, to: String, up: Boolean = false) = Sleep(
                from, LocalDateTime.parse("2026-12-$from").atZone(there).toInstant(), there,
                LocalDateTime.parse("2026-12-$to").atZone(there).toInstant(), there, SleepType.NIGHT, upForDay = up,
            )
            val sleeps = listOf(part("07T20:30", "08T05:20", up = true), part("08T05:40", "08T07:00"))
            val pages = CalendarPages(sleeps, zone, null, now)
            assertEquals(slept, listOf(530L, 80L), listOf(monday, monday.plusDays(1)).map { pages.page(it).night(sleeps, now)?.asleep?.toMinutes() })
        }
    }

    @Test
    fun `a nap in the middle of a night leaves it on one day and is no waking`() {
        val sleeps = listOf(night("07T20:30", "08T01:00"), nap("08T01:30", "08T02:00"), night("08T02:30", "08T06:40"))
        val night = checkNotNull(monday(*sleeps.toTypedArray()))
        assertEquals(520L to 0, night.asleep.toMinutes() to night.wakings.size)
    }

    @Test
    fun `the end of a night counts toward it even when its beginning isn't logged`() {
        val sleeps = listOf(night("08T05:05", "08T05:50"))
        val pages = CalendarPages(sleeps, zone, LocalTime.of(6, 0), now)
        assertEquals(listOf(45L, null), listOf(monday, monday.plusDays(1)).map { pages.page(it).night(sleeps, now)?.asleep?.toMinutes() })
    }

    @Test
    fun `sleeping again after up for the day belongs to the new day`() {
        val sleeps = listOf(night("07T20:30", "08T05:20", up = true), night("08T05:40", "08T07:00"))
        val pages = CalendarPages(sleeps, zone, null, now)
        assertEquals(listOf(530L, 80L), listOf(monday, monday.plusDays(1)).map { pages.page(it).night(sleeps, now)?.asleep?.toMinutes() })
    }

    @Test
    fun `joining keeps where the night began`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val before = night("07T20:30", "08T02:00").copy(startZone = tokyo, place = Place.CRIB, mood = Mood.CALM, createdAt = at("07T20:31"))
        val after = night("08T02:20", "08T06:40").copy(place = Place.CAR, createdAt = at("08T02:21"))
        val joined = Wakings.join(Waking(before, after))
        assertEquals(listOf(before.start, tokyo, Place.CRIB, Mood.CALM, before.createdAt), listOf(joined.start, joined.startZone, joined.place, joined.mood, joined.createdAt))
        assertEquals(listOf(after.end, zone, after.id), listOf(joined.end, joined.endZone, joined.id))
    }

    @Test
    fun `a night's last part stays with it when no wake-up was logged`() {
        val sleeps = listOf(night("06T20:30", "07T04:40"), night("07T05:05", "07T05:50"), nap("07T09:00", "07T10:00"), night("07T20:30", "08T06:10"))
        for (usual in listOf(null, LocalTime.of(6, 0), LocalTime.of(5, 30))) {
            val pages = CalendarPages(sleeps, zone, usual, now)
            val nights = listOf(monday.minusDays(1), monday).map { checkNotNull(pages.page(it).night(sleeps, now)) }
            assertEquals("usual wake-up $usual", listOf(535L to 1, 580L to 0), nights.map { it.asleep.toMinutes() to it.wakings.size })
            assertEquals(listOf(0, 1), listOf(monday.minusDays(1), monday).map { pages.page(it).counted(sleeps).count { sleep -> sleep.type == SleepType.NAP } })
        }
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
                val planned = DayPlanner(baby).restOfDay(all, nap.woke)
                assertTrue(planned.size > 1)
                return listOf(nap.woke, nap.at, nap.basis, planned, NapRecord(baby, config, all, emptyMap(), NapRecord.since(nap.woke)).marginAt(nap.woke))
            }
            val split = sleeps.flatMap { sleep ->
                if (sleep.type == SleepType.NAP) return@flatMap listOf(sleep)
                val two = sleep.start.atZone(zone).toLocalDate().plusDays(1).atTime(2, 0).atZone(zone).toInstant()
                Wakings.split(sleep, two, two.plusSeconds(1500), "new $two")!!.let { listOf(it.before, it.after) }
            }
            assertEquals(16, Wakings.among(split).size)
            assertEquals("bedtime $usual", shown(sleeps), shown(Wakings.asLogged(split)))
            val joined = split.filter { it.type == SleepType.NAP } + Wakings.among(split).map(Wakings::join)
            assertEquals(sleeps.toSet(), joined.toSet())
        }
    }

    @Test
    fun `adding wakings leaves the report's accuracy alone`() {
        val sleeps = history("20:30", null)
        val split = sleeps.flatMap { sleep ->
            if (sleep.type == SleepType.NAP) return@flatMap listOf(sleep)
            // So little sleep follows that it would count as a short nap.
            val late = sleep.end!!.minusSeconds(1800)
            Wakings.split(sleep, late, late.plusSeconds(900), "new $late")!!.let { listOf(it.before, it.after) }
        }
        fun accuracy(all: List<Sleep>) = Reports(BabyFacts(LocalDate.of(2026, 7, 1))).report(all, emptyMap(), monday, 14, zone, now).accuracy
        assertEquals(checkNotNull(accuracy(sleeps)), accuracy(split))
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
