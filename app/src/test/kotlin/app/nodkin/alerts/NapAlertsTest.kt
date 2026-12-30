package app.nodkin.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.predict.BabyFacts
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.Predictor
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.ui.TimeText
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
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
class NapAlertsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val zone = ZoneId.of("America/Los_Angeles")
    private val today = LocalDate.of(2030, 6, 20)
    private val words = TimeText(app.resources, true, Locale.US, zone)
    private var now = at("10:00")
    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone() = this@NapAlertsTest.zone
        override fun withZone(zone: ZoneId?) = this
    }
    private lateinit var alerts: NapAlerts

    private fun at(time: String): Instant = today.atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private fun woke(time: String, id: String = "a"): Outlook = Predictor(BabyFacts(today.minusWeeks(10)))
        .outlook(listOf(Sleep(id, at(time).minus(Duration.ofHours(1)), zone, at(time), zone)))

    private fun update(outlook: Outlook?, settings: AlertSettings = AlertSettings(), silently: Boolean = false) =
        alerts.update(outlook, settings, words, silently)

    private fun titles() = notifications.allNotifications.map { it.extras.getString("android.title") }

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        alerts = NapAlerts(app, clock)
    }

    @Test
    fun `any number of edits leaves one alarm, at the latest time`() {
        for (time in listOf("10:00", "09:50", "10:20", "10:05", "10:20")) update(woke(time))
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(at("11:20").toEpochMilli(), alarm.triggerAtMs)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun `falling asleep cancels the alarm and clears the alert`() {
        update(woke("10:00"))
        now = at("11:00")
        alerts.fire()
        assertEquals(listOf("Nap likely around 11:15"), titles())
        update(Outlook.Asleep)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(titles().isEmpty())
    }

    @Test
    fun `turning alerts off cancels the alarm`() {
        update(woke("10:00"))
        update(woke("10:00"), AlertSettings(on = false))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertNull(alerts.store.due)
    }

    @Test
    fun `a missed alert is shown once however often things change`() {
        now = at("11:05")
        update(woke("10:00"))
        assertEquals(1, titles().size)
        app.getSystemService(NotificationManager::class.java).cancelAll()
        update(woke("10:01"))
        update(woke("09:58"))
        assertTrue(titles().isEmpty())
        update(woke("10:00", id = "b"))
        assertEquals(1, titles().size)
    }

    @Test
    fun `an import never shows a missed alert, then or later`() {
        now = at("11:05")
        update(woke("10:00"), silently = true)
        update(woke("10:00"))
        assertTrue(titles().isEmpty())
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun `after a restart the alarm is set again from what was saved`() {
        update(woke("10:00"))
        app.getSystemService(AlarmManager::class.java).cancelAll()
        assertTrue(alarms.scheduledAlarms.isEmpty())
        NapAlerts(app, clock).rearm()
        assertEquals(at("11:00").toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun `an alarm that fires after the nap time stays silent`() {
        update(woke("10:00"))
        now = at("11:15")
        alerts.fire()
        assertTrue(titles().isEmpty())
        assertNull(alerts.store.handled)
    }

    @Test
    fun `an alarm that fires early, after a clock change, is set again`() {
        update(woke("10:00"))
        now = at("10:30")
        alerts.fire()
        assertTrue(titles().isEmpty())
        assertEquals(at("11:00").toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun `without exact alarms a rough one is set`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        update(woke("10:00"))
        assertEquals(at("11:00").toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun `a night by bedtime alone is asked about after 14 hours`() {
        now = at("19:05")
        val night = Sleep("n", now, zone).labelled(LocalTime.of(19, 30))
        alerts.checkOnLongSleep(night)
        @Suppress("DEPRECATION")
        assertEquals(listOf(now.plus(Duration.ofHours(14)).toEpochMilli()), alarms.scheduledAlarms.map { it.triggerAtMs })
    }

    @Test
    fun `a nap is asked about after 4 hours, and a sleep from the evening after 14`() {
        now = at("13:01")
        alerts.checkOnLongSleep(Sleep("nap", at("13:00"), zone))
        assertEquals(at("17:00").toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
        now = at("20:11")
        alerts.checkOnLongSleep(Sleep("late", at("20:10"), zone, type = SleepType.NAP))
        assertEquals(at("20:10").plusSeconds(14 * 3600).toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
    }
}
