package app.nodkin.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.alert.AlertPlan
import app.nodkin.core.alert.AlertPlanner
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedSource
import app.nodkin.core.huckleberry.HuckleberryFile
import app.nodkin.core.huckleberry.ImportChoices
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.Predictor
import app.nodkin.core.sleep.Day
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PredictionAndImportTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val zone = ZoneId.of("America/Los_Angeles")
    private lateinit var now: Instant
    private lateinit var db: NodkinDatabase
    private lateinit var settings: SettingsStore
    private lateinit var predictions: PredictionRepository
    private lateinit var sleeps: SleepRepository
    private lateinit var imports: ImportRepository

    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    private fun at(time: String): Instant = LocalDateTime.parse("2030-05-01T$time").atZone(zone).toInstant()

    @Before
    fun open() {
        now = at("10:00")
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NodkinDatabase::class.java).build()
        settings = SettingsStore(PreferenceDataStoreFactory.create { File(folder.root, "test.preferences_pb") })
        predictions = PredictionRepository(db, settings, clock)
        sleeps = SleepRepository(db, clock, { zone }) { predictions.update() }
        imports = ImportRepository(db, clock) { predictions.update() }
    }

    @After
    fun close() = db.close()

    private suspend fun setUp() {
        db.baby().put(Baby("Test", LocalDate.of(2030, 2, 15)).toEntity(now))
        sleeps.save(Sleep("first", at("09:00"), zone, at("10:00"), zone))
    }

    @Test
    fun `an estimate is recorded and then compared with the next sleep`() = runTest {
        setUp()
        val made = db.predictions().all().single()
        assertEquals("first", made.sleepId)
        assertEquals(at("11:15").toEpochMilli(), made.predictedMs)
        assertEquals(made.predictedMs, made.ageOnlyMs)
        assertNull(made.actualMs)

        now = at("11:20")
        val saved = sleeps.start() as SaveResult.Saved
        assertEquals(made.copy(actualMs = now.toEpochMilli()), db.predictions().all().single())

        // Correcting the start corrects the record.
        sleeps.save(saved.sleep.copy(start = at("11:10")))
        assertEquals(at("11:10").toEpochMilli(), db.predictions().all().single().actualMs)

        sleeps.delete(saved.sleep.id)
        assertNull(db.predictions().all().single().actualMs)
        sleeps.delete("first")
        assertTrue(db.predictions().all().isEmpty())
    }

    @Test
    fun `editing the wake time replaces the estimate`() = runTest {
        setUp()
        now = at("10:30")
        sleeps.save(Sleep("first", at("09:00"), zone, at("10:20"), zone))
        assertEquals(at("11:35").toEpochMilli(), db.predictions().all().single().predictedMs)
    }

    @Test
    fun `a manual window changes the estimate and can be cleared`() = runTest {
        setUp()
        settings.setManualWindow(100)
        assertEquals(at("11:40"), (predictions.update()?.outlook as Outlook.Nap).at)
        settings.setManualWindow(null)
        assertEquals(at("11:15"), (predictions.current.first()?.outlook as Outlook.Nap).at)
    }

    private fun file(vararg rows: String) =
        checkNotNull(HuckleberryFile.read("Type,Start,End,Duration\n" + rows.joinToString("\n") { "Sleep,2030-05-01 $it" }))

    @Test
    fun `an import saves once and can be undone`() = runTest {
        setUp()
        val file = file("05:00,2030-05-01 06:00,01:00", "07:00,2030-05-01 08:00,01:00")
        assertTrue(imports.save(imports.preview(file, zone, ImportChoices()), withSleeps = true, withFeeds = true))
        assertEquals(3, db.sleeps().all().size)

        val again = imports.preview(file, zone, ImportChoices())
        assertEquals(2 to 0, again.sleeps.duplicates to again.sleeps.sleeps.size)
        assertFalse(imports.save(again, withSleeps = true, withFeeds = true))

        val import = checkNotNull(imports.latest.first())
        assertEquals(2, import.count)
        imports.undo(import.id)
        assertEquals(listOf("first"), db.sleeps().all().map { it.id })
        assertNull(imports.latest.first())
    }

    @Test
    fun `undo puts back a sleep the import replaced`() = runTest {
        setUp()
        val before = db.sleeps().all()
        val file = file("08:55,2030-05-01 09:50,00:55")
        val clash = imports.preview(file, zone, ImportChoices()).sleeps.clashes.single()
        assertTrue(imports.save(imports.preview(file, zone, ImportChoices(useFile = setOf(clash.key))), withSleeps = true, withFeeds = true))
        assertEquals(at("08:55").toEpochMilli(), db.sleeps().all().single().startMs)
        imports.undo(checkNotNull(imports.latest.first()).id)
        assertEquals(before, db.sleeps().all())
    }

    @Test
    fun `nothing is saved when sleeps changed after the preview`() = runTest {
        setUp()
        val preview = imports.preview(file("05:00,2030-05-01 06:00,01:00", "07:00,2030-05-01 08:00,01:00"), zone, ImportChoices())
        sleeps.save(Sleep("late", at("07:30"), zone, at("07:45"), zone))
        val before = db.sleeps().all()
        assertFalse(imports.save(preview, withSleeps = true, withFeeds = true))
        assertEquals(before, db.sleeps().all())
    }

    private fun mixed() = checkNotNull(
        HuckleberryFile.read(
            """
            Type,Start,End,Duration,Start Condition,Start Location,End Condition
            Sleep,2030-05-01 05:00,2030-05-01 06:00,01:00,,,
            Feed,2030-05-01 06:10,2030-05-01 06:30,00:20,00:08R,Breast,00:12L
            Feed,2030-05-01 07:00,,,Formula,Bottle,3oz
            """.trimIndent(),
        ),
    )

    private suspend fun load(withSleeps: Boolean, withFeeds: Boolean) =
        imports.save(imports.preview(mixed(), zone, ImportChoices()), withSleeps, withFeeds)

    @Test
    fun `26 - sleeps first and feeds later adds no duplicate sleeps`() = runTest {
        assertTrue(load(withSleeps = true, withFeeds = false))
        assertEquals(1 to 0, db.sleeps().all().size to db.feeds().all().size)
        now += Duration.ofMinutes(1)
        assertTrue(load(withSleeps = true, withFeeds = true))
        assertEquals(1 to 2, db.sleeps().all().size to db.feeds().all().size)
        val import = checkNotNull(imports.latest.first())
        assertEquals(0 to 2, import.count to import.feedCount)
        assertFalse("nothing new", load(withSleeps = true, withFeeds = true))
    }

    @Test
    fun `25 - undo removes only the imported feeds`() = runTest {
        val mine = Feed("mine", FeedKind.BOTTLE, at("09:00"), zone, source = FeedSource.TYPED).toEntity()
        db.feeds().put(mine)
        assertTrue(load(withSleeps = false, withFeeds = true))
        assertEquals(3 to 0, db.feeds().all().size to db.sleeps().all().size)
        imports.undo(checkNotNull(imports.latest.first()).id)
        assertEquals(listOf(mine), db.feeds().all())
    }

    @Test
    fun `no feeds are saved when feeds changed after the preview`() = runTest {
        val preview = imports.preview(mixed(), zone, ImportChoices())
        db.feeds().put(Feed("late", FeedKind.BOTTLE, at("07:01"), zone).toEntity())
        assertFalse(imports.save(preview, withSleeps = true, withFeeds = true))
        assertEquals(1 to 0, db.feeds().all().size to db.sleeps().all().size)
        assertTrue("sleeps don't depend on feeds", imports.save(preview, withSleeps = true, withFeeds = false))
    }

    @Test
    fun `an import is labelled by the saved bedtime`() = runTest {
        db.baby().put(Baby("Test", LocalDate.of(2030, 2, 15), usualBedtime = LocalTime.of(19, 30)).toEntity(now))
        val file = checkNotNull(HuckleberryFile.read("Type,Start,End,Duration\nSleep,2030-04-30 19:05,2030-04-30 23:05,04:00"))
        val imports = ImportRepository(db, clock) {}
        val sleep = imports.preview(file, zone, ImportChoices()).sleeps.sleeps.single()
        assertEquals(SleepType.NIGHT to SleepType.NAP, sleep.type to sleep.typeForEstimates)
    }

    /** Five days of naps 90 minutes after waking, each with an estimate that was off by 2, 4, 6 and so on up to 40 minutes. */
    private suspend fun fillRecord() {
        db.baby().put(Baby("Test", LocalDate.of(2030, 2, 15)).toEntity(now))
        val misses = (2L..40L step 2).iterator()
        fun day(ago: Long) = at("06:30").atZone(zone).minusDays(ago)
        (5L downTo 0L).forEach { ago ->
            var last = Sleep("night$ago", day(ago).minusHours(10).toInstant(), zone, day(ago).toInstant(), zone, SleepType.NIGHT)
            db.sleeps().put(last.toEntity())
            if (ago == 0L) return@forEach
            repeat(4) { index ->
                val woke = last.end!!
                val start = woke.plus(Duration.ofMinutes(90))
                db.predictions().put(PredictionEntity(last.id, woke.toEpochMilli(), 0, start.plus(Duration.ofMinutes(misses.next())).toEpochMilli(), null, null, 5, 90.0, false, false, null))
                last = Sleep("nap$ago-$index", start, zone, start.plus(Duration.ofMinutes(40)), zone, SleepType.NAP)
                db.sleeps().put(last.toEntity())
            }
        }
    }

    @Test
    fun `a night waking from 13 months on never promises an estimate without a wake window`() = runTest {
        val woke = LocalDate.of(2030, 5, 2).atTime(2, 0).atZone(zone).toInstant()
        db.sleeps().put(Sleep("night", woke.minus(Duration.ofHours(4)), zone, woke, zone, SleepType.NIGHT).toEntity())
        for ((born, promised) in listOf(LocalDate.of(2029, 1, 1) to false, LocalDate.of(2029, 12, 15) to true)) {
            db.baby().put(Baby("Test", born).toEntity(now))
            val outlook = checkNotNull(predictions.update()).outlook
            assertTrue(outlook is Outlook.NightWaking)
            assertEquals(promised, outlook.sleepMayBeMissing(woke.plus(Duration.ofHours(12))))
        }
    }

    @Test
    fun `the range still updates each morning when a night is labelled only after stopping it`() = runTest {
        db.baby().put(Baby("Test", LocalDate.of(2029, 12, 15)).toEntity(now))
        val ranges = mutableListOf<Long>()
        fun on(day: Long, time: String) = LocalDate.of(2030, 5, 1).plusDays(day).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
        for (day in 1L..10L) {
            // Asleep before 8 PM, so the clock calls it a nap until the parent says otherwise.
            now = on(day - 1, "19:00")
            var last = (sleeps.start() as SaveResult.Saved).sleep
            now = on(day, "06:30")
            sleeps.stop(last.id)
            predictions.update()
            now = on(day, "06:31")
            sleeps.save(checkNotNull(sleeps.byId(last.id)).chosen(SleepType.NIGHT))
            val nap = predictions.update()?.outlook as Outlook.Nap
            ranges += nap.margin.toMinutes()
            assertEquals(LocalDate.of(2030, 5, 1).plusDays(day).toString(), db.predictions().bySleep(last.id)?.morning)
            // In turn far too soon and far too late, so the estimates miss by a lot.
            repeat(4) { index ->
                now = now.plus(Duration.ofMinutes(if (index % 2 == 0) 50 else 140))
                last = (sleeps.start() as SaveResult.Saved).sleep
                now = now.plus(Duration.ofMinutes(40))
                sleeps.stop(last.id)
                assertEquals("the same all day", ranges.last(), (predictions.update()?.outlook as? Outlook.Nap)?.margin?.toMinutes() ?: ranges.last())
            }
        }
        // Five scores a day at first. From the fourth evening three bedtimes are known, so the last wake-up isn't scored: 5 + 5 + 5 + 4.
        assertEquals("19 scores after four days, 23 after five", List(5) { 15L }, ranges.take(5))
        assertTrue("$ranges", ranges.drop(5).all { it > 15 })
    }

    @Test
    fun `the range follows its record, and the estimate and alert don't move`() = runTest {
        now = at("06:40")
        fillRecord()
        val saved = db.predictions().all()
        val nap = predictions.update()?.outlook as Outlook.Nap
        assertEquals(35, nap.margin.toMinutes())
        assertEquals("Home shows the same", nap, predictions.current.first()?.outlook)

        // As it was worked out before the range could change.
        val before = Predictor(checkNotNull(db.baby().get()).toModel().facts()).outlook(db.sleeps().all().map { it.toModel() }) as Outlook.Nap
        assertEquals(before, nap.copy(margin = before.margin))
        val alert = AlertPlanner.plan(before, AlertSettings(), now, zone, false)
        assertTrue(alert is AlertPlan.At)
        assertEquals(alert, AlertPlanner.plan(nap, AlertSettings(), now, zone, false))

        // Deleting an old nap leaves 19, but today's range has been shown.
        val old = db.sleeps().all().first { it.id.startsWith("nap") && it.id.endsWith("-1") }
        val estimate = checkNotNull(db.predictions().bySleep(old.id))
        db.sleeps().delete(old.id)
        assertEquals(35, (predictions.update()?.outlook as Outlook.Nap).margin.toMinutes())
        db.sleeps().put(old)
        db.predictions().put(estimate)
        assertEquals(nap, predictions.update()?.outlook)

        // Reports judges today's nap by the 35 minutes shown, and the older ones by the 15 they had.
        val today = db.predictions().bySleep("night0")
        assertEquals(35L to before.at.toEpochMilli(), today?.marginMinutes to today?.predictedMs)
        assertEquals(saved.map { it.sleepId to it.predictedMs }, db.predictions().all().filter { it.sleepId != "night0" }.map { it.sleepId to it.predictedMs })
        now = nap.at.plus(Duration.ofMinutes(30))
        sleeps.start()
        val report = ReportRepository(db, settings, clock).watch(Day(now.atZone(zone).toLocalDate(), zone), 7).first()
        assertEquals("7 of 20, and today's", 8 to 21, report?.accuracy?.let { it.insideRange to it.sleeps })
    }
}
