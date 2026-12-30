package app.nodkin.core.huckleberry

import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.Evenings
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.Predictor
import app.nodkin.core.predict.WakeWindows
import app.nodkin.core.report.Reports
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Properties
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Compares a real export with values worked out by hand. Both are private and never committed.
 * If a result differs, find out why. Don't change the expected value to match.
 */
class PrivateExportTest {
    private val folder = File(System.getProperty("privateFixtures").orEmpty())
    private val expected = Properties()
    private lateinit var file: HuckleberryFile
    private lateinit var zone: ZoneId
    private lateinit var preview: ImportPreview
    private lateinit var baby: BabyFacts

    @Before
    fun load() {
        val csv = folder.resolve("huckleberry.csv")
        val values = folder.resolve("expected.properties")
        assumeTrue("Skipped: needs huckleberry.csv and expected.properties in private-fixtures/", csv.exists() && values.exists())
        values.reader().use(expected::load)
        zone = ZoneId.of(text("zone"))
        file = checkNotNull(HuckleberryFile.read(csv.readText()))
        preview = ImportPlanner.preview(file, zone, emptyList(), Instant.now())
        baby = BabyFacts(LocalDate.parse(text("birthDate")))
    }

    private fun text(key: String): String = checkNotNull(expected.getProperty(key)) { "No $key" }
    private fun number(key: String) = text(key).toInt()
    private fun time(key: String) = instant(text(key))
    private fun instant(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    @Test
    fun `rows are counted by type`() {
        assertEquals(number("rows.total"), file.rowCount)
        assertEquals(number("rows.Sleep"), file.sleeps.size)
        assertEquals(number("rows.Feed"), file.feeds.size)
        for (type in listOf("Diaper", "Pump")) assertEquals(number("rows.$type"), file.skipped[type])
        // Worked out when feeds were still skipped.
        assertEquals(number("import.skippedOther"), file.skipped.values.sum() + file.feeds.size)
    }

    /** The expected values come from a separate script that shares no code with the app. */
    @Test
    fun `every feed is imported with the right totals`() {
        val feeds = FeedImport.preview(file, zone, emptyList(), Instant.now())
        val (bottles, breast) = feeds.feeds.partition { it.kind == FeedKind.BOTTLE }
        assertTrue(feeds.problems.isEmpty())
        assertEquals(number("feed.breast") to number("feed.bottle"), breast.size to bottles.size)
        assertEquals(number("feed.leftMinutes"), breast.sumOf { it.left.toMinutes().toInt() })
        assertEquals(number("feed.rightMinutes"), breast.sumOf { it.right.toMinutes().toInt() })
        assertEquals(
            listOf("feed.bothSides", "feed.noSide", "feed.noAmount").map(::number),
            listOf(feeds.orderNotRecorded, feeds.noSide, feeds.noAmount),
        )
        fun total(unit: VolumeUnit) = bottles.mapNotNull { it.amount }.filter { it.unit == unit }.sumOf { it.value }
        assertEquals(text("feed.ml").toDouble(), total(VolumeUnit.ML), 0.001)
        assertEquals(text("feed.oz").toDouble(), total(VolumeUnit.OZ), 0.001)
        assertEquals(0, FeedImport.preview(file, zone, feeds.feeds, Instant.now()).feeds.size)
    }

    @Test
    fun `the right sleeps are imported`() {
        assertEquals(number("import.saved"), preview.sleeps.size)
        assertEquals(number("import.naps"), preview.naps)
        assertEquals(number("import.nights"), preview.nights)
        assertEquals(time("first.start"), preview.sleeps.first().start)
        assertEquals(time("last.end"), preview.sleeps.last().end)
    }

    @Test
    fun `the one problem is the sleep inside another`() {
        assertEquals(number("problem.count"), preview.problems.size)
        val inside = preview.problems.single() as ImportProblem.Inside
        fun span(key: String) = text(key).split("/").map(::instant)
        assertEquals(span("problem.inner"), listOf(inside.inner.start, inside.inner.end))
        assertEquals(span("problem.outer"), listOf(inside.outer.start, inside.outer.end))
        assertTrue(preview.overlaps.isEmpty())
    }

    @Test
    fun `a sleep across midnight keeps its length`() {
        val sleep = preview.sleeps.single { it.start == time("midnight.start") }
        assertEquals(time("midnight.end"), sleep.end)
        assertEquals(number("midnight.minutes").toLong(), sleep.length(Instant.now()).toMinutes())
    }

    @Test
    fun `importing again changes nothing`() {
        val again = ImportPlanner.preview(file, zone, preview.sleeps, Instant.now())
        assertTrue(again.sleeps.isEmpty() && again.clashes.isEmpty())
        assertEquals(number("import.saved"), again.duplicates)
    }

    @Test
    fun `the last waking gives the expected estimate`() {
        val nap = Predictor(baby).outlook(preview.sleeps) as Outlook.Nap
        assertEquals(time("predict.now"), nap.woke)
        assertEquals(number("predict.periods"), nap.basis.periods)
        assertEquals(text("predict.median").toDouble(), nap.basis.medianMinutes)
        assertEquals(time("predict.start"), nap.at)
        assertEquals(time("predict.alert"), nap.at.minus(Duration.ofMinutes(15)))
    }

    /** Since 0.16.0, Reports leaves out the wake-ups that bedtime followed. Together they are all of the replay. */
    @Test
    fun `Reports agrees with the replay, apart from wake-ups before bedtime`() {
        val last = time("last.end").atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(LocalDate.parse(text("replay.from")), last).toInt() + 1
        val report = Reports(baby).report(preview.sleeps, emptyMap(), last, days, zone, time("last.end"))
        val accuracy = checkNotNull(report.accuracy)
        val predictor = Predictor(baby)
        val periods = predictor.periods(preview.sleeps)
        val from = LocalDate.parse(text("replay.from")).atStartOfDay(zone).toInstant()
        val replayed = periods.filter { period ->
            val typical = WakeWindows.forMonths(baby.months(period.woke.atZone(zone).toLocalDate()))
            period.woke >= from && typical != null && predictor.counts(period, typical.longest.toLong())
        }
        assertEquals(number("replay.cases"), replayed.size)
        val evenings = Evenings(preview.sleeps)
        val (bedtimes, naps) = replayed.partition { predictor.after(it.after, it.woke, periods.filter { other -> other.woke < it.woke }, evenings) is Outlook.Bedtime }
        assertTrue(bedtimes.isNotEmpty())
        assertEquals(naps.size, accuracy.sleeps)
        val errors = naps.map { abs((predictor.after(it.after, it.woke, periods) as Outlook.Nap).window.minus(it.length).toMinutes()) }
        assertEquals(Predictor.median(errors)!!, accuracy.medianError, 0.0)
    }

    @Test
    fun `replaying past wakings gives the expected errors`() {
        val predictor = Predictor(baby)
        val periods = predictor.periods(preview.sleeps)
        val from = LocalDate.parse(text("replay.from")).atStartOfDay(zone).toInstant()
        val errors = mutableListOf<Long>()
        val ageOnly = mutableListOf<Long>()
        periods.forEachIndexed { i, period ->
            val typical = WakeWindows.forMonths(baby.months(period.woke.atZone(zone).toLocalDate()))
            if (period.woke < from || typical == null || !predictor.counts(period, typical.longest.toLong())) return@forEachIndexed
            val nap = predictor.after(period.after, period.woke, periods.take(i)) as Outlook.Nap
            errors += abs(nap.window.minus(period.length).toMinutes())
            ageOnly += abs(typical.start - period.length.toMinutes())
        }
        assertEquals(number("replay.cases"), errors.size)
        assertEquals(text("replay.median").toDouble(), Predictor.median(errors))
        assertEquals(text("replay.ageOnlyMedian").toDouble(), Predictor.median(ageOnly))
    }
}
