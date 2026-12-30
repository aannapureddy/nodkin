package app.nodkin.ui

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The three things the parent asked to keep: the notifications, the usual bedtime and the big buttons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class WhatSheLikesTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val usual = TimeZone.getDefault()
    private val now = Instant.now()

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    /** The clock can't be set, so the time zone is chosen to make it [time] now. The baby woke [awake] minutes ago. */
    private fun makeIt(time: String, awake: Long) {
        var seconds = LocalTime.parse(time).toSecondOfDay() - now.atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay()
        if (seconds > 12 * 3600) seconds -= 24 * 3600
        if (seconds < -12 * 3600) seconds += 24 * 3600
        // Whole minutes, because Java quietly uses GMT for an offset with seconds.
        val zone = ZoneOffset.ofTotalSeconds(Math.floorDiv(seconds, 60) * 60 + 60)
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        assertEquals(zone, ZoneId.systemDefault().rules.getOffset(now))
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val woke = now.minus(Duration.ofMinutes(awake))
        runBlocking {
            app.db.baby().put(Baby("Testbaby", now.atZone(zone).toLocalDate().minusWeeks(12)).toEntity(now))
            app.sleeps.save(Sleep("last", woke.minus(Duration.ofHours(1)), zone, woke, zone, SleepType.NAP))
        }
    }

    private fun Notification.press(action: String) = actions.single { it.title.toString() == action }.actionIntent.send()
    private fun titled(title: String) = notifications.allNotifications.firstOrNull { title in it.extras.getString("android.title").orEmpty() }

    private fun until(what: String, done: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
        throw AssertionError("took too long: $what")
    }

    @Test
    fun `a nap starts from the alert and stops from the running notification, with the app closed`() {
        // Awake for just so long that the alert is due in a few seconds.
        makeIt("13:00", awake = 0)
        val nap = checkNotNull(app.napAlerts.store.due).napAt
        val window = Duration.between(now, nap)
        val lead = Duration.between(checkNotNull(app.napAlerts.store.due).alertAt, nap)
        runBlocking {
            val woke = Instant.now().minus(window).plus(lead).plusSeconds(3)
            app.sleeps.save(Sleep("last", woke.minus(Duration.ofHours(1)), ZoneId.systemDefault(), woke, ZoneId.systemDefault(), SleepType.NAP))
        }
        val due = checkNotNull(app.napAlerts.store.due).alertAt
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single { it.triggerAtMs == due.toEpochMilli() }
        assertNull("not before it is due", titled("Nap"))
        Thread.sleep(Duration.between(Instant.now(), due).toMillis().coerceAtLeast(0) + 50)
        // What Android does with the app closed.
        @Suppress("DEPRECATION")
        checkNotNull(alarm.operation).send()
        until("the alert") { titled("Nap") != null }
        titled("Nap")!!.press("Start nap")
        until("start") { runBlocking { app.sleeps.currentlyRunning() } != null }
        until("the running notification") { titled("Baby is asleep") != null }
        until("the alert to go") { titled("Nap") == null }

        titled("Baby is asleep")!!.press("Stop")
        until("stop") { runBlocking { app.sleeps.currentlyRunning() } == null }
        assertEquals(2, runBlocking { app.db.sleeps().all() }.size)
        until("the notification to go") { titled("Baby is asleep") == null }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() ||
        compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(text: String) = compose.waitUntil(10_000) { shows(text) }

    @Test
    fun `usual bedtime can be set, changed and cleared, and the estimate follows at once`() {
        makeIt("18:30", awake = 15)
        fun openBaby() {
            compose.onNodeWithText("Settings").performClick()
            wait("Testbaby")
            compose.onNodeWithText("Testbaby", substring = true).performClick()
            wait("Usual bedtime (optional)")
        }
        fun save() {
            compose.onNodeWithText("Save").performClick()
            wait("Your data")
            compose.onNodeWithText("Home").performClick()
        }
        val bedtime = hasContentDescription("Usual bedtime", substring = true) and hasClickAction()

        ActivityScenario.launch(MainActivity::class.java).use {
            wait("likely")
            assertNotNull(app.napAlerts.store.due)

            openBaby()
            compose.onNode(bedtime).performScrollTo().performClick()
            compose.onNodeWithText("OK").performClick()
            save()
            wait("Based on your set bedtime and the last wake-up.")
            assertTrue(shows("Bedtime "))
            assertTrue(!shows("likely"))
            until("the alert to go") { app.napAlerts.store.due == null }

            openBaby()
            compose.onNode(bedtime).performScrollTo().performClick()
            compose.onNodeWithContentDescription("8 o'clock").performClick()
            compose.onNodeWithText("OK").performClick()
            save()
            // Awake since 6:15 PM, so ready before 8 PM. The estimate stays within 30 minutes of 8:30.
            wait("Bedtime 7:30 to 8:30")

            openBaby()
            compose.onNodeWithText("Clear").performScrollTo().performClick()
            save()
            wait("likely")
            until("the alert to come back") { app.napAlerts.store.due != null }

            compose.onNodeWithText("Settings").performClick()
            wait("Automatic\nLog 3 nights to see a bedtime estimate.")
            compose.onNode(hasText("Usual bedtime") and hasClickAction()).performScrollTo().performClick()
            compose.onNodeWithText("My own").performClick()
            compose.onNodeWithText("Save").performClick()
            compose.onNodeWithText("Home").performClick()
            wait("Based on your set bedtime")
        }
    }

    @Test
    fun `the main buttons stay big, also at double text size`() {
        makeIt("13:00", awake = 15)
        for (scale in listOf(1f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            ActivityScenario.launch(MainActivity::class.java).use {
                wait("Start nap")
                val start = compose.onNode(hasText("Start nap") and hasClickAction()).getBoundsInRoot().height
                assertTrue("Start nap is $start at $scale", start >= 80.dp)
                listOf("Start timing the left side", "Start timing the right side", "Bottle").forEach { name ->
                    val button = compose.onNode((hasContentDescription(name) or hasText(name)) and hasClickAction()).performScrollTo()
                    val height = button.getBoundsInRoot().height
                    assertTrue("$name is $height at $scale", height >= 64.dp)
                }
            }
        }
    }

    @Test
    fun `the buttons during a feed stay big, also at double text size`() {
        makeIt("13:00", awake = 15)
        fun assertBig(name: String, where: String, scroll: Boolean) {
            val button = compose.onNode((hasContentDescription(name, substring = true) or hasText(name, substring = true)) and hasClickAction())
            if (scroll) button.performScrollTo()
            val height = button.getBoundsInRoot().height
            assertTrue("$name $where is $height", height >= 64.dp)
        }
        for (scale in listOf(1f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                wait("Start nap")
                compose.onNodeWithContentDescription("Start timing the left side").performScrollTo().performClick()
                wait("Pause")
                listOf("Switch to right", "Pause", "Done").forEach { assertBig(it, "on the timer at $scale", scroll = false) }
                screen.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                wait("Start nap")
                listOf("Switch to right", "Done").forEach { assertBig(it, "on Home at $scale", scroll = true) }
                compose.onNode(hasText("Done") and hasClickAction()).performClick()
                compose.waitUntil(10_000) { !shows("Switch to right") }
            }
        }
    }
}
