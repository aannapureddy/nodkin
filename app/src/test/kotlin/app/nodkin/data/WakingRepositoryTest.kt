package app.nodkin.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.predict.Outlook
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepProblem
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.Waking
import app.nodkin.core.sleep.Wakings
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Adding, moving and removing wakings in the database, on invented nights around December 7, 2026. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WakingRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val zone = ZoneId.of("America/Los_Angeles")
    private val clock = object : Clock() {
        override fun instant() = at("08T09:00").plusNanos(123_456)
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }
    private var changes = 0
    private lateinit var db: NodkinDatabase
    private lateinit var sleeps: SleepRepository
    private lateinit var predictions: PredictionRepository

    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun sleep(from: String, to: String?, type: SleepType = SleepType.NIGHT) = Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, type)
    private val whole = sleep("07T20:30", "08T06:40")

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NodkinDatabase::class.java).build()
        predictions = PredictionRepository(db, SettingsStore(PreferenceDataStoreFactory.create { File(folder.root, "test.preferences_pb") }), clock)
        sleeps = SleepRepository(db, clock, { zone }, {
            changes++
            predictions.update()
        })
    }

    @After
    fun close() = db.close()

    private suspend fun save(sleep: Sleep) = (sleeps.save(sleep) as SaveResult.Saved).sleep
    private suspend fun stored() = db.sleeps().all().map { it.toModel() }.sortedBy { it.start }
    private suspend fun spans() = stored().map { it.start to it.end }
    private suspend fun changesFrom(action: suspend () -> Unit): Int = changes.let { before ->
        action()
        changes - before
    }

    @Test
    fun `an overlap found while adding a waking suggests a fix for the whole night`() = runTest {
        save(whole.copy(notes = "New blanket"))
        save(sleep("08T07:00", "08T07:40", SleepType.NAP))
        val before = stored()
        val edited = before.first().copy(end = at("08T07:10"))
        val refused = sleeps.addWaking(edited, at("08T02:00"), at("08T02:20")) as SaveResult.Rejected
        val fixed = checkNotNull((refused.problem as SleepProblem.Overlaps).suggestion)
        assertEquals(edited.copy(end = at("08T07:00")), fixed)
        assertEquals("nothing is saved", before, stored())

        assertTrue(sleeps.addWaking(fixed, at("08T02:00"), at("08T02:20")) is SaveResult.Saved)
        assertEquals(listOf(at("07T20:30") to at("08T02:00"), at("08T02:20") to at("08T07:00")), spans().take(2))
        assertEquals("New blanket", stored().first().notes)
    }

    @Test
    fun `every change refreshes the estimate, and a refused one doesn't`() = runTest {
        val saved = save(whole)
        assertEquals(1, changesFrom { sleeps.addWaking(saved, at("08T02:00"), at("08T02:20")) })
        val (first, second) = stored()
        assertEquals(1, changesFrom { assertEquals(MoveResult.MOVED, sleeps.moveWaking(Waking(first, second), at("08T02:10"), at("08T02:40"))) })
        val moved = stored().let { Waking(it[0], it[1]) }
        assertEquals(0, changesFrom { assertEquals(MoveResult.OUTSIDE, sleeps.moveWaking(moved, at("08T02:10"), at("08T07:00"))) })
        assertEquals("shown before the last change", 0, changesFrom { assertEquals(MoveResult.NIGHT_CHANGED, sleeps.moveWaking(Waking(first, second), at("08T02:00"), at("08T02:30"))) })
        assertEquals(0, changesFrom { assertNull(sleeps.removeWaking(Waking(first, second))) })
        assertEquals(1, changesFrom { assertEquals(true, sleeps.putBackWaking(checkNotNull(sleeps.removeWaking(moved)))) } - 1)
        assertEquals(listOf(moved.before, moved.after), stored())
    }

    @Test
    fun `a running sleep can't begin in the future`() = runTest {
        save(sleep("07T20:30", "08T08:00"))
        save(sleep("08T08:20", null))
        val waking = stored().let { Waking(it[0], it[1]) }
        assertEquals(MoveResult.OUTSIDE, sleeps.moveWaking(waking, at("08T08:00"), at("08T09:30")))
        assertEquals(MoveResult.MOVED, sleeps.moveWaking(waking, at("08T08:00"), at("08T08:50")))
        val joined = checkNotNull(sleeps.removeWaking(stored().let { Waking(it[0], it[1]) })).joined
        assertEquals("still running, from the start of the night", at("07T20:30") to null, joined.start to joined.end)
        assertEquals(joined.id, sleeps.currentlyRunning()?.id)
    }

    @Test
    fun `both halves of an imported night go when the import is undone`() = runTest {
        db.imports().putAll(listOf(ImportEntity("i", 1, 1, ReplacedSleeps.write(emptyList()))))
        val saved = save(whole.copy(importId = "i", place = Place.CRIB, mood = Mood.HAPPY))
        sleeps.addWaking(saved, at("08T02:00"), at("08T02:20"))
        assertEquals(listOf("i", "i"), stored().map { it.importId })
        assertEquals(listOf(Place.CRIB, Place.CRIB), stored().map { it.place })
        db.sleeps().deleteImported("i")
        assertEquals(emptyList<Sleep>(), stored())
    }

    private suspend fun baby() = db.baby().put(Baby("Testbaby", LocalDate.of(2026, 8, 1)).toEntity(clock.instant()))
    private suspend fun estimate() = (predictions.update()?.outlook as Outlook.Nap).let { listOf(it.after.id, it.at, it.from, it.to, it.basis) }

    @Test
    fun `an added waking leaves the estimate alone even when little sleep follows it`() = runTest {
        baby()
        val saved = save(whole)
        val before = estimate()
        val made = db.predictions().all()
        for ((from, to) in listOf("08T06:10" to "08T06:25", "08T05:55" to "08T06:20")) {
            sleeps.addWaking(saved, at(from), at(to))
            assertEquals(from, before, estimate())
            assertEquals("Reports still have it", made, db.predictions().all())
            checkNotNull(sleeps.removeWaking(stored().let { Waking(it[0], it[1]) }))
            assertEquals(before, estimate())
        }
        assertEquals(saved.copy(updatedAt = stored().single().updatedAt), stored().single())
    }

    @Test
    fun `up for the day works after a night with an added waking`() = runTest {
        baby()
        val saved = save(sleep("07T20:30", "08T05:30"))
        sleeps.addWaking(saved, at("08T02:00"), at("08T02:20"))
        val waking = checkNotNull(predictions.current.first()).outlook as Outlook.NightWaking
        assertEquals("the stored sleep, not the joined one", stored().last(), waking.after)
        assertTrue(sleeps.save(waking.after.copy(upForDay = true)) is SaveResult.Saved)
        assertTrue(predictions.update()?.outlook is Outlook.Nap)
    }

    @Test
    fun `undo brings back the estimate that went with the first sleep`() = runTest {
        baby()
        save(sleep("07T20:30", "08T06:10"))
        predictions.markAlerted("07T20:30", at("08T06:30"))
        save(sleep("08T06:40", "08T07:20"))
        val before = db.predictions().all()
        assertEquals(2, before.size)
        val removed = checkNotNull(sleeps.removeWaking(stored().let { Waking(it[0], it[1]) }))
        assertEquals(1, db.predictions().all().size)
        assertTrue(sleeps.putBackWaking(removed))
        assertEquals(before, db.predictions().all())
    }

    @Test
    fun `a backup keeps the mark on an added waking`() = runTest {
        val saved = save(whole)
        sleeps.addWaking(saved, at("08T02:00"), at("08T02:20"))
        assertEquals(listOf(false, true), stored().map { it.wakingAdded })
        assertEquals(listOf(false, true), stored().map { it.toEntity().toBackup().toEntity().wakingAdded })
    }

    @Test
    fun `deleting the sleep between two added wakings leaves the baby awake there`() = runTest {
        val saved = save(whole)
        sleeps.addWaking(saved, at("08T02:00"), at("08T02:20"))
        sleeps.addWaking(stored().last(), at("08T04:00"), at("08T04:20"))
        sleeps.delete(stored()[1].id)
        assertEquals(listOf(at("07T20:30") to at("08T02:00"), at("08T04:20") to at("08T06:40")), spans())
        assertEquals("estimates see it too", stored(), Wakings.asLogged(stored()))
    }

    @Test
    fun `deleting a nap logged during an added waking changes nothing about the night`() = runTest {
        val saved = save(whole)
        sleeps.addWaking(saved, at("08T02:00"), at("08T03:00"))
        val before = stored()
        sleeps.delete(save(sleep("08T02:10", "08T02:40", SleepType.NAP)).id)
        assertEquals(before, stored())
    }
}
