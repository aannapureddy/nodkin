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
    private fun monday(vararg sleeps: Sleep) = CalendarPages(sleeps.toList(), zone, null, now).page(monday).nights(sleeps.toList(), now).singleOrNull()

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
        assertTrue(fits("07T20:31", "08T02:30"))
        assertTrue("6 hours would make it two nights", !fits("07T20:31", "08T02:31"))
        assertTrue(fits("08T00:40", "08T06:39"))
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

    private val cities = listOf("America/Los_Angeles", "America/Chicago", "America/New_York", "Europe/London", "Europe/Paris", "Asia/Kolkata", "Asia/Tokyo", "Pacific/Auckland", "Pacific/Honolulu")

    /** Checks that each of [nights] is listed on its own, whole, on the page where it is drawn. */
    private fun checkEachNight(trip: String, nights: List<List<Sleep>>, here: ZoneId) {
        val sleeps = nights.flatten()
        val end = sleeps.last().end!!
        val pages = CalendarPages(sleeps, here, null, end.plusSeconds(3 * 86_400))
        val dates = (-3L..12L).map(monday::plusDays)
        val listed = dates.flatMap { pages.page(it).nights(sleeps, end) }
        assertEquals(trip, nights.map { night -> night.sumOf { it.clockLength(end).toMinutes() } to night.size - 1 }, listed.map { it.asleep.toMinutes() to it.wakings.size })
        for (night in nights) {
            val page = dates.map(pages::page).single { night.first() in it.counted(sleeps) }
            assertTrue("$trip: ${night.first().id} is drawn on ${page.date}", night.first().start >= page.start && night.first().start < page.end)
            assertTrue("$trip: all of it", page.counted(sleeps).containsAll(night))
        }
    }

    private val broken = listOf("20:30" to "01:10", "01:35" to "04:20", "04:40" to "06:50")
    private val unbroken = listOf("20:30" to "06:50")
    private val late = listOf("00:30" to "06:50")

    /** The night that began on the evening of [date] in [there]. */
    private fun nightIn(there: ZoneId, date: LocalDate, parts: List<Pair<String, String>>): List<Sleep> {
        fun at(time: String) = date.plusDays(if (time < "12:00") 1 else 0).atTime(LocalTime.parse(time)).atZone(there).toInstant()
        return parts.map { (from, to) -> Sleep("$there $date $from", at(from), there, at(to), there, SleepType.NIGHT) }
    }

    @Test
    fun `nights slept far away stay whole and are never added together`() {
        val later = listOf("21:40" to "07:30")
        val weeks = listOf(
            List(3) { broken }, List(3) { unbroken }, listOf(broken, unbroken, broken), listOf(unbroken, broken, unbroken),
            listOf(broken, late, broken), listOf(unbroken, late, unbroken), listOf(later, broken, later), listOf(unbroken, later, unbroken),
        )
        for (slept in cities) for (viewed in cities) for (week in weeks) {
            val nights = week.mapIndexed { index, parts -> nightIn(ZoneId.of(slept), monday.plusDays(index.toLong()), parts) }
            checkEachNight("$slept from $viewed", nights, ZoneId.of(viewed))
        }
    }

    @Test
    fun `wakings never move a night to another day`() {
        for (slept in cities) for (viewed in cities) {
            fun dates(parts: List<Pair<String, String>>): List<LocalDate> {
                val sleeps = List(3) { nightIn(ZoneId.of(slept), monday.plusDays(it.toLong()), parts) }.flatten()
                val pages = CalendarPages(sleeps, ZoneId.of(viewed), null, sleeps.last().end!!.plusSeconds(3 * 86_400))
                return (-3L..6L).flatMap { pages.page(monday.plusDays(it)).nights(sleeps, now) }.map { it.date }
            }
            assertEquals("$slept from $viewed", dates(unbroken), dates(broken))
        }
    }

    @Test
    fun `flying keeps the night on the plane and the first one after landing apart`() {
        for (from in cities) for (to in cities) for (viewed in listOf(from, to)) for (plane in listOf(broken, unbroken)) {
            val (left, landed) = ZoneId.of(from) to ZoneId.of(to)
            val onPlane = nightIn(left, monday.plusDays(1), plane)
            // The first evening after landing that is at least 6 hours after the plane night.
            val home = (0L..3L).map { nightIn(landed, monday.plusDays(it), broken) }.first { it.first().start >= onPlane.last().end!!.plusSeconds(6 * 3600) }
            checkEachNight("$from to $to, seen from $viewed", listOf(nightIn(left, monday, broken), onPlane, home), ZoneId.of(viewed))
        }
    }

    @Test
    fun `at home every night is listed under the evening it began`() {
        for (city in cities) {
            val there = ZoneId.of(city)
            val sleeps = listOf(broken, late, unbroken, broken).flatMapIndexed { index, parts -> nightIn(there, monday.plusDays(index.toLong()), parts) }
            val pages = CalendarPages(sleeps, there, null, sleeps.last().end!!)
            val dates = (0L..3L).map(monday::plusDays)
            assertEquals(city, dates, (-2L..5L).flatMap { pages.page(monday.plusDays(it)).nights(sleeps, now) }.map { it.date })
        }
    }

    @Test
    fun `awake for 6 hours is another night`() {
        // Asleep on the plane by Los Angeles time, then again at 7:44 PM in London, which is still morning in Los Angeles.
        val london = ZoneId.of("Europe/London")
        val onPlane = nightIn(zone, monday, listOf("20:00" to "03:20"))
        val home = nightIn(london, monday.plusDays(1), listOf("19:44" to "06:00"))
        checkEachNight("Los Angeles to London", listOf(onPlane, home), london)
        assertEquals(1, Wakings.among(listOf(night("07T20:30", "07T21:00"), night("08T02:59", "08T06:40"))).size)
        assertEquals(0, Wakings.among(listOf(night("07T20:30", "07T21:00"), night("08T03:00", "08T06:40"))).size)
    }

    @Test
    fun `a night goes on when the phone's clock changes in the middle of it`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val honolulu = ZoneId.of("Pacific/Honolulu")
        val first = nightIn(tokyo, monday.plusDays(1), listOf("20:30" to "01:10")).single()
        val second = first.copy(id = "landed", start = first.end!!.plusSeconds(1500), startZone = honolulu, end = first.end.plusSeconds(20_000), endZone = honolulu)
        assertEquals("the date is a day earlier there", listOf(8, 8), listOf(first, second).map { it.start.atZone(it.startZone).dayOfMonth })
        assertEquals(1, Wakings.among(listOf(first, second)).size)
        checkEachNight("Tokyo to Honolulu", listOf(listOf(first, second)), honolulu)
        // Landed in Paris at 12:25 PM, asleep again until 4 PM, and to bed at 8 PM.
        val paris = ZoneId.of("Europe/Paris")
        val (before, after) = nightIn(zone, monday, listOf("21:30" to "03:00", "03:25" to "07:00"))
        val home = nightIn(paris, monday.plusDays(1), listOf("20:00" to "06:30"))
        checkEachNight("Los Angeles to Paris", listOf(listOf(before, after.copy(startZone = paris, endZone = paris)), home), paris)
    }

    @Test
    fun `a bedtime after midnight isn't sleeping again after the wake-up`() {
        // Chicago nights seen from Tokyo, where the last two begin on one page, after a tap on "Up for the day" at 1 AM.
        val chicago = ZoneId.of("America/Chicago")
        val nights = listOf("22:03" to "07:30", "00:47" to "10:00", "00:00" to "07:30", "20:00" to "05:00").mapIndexed { index, parts -> nightIn(chicago, monday.plusDays(index.toLong()), listOf(parts)).map { it.copy(upForDay = index == 1) } }
        checkEachNight("Chicago from Tokyo", nights, ZoneId.of("Asia/Tokyo"))
    }

    @Test
    fun `a bedtime soon after landing isn't more of the night on the plane`() {
        // 7 AM in Los Angeles is 4 PM in Paris. Bedtime at 8 PM there is still morning in Los Angeles.
        val paris = ZoneId.of("Europe/Paris")
        val home = nightIn(paris, monday.plusDays(1), listOf("20:00" to "06:30"))
        for (parts in listOf(listOf("21:30" to "07:00"), listOf("21:30" to "03:00", "03:25" to "07:00"), listOf("21:30" to "01:00", "01:20" to "05:00", "05:30" to "07:00"))) {
            val onPlane = nightIn(zone, monday, parts)
            for (viewed in listOf(paris, zone)) checkEachNight("Los Angeles to Paris, seen from $viewed", listOf(onPlane, home), viewed)
            assertEquals("the landing is a wake-up", onPlane.last().end, morningWakeUp(onPlane + home, monday.plusDays(1), paris))
        }
    }

    @Test
    fun `a night still going on after landing counts once, where it is drawn`() {
        // Asleep since 8:30 PM in Paris, which was 11:30 AM in Los Angeles, where it is now 1:30 PM.
        val paris = ZoneId.of("Europe/Paris")
        val running = nightIn(paris, monday, listOf("20:30" to "06:30")).single().copy(end = null, endZone = null)
        val pages = CalendarPages(listOf(running), zone, null, at("07T13:30"))
        val counted = (-2L..3L).map { pages.page(monday.plusDays(it)) }.filter { it.nights(listOf(running), at("07T13:30")).isNotEmpty() }
        assertEquals(listOf(monday), counted.map { it.date })
        // After the night before, which ended at 9:30 PM here, today's page runs until 9 PM and tomorrow's would start at 6 AM.
        val two = nightIn(paris, monday.minusDays(1), listOf("20:30" to "06:30")) + running
        val both = CalendarPages(two, zone, null, at("07T13:30"))
        assertEquals(listOf(600L, 120L), (-3L..3L).flatMap { both.page(monday.plusDays(it)).nights(two, at("07T13:30")) }.map { it.asleep.toMinutes() })
        // Asleep again since 5:05 AM, after a night whose beginning wasn't logged.
        val again = night("08T05:05", null)
        val morning = CalendarPages(listOf(again), zone, LocalTime.of(6, 0), at("08T05:30"))
        assertEquals(listOf(monday), (-2L..3L).map { morning.page(monday.plusDays(it)) }.filter { it.nights(listOf(again), at("08T05:30")).isNotEmpty() }.map { it.date })
    }

    @Test
    fun `a night of 12 hours or more that begins in the late morning here counts where it is drawn`() {
        val losAngeles = List(3) { nightIn(zone, monday.plusDays(it.toLong()), listOf("19:30" to "08:10")) }
        checkEachNight("Los Angeles from Singapore", losAngeles, ZoneId.of("Asia/Singapore"))
    }

    @Test
    fun `up for the day before 6 still begins the day after a night with a waking`() {
        val sleeps = listOf(night("07T20:30", "08T01:10"), night("08T01:35", "08T05:20", up = true), night("08T20:30", "09T06:40"))
        assertEquals(at("08T05:20"), CalendarPages(sleeps, zone, null, at("09T12:00")).page(monday.plusDays(1)).woke)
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
        assertEquals(listOf(45L, null), listOf(monday, monday.plusDays(1)).map { pages.page(it).nights(sleeps, now).singleOrNull()?.asleep?.toMinutes() })
    }

    @Test
    fun `sleeping again after up for the day belongs to the new day`() {
        val sleeps = listOf(night("07T20:30", "08T05:20", up = true), night("08T05:40", "08T07:00"))
        val pages = CalendarPages(sleeps, zone, null, now)
        assertEquals(listOf(530L, 80L), listOf(monday, monday.plusDays(1)).map { pages.page(it).nights(sleeps, now).singleOrNull()?.asleep?.toMinutes() })
        val evening = sleeps + night("08T20:30", "09T06:30")
        val tuesday = CalendarPages(evening, zone, null, at("09T12:00")).page(monday.plusDays(1))
        assertEquals("added to that evening's, as before", listOf(680L), tuesday.nights(evening, now).map { it.asleep.toMinutes() })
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
            val nights = listOf(monday.minusDays(1), monday).map { checkNotNull(pages.page(it).nights(sleeps, now).singleOrNull()) }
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
