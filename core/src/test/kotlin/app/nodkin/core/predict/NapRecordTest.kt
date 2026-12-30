package app.nodkin.core.predict

import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented sleeps. Every day: up at 6:30 AM, then naps an hour and a half apart, each with an estimate that was off by a chosen amount. */
class NapRecordTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val baby = BabyFacts(LocalDate.of(2030, 2, 1))
    private val config = PredictionConfig()

    private fun at(day: Int, time: String): Instant = LocalDateTime.parse("2030-06-%02dT$time".format(day)).atZone(zone).toInstant()
    private fun minutes(count: Long) = Duration.ofMinutes(count)

    private inner class Diary {
        val sleeps = mutableListOf<Sleep>()
        val shown = mutableMapOf<String, ShownEstimate>()

        fun night(day: Int, wake: String = "06:30") {
            sleeps += Sleep("n$day", at(day - 1, "20:30"), zone, at(day, wake), zone, SleepType.NIGHT)
        }

        /** A day whose estimates missed by [misses] minutes, early and late in turn. */
        fun day(day: Int, misses: List<Long>) {
            night(day)
            misses.forEachIndexed { index, miss ->
                val before = sleeps.last()
                val start = before.end!!.plus(minutes(90))
                shown[before.id] = ShownEstimate(start.plus(minutes(if (index % 2 == 0) miss else -miss)), null, config.margin)
                sleeps += Sleep("d$day-$index", start, zone, start.plus(minutes(30)), zone, SleepType.NAP)
            }
        }

        fun record(woke: Instant = sleeps.last().end!!) = NapRecord(baby, config, sleeps, shown, NapRecord.since(woke))
        fun margin(woke: Instant = sleeps.last().end!!) = record(woke).marginAt(woke).toMinutes()
    }

    private val twenty = (2L..40L step 2).toList()

    /** Four naps a day from June 10, then the night to the 15th. */
    private fun diary(misses: List<Long>) = Diary().apply {
        misses.shuffled(Random(1)).chunked(4).forEachIndexed { index, day -> day(10 + index, day) }
        night(15)
    }

    @Test
    fun `twenty misses from 2 to 40 give 35 either side`() {
        assertEquals(minutes(35), NapRecord.marginFor(twenty))
        assertEquals(35, diary(twenty).margin())
    }

    @Test
    fun `nineteen scored naps keep 15`() {
        assertEquals(minutes(15), NapRecord.marginFor(twenty.drop(1)))
        val diary = diary(twenty.drop(1))
        assertEquals(19, diary.record().scores.size)
        assertEquals(15, diary.margin())
    }

    @Test
    fun `the range is rounded up to 5 and stays between 15 and 45`() {
        fun all(miss: Long) = NapRecord.marginFor(List(20) { miss }).toMinutes()
        assertEquals(listOf(15L, 15L, 20L, 20L, 25L, 45L, 45L), listOf(0L, 15L, 16L, 20L, 21L, 45L, 90L).map(::all))
        // 80% of 21 is 16.8, so the 17th.
        assertEquals(20, NapRecord.marginFor(List(16) { 3L } + List(5) { 18L }).toMinutes())
        assertEquals(15, NapRecord.marginFor(List(17) { 3L } + List(4) { 18L }).toMinutes())
    }

    @Test
    fun `the range changes only at the morning wake-up`() {
        val diary = diary(twenty)
        val morning = diary.sleeps.removeLast().end!!
        // Four bad misses today, which count from tomorrow: the 20th of 24 is 40.
        diary.day(15, listOf(80L, 80L, 80L, 80L))
        val today = diary.sleeps.filter { it.end!! >= morning }
        assertEquals(5, today.size)
        today.forEach { assertEquals(it.id, 35, diary.margin(it.end!!)) }
        diary.night(16)
        assertEquals("the next morning", 40, diary.margin())
    }

    @Test
    fun `up for the day before 6 counts as the morning`() {
        val diary = Diary().apply { twenty.chunked(4).forEachIndexed { index, day -> day(10 + index, day) } }
        diary.sleeps += Sleep("early", at(14, "20:30"), zone, at(15, "05:20"), zone, SleepType.NIGHT, upForDay = true)
        assertEquals(35, diary.margin())
    }

    @Test
    fun `scores older than 14 days are left out`() {
        val diary = diary(twenty)
        diary.night(23)
        assertEquals(35, diary.margin())
        diary.night(25)
        assertEquals("most are too old by then", 15, diary.margin())
    }

    @Test
    fun `each daytime wake-up counts once, and short, long and night-time gaps don't`() {
        val diary = Diary()
        // Awake at 2 AM, up at 6:30, then awake 10 minutes, 90 minutes and 5 hours.
        diary.sleeps += Sleep("a", at(9, "20:30"), zone, at(10, "02:00"), zone, SleepType.NIGHT)
        diary.sleeps += Sleep("b", at(10, "02:40"), zone, at(10, "06:30"), zone, SleepType.NIGHT)
        diary.sleeps += Sleep("c", at(10, "06:40"), zone, at(10, "07:30"), zone, SleepType.NAP)
        diary.sleeps += Sleep("d", at(10, "09:00"), zone, at(10, "10:00"), zone, SleepType.NAP)
        diary.sleeps += Sleep("e", at(10, "15:00"), zone, at(10, "16:00"), zone, SleepType.NAP)
        assertEquals(listOf("c"), diary.record().scores.map { it.period.after.id })
    }

    @Test
    fun `imported naps are scored by the estimate that would have been made`() {
        val diary = diary(twenty).apply { shown.clear() }
        val record = diary.record()
        assertEquals(20, record.scores.size)
        val predictor = Predictor(baby)
        val periods = predictor.periods(diary.sleeps)
        record.scores.forEach { score ->
            val before = periods.filter { it.woke < score.period.woke }
            assertEquals((predictor.after(score.period.after, score.period.woke, before) as Outlook.Nap).at, score.napAt)
        }
    }

    @Test
    fun `later naps never change how an earlier one is judged`() {
        val diary = diary(twenty).apply { shown.clear() }
        val whole = diary.record()
        val part = NapRecord(baby, config, diary.sleeps.take(12), emptyMap(), NapRecord.since(diary.sleeps.last().end!!))
        assertEquals(part.scores.map { it.miss }, whole.scores.take(part.scores.size).map { it.miss })
        part.scores.forEach { score -> assertEquals(part.marginAt(score.period.woke), whole.marginAt(score.period.woke)) }
    }

    @Test
    fun `a nap is judged by the range that was shown`() {
        val diary = diary(twenty)
        val (id, estimate) = diary.shown.entries.first { it.key == "n14" }
        diary.shown[id] = estimate.copy(margin = minutes(35))
        val record = diary.record()
        record.scores.forEach { assertEquals(it.miss <= if (it.period.after.id == id) 35 else 15, record.inRange(it)) }
        assertTrue(record.scores.any(record::inRange) && !record.scores.all(record::inRange))
    }

    @Test
    fun `the range changes nothing else about an estimate`() {
        val diary = diary(twenty)
        val plain = Predictor(baby, config).outlook(diary.sleeps) as Outlook.Nap
        val wide = Predictor(baby, config.copy(margin = minutes(diary.margin()))).outlook(diary.sleeps) as Outlook.Nap
        assertFalse(plain.margin == wide.margin)
        assertEquals(plain, wide.copy(margin = plain.margin))
        assertEquals(plain.at, wide.at)
        val now = plain.woke.plus(minutes(10))
        assertEquals(DayPlanner(baby, config).restOfDay(diary.sleeps, now), DayPlanner(baby, config.copy(margin = wide.margin)).restOfDay(diary.sleeps, now))
        assertEquals(LocalTime.of(6, 30), plain.woke.atZone(zone).toLocalTime())
    }
}
