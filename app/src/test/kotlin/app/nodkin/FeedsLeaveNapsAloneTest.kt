package app.nodkin

import android.app.AlarmManager
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.SaveResult
import app.nodkin.data.toEntity
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** Runs the whole app, because the promise is about how its parts are connected. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NodkinApp::class)
class FeedsLeaveNapsAloneTest {
    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()

    private val usual = TimeZone.getDefault()

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    @Test
    fun `28 - no feed change moves the nap estimate or its alert`() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val now = Instant.now()
        // It is early afternoon in this zone whenever this runs, so the next sleep is a nap.
        val zone = ZoneOffset.ofHours((13 - now.atZone(ZoneOffset.UTC).hour).let { if (it < -11) it + 24 else it })
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        val born = now.atZone(zone).toLocalDate().minusWeeks(12)
        app.db.baby().put(Baby("Testbaby", born, null, false, LocalTime.of(7, 0), LocalTime.of(20, 0)).toEntity(now))
        val nap = Sleep("nap", now - Duration.ofMinutes(75), zone, now - Duration.ofMinutes(15), zone, SleepType.NAP)
        assertTrue(app.sleeps.save(nap) is SaveResult.Saved)
        val estimate = app.db.predictions().all()
        val alert = app.napAlerts.store.due
        val alarms = napAlarms()
        assertNotNull("there is an alert to protect", alert)

        suspend fun unchanged(after: String) {
            assertEquals(after, estimate, app.db.predictions().all())
            assertEquals(after, alert, app.napAlerts.store.due)
            assertEquals(after, alarms, napAlarms())
        }

        val feed = app.feeds.start(Side.LEFT)
        unchanged("start")
        app.feeds.time(feed.id, Side.RIGHT)
        unchanged("switch")
        app.feeds.wrongSide(feed.id)
        app.feeds.pause(feed.id)
        unchanged("pause")
        app.feeds.finish(feed.id)
        unchanged("done")
        val bottle = Feed("bottle", FeedKind.BOTTLE, now, zone, amount = Amount(3.5, VolumeUnit.OZ), createdAt = now)
        assertEquals(null, app.feeds.save(bottle))
        unchanged("bottle")
        app.feeds.delete(feed.id)
        unchanged("delete")
    }

    /** Every alarm except the feed's own. */
    @Suppress("DEPRECATION")
    private fun napAlarms() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .filterNot { shadowOf(it.operation).savedIntent.component?.className?.endsWith("FeedReceiver") == true }
        .map { it.triggerAtMs }.sorted()
}
