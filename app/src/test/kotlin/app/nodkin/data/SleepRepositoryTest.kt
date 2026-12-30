package app.nodkin.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepProblem
import app.nodkin.core.sleep.SleepType
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SleepRepositoryTest {
    private class FakeClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }

    private val la = ZoneId.of("America/Los_Angeles")
    private val ny = ZoneId.of("America/New_York")
    private val tenAm = Instant.parse("2030-05-01T17:00:00Z") // 10:00 in Los Angeles
    private val clock = FakeClock(tenAm)
    private var zone = la
    private var changes = 0
    private lateinit var db: NodkinDatabase
    private lateinit var sleeps: SleepRepository

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NodkinDatabase::class.java).build()
        sleeps = SleepRepository(db, clock, { zone }, { changes++ })
    }

    @After
    fun close() = db.close()

    private suspend fun bedtime(time: String?) =
        db.baby().put(Baby("Test", LocalDate.of(2030, 2, 1), null, false, null, time?.let(LocalTime::parse)).toEntity(clock.now))

    @Test
    fun `new sleeps follow the usual bedtime and saved ones keep their label`() = runTest {
        bedtime("19:30")
        suspend fun startAt(time: String): Sleep {
            sleeps.currentlyRunning()?.let { sleeps.stop(it.id) }
            clock.now = LocalDate.of(2030, 5, 1).atTime(LocalTime.parse(time)).atZone(la).toInstant()
            return (sleeps.start() as SaveResult.Saved).sleep
        }
        val nap = startAt("18:50")
        val night = startAt("19:05")
        assertEquals(SleepType.NAP to SleepType.NIGHT, nap.type to night.type)
        assertEquals("estimates still take it for a nap", SleepType.NAP, sleeps.byId(night.id)?.typeForEstimates)

        for (later in listOf("18:00", "22:00", null)) {
            bedtime(later)
            assertEquals(SleepType.NAP to SleepType.NIGHT, sleeps.byId(nap.id)?.type to sleeps.byId(night.id)?.type)
        }
        // Stopping and correcting the start keep it too.
        sleeps.save(sleeps.byId(night.id)!!.copy(start = night.start.minus(Duration.ofMinutes(10))))
        assertEquals(SleepType.NIGHT, sleeps.byId(night.id)?.type)
        // No bedtime: night starts at 8 PM, as before.
        assertEquals(SleepType.NAP, startAt("19:59").type)
        assertEquals(SleepType.NIGHT, startAt("20:00").type)
    }

    private fun minutesLater(minutes: Long) {
        clock.now = clock.now.plus(Duration.ofMinutes(minutes))
    }

    private suspend fun started(): Sleep = (sleeps.start() as SaveResult.Saved).sleep

    private suspend fun all(): List<Sleep> = sleeps.between(Instant.EPOCH, Instant.parse("2100-01-01T00:00:00Z")).first()

    private fun past(id: String, fromMinutesAgo: Long, toMinutesAgo: Long) = Sleep(
        id = id,
        start = clock.now.minus(Duration.ofMinutes(fromMinutesAgo)),
        startZone = la,
        end = clock.now.minus(Duration.ofMinutes(toMinutesAgo)),
        endZone = la,
    )

    @Test
    fun `starting saves the start time at once`() = runTest {
        started()
        minutesLater(10)
        val running = checkNotNull(sleeps.currentlyRunning())
        assertEquals(tenAm, running.start)
        assertEquals(Duration.ofMinutes(10), running.length(clock.now))
        assertEquals(1, changes)
    }

    @Test
    fun `a second start is rejected`() = runTest {
        val first = started()
        minutesLater(1)
        val problem = (sleeps.start() as SaveResult.Rejected).problem
        assertEquals(first.id, (problem as SleepProblem.AnotherIsRunning).running.id)
        assertEquals(1, all().size)
    }

    @Test
    fun `many taps at once start one sleep`() = runTest {
        val results = List(20) { async { sleeps.start() } }.awaitAll()
        assertEquals(1, results.count { it is SaveResult.Saved })
        assertEquals(1, all().size)
    }

    @Test
    fun `stopping keeps both time zones and the true length`() = runTest {
        val id = started().id
        zone = ny
        minutesLater(45)
        val stopped = checkNotNull(sleeps.stop(id))
        assertEquals(la, stopped.startZone)
        assertEquals(ny, stopped.endZone)
        assertEquals(Duration.ofMinutes(45), stopped.length(clock.now))
        assertNull(sleeps.currentlyRunning())
    }

    @Test
    fun `an old stop button can't stop a newer sleep`() = runTest {
        val old = started().id
        minutesLater(30)
        sleeps.stop(old)
        minutesLater(60)
        val newer = started().id
        assertNull(sleeps.stop(old))
        assertEquals(newer, sleeps.currentlyRunning()?.id)
    }

    @Test
    fun `undoing a stop resumes the same timer`() = runTest {
        val id = started().id
        minutesLater(30)
        sleeps.stop(id)
        minutesLater(1)
        assertTrue(sleeps.resume(id) is SaveResult.Saved)
        val running = checkNotNull(sleeps.currentlyRunning())
        assertEquals(tenAm, running.start)
        assertNull(running.endZone)
    }

    @Test
    fun `stopping still works if the phone's clock moved back`() = runTest {
        val id = started().id
        minutesLater(-20)
        val stopped = checkNotNull(sleeps.stop(id))
        assertTrue(checkNotNull(stopped.end) > stopped.start)
    }

    @Test
    fun `an overlap is rejected, changes nothing, and its suggested fix saves`() = runTest {
        sleeps.save(past("a", 120, 60))
        val before = changes
        val rejected = sleeps.save(past("b", 90, 30)) as SaveResult.Rejected
        assertEquals(1, all().size)
        assertEquals(before, changes)
        val fixed = checkNotNull((rejected.problem as SleepProblem.Overlaps).suggestion)
        assertTrue(sleeps.save(fixed) is SaveResult.Saved)
        assertEquals(2, all().size)
    }

    @Test
    fun `a long sleep far back in time is still checked for overlap`() = runTest {
        sleeps.save(past("long", 6_000, 5_000))
        assertTrue(sleeps.save(past("inside", 5_600, 5_500)) is SaveResult.Rejected)
    }

    @Test
    fun `every detail survives saving`() = runTest {
        val full = past("a", 120, 60).copy(
            type = SleepType.NIGHT,
            place = Place.STROLLER,
            mood = Mood.FUSSY,
            notes = "Woke once, \"settled\" quickly\nthen slept",
            endZone = ny,
        )
        sleeps.save(full)
        assertEquals(full.copy(updatedAt = clock.now), sleeps.byId("a"))
    }

    @Test
    fun `deleting removes only that sleep`() = runTest {
        sleeps.save(past("a", 120, 90))
        sleeps.save(past("b", 60, 30))
        sleeps.delete("a")
        assertEquals(listOf("b"), all().map { it.id })
    }

    @Test
    fun `the baby's details survive saving`() = runTest {
        val baby = Baby("Test", LocalDate.of(2030, 1, 15), LocalDate.of(2030, 2, 20), true, LocalTime.of(7, 0), LocalTime.of(19, 30))
        db.baby().put(baby.toEntity(clock.now))
        assertEquals(baby, db.baby().watch().first()?.toModel())
    }
}
