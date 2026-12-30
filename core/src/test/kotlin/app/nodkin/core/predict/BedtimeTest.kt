package app.nodkin.core.predict

import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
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

/** Invented nights before Thursday, December 10, 2026, with bedtimes of 9:30, 10:00 and 10:10 PM. The wake window is 80 minutes. */
class BedtimeTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val baby = BabyFacts(LocalDate.of(2026, 9, 1))
    private val config = PredictionConfig(manualWindow = Duration.ofMinutes(80))
    private val today = LocalDate.of(2026, 12, 10)

    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun sleep(from: String, to: String?, type: SleepType = SleepType.guess(at(from), zone, null)) =
        Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, type)

    private val nights = listOf(sleep("07T21:30", "08T06:30"), sleep("08T22:00", "09T06:30"), sleep("09T22:10", "10T06:30"))
    private fun outlook(vararg sleeps: Sleep, of: BabyFacts = baby) = Predictor(of, config).outlook(nights + sleeps)
    private fun bedtime(vararg sleeps: Sleep, of: BabyFacts = baby) = Predictor(of, config).bedtime(nights + sleeps)?.at
    private fun napUntil(time: String) = at("10T$time").let { Sleep("nap $time", it.minusSeconds(2700), zone, it, zone, SleepType.guess(it.minusSeconds(2700), zone, null)) }

    @Test
    fun `usual bedtime is the median of recent nights`() {
        assertEquals(LocalTime.of(22, 0), Evenings(nights).usual(today))
        val late = listOf(sleep("07T23:40", "08T06:30"), sleep("09T00:10", "09T06:30"), sleep("09T23:50", "10T06:30"))
        assertEquals("after midnight is later", LocalTime.of(23, 50), Evenings(late).usual(today))
        assertEquals("halfway between the middle two", LocalTime.of(22, 5), Evenings(nights + sleep("06T23:00", "07T06:30")).usual(today))
        assertEquals("only 14 days", LocalTime.of(22, 0), Evenings(nights).usual(today.plusDays(11)))
        assertNull(Evenings(nights).usual(today.plusDays(12)))
        assertNull("tonight doesn't count yet", Evenings(nights).usual(today.minusDays(1)))
    }

    @Test
    fun `with 2 nights there is no estimate`() {
        val two = nights.drop(1)
        assertNull(Evenings(two).usual(today))
        assertNull(Predictor(baby, config).bedtime(two + napUntil("20:40")))
        assertTrue(Predictor(baby, config).outlook(two + napUntil("20:40")) is Outlook.NightWaking)
    }

    @Test
    fun `sleeps less than 20 minutes apart are one bedtime`() {
        fun bedtimeOf(vararg sleeps: Sleep) = Evenings(sleeps.toList() + nights.drop(1)).usual(today)
        // The other two are 10:00 and 10:10 PM, so only the median's lower half can move.
        assertEquals(LocalTime.of(22, 0), bedtimeOf(sleep("07T21:00", "07T21:20"), sleep("07T21:35", "08T01:00")))
        fun alone(vararg sleeps: Sleep) = (0L..2L).flatMap { day -> sleeps.map { it.copy(id = "$day ${it.id}", start = it.start.plusSeconds(day * 86_400), end = it.end!!.plusSeconds(day * 86_400)) } }.let { Evenings(it).usual(today) }
        assertEquals(LocalTime.of(21, 0), alone(sleep("07T21:00", "07T21:20"), sleep("07T21:35", "08T01:00")))
        assertEquals("20 minutes apart", LocalTime.of(21, 40), alone(sleep("07T21:00", "07T21:20"), sleep("07T21:40", "08T01:00")))
        assertEquals("a short evening nap isn't bedtime", LocalTime.of(22, 0), alone(sleep("07T18:00", "07T18:50"), sleep("07T22:00", "08T06:30")))
        assertEquals("the gap isn't sleep", LocalTime.of(23, 0), alone(sleep("07T19:00", "07T19:55"), sleep("07T20:10", "07T21:10"), sleep("07T23:00", "08T06:30")))
        assertEquals("5:59 PM is too early", LocalTime.of(22, 0), alone(sleep("07T17:59", "07T20:30"), sleep("07T22:00", "08T06:30")))
        assertEquals("2:59 AM is still that night", LocalTime.of(2, 59), alone(sleep("08T02:59", "08T06:30")))
        assertEquals("exactly 2 hours", LocalTime.of(20, 0), alone(sleep("07T20:00", "07T22:00")))
        assertEquals("the first of two", LocalTime.of(20, 0), alone(sleep("07T20:00", "07T22:30"), sleep("08T00:00", "08T06:30")))
        assertNull("3 AM isn't", alone(sleep("08T03:00", "08T06:30")))
    }

    @Test
    fun `the last wake-up moves it by up to 30 minutes`() {
        for ((woke, expected) in listOf("20:40" to "22:00", "20:00" to "21:30", "21:30" to "22:30", "19:20" to "21:30")) {
            val outlook = outlook(napUntil(woke)) as Outlook.Bedtime
            assertEquals("woke at $woke", at("10T$expected") to false, outlook.estimate.at to outlook.estimate.isSet)
            assertEquals(outlook.estimate.at, bedtime(napUntil(woke)))
        }
        val estimate = (outlook(napUntil("20:25")) as Outlook.Bedtime).estimate
        assertEquals(listOf("10T21:15", "10T21:45", "10T22:15").map(::at), listOf(estimate.from, estimate.at, estimate.to))
    }

    @Test
    fun `more than 90 minutes before bedtime a nap comes next`() {
        val nap = outlook(napUntil("19:00")) as Outlook.Nap
        assertEquals(at("10T20:20") to at("10T22:00"), nap.at to bedtime(napUntil("19:00")))
        assertTrue("exactly 90 minutes", outlook(napUntil("19:10")) is Outlook.Bedtime)
        assertTrue(outlook(napUntil("19:09")) is Outlook.Nap)
        assertEquals("all day", at("10T22:00"), bedtime())
    }

    @Test
    fun `a bedtime of her own always wins`() {
        val own = baby.copy(usualBedtime = LocalTime.of(20, 0))
        val outlook = outlook(napUntil("18:30"), of = own) as Outlook.Bedtime
        assertEquals(BedtimeEstimate(at("10T19:50"), isSet = true), outlook.estimate)
        val none = Predictor(own, config).bedtime(listOf(napUntil("12:00")))
        assertEquals("without any nights", BedtimeEstimate(at("10T20:00"), isSet = true), none)
        val late = baby.copy(usualBedtime = LocalTime.of(0, 30))
        assertEquals("after midnight", at("11T00:30"), bedtime(napUntil("12:00"), of = late))
    }

    @Test
    fun `while the baby naps it is the usual bedtime`() {
        assertEquals(at("10T22:00"), bedtime(sleep("10T19:30", null)))
        assertEquals(at("10T22:00"), bedtime(sleep("10T20:29", null)))
        assertNull("within 90 minutes it may be the night", bedtime(sleep("10T20:30", null)))
        assertNull(bedtime(sleep("10T22:10", null)))
        assertNull("back to sleep in the night", bedtime(sleep("10T22:10", "11T01:00"), sleep("11T01:20", null)))
        assertNull("early in the morning", bedtime(sleep("10T04:30", null)))
        assertEquals("a morning nap", at("10T22:00"), bedtime(sleep("10T08:30", null)))
    }

    @Test
    fun `a short sleep near bedtime brings the estimate back, and an hour doesn't`() {
        assertEquals(at("10T22:30"), bedtime(napUntil("20:40"), sleep("10T21:40", "10T21:55")))
        assertEquals(at("10T22:30"), bedtime(sleep("10T21:00", "10T21:59")))
        assertNull(bedtime(sleep("10T21:00", "10T22:00")))
        assertNull("from exactly 90 minutes before", bedtime(sleep("10T20:30", "10T21:30")))
        assertEquals("a minute earlier", at("10T22:30"), bedtime(sleep("10T20:29", "10T21:30")))
        assertEquals(Outlook.NightWaking(sleep("10T21:00", "10T22:00")), outlook(sleep("10T21:00", "10T22:00")))
        assertNull("the night began before a short sleep", bedtime(sleep("10T22:00", "11T01:00"), sleep("11T01:30", "11T02:10")))
        assertNull("a long night from before then", bedtime(sleep("10T20:10", "11T00:40")))
        assertEquals("a long nap from before then", at("10T22:30"), bedtime(sleep("10T20:05", "10T21:20")))
        assertEquals("past midnight", at("10T22:30"), bedtime(sleep("11T00:10", "11T00:30")))
        assertNull("a night waking after 3 AM", bedtime(sleep("11T03:10", "11T03:30")))
    }

    @Test
    fun `a night that begins early is still the night`() {
        for (type in SleepType.entries) assertTrue("$type", outlook(sleep("10T19:50", "11T01:00", type)) is Outlook.NightWaking)
        assertNull("one that counts as tonight's bedtime", bedtime(sleep("10T18:00", "10T20:00")))
        assertEquals("a minute short", at("10T21:30"), bedtime(sleep("10T18:01", "10T20:00")))
        assertNull("with a short waking", bedtime(sleep("10T19:00", "10T20:10"), sleep("10T20:25", "10T21:15")))
        assertNull("asleep again", bedtime(sleep("10T18:00", "10T20:00"), sleep("10T20:10", null)))
        val late = baby.copy(usualBedtime = LocalTime.of(1, 30))
        for (nap in listOf("17:45" to "19:50", "17:30" to "19:35")) {
            val from = at("10T${nap.second}").plusSeconds(900)
            val night = Sleep("night", from, zone, at("11T01:00"), zone, SleepType.guess(from, zone, null))
            assertTrue("straight after a nap from ${nap.first}", outlook(sleep("10T${nap.first}", "10T${nap.second}"), night) is Outlook.NightWaking)
        }
        assertTrue(outlook(sleep("10T17:00", "10T18:10"), sleep("10T18:25", "11T00:30")) is Outlook.NightWaking)
        assertTrue(outlook(sleep("10T17:30", "10T19:35"), sleep("10T19:50", "10T22:20"), of = late) is Outlook.NightWaking)
        assertTrue("from just before 6 PM", outlook(sleep("10T17:45", "11T00:30")) is Outlook.NightWaking)
        assertEquals("only what comes after 6 PM counts", at("10T21:30"), bedtime(sleep("10T17:00", "10T19:59")))
        assertTrue(outlook(sleep("10T19:50", "10T22:20"), of = late) is Outlook.NightWaking)
        val nine = baby.copy(usualBedtime = LocalTime.of(21, 0))
        assertTrue(outlook(sleep("10T19:00", "10T23:00"), of = nine) is Outlook.NightWaking)
    }

    @Test
    fun `sleep earlier in the day is never tonight, whatever its label`() {
        val again = sleep("10T07:05", "10T09:10", SleepType.NIGHT)
        assertEquals(at("10T10:30"), (outlook(again) as Outlook.Nap).at)
        assertEquals(at("10T13:20"), (outlook(again, napUntil("12:00")) as Outlook.Nap).at)
        assertEquals(at("10T16:30"), (outlook(sleep("10T13:00", "10T15:10", SleepType.NIGHT)) as Outlook.Nap).at)
        val five = baby.copy(usualBedtime = LocalTime.of(17, 0))
        assertEquals(at("10T08:40"), (outlook(sleep("10T05:10", "10T07:20"), of = five) as Outlook.Nap).at)
        val seven = nights.map { it.copy(start = it.start.minusSeconds(3 * 3600)) }
        assertEquals(at("10T10:30"), (Predictor(baby, config).outlook(seven + again) as Outlook.Nap).at)
    }

    @Test
    fun `the morning after a night that wasn't logged has a plan`() {
        // The last wake-up was at 7:30 PM, so bedtime came next, or at 5 PM, so a nap did.
        for (woke in listOf("19:30", "17:00")) {
            val sleeps = nights + napUntil(woke)
            val plan = DayPlanner(baby, config).restOfDay(sleeps, at("11T09:00")).map { it.at }
            assertEquals(woke, listOf("09:00", "11:20", "13:40", "16:00", "18:20").map { at("11T$it") }, plan)
            for (night in listOf("03:00", "05:59")) assertEquals("not that same night", emptyList<PlannedNap>(), DayPlanner(baby, config).restOfDay(sleeps, at("11T$night")))
            val late = DayPlanner(baby.copy(usualBedtime = LocalTime.of(23, 0)), config).restOfDay(sleeps, at("11T09:00"))
            assertEquals("up to the next bedtime", at("11T20:40"), late.last().at)
        }
    }

    @Test
    fun `bedtime follows the clock where the baby woke`() {
        val newYork = ZoneId.of("America/New_York")
        val onPlane = napUntil("14:00").copy(endZone = newYork)
        assertEquals("10 PM in New York", LocalDateTime.parse("2026-12-10T22:00").atZone(newYork).toInstant(), bedtime(onPlane))
        assertEquals("and nights by where they began", LocalTime.of(1, 0), Evenings(nights.map { it.copy(startZone = newYork) }).usual(today))
    }

    @Test
    fun `after a flight west an afternoon sleep isn't the night`() {
        fun there(zone: String, time: String) = LocalDateTime.parse("2026-12-10T$time").atZone(ZoneId.of(zone)).toInstant()
        fun flown(from: String, to: String, landed: ZoneId) = Sleep("plane", there("America/New_York", from), ZoneId.of("America/New_York"), there("America/New_York", to), landed, SleepType.NAP)
        // 5 to 8 PM in New York ends at 5 PM in Los Angeles.
        assertEquals(at("10T18:20"), (outlook(flown("17:00", "20:00", zone)) as Outlook.Nap).at)
        assertEquals(at("10T20:20"), (outlook(flown("18:00", "20:05", zone), sleep("10T18:30", "10T19:00")) as Outlook.Nap).at)
        assertEquals(at("10T20:00"), (outlook(flown("17:00", "20:00", ZoneId.of("America/New_York")), sleep("10T18:10", "10T18:40")) as Outlook.Nap).at)
        val chicago = ZoneId.of("America/Chicago")
        assertEquals(there("America/Chicago", "20:25"), (outlook(flown("17:50", "20:05", chicago)) as Outlook.Nap).at)
    }

    @Test
    fun `a sleep may be missing once the last wake-up is too old for an estimate`() {
        fun missing(outlook: Outlook, vararg times: String) = times.map { outlook.sleepMayBeMissing(at(it)) }
        // Bedtime at 10 PM, gone 4 hours later.
        assertEquals(listOf(false, false, true, true), missing(outlook(sleep("10T19:50", "10T20:40")), "10T20:41", "11T01:59", "11T02:00", "11T07:00"))
        // A nap estimate and a night waking stay for 12 hours.
        assertEquals(listOf(false, true), missing(outlook(sleep("10T12:00", "10T13:00")), "11T00:59", "11T01:00"))
        val waking = outlook(sleep("10T22:00", "11T02:00"))
        assertTrue(waking is Outlook.NightWaking)
        assertEquals(listOf(false, true), missing(waking, "11T13:59", "11T14:00"))
        // Adding a sleep wouldn't bring an estimate here.
        val old = BabyFacts(LocalDate.of(2025, 10, 1))
        val night = listOf(sleep("10T22:00", "11T02:00"))
        assertEquals(listOf(false), missing(Predictor(old).outlook(night), "11T14:00"))
        assertEquals("with a window of her own", listOf(true), missing(Predictor(old, config).outlook(night), "11T14:00"))
        for (none in listOf(Outlook.NothingLogged, Outlook.Asleep, Outlook.TooYoung, Outlook.NeedsManualWindow)) assertEquals(listOf(false), missing(none, "20T12:00"))
    }

    @Test
    fun `up for the day looks to the next evening`() {
        val up = sleep("09T22:10", "10T05:10").copy(upForDay = true)
        assertEquals(at("10T22:00"), Predictor(baby, config).bedtime(nights.dropLast(1) + sleep("06T22:00", "07T06:30") + up)?.at)
        val veryEarly = sleep("09T22:10", "10T02:30").copy(upForDay = true)
        assertEquals(at("10T22:00"), Predictor(baby, config).bedtime(nights.dropLast(1) + sleep("06T22:00", "07T06:30") + veryEarly)?.at)
    }

    @Test
    fun `under 2 months there is no bedtime, and without a window no time to be ready`() {
        val young = baby.copy(birthDate = LocalDate.of(2026, 10, 20))
        assertNull(bedtime(napUntil("20:40"), of = young))
        assertNull(bedtime(sleep("10T12:00", null), of = young))
        assertEquals(Outlook.TooYoung, outlook(napUntil("20:40"), of = young))
        val old = baby.copy(birthDate = LocalDate.of(2025, 9, 1))
        assertEquals(Outlook.NeedsManualWindow, Predictor(old).outlook(nights + napUntil("19:00")))
        assertTrue(Predictor(old).outlook(nights + napUntil("20:40")) is Outlook.NightWaking)
    }

    @Test
    fun `the short-nap rule counts toward being ready`() {
        val history = (1L..9L).flatMap { day -> listOf("09:00", "11:30", "14:00", "16:30").map { time ->
            val start = today.minusDays(day).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
            Sleep("$start", start, zone, start.plusSeconds(4200), zone, SleepType.NAP)
        } }
        fun ready(minutes: Long): Instant {
            val nap = Sleep("last", at("10T20:20").minusSeconds(minutes * 60), zone, at("10T20:20"), zone, SleepType.NAP)
            return (Predictor(baby).outlook(nights + history + nap) as Outlook.Bedtime).estimate.at
        }
        // 30 periods with a median of 80, and 90 for the age: 30/35 x 80 + 5/35 x 90 = 81.4, or 73.3 after a short nap.
        assertEquals(listOf("10T21:41", "10T21:33").map(::at), listOf(ready(40), ready(29)))
    }

    @Test
    fun `after a short evening sleep, with a bedtime of her own, the window is the one between naps`() {
        val own = baby.copy(usualBedtime = LocalTime.of(22, 0))
        // 150 minutes awake before the first nap, and 80 between naps.
        val history = (1L..9L).flatMap { day -> listOf("09:00", "11:30", "14:00", "16:30").map { time ->
            val start = today.minusDays(day).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
            Sleep("$start", start, zone, start.plusSeconds(4200), zone, SleepType.NAP)
        } } + (4L..9L).map { day ->
            val start = today.minusDays(day + 1).atTime(22, 0).atZone(zone).toInstant()
            Sleep("$start", start, zone, start.plusSeconds(8 * 3600 + 1800), zone, SleepType.NIGHT)
        }
        val evening = sleep("10T20:05", "10T20:40")
        assertEquals(SleepType.NIGHT, evening.type)
        val estimate = (Predictor(own).outlook(nights + history + evening) as Outlook.Bedtime).estimate
        // 27 periods between naps: 27/32 x 80 + 5/32 x 90 = 81.6 minutes.
        assertEquals(at("10T22:02"), estimate.at)
    }

    @Test
    fun `up for the day in the evening is not the night`() {
        val up = sleep("10T19:00", "10T20:40").copy(upForDay = true, type = SleepType.NIGHT)
        assertEquals(at("10T22:00"), bedtime(up))
        assertEquals(at("10T22:30"), bedtime(sleep("10T20:45", "10T22:00").copy(upForDay = true)))
    }

    @Test
    fun `the learned bedtime changes no nap estimate and no label`() {
        val history = (1L..9L).flatMap { day -> listOf("09:00", "11:30", "14:00", "16:30").map { time ->
            val start = today.minusDays(day).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
            Sleep("$start", start, zone, start.plusSeconds(4200), zone, SleepType.NAP)
        } }
        for (woke in listOf("08:00", "12:00", "15:30", "18:00")) {
            val sleeps = nights + history + napUntil(woke)
            val predictor = Predictor(baby)
            val without = predictor.after(sleeps.last(), sleeps.last().end!!, predictor.periods(sleeps))
            assertEquals(woke, without, predictor.outlook(sleeps))
        }
    }

    @Test
    fun `the day's plan ends at bedtime`() {
        val sleeps = nights + napUntil("12:00")
        val plan = DayPlanner(baby, config).restOfDay(sleeps, at("10T12:05"))
        assertEquals(listOf("13:20", "15:40", "18:00", "20:20").map { at("10T$it") }, plan.map { it.at })
        assertEquals("bedtime comes next", emptyList<PlannedNap>(), DayPlanner(baby, config).restOfDay(nights + napUntil("20:00"), at("10T20:05")))
        val older = PredictionConfig(manualWindow = Duration.ofMinutes(150))
        val own = baby.copy(usualBedtime = LocalTime.of(20, 0))
        assertEquals("nor long before it", emptyList<PlannedNap>(), DayPlanner(own, older).restOfDay(listOf(napUntil("17:00")), at("10T17:05")))
        assertEquals("overdue until bedtime is near", emptyList<PlannedNap>(), DayPlanner(baby, config).restOfDay(nights + napUntil("19:00"), at("10T20:30")))
    }

    @Test
    fun `wake-ups before bedtime aren't scored as naps`() {
        val evening = listOf(napUntil("17:00"), napUntil("20:40"), sleep("10T22:10", "11T06:30"))
        val sleeps = nights + evening
        fun scored(all: List<Sleep>, shown: Map<String, ShownEstimate>) = NapRecord(baby, config, all, shown, at("10T07:00")).scores.map { it.period.after.id }
        val shown = sleeps.associate { it.id to ShownEstimate(it.end!!.plusSeconds(4800), null, Duration.ofMinutes(15)) }
        assertEquals(listOf("nap 17:00"), scored(sleeps, shown))
        val early = nights + listOf(napUntil("17:00"), napUntil("19:30"), sleep("10T21:00", "11T06:30"))
        assertEquals("shown before the update", listOf("nap 17:00"), scored(early, early.associate { it.id to ShownEstimate(it.end!!.plusSeconds(4800), null, Duration.ofMinutes(15)) }))
        assertEquals("not enough nights to know", listOf("nap 17:00", "nap 19:30"), scored(early.drop(1), emptyMap()))
    }
}
