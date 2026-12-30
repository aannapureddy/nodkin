package app.nodkin.ui.edit

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.nodkin.NodkinApp
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.BackupCheck
import app.nodkin.data.NodkinDatabase
import app.nodkin.data.SaveResult
import app.nodkin.data.toEntity
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Runs the whole app with a usual bedtime of 7:30 PM. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NodkinApp::class)
class BedtimeLabelTest {
    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val usual = TimeZone.getDefault()
    private val now = Instant.now().truncatedTo(ChronoUnit.MINUTES)

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    /** The clock can't be set, so the time zone is chosen to make it [time] now. */
    private fun makeIt(time: String): ZoneOffset {
        var seconds = LocalTime.parse(time).toSecondOfDay() - now.atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay()
        if (seconds > 12 * 3600) seconds -= 24 * 3600
        if (seconds < -12 * 3600) seconds += 24 * 3600
        // Whole minutes, because Java quietly uses GMT for an offset with seconds.
        val zone = ZoneOffset.ofTotalSeconds(Math.floorDiv(seconds, 60) * 60 + 60)
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        assertEquals(zone, ZoneId.systemDefault().rules.getOffset(Instant.now()))
        val born = now.atZone(zone).toLocalDate().minusWeeks(12)
        runBlocking { app.db.baby().put(Baby("Testbaby", born, null, false, null, LocalTime.of(19, 30)).toEntity(now)) }
        return zone
    }

    private fun until(done: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
        throw AssertionError("took too long")
    }

    private fun edit(id: String?, offered: Gap? = null) = EditViewModel(app).also { model ->
        model.load(id, offered) {}
        until { model.draft != null }
    }

    private fun EditViewModel.saveAndWait() {
        var saved = false
        save { saved = true }
        until { saved }
    }

    @Test
    fun `a 7-05 PM sleep changed to a nap stays one after a restart and a restore`() = runBlocking {
        makeIt("19:05")
        val id = (app.sleeps.start() as SaveResult.Saved).sleep.id
        app.sleeps.stop(id)
        assertEquals(SleepType.NIGHT, app.sleeps.byId(id)?.type)

        edit(id).run {
            setType(SleepType.NAP)
            saveAndWait()
        }
        // What a restarted app would read from the file.
        app.db.close()
        val reopened = NodkinDatabase.open(app)
        assertEquals(SleepType.NAP to null, reopened.sleeps().byId(id)?.let { it.type to it.clockType })
        reopened.close()
    }

    @Test
    fun `the choice survives backup and restore`() = runBlocking {
        makeIt("19:05")
        val id = (app.sleeps.start() as SaveResult.Saved).sleep.id
        app.sleeps.stop(id)
        edit(id).run {
            setType(SleepType.NAP)
            saveAndWait()
        }
        val saved = app.db.sleeps().all()
        val text = app.backups.export()
        app.backups.deleteEverything()
        assertTrue(app.db.sleeps().all().isEmpty())
        app.backups.restore((app.backups.check(text) as BackupCheck.Good).backup)
        assertEquals(saved, app.db.sleeps().all())
        assertEquals(SleepType.NAP, app.sleeps.byId(id)?.type)
    }

    @Test
    fun `an added sleep follows bedtime until the parent picks`() {
        val zone = makeIt("20:30")
        fun at(time: String) = now.atZone(zone).toLocalDate().atTime(LocalTime.parse(time)).toInstant(zone)
        val model = edit(null, Gap(at("19:05"), at("19:20")))
        assertEquals(SleepType.NIGHT, model.draft?.type)
        model.setStart(at("18:50"))
        assertEquals(SleepType.NAP, model.draft?.type)
        model.setType(SleepType.NIGHT)
        model.setStart(at("18:40"))
        assertEquals(SleepType.NIGHT to null, model.draft?.let { it.type to it.clockType })
        model.saveAndWait()
        assertEquals(Duration.ofMinutes(40), runBlocking { app.db.sleeps().all().single() }.let { Duration.ofMillis(it.endMs!! - it.startMs) })
    }
}
