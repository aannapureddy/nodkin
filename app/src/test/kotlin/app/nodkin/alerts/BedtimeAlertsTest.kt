package app.nodkin.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.alert.QuietHours
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.Predictor
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.facts
import app.nodkin.ui.TimeText
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** Invented evenings with a usual bedtime of 10 PM and an 80-minute wake window. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BedtimeAlertsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val zone = ZoneId.of("America/Los_Angeles")
    private val words = TimeText(app.resources, false, Locale.US, zone)
    private val baby = Baby("Test", LocalDate.of(2026, 9, 1), usualBedtime = LocalTime.of(22, 0))
    private val predictor = Predictor(baby.facts(), PredictionConfig(manualWindow = Duration.ofMinutes(80)))
    private var now = at("10T20:41")
    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone() = this@BedtimeAlertsTest.zone
        override fun withZone(zone: ZoneId?) = this
    }
    private lateinit var naps: NapAlerts
    private lateinit var alerts: BedtimeAlerts

    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun sleep(from: String, to: String?, id: String = from) = Sleep(id, at(from), zone, to?.let(::at), to?.let { zone }, SleepType.guess(at(from), zone))
    private val evening = sleep("10T19:50", "10T20:40")

    /** What the app does after every change. */
    private fun refresh(vararg sleeps: Sleep, settings: AlertSettings = AlertSettings(), silently: Boolean = false) {
        val outlook = predictor.outlook(sleeps.toList())
        naps.update(outlook, settings, words, silently)
        alerts.update(outlook, predictor.bedtime(sleeps.toList()), settings, words, silently)
    }

    private fun lead(minutes: Long) = AlertSettings(bedtimeLead = Duration.ofMinutes(minutes))
    private fun kind(intent: PendingIntent?) = shadowOf(intent).savedIntent.component?.className?.substringAfterLast('.')

    @Suppress("DEPRECATION")
    private fun due(receiver: String) = alarms.scheduledAlarms.filter { kind(it.operation) == receiver }.map { Instant.ofEpochMilli(it.triggerAtMs) }
    private fun bedtimeDue() = due("BedtimeAlertReceiver")
    private fun shown(): List<Notification> = notifications.allNotifications
    private fun titles() = shown().map { it.extras.getString("android.title") }

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        naps = NapAlerts(app, clock)
        alerts = BedtimeAlerts(app, clock, naps)
    }

    @Test
    fun `30 minutes before, and a changed wake-up moves it`() {
        refresh(evening)
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
        assertTrue(alarms.scheduledAlarms.single().isAllowWhileIdle)
        refresh(sleep("10T19:50", "10T20:30"))
        assertEquals(listOf(at("10T21:20")), bedtimeDue())
        assertEquals("and no nap alert", 1, alarms.scheduledAlarms.size)
    }

    @Test
    fun `it says when, and since when the baby has been awake`() {
        refresh(evening)
        now = at("10T21:30")
        alerts.fire()
        val alert = shown().single()
        assertEquals("Bedtime likely around 10:00 PM", alert.extras.getString("android.title"))
        assertEquals("Awake since 8:40 PM. Sleepy cues come first.", alert.extras.getString("android.text"))
        assertEquals("Start night sleep", alert.actions.single().title)
        assertEquals("StartNightReceiver", kind(alert.actions.single().actionIntent))
        assertEquals("the nap alert's sound", "nap_alerts", alert.channelId)
        assertTrue(bedtimeDue().isEmpty())
    }

    @Test
    fun `15 minutes before`() {
        refresh(evening, settings = lead(15))
        assertEquals(listOf(at("10T21:45")), bedtimeDue())
    }

    @Test
    fun `nothing while asleep, then again after the wake-up`() {
        refresh(evening)
        now = at("10T21:00")
        refresh(evening, sleep("10T21:00", null))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        now = at("10T21:30")
        alerts.fire()
        assertTrue(shown().isEmpty())
        now = at("10T21:40")
        refresh(evening, sleep("10T21:00", "10T21:40"))
        assertEquals(listOf(at("10T22:00")), bedtimeDue())
        now = at("10T22:00")
        alerts.fire()
        assertEquals(listOf("Bedtime likely around 10:30 PM"), titles())
    }

    @Test
    fun `60 minutes before has passed at 9 40, so it comes at once, and once only`() {
        now = at("10T21:40")
        val nap = sleep("10T21:00", "10T21:40")
        refresh(evening, nap, settings = lead(60))
        assertEquals(listOf("Bedtime likely around 10:30 PM"), titles())
        app.getSystemService(NotificationManager::class.java).cancelAll()
        // Corrections, a past nap and a shorter time change nothing: the baby hasn't slept since.
        now = at("10T21:45")
        refresh(evening, nap, settings = lead(60))
        refresh(evening, sleep("10T21:00", "10T21:35"), settings = lead(60))
        refresh(evening, settings = lead(60))
        refresh(evening, nap, settings = lead(15))
        assertTrue(shown().isEmpty())
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun `sent again if the baby slept in between, and the next evening`() {
        refresh(evening)
        now = at("10T21:30")
        alerts.fire()
        now = at("10T21:35")
        refresh(evening, sleep("10T21:35", null))
        assertTrue("falling asleep clears it", shown().isEmpty())
        now = at("10T21:55")
        refresh(evening, sleep("10T21:35", "10T21:55"))
        assertEquals(listOf(at("10T22:00")), bedtimeDue())

        now = at("11T20:41")
        refresh(evening, sleep("10T22:30", "11T06:30"), sleep("11T19:50", "11T20:40"))
        assertEquals(listOf(at("11T21:30")), bedtimeDue())
    }

    @Test
    fun `nothing once bedtime has passed`() {
        now = at("10T22:00")
        refresh(evening)
        assertTrue(shown().isEmpty() && alarms.scheduledAlarms.isEmpty())
        // The phone was off when it was due.
        now = at("10T21:00")
        refresh(evening)
        now = at("10T22:00")
        alerts.fire()
        assertTrue(shown().isEmpty())
        assertNull(alerts.store.handled)
    }

    @Test
    fun `its switch cancels it and leaves nap alerts, and theirs leaves it`() {
        val afternoon = sleep("10T13:00", "10T14:00")
        now = at("10T14:01")
        refresh(afternoon)
        assertEquals(1, due("NapAlertReceiver").size)
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
        refresh(afternoon, settings = AlertSettings(bedtimeOn = false))
        assertEquals(1, due("NapAlertReceiver").size)
        assertTrue(bedtimeDue().isEmpty())
        assertNull(alerts.store.due)
        refresh(afternoon, settings = AlertSettings(on = false))
        assertTrue(due("NapAlertReceiver").isEmpty())
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
    }

    @Test
    fun `quiet hours don't stop it`() {
        refresh(evening, settings = AlertSettings(quiet = QuietHours(LocalTime.of(20, 0), LocalTime.of(6, 0))))
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
        now = at("10T21:30")
        alerts.fire()
        assertEquals(1, shown().size)
    }

    @Test
    fun `after a restart it is set again from what was saved`() {
        refresh(evening)
        app.getSystemService(AlarmManager::class.java).cancelAll()
        BedtimeAlerts(app, clock, naps).rearm()
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
        // The app isn't running: everything it says comes from what was saved.
        now = at("10T21:30")
        BedtimeAlerts(app, clock, NapAlerts(app, clock)).fire()
        assertEquals("Awake since 8:40 PM. Sleepy cues come first.", shown().single().extras.getString("android.text"))
    }

    @Test
    fun `it takes the place of a nap alert still on screen`() {
        val afternoon = sleep("10T17:40", "10T18:30")
        now = at("10T19:35")
        refresh(afternoon)
        naps.fire()
        assertEquals(listOf("Nap likely around 7:50 PM"), titles())
        now = at("10T21:30")
        alerts.fire()
        assertEquals(listOf("Bedtime likely around 10:00 PM"), titles())
    }

    @Test
    fun `an import never sets off a missed one, then or later`() {
        now = at("10T21:35")
        refresh(evening, silently = true)
        refresh(evening)
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `no estimate, no alert`() {
        val unknown = Predictor(baby.copy(usualBedtime = null).facts(), PredictionConfig(manualWindow = Duration.ofMinutes(80)))
        refresh(evening)
        assertNotNull(alerts.store.due)
        alerts.update(unknown.outlook(listOf(evening)), unknown.bedtime(listOf(evening)), AlertSettings(), words, false)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun `not after half a day with nothing logged`() {
        now = at("10T09:31")
        refresh(sleep("10T09:00", "10T09:30"))
        assertTrue("awake since 9 30 AM can't be right", bedtimeDue().isEmpty())
        refresh(sleep("10T09:00", "10T09:31"))
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
    }

    @Test
    fun `one that goes off early, after a clock change, is set again`() {
        refresh(evening)
        now = at("10T20:50")
        alerts.fire()
        assertTrue(shown().isEmpty())
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
    }

    @Test
    fun `one sent while the clock was wrong doesn't stop tonight's`() {
        val afternoon = sleep("10T15:00", "10T16:00")
        now = at("10T21:35")
        refresh(afternoon)
        assertEquals(1, shown().size)
        // The clock is put right.
        now = at("10T17:00")
        refresh(afternoon)
        assertTrue("the false one goes", shown().isEmpty())
        now = at("10T20:41")
        refresh(afternoon, evening)
        assertEquals(listOf(at("10T21:30")), bedtimeDue())
    }

    @Test
    fun `a clock corrected by seconds doesn't send it twice`() {
        refresh(evening)
        now = at("10T21:30")
        alerts.fire()
        now = at("10T21:30").minusSeconds(4)
        refresh(evening)
        assertEquals("still on screen", 1, shown().size)
        assertTrue(bedtimeDue().isEmpty())
    }

    @Test
    fun `it stays on screen through other changes, and goes when there is no estimate`() {
        refresh(evening)
        now = at("10T21:30")
        alerts.fire()
        now = at("10T21:40")
        refresh(evening, settings = lead(45))
        assertEquals(1, shown().size)
        alerts.update(predictor.outlook(listOf(evening)), null, AlertSettings(), words, false)
        assertTrue(shown().isEmpty())
    }

    @Test
    @Suppress("DEPRECATION")
    fun `its alarm is exact`() {
        refresh(evening)
        assertEquals(0L, alarms.scheduledAlarms.single().windowLengthMs)
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        refresh(evening)
        assertTrue("a rough one is all Android allows", alarms.scheduledAlarms.single().windowLengthMs != 0L)
    }

    @Test
    fun `before the first unlock it comes without its button, and can be seen on the lock screen`() {
        refresh(evening)
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(false)
        now = at("10T21:30")
        alerts.fire()
        val alert = shown().single()
        assertTrue(alert.actions.isNullOrEmpty())
        assertEquals(Notification.VISIBILITY_PUBLIC, alert.visibility)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, app.getSystemService(NotificationManager::class.java).getNotificationChannel(alert.channelId).importance)
        val receivers = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_RECEIVERS or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE).receivers.orEmpty()
        assertTrue("Android may wake it while locked", receivers.single { it.name.endsWith(".BedtimeAlertReceiver") }.directBootAware)
    }

    @Test
    fun `without permission to notify, nothing is shown`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        refresh(evening)
        now = at("10T21:30")
        alerts.fire()
        assertTrue(shown().isEmpty())
    }

    private fun texts() = shown().map { it.extras.getString("android.title") to it.extras.getString("android.text") }
    private fun silent() = shown().single().flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
    private fun sentAt930() {
        refresh(evening)
        now = at("10T21:30")
        alerts.fire()
        assertFalse("the first one is heard", silent())
    }

    @Test
    fun `a corrected wake-up changes the alert on screen without a sound, and sends no second one`() {
        sentAt930()
        now = at("10T21:35")
        val corrected = sleep("10T19:50", "10T20:50")
        refresh(corrected)
        assertEquals(listOf<Pair<String?, String?>>("Bedtime likely around 10:10 PM" to "Awake since 8:50 PM. Sleepy cues come first."), texts())
        assertTrue(silent())
        assertEquals("StartNightReceiver", kind(shown().single().actions.single().actionIntent))
        // 9:40 would be the new alert's time.
        assertTrue(alarms.scheduledAlarms.isEmpty())
        now = at("10T21:40")
        alerts.fire()
        refresh(corrected)
        assertEquals(listOf("Bedtime likely around 10:10 PM"), titles())
        assertTrue(silent())
        // Falling asleep still clears it, and the next wake-up allows another.
        refresh(corrected, sleep("10T21:40", null))
        assertTrue(shown().isEmpty())
        now = at("10T21:55")
        refresh(corrected, sleep("10T21:40", "10T21:55"))
        assertEquals(listOf(at("10T22:00")), bedtimeDue())
    }

    @Test
    fun `a past nap or a new bedtime changes it too`() {
        sentAt930()
        now = at("10T21:35")
        refresh(evening, sleep("10T21:00", "10T21:25"))
        assertEquals(listOf<Pair<String?, String?>>("Bedtime likely around 10:30 PM" to "Awake since 9:25 PM. Sleepy cues come first."), texts())
        val later = Predictor(baby.copy(usualBedtime = LocalTime.of(22, 45)).facts(), PredictionConfig(manualWindow = Duration.ofMinutes(80)))
        alerts.update(later.outlook(listOf(evening)), later.bedtime(listOf(evening)), AlertSettings(), words, false)
        assertEquals(listOf("Bedtime likely around 10:15 PM"), titles())
        assertTrue(silent())
    }

    @Test
    fun `a correction removes it once the new bedtime has passed`() {
        sentAt930()
        now = at("10T21:50")
        refresh(sleep("10T19:50", "10T20:31"))
        assertEquals("9:51 is still ahead", listOf("Bedtime likely around 9:51 PM"), titles())
        refresh(sleep("10T19:50", "10T20:30"))
        assertTrue("9:50 isn't", shown().isEmpty())
        refresh(evening)
        assertTrue("and it doesn't come back", shown().isEmpty())
    }

    @Test
    fun `it doesn't come back once dismissed`() {
        sentAt930()
        app.getSystemService(NotificationManager::class.java).cancelAll()
        // Something else of Nodkin's is still there.
        naps.sendTest()
        now = at("10T21:35")
        refresh(sleep("10T19:50", "10T20:50"))
        assertEquals("only the other one", 1, shown().size)
        assertFalse(titles().any { it.orEmpty().startsWith("Bedtime") })
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun `without a correction it stays after bedtime, until the baby sleeps`() {
        sentAt930()
        now = at("10T22:20")
        refresh(evening)
        assertEquals(listOf("Bedtime likely around 10:00 PM"), titles())
        assertFalse(silent())
    }

    @Test
    fun `a correction to half a day awake removes it`() {
        sentAt930()
        refresh(sleep("10T08:30", "10T09:30"))
        assertTrue(shown().isEmpty())
    }
}
