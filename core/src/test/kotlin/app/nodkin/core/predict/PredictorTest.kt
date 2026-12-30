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
import kotlin.random.Random
import org.junit.Test

class PredictorTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val today = LocalDate.of(2030, 6, 20)
    private val tenWeeks = BabyFacts(today.minusWeeks(10))
    private val sixMonths = BabyFacts(today.minusMonths(6).minusDays(10)) // Past the week when the window still changes.
    private var ids = 0

    private fun at(time: String, date: LocalDate = today): Instant = LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant()

    private fun sleep(start: Instant, end: Instant?, type: SleepType = SleepType.guess(start, zone), up: Boolean = false) =
        Sleep("s${ids++}", start, zone, end, end?.let { zone }, type, upForDay = up)

    /** One sleep today that ended at [woke] after [minutes]. */
    private fun napUntil(woke: String, minutes: Long = 60) =
        sleep(at(woke).minus(Duration.ofMinutes(minutes)), at(woke))

    /** Two naps on each of [days] earlier days, with [minutes] awake between them. */
    private fun history(days: Int, minutes: Long): List<Sleep> = (1..days).flatMap { ago ->
        val first = at("09:00", today.minusDays(ago.toLong()))
        val second = first.plus(Duration.ofMinutes(60 + minutes))
        listOf(sleep(first, first.plus(Duration.ofHours(1))), sleep(second, second.plus(Duration.ofHours(1))))
    }

    private fun nap(baby: BabyFacts, sleeps: List<Sleep>, config: PredictionConfig = PredictionConfig()) =
        Predictor(baby, config).outlook(sleeps) as Outlook.Nap

    // The worked examples in the requirements.

    @Test
    fun `10 weeks with no history, waking at 10, predicts 11-15`() {
        val nap = nap(tenWeeks, listOf(napUntil("10:00")))
        assertEquals(at("11:15"), nap.at)
        assertEquals(at("11:00"), nap.from)
        assertEquals(at("11:30"), nap.to)
        assertEquals(Basis(0, null, afterShortNap = false, manual = false), nap.basis)
    }

    @Test
    fun `6 months with no history, waking at 10, predicts 12-30`() {
        assertEquals(at("12:30"), nap(sixMonths, listOf(napUntil("10:00"))).at)
    }

    @Test
    fun `6 months with 5 periods at a median of 130 predicts 12-20`() {
        val nap = nap(sixMonths, history(5, 130) + napUntil("10:00"))
        assertEquals(at("12:20"), nap.at)
        assertEquals(Basis(5, 130.0, afterShortNap = false, manual = false), nap.basis)
        assertEquals(Duration.ofMinutes(150), nap.ageOnlyWindow)
    }

    @Test
    fun `the same case after a 25 minute nap predicts 12-06`() {
        val nap = nap(sixMonths, history(5, 130) + napUntil("10:00", minutes = 25))
        assertEquals(at("12:06"), nap.at)
        assertTrue(nap.basis.afterShortNap)
    }

    @Test
    fun `waking 20 minutes later moves the estimate 20 minutes`() {
        assertEquals(at("12:40"), nap(sixMonths, history(5, 130) + napUntil("10:20")).at)
    }

    @Test
    fun `making a 25 minute nap 45 minutes long moves the estimate 34 minutes`() {
        // The nap is no longer short, so both the wake time and the window change.
        val start = at("09:35")
        assertEquals(at("12:06"), nap(sixMonths, history(5, 130) + sleep(start, at("10:00"))).at)
        assertEquals(at("12:40"), nap(sixMonths, history(5, 130) + sleep(start, at("10:20"))).at)
    }

    // Age.

    @Test
    fun `under 2 months there is no estimate, even with a manual window`() {
        val young = BabyFacts(today.minusMonths(2).plusDays(1))
        assertEquals(Outlook.TooYoung, Predictor(young).outlook(listOf(napUntil("10:00"))))
        val manual = PredictionConfig(manualWindow = Duration.ofMinutes(60))
        assertEquals(Outlook.TooYoung, Predictor(young, manual).outlook(listOf(napUntil("10:00"))))
        assertEquals(at("11:15"), nap(BabyFacts(today.minusMonths(2)), listOf(napUntil("10:00"))).at)
    }

    @Test
    fun `early babies count from the due date`() {
        val baby = BabyFacts(today.minusMonths(3).minusDays(10), dueDate = today.minusMonths(1), bornBefore37Weeks = true)
        assertEquals(Outlook.TooYoung, Predictor(baby).outlook(listOf(napUntil("10:00"))))
        assertEquals(at("11:30"), nap(baby.copy(bornBefore37Weeks = false), listOf(napUntil("10:00"))).at)
    }

    @Test
    fun `every month from 2 to 12 has a window and 13 needs a manual one`() {
        val starts = (2..12).map { WakeWindows.forMonths(it)?.start }
        assertEquals(listOf(75, 90, 120, 120, 150, 180, 180, 180, 210, 210, 210), starts)
        val old = BabyFacts(today.minusMonths(13))
        assertEquals(Outlook.NeedsManualWindow, Predictor(old).outlook(listOf(napUntil("10:00"))))
        val manual = PredictionConfig(manualWindow = Duration.ofMinutes(300))
        assertEquals(at("15:00"), nap(old, listOf(napUntil("10:00")), manual).at)
    }

    // Which periods count.

    @Test
    fun `periods that are too short, too long, at night or too old are ignored`() {
        val fine = history(1, 130)
        val tooShort = at("09:00", today.minusDays(2)).let { listOf(sleep(it, it.plusSeconds(3600)), sleep(it.plusSeconds(3600 + 19 * 60), it.plusSeconds(3 * 3600))) }
        val tooLong = at("09:00", today.minusDays(3)).let { listOf(sleep(it, it.plusSeconds(3600)), sleep(it.plusSeconds(3600 + 271 * 60), it.plusSeconds(9 * 3600))) }
        val night = at("21:00", today.minusDays(4)).let { listOf(sleep(it, it.plusSeconds(3600)), sleep(it.plusSeconds(2 * 3600), it.plusSeconds(5 * 3600))) }
        val old = at("09:00", today.minusDays(15)).let { listOf(sleep(it, it.plusSeconds(3600)), sleep(it.plusSeconds(3600 + 7200), it.plusSeconds(5 * 3600))) }
        val nap = nap(sixMonths, old + night + tooLong + tooShort + fine + napUntil("10:00"))
        assertEquals(1, nap.basis.periods)
        assertEquals(130.0, nap.basis.medianMinutes)
    }

    @Test
    fun `the result stays between the shortest and longest windows`() {
        assertEquals(Duration.ofMinutes(180), nap(sixMonths, history(13, 260) + napUntil("10:00")).window)
        assertEquals(Duration.ofMinutes(120), nap(sixMonths, history(13, 30) + napUntil("10:00")).window)
    }

    @Test
    fun `halves round up`() {
        // One period counts for a sixth, so 78 gives (78 + 5 * 75) / 6 = 75.5, and 77 gives 75.3.
        assertEquals(Duration.ofMinutes(76), nap(tenWeeks, history(1, 78) + napUntil("10:00")).window)
        assertEquals(Duration.ofMinutes(75), nap(tenWeeks, history(1, 77) + napUntil("10:00")).window)
    }

    // Bedtime and night.

    @Test
    fun `an estimate within 90 minutes of bedtime becomes bedtime`() {
        val baby = sixMonths.copy(usualBedtime = LocalTime.of(19, 0))
        // 15:00 + 150 minutes = 17:30, exactly 90 minutes before bedtime.
        // It would be ready at 17:30, and the estimate stays within 30 minutes of 19:00.
        val nap = napUntil("15:00")
        assertEquals(Outlook.Bedtime(nap, at("15:00"), BedtimeEstimate(at("18:30"), isSet = true)), Predictor(baby).outlook(listOf(nap)))
        assertEquals(at("17:29"), nap(baby, listOf(napUntil("14:59"))).at)
        assertEquals(at("17:30"), nap(sixMonths, listOf(napUntil("15:00"))).at)
    }

    @Test
    fun `with a bedtime, only periods in the same part of the day count`() {
        val baby = sixMonths.copy(usualBedtime = LocalTime.of(20, 30))
        val day = today.minusDays(1)
        val sleeps = listOf(
            sleep(at("21:00", day.minusDays(1)), at("06:30", day), SleepType.NIGHT),
            sleep(at("08:40", day), at("09:40", day)), // 130 before the first nap
            sleep(at("12:20", day), at("13:20", day)), // 160 between naps
            sleep(at("20:20", day).minusSeconds(170 * 60), at("18:20", day)),
            sleep(at("20:40", day), at("06:30"), SleepType.NIGHT), // 140 before bedtime
        )
        assertEquals(130.0, nap(baby, sleeps).basis.medianMinutes)
        val later = nap(baby, sleeps + sleep(at("08:30"), at("09:30")))
        assertEquals(2, later.basis.periods)
        assertEquals(4 + 1, nap(sixMonths, sleeps + sleep(at("08:30"), at("09:30"))).basis.periods)
    }

    @Test
    fun `waking at night gives no estimate unless the baby is up for the day`() {
        for (time in listOf("20:00", "23:30", "05:59")) {
            assertTrue(time, Predictor(sixMonths).outlook(listOf(napUntil(time))) is Outlook.NightWaking)
        }
        assertEquals(at("08:30"), nap(sixMonths, listOf(napUntil("06:00"))).at)
        val up = sleep(at("01:00"), at("05:40"), up = true)
        assertEquals(at("08:10"), nap(sixMonths, listOf(up)).at)
    }

    @Test
    fun `there is nothing to say while asleep or with no sleeps`() {
        assertEquals(Outlook.NothingLogged, Predictor(sixMonths).outlook(emptyList()))
        assertEquals(Outlook.Asleep, Predictor(sixMonths).outlook(listOf(napUntil("10:00"), sleep(at("12:00"), null))))
    }

    @Test
    fun `a manual window replaces the arithmetic`() {
        val nap = nap(sixMonths, history(5, 130) + napUntil("10:00", 25), PredictionConfig(manualWindow = Duration.ofMinutes(100)))
        assertEquals(at("11:40"), nap.at)
        assertTrue(nap.basis.manual)
    }

    // The rest of the day.

    @Test
    fun `the rest of the day repeats the rules until night`() {
        val plan = DayPlanner(sixMonths).restOfDay(listOf(napUntil("10:00")), at("10:05"))
        assertEquals(listOf(at("12:30"), at("16:00"), at("19:30")), plan.map { it.at })
        assertTrue(plan.all { it.length == Duration.ofMinutes(60) })
    }

    @Test
    fun `planned naps use the median of recent ones and stop at bedtime`() {
        val sleeps = listOf(20L, 40, 90).mapIndexed { i, m -> at("09:00", today.minusDays(i + 1L)).let { sleep(it, it.plusSeconds(m * 60)) } } + napUntil("10:00", 40)
        val plan = DayPlanner(sixMonths.copy(usualBedtime = LocalTime.of(19, 0))).restOfDay(sleeps, at("10:05"))
        assertEquals(listOf(PlannedNap(at("12:30"), Duration.ofMinutes(40)), PlannedNap(at("15:40"), Duration.ofMinutes(40))), plan)
    }

    @Test
    fun `an overdue nap is planned from now`() {
        assertEquals(at("13:10"), DayPlanner(sixMonths).restOfDay(listOf(napUntil("10:00")), at("13:10")).first().at)
    }

    @Test
    fun `the median of nothing is nothing`() {
        assertNull(Predictor.median(emptyList()))
        assertEquals(2.5, Predictor.median(listOf(4, 1, 3, 2)))
    }

    @Test
    fun `labelling by bedtime moves no estimate, whatever the bedtime`() {
        val random = Random(7)
        var relabelled = 0
        repeat(300) {
            val bedtime = LocalTime.of(18, 0).plusMinutes(random.nextLong(300))
            val baby = BabyFacts(today.minusWeeks(random.nextLong(8, 50)), usualBedtime = bedtime)
            var time = at("06:00", today.minusDays(6))
            val plain = mutableListOf<Sleep>()
            while (time < at("20:00")) {
                val end = time.plus(Duration.ofMinutes(random.nextLong(20, 200)))
                plain += sleep(time, end)
                time = end.plus(Duration.ofMinutes(random.nextLong(10, 200)))
                val labelled = plain.map { it.labelled(bedtime) }
                relabelled += labelled.count { it.clockType != null }
                val before = Predictor(baby).outlook(plain)
                val after = Predictor(baby).outlook(labelled)
                assertEquals(before.toString().stripLabels(), after.toString().stripLabels())
                assertEquals(DayPlanner(baby).restOfDay(plain, end), DayPlanner(baby).restOfDay(labelled, end))
            }
        }
        assertTrue("some labels differ", relabelled > 1000)
    }

    @Test
    fun `a night labelled a nap by a late bedtime is still followed by a first nap`() {
        val bedtime = LocalTime.of(21, 0)
        val baby = BabyFacts(today.minusMonths(6), usualBedtime = bedtime)
        // Short periods before the first nap and long ones between naps, so mixing them up shows.
        val plain = (6 downTo 1).flatMap { ago ->
            val day = today.minusDays(ago.toLong())
            listOf(
                sleep(at("20:10", day.minusDays(1)), at("06:30", day)),
                sleep(at("08:00", day), at("09:00", day)),
                sleep(at("11:50", day), at("12:50", day)),
            )
        } + sleep(at("20:10", today.minusDays(1)), at("06:30"))
        val labelled = plain.map { it.labelled(bedtime) }
        assertEquals(SleepType.NAP to SleepType.NIGHT, labelled.last().let { it.type to it.typeForEstimates })
        val nap = nap(baby, labelled)
        assertEquals(nap(baby, plain).at, nap.at)
        assertEquals("only periods after a night", 90.0, nap.basis.medianMinutes)
    }

    private fun String.stripLabels() = replace(Regex("(type|clockType)=[A-Za-z]+"), "")
}
