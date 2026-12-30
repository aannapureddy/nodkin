package app.nodkin.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.nodkin.FreshApp
import app.nodkin.MainActivity
import app.nodkin.NodkinApp
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.toEntity
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The bedtime alert's button and its settings, in the whole app, whenever this runs made 7 PM. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class StartNightTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val usual = TimeZone.getDefault()

    @Before
    fun makeItSeven() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val now = Instant.now()
        var seconds = LocalTime.of(19, 0).toSecondOfDay() - now.atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay()
        if (seconds > 12 * 3600) seconds -= 24 * 3600
        if (seconds < -12 * 3600) seconds += 24 * 3600
        val zone = ZoneOffset.ofTotalSeconds(Math.floorDiv(seconds, 60) * 60 + 60)
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        runBlocking { app.settings.clear() }
        runBlocking { app.db.baby().put(Baby("Testbaby", now.atZone(zone).toLocalDate().minusWeeks(12), usualBedtime = LocalTime.of(22, 0)).toEntity(now)) }
    }

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    private fun until(what: String, done: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(50)
        }
        throw AssertionError("waited for $what")
    }

    private fun running() = runBlocking { app.sleeps.currentlyRunning() }

    @Test
    fun `Start night sleep records a night at 7 PM with the app closed, and starts it once`() {
        app.sendBroadcast(Intent(app, StartNightReceiver::class.java))
        until("the night to start") { running() != null }
        val night = checkNotNull(running())
        assertEquals(SleepType.NIGHT, night.type)
        assertEquals("estimates count it as a night too", SleepType.NIGHT, night.typeForEstimates)
        app.sendBroadcast(Intent(app, StartNightReceiver::class.java))
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(300)
        assertEquals(1, runBlocking { app.db.sleeps().all() }.size)
    }

    @Test
    fun `Start nap on the nap alert still goes by the clock`() {
        app.sendBroadcast(Intent(app, StartNapReceiver::class.java))
        until("the nap to start") { running() != null }
        assertEquals(SleepType.NAP, running()?.type)
    }

    @Test
    fun `its alarm shows the alert, and a restart sets it again before the first unlock`() {
        val now = Instant.now()
        app.bedtimeAlerts.store.due = DueAlert("a", now.minusSeconds(3600), now.plusSeconds(600), now.plusSeconds(2400), "8:00 PM", "6:00 PM")
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        assertEquals(0, alarms.scheduledAlarms.size)
        LockedBootReceiver().onReceive(app, Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED))
        assertEquals(1, alarms.scheduledAlarms.size)

        app.bedtimeAlerts.store.due = app.bedtimeAlerts.store.due?.copy(alertAt = now.minusSeconds(1))
        BedtimeAlertReceiver().onReceive(app, Intent())
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.title") }
        assertEquals(listOf("Bedtime likely around 8:00 PM"), shown)
    }

    private fun wait(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun alerts() = runBlocking { app.settings.alerts.first() }

    @Test
    fun `Settings has its own switch and time`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            wait("Settings")
            compose.onNodeWithText("Settings").performClick()
            wait("Bedtime alert")
            val switch = compose.onNode(hasText("Bedtime alert") and isToggleable())
            switch.performScrollTo().assertIsOn()
            wait("Comes during quiet hours too. This switch turns it off.")

            compose.onNodeWithText("Alert me before bedtime").performScrollTo().performClick()
            wait("Before the estimated bedtime")
            val offered = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and hasText("before", substring = true))
                .fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].joinToString { text -> text.text } }
            assertEquals(listOf("15 min before", "30 min before", "45 min before", "1 h before"), offered)
            compose.onNodeWithText("45 min before").performClick()
            until("45 minutes to be saved") { alerts().bedtimeLead == Duration.ofMinutes(45) }
            assertEquals("the nap alert keeps its own", Duration.ofMinutes(15), alerts().lead)

            // Nap alerts off leaves it, with its test.
            compose.onNode(hasText("Nap alerts") and isToggleable()).performScrollTo().performClick()
            until("nap alerts to be off") { !alerts().on }
            compose.onNodeWithText("Send a test alert").assertExists()
            switch.performScrollTo().assertIsOn().performClick()
            until("the bedtime alert to be off") { !alerts().bedtimeOn }
            switch.assertIsOff()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Send a test alert").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("Alert me before bedtime").assertDoesNotExist()
        }
    }

    @Test
    fun `the app sets the alarm itself`() {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        runBlocking { app.sleeps.save(Sleep("nap", now.minusSeconds(5400), zone, now.minusSeconds(1800), zone)) }
        val due = checkNotNull(app.bedtimeAlerts.store.due)
        assertEquals(LocalTime.of(21, 30), due.alertAt.atZone(zone).toLocalTime())
        runBlocking { app.settings.setAlerts(alerts().copy(bedtimeOn = false)); app.refresh() }
        assertNull(app.bedtimeAlerts.store.due)
    }

    @Test
    fun `an import never sets off a missed one`() {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        // 7 PM, with bedtime at 7:15 and the alert due at 6:45.
        runBlocking { app.db.baby().put(Baby("Testbaby", now.atZone(zone).toLocalDate().minusWeeks(12), usualBedtime = LocalTime.of(19, 45)).toEntity(now)) }
        fun shown() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.title") }
        runBlocking { app.db.sleeps().put(Sleep("nap", now.minusSeconds(9000), zone, now.minusSeconds(6600), zone).toEntity()) }
        runBlocking { app.imports.undo("none") }
        assertEquals(emptyList<String>(), shown())
        assertEquals("nap", app.bedtimeAlerts.store.handled?.first)
    }
}
