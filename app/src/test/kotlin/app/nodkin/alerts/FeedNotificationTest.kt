package app.nodkin.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import app.nodkin.ui.TimeText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FeedNotificationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val zone = ZoneId.of("America/Los_Angeles")
    private val words = TimeText(app.resources, false, Locale.US, zone)
    private val shown = FeedNotification(app)
    private val feed = FeedTimer.start("a", Side.RIGHT, at("15:08"), zone)

    private fun at(time: String): Instant = LocalDate.of(2026, 12, 7).atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private fun update(feed: Feed?, time: String, ask: Boolean = true, askNow: Boolean = false) =
        shown.update(feed, ask, at(time), words, askNow)

    private fun current(): Notification? = notifications.getNotification(FeedNotification.ID)
    private fun Notification.title() = extras.getString("android.title")
    private fun Notification.text() = extras.getString("android.text")
    private fun Notification.buttons() = actions.map { it.title.toString() }
    private fun alarm(): Instant? = alarms.peekNextScheduledAlarm()?.let { Instant.ofEpochMilli(it.triggerAtMs) }

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun `shows the side, the time on it and both buttons`() {
        update(FeedTimer.time(feed, Side.LEFT, at("15:14")), "15:20")
        val timer = current()!!
        assertEquals("Feeding, left", timer.title())
        assertEquals("Right 6 min earlier in this feed.", timer.text())
        assertEquals(listOf("Switch to right", "Done"), timer.buttons())
        assertEquals("counts from the time on this side", at("15:14").toEpochMilli(), timer.`when`)
    }

    @Test
    fun `a paused feed stops counting`() {
        update(FeedTimer.pause(feed, at("15:20")), "15:30")
        val timer = current()!!
        assertEquals("Feed paused" to "Last on right, 12 min.", timer.title() to timer.text())
        assertEquals(listOf("Resume right", "Done"), timer.buttons())
        assertFalse(timer.extras.getBoolean("android.showChronometer"))
        assertNull(alarm())
    }

    @Test
    fun `8 and 10 - one alarm, an hour into the stretch`() {
        update(feed, "15:08")
        assertEquals(at("16:08"), alarm())
        update(FeedTimer.time(feed, Side.LEFT, at("15:50")), "15:50")
        assertEquals(at("16:50"), alarm())
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    @Test
    fun `the question takes the timer's place until it is answered`() {
        update(feed, "16:08")
        val question = current()!!
        assertEquals("Still feeding?" to "Right has been timing for 1 h.", question.title() to question.text())
        assertEquals(listOf("Still feeding", "Not feeding"), question.buttons())
        val confirmed = FeedTimer.stillFeeding(feed, at("16:08"))
        update(confirmed, "16:08")
        assertEquals("Feeding, right", current()?.title())
        assertEquals("9 - an hour later", at("17:08"), alarm())
    }

    @Test
    fun `a feed has one notification, in a group with a summary, so Android won't bundle it with a nap`() {
        update(feed, "16:08")
        val (summaries, others) = notifications.allNotifications.partition { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals(1 to 1, summaries.size to others.size)
        assertEquals(summaries.single().group, others.single().group)
    }

    @Test
    fun `with asking turned off there is no alarm, but Done still asks`() {
        update(feed, "15:08", ask = false)
        assertNull(alarm())
        update(feed, "16:30", ask = false)
        assertEquals("Feeding, right", current()?.title())
        update(feed, "16:30", ask = false, askNow = true)
        assertEquals("Still feeding?", current()?.title())
    }

    @Test
    fun `the locked phone can hide the side, and nothing makes a sound`() {
        for (time in listOf("15:20", "16:08")) {
            update(feed, time)
            val notification = current()!!
            assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
            assertEquals("Timer running", notification.publicVersion.title())
            assertEquals("Unlock to see details.", notification.publicVersion.text())
            assertNull(notification.publicVersion.actions)
        }
        val channel = app.getSystemService(NotificationManager::class.java).getNotificationChannel(FeedNotification.CHANNEL)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
    }

    @Test
    fun `finishing clears everything`() {
        update(feed, "16:08")
        update(null, "16:09")
        assertTrue(notifications.allNotifications.isEmpty())
        assertNull(alarm())
    }
}
