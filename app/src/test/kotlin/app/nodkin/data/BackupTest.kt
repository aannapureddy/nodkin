package app.nodkin.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.alert.QuietHours
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedSource
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.SleepType
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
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
class BackupTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2030-05-01T17:00:00Z")
    private lateinit var db: NodkinDatabase
    private lateinit var settings: SettingsStore
    private lateinit var backups: BackupRepository
    private var changes = 0

    private val baby = Baby("Test \"T\"", LocalDate.of(2030, 1, 15), LocalDate.of(2030, 2, 20), true, LocalTime.of(7, 0), null)
    private val rows = listOf(
        SleepEntity("a", 1_000, "America/Los_Angeles", 900_123, "America/New_York", SleepType.NIGHT, Place.CAR, Mood.HAPPY, "One,\n\"two\" 😴", 5, 6),
        SleepEntity("b", 900_123, "Asia/Kolkata", 1_800_000, "Asia/Kolkata", SleepType.NAP, null, null, "", 7, 8, upForDay = true, importId = "i"),
        SleepEntity("d", 1_800_000, "America/Los_Angeles", 1_900_000, "America/Los_Angeles", SleepType.NIGHT, null, null, "", 9, 10, clockType = SleepType.NAP),
        SleepEntity("c", 2_000_000, "America/Los_Angeles", null, null, SleepType.NAP, null, null, "", 9, 10),
    )

    private val replaced = SleepEntity("old", 1, "UTC", 2, "UTC", SleepType.NAP, null, null, "was here", 3, 4)
    private val import = ImportEntity("i", 50, 1, ReplacedSleeps.write(listOf(replaced)), feedCount = 7)
    private val prediction = PredictionEntity("a", 900_123, 900_200, 5_000_000, 4_900_000, 2_000_000, 5, 81.5, true, false, 6_000, marginMinutes = 35, morning = "2030-01-20")

    private val alerts = AlertSettings(on = false, lead = Duration.ofMinutes(20), quiet = QuietHours(LocalTime.of(19, 30), LocalTime.of(5, 0)), bedtimeOn = false, bedtimeLead = Duration.ofMinutes(45))

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NodkinDatabase::class.java).build()
        settings = SettingsStore(PreferenceDataStoreFactory.create { File(folder.root, "test.preferences_pb") })
        backups = BackupRepository(db, settings, Clock.fixed(now, ZoneOffset.UTC), File(folder.root, "undo.json"), { changes++ })
    }

    @After
    fun close() = db.close()

    private suspend fun fill() {
        db.baby().put(baby.toEntity(now))
        db.sleeps().putAll(rows)
        db.imports().putAll(listOf(import))
        db.predictions().putAll(listOf(prediction))
        settings.setManualWindow(95)
        settings.setAlerts(alerts)
        settings.setClockFormat(ClockFormat.HOURS_24)
    }

    private fun good(text: String) = (backups.check(text) as BackupCheck.Good).backup

    @Test
    fun `backing up, deleting everything and restoring brings back every record`() = runTest {
        fill()
        val text = backups.export()
        backups.deleteEverything()
        assertTrue(db.sleeps().all().isEmpty())
        assertNull(db.baby().get())
        assertEquals(ClockFormat.PHONE, settings.clockFormat.first())

        backups.restore(good(text))
        assertEquals(rows, db.sleeps().all())
        assertEquals(baby, db.baby().get()?.toModel())
        assertEquals(ClockFormat.HOURS_24, settings.clockFormat.first())
        assertEquals(95, settings.manualWindow.first())
        assertEquals(alerts, settings.alerts.first())
        assertEquals(listOf(import), db.imports().all())
        assertEquals(listOf(prediction), db.predictions().all())
        assertEquals(2, changes)
    }

    @Test
    fun `a restore can be undone`() = runTest {
        fill()
        val empty = """{"app":"nodkin","format":1,"exportedAt":"2030-01-01T00:00:00Z","sleeps":[]}"""
        assertFalse(backups.canUndoRestore())
        backups.restore(good(empty))
        assertTrue(db.sleeps().all().isEmpty())
        assertTrue(backups.undoRestore())
        assertEquals(rows, db.sleeps().all())
        assertEquals(baby, db.baby().get()?.toModel())
        assertFalse(backups.canUndoRestore())
    }

    @Test
    fun `an older backup turns the bedtime alert on, 30 minutes before`() = runTest {
        settings.setAlerts(alerts)
        fun old(more: String = "") = """{"app":"nodkin","format":5,"exportedAt":"2030-01-01T00:00:00Z","sleeps":[],"alerts":{"on":false,"leadMinutes":20$more}}"""
        backups.restore(good(old()))
        assertEquals(AlertSettings(on = false, lead = Duration.ofMinutes(20), quiet = null, bedtimeOn = true, bedtimeLead = Duration.ofMinutes(30)), settings.alerts.first())
        assertTrue("no such time", backups.check(old(""","bedtimeLeadMinutes":-5""")) !is BackupCheck.Good)
    }

    @Test
    fun `restoring into an empty app leaves nothing to undo`() = runTest {
        fill()
        val text = backups.export()
        backups.deleteEverything()
        backups.restore(good(text))
        assertFalse(backups.canUndoRestore())
    }

    @Test
    fun `other files are refused`() {
        listOf("", "hello", "[]", "{}", "Type,Start,End", """{"app":"other","format":1,"exportedAt":"x","sleeps":[]}""").forEach {
            assertEquals(it, BackupCheck.NotABackup, backups.check(it))
        }
    }

    @Test
    fun `backups from a newer version are refused`() = runTest {
        val text = backups.export().replace("\"format\": 1", "\"format\": 99")
        assertEquals(BackupCheck.FromNewerVersion, backups.check(text))
    }

    @Test
    fun `damaged backups are refused`() = runTest {
        fill()
        val text = backups.export()
        fun broken(from: String, to: String) {
            assertTrue(from in text)
            assertEquals("$from to $to", BackupCheck.Damaged, backups.check(text.replace(from, to)))
        }
        broken("America/New_York", "Nowhere/Town")
        broken("\"NIGHT\"", "\"SIESTA\"")
        broken("2030-01-20", "2030-01-99")
        listOf("-30", "9000", "9000000000000000000").forEach { broken("\"marginMinutes\": 35", "\"marginMinutes\": $it") }
        broken("1970-01-01T00:15:00.123Z", "not a time")
        broken("\"id\": \"b\"", "\"id\": \"a\"")
        // Overlapping sleeps: b now ends after c starts.
        broken("1970-01-01T00:30:00Z", "1970-01-01T09:00:00Z")
    }

    @Test
    fun `backups from before imports and predictions still open`() {
        val old = """{"app":"nodkin","format":1,"exportedAt":"2030-01-01T00:00:00Z","sleeps":[{"id":"a","start":"2030-01-01T00:00:00Z",
            "startZone":"UTC","type":"NAP","created":"2030-01-01T00:00:00Z","updated":"2030-01-01T00:00:00Z"}]}"""
        val sleep = good(old).sleeps.single()
        assertEquals(false to null, sleep.upForDay to sleep.importId)
    }

    @Test
    fun `unknown extra fields are ignored`() = runTest {
        val text = backups.export().replaceFirst("{", "{\"somethingNew\": 5,")
        assertTrue(backups.check(text) is BackupCheck.Good)
    }

    private val la = ZoneId.of("America/Los_Angeles")
    private val feeds = listOf(
        Feed(
            "f1", FeedKind.BREAST, Instant.ofEpochMilli(1_000), la, Instant.ofEpochMilli(900_000),
            Duration.ofSeconds(380), Duration.ofSeconds(61), Side.RIGHT, notes = "One,\n\"two\"", source = FeedSource.TYPED,
        ),
        Feed("f2", FeedKind.BOTTLE, Instant.ofEpochMilli(500_000), la, amount = Amount(3.5, VolumeUnit.OZ), contents = Contents.BOTH),
        Feed("f3", FeedKind.BREAST, Instant.ofEpochMilli(600_000), la, source = FeedSource.IMPORTED, importId = "i"),
        FeedTimer.stillFeeding(
            FeedTimer.pause(FeedTimer.time(FeedTimer.start("f4", Side.LEFT, Instant.ofEpochMilli(2_000_000), la), Side.RIGHT, Instant.ofEpochMilli(2_300_000)), Instant.ofEpochMilli(2_400_000)),
            Instant.ofEpochMilli(2_350_000),
        ),
    )

    private suspend fun savedFeeds() = db.feeds().all().map { it.toModel() }

    @Test
    fun `feeds and their settings survive a backup, even one still running`() = runTest {
        fill()
        db.feeds().putAll(feeds.map { it.toEntity() })
        val chosen = FeedSettings(onHome = false, unit = VolumeUnit.OZ, ask = false)
        settings.setFeeds(chosen)
        val text = backups.export()
        backups.deleteEverything()
        assertEquals(emptyList<Feed>(), savedFeeds())
        assertEquals(FeedSettings(), settings.feeds.first())
        backups.restore((backups.check(text) as BackupCheck.Good).backup)
        assertEquals(feeds, savedFeeds())
        assertEquals(chosen, settings.feeds.first())
        assertEquals(rows, db.sleeps().all())
    }

    @Test
    fun `only a backup with feeds needs the newer version`() = runTest {
        fill()
        assertTrue("a bedtime label", "\"format\": 3," in backups.export())
        db.sleeps().delete("d")
        assertTrue("\"format\": 1," in backups.export())
        val labelled = rows.single { it.clockType != null }
        db.imports().putAll(listOf(import.copy(id = "second", replaced = ReplacedSleeps.write(listOf(labelled)))))
        assertTrue("a sleep an import replaced", "\"format\": 3," in backups.export())
        db.imports().delete("second")
        db.feeds().put(feeds.first().toEntity())
        assertTrue("\"format\": 2," in backups.export())
    }

    @Test
    fun `an added waking survives a restore, and older versions refuse the file`() = runTest {
        fill()
        val marked = rows[2].copy(wakingAdded = true)
        db.sleeps().put(marked)
        val text = backups.export()
        assertTrue("\"format\": 5," in text)
        backups.deleteEverything()
        backups.restore((backups.check(text) as BackupCheck.Good).backup)
        assertEquals(marked, db.sleeps().byId("d"))
    }

    @Test
    fun `a feed with only a side stays not recorded, and older versions refuse the file`() = runTest {
        val now = Instant.ofEpochMilli(9_000_000)
        val sideOnly = FeedRules.typed("s", Instant.ofEpochMilli(3_000_000), la, Duration.ZERO, Duration.ZERO, Side.RIGHT, now)
        db.feeds().put(sideOnly.toEntity())
        assertEquals(null to null, db.feeds().all().single().let { it.leftSeconds to it.rightSeconds })
        val text = backups.export()
        // Older versions read every field before the format number, and can't read null here.
        listOf("\"format\": 4,", "\"leftSeconds\": 0,", "\"rightSeconds\": 0,", "\"timeRecorded\": false").forEach { assertTrue(it, it in text) }
        backups.deleteEverything()
        backups.restore((backups.check(text) as BackupCheck.Good).backup)
        assertEquals(listOf(sideOnly), savedFeeds())
        assertEquals(null to null, db.feeds().all().single().let { it.leftSeconds to it.rightSeconds })
    }

    @Test
    fun `damaged feeds are refused`() = runTest {
        db.feeds().putAll(feeds.map { it.toEntity() })
        val good = backups.export()
        assertTrue(backups.check(good) is BackupCheck.Good)
        listOf(
            "\"id\": \"f2\"" to "\"id\": \"f1\"",
            "\"leftSeconds\": 380" to "\"leftSeconds\": -1",
            "\"amount\": 3.5" to "\"amount\": 0.0",
            "\"unit\": \"OZ\"" to "\"unit\": null",
            "\"kind\": \"BOTTLE\"" to "\"kind\": \"CUP\"",
            "\"resumed\": false" to "\"resumed\": \"maybe\"",
        ).forEach { (from, to) ->
            assertTrue(from, from in good)
            assertFalse(from, backups.check(good.replaceFirst(from, to)) is BackupCheck.Good)
        }
    }
}
