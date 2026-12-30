package app.nodkin.ui

import android.Manifest
import android.app.NotificationManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.nodkin.FreshApp
import app.nodkin.MainActivity
import app.nodkin.NodkinApp
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.SaveResult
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real activity with a usual bedtime of 7:30 PM. The clock can't be set, so the time zone is chosen instead. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class WholeAppTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val usual = TimeZone.getDefault()
    private val now = Instant.now()

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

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

    private fun wait(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun toggle(name: String) = compose.onNode(hasText(name) and isToggleable())

    @Test
    fun `Home offers a night sleep from 30 minutes before bedtime`() {
        makeIt("19:05")
        ActivityScenario.launch(MainActivity::class.java).use { wait("Start night sleep") }
    }

    @Test
    fun `Home offers a nap before that`() {
        makeIt("18:50")
        ActivityScenario.launch(MainActivity::class.java).use { wait("Start nap") }
    }

    @Test
    fun `Home shows tonight's bedtime during a nap, until a sleep may be the night`() {
        val zone = makeIt("15:00")
        runBlocking { app.sleeps.save(Sleep("nap", now.minusSeconds(1200), zone)) }
        ActivityScenario.launch(MainActivity::class.java).use { wait("Bedtime 7:00 to 8:00 PM") }
        runBlocking { app.sleeps.delete("nap") }
        makeIt("20:20").let { runBlocking { app.sleeps.save(Sleep("late", now.minusSeconds(4 * 3600), it)) } }
        ActivityScenario.launch(MainActivity::class.java).use {
            wait("Baby is awake")
            assertEquals("7:30 PM has passed", 0, compose.onAllNodesWithText("Bedtime", substring = true).fetchSemanticsNodes().size)
        }
        runBlocking { app.sleeps.delete("late") }
        // Awake since 3 PM as far as it knows, and the night wasn't logged.
        makeIt("23:40").let { runBlocking { app.sleeps.save(Sleep("nap", now.minusSeconds(34_800), it, now.minusSeconds(31_200), it)) } }
        ActivityScenario.launch(MainActivity::class.java).use {
            wait("Awake since 3:00 PM")
            compose.waitForIdle()
            assertEquals("4 hours after bedtime", 0, compose.onAllNodesWithText("Bedtime", substring = true).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun `with no night logged Home asks for it, and adding it brings the estimate back`() {
        val message = "A sleep may be missing. Add it to see an estimate."
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        fun gone() = compose.waitUntil(10_000) { compose.onAllNodesWithText(message).fetchSemanticsNodes().isEmpty() }
        // A nap until 5:50 PM. Bedtime came next, and is over by 4:30 AM. By 7 AM that is half a day.
        for ((time, awake) in listOf("04:30" to 640L, "07:00" to 790L)) {
            val zone = makeIt(time)
            fun ago(minutes: Long) = now.minus(Duration.ofMinutes(minutes))
            runBlocking { app.sleeps.save(Sleep("nap", ago(awake + 60), zone, ago(awake), zone)) }
            ActivityScenario.launch(MainActivity::class.java).use {
                wait(message)
                compose.onNodeWithText("Add a past sleep").performScrollTo().performClick()
                wait("Add a sleep")
                compose.onNodeWithText("Cancel").performClick()
                wait(message)
                assertEquals("no notification", 0, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
                // Starting one is enough.
                val started = runBlocking { app.sleeps.start() as SaveResult.Saved }.sleep
                gone()
                runBlocking { app.sleeps.delete(started.id) }
                wait(message)
                if (time == "07:00") {
                    runBlocking { app.sleeps.save(Sleep("night", ago(awake - 90), zone, ago(20), zone, SleepType.NIGHT)) }
                    gone()
                    compose.waitUntil(10_000) { compose.onAllNodesWithText("Nap ", substring = true).fetchSemanticsNodes().isNotEmpty() }
                    compose.onNodeWithText("Add a past sleep").assertDoesNotExist()
                }
            }
            runBlocking { app.sleeps.delete("nap"); app.sleeps.delete("night") }
        }
    }

    @Test
    fun `what is hidden stays hidden until the app is closed`() {
        makeIt("15:00")
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            openCalendar()
            toggle("Nights").performClick()
            wait("Nights hidden")
            screen.recreate()
            wait("Nights hidden")
            compose.onNodeWithText("Reports").performClick()
            openCalendar()
            toggle("Nights").assertIsOff()
            toggle("Naps").assertIsOn()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openCalendar()
            listOf("Naps", "Nights", "Feeds").forEach { toggle(it).assertIsOn() }
        }
    }

    @Test
    fun `a night by bedtime alone is asked about after 14 hours on the timer`() {
        val zone = makeIt("09:20")
        val start = now.minus(Duration.ofMinutes(855))
        runBlocking { app.sleeps.save(Sleep("n", start, zone).labelled(LocalTime.of(19, 30))) }
        assertEquals(SleepType.NIGHT, runBlocking { app.sleeps.byId("n") }?.type)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Asleep since", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Fix the start or discard").performClick()
            wait("Still asleep?")
        }
    }

    @Test
    fun `on the timer a nap is asked about after 4 hours and a sleep from 8 PM isn't`() {
        val zone = makeIt("17:05")
        runBlocking { app.sleeps.save(Sleep("n", now.minus(Duration.ofMinutes(245)), zone)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            wait("Fix the start or discard")
            compose.onNodeWithText("Fix the start or discard").performClick()
            wait("Still asleep?")
        }
        runBlocking { app.sleeps.delete("n") }
        val later = makeIt("00:20")
        runBlocking { app.sleeps.save(Sleep("late", now.minus(Duration.ofMinutes(250)), later, type = SleepType.NAP)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            wait("Fix the start or discard")
            compose.onNodeWithText("Fix the start or discard").performClick()
            wait("Started earlier than you tapped?")
            compose.onNodeWithText("Still asleep?").assertDoesNotExist()
        }
    }

    @Test
    fun `a past nap is added from Calendar, today and on an earlier day`() {
        val zone = makeIt("15:00")
        ActivityScenario.launch(MainActivity::class.java).use {
            openCalendar()
            for (daysAgo in 0L..1L) {
                if (daysAgo == 1L) compose.onNodeWithContentDescription("Previous day").performClick()
                wait("Add a past nap")
                compose.onNodeWithText("Add a past nap").performClick()
                wait("Save sleep")
                compose.onNodeWithText("Save sleep").performClick()
                val date = now.atZone(zone).toLocalDate().minusDays(daysAgo)
                compose.waitUntil(10_000) { runBlocking { app.db.sleeps().all() }.any { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() == date } }
                assertEquals(SleepType.NAP, runBlocking { app.db.sleeps().all() }.single { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() == date }.type)
                wait("Day")
            }
        }
    }

    private fun openCalendar() {
        wait("Calendar")
        compose.onNodeWithText("Calendar").performClick()
        wait("Day")
    }

    /** How much of the day can be seen, on a phone lying on its side. */
    private fun roomForDay(): Dp {
        compose.waitUntil(10_000) { compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        return compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
            .maxOf { with(it.layoutInfo.density) { it.size.height.toDp() } }
    }

    /** The size its name is drawn at, once it is sure to be whole and on so many [lines]. */
    private fun nameIsWhole(name: String, window: String, lines: Int = 1) {
        val shown = mutableListOf<TextLayoutResult>()
        compose.onAllNodesWithText(name, useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(shown) }
        val text = shown.single()
        assertTrue("$name in $window", !text.hasVisualOverflow && text.lineCount <= lines && text.size.width > 0)
        // The style keeps the size the text started from, so the size it shrank to comes from its height.
        val size = text.size.height / text.lineCount / text.layoutInput.density.density / LINE_HEIGHT
        assertTrue("$name is $size dp high in $window", size >= 11f)
    }

    /** A phone on its side, one with a large display size, split screen above and below, and side by side. */
    @Test
    fun `in a short window the buttons can be read and the day keeps its room`() {
        makeIt("15:00")
        for (size in listOf("w914dp-h411dp-land", "w997dp-h448dp-land", "w800dp-h360dp-land", "w640dp-h360dp-land", "w448dp-h470dp", "w411dp-h440dp", "w360dp-h400dp", "w490dp-h448dp-land", "w448dp-h490dp")) {
            for (scale in listOf(1f, 2f)) {
                RuntimeEnvironment.setQualifiers("$size-xxhdpi")
                RuntimeEnvironment.setFontScale(scale)
                val window = "$size x$scale"
                ActivityScenario.launch(MainActivity::class.java).use {
                    openCalendar()
                    val button = hasText("Add a past nap") or hasContentDescription("Add a past nap")
                    compose.waitUntil(10_000) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
                    compose.onNode(button).assertIsDisplayed()
                    val all = roomForDay()
                    toggle("Nights").performClick()
                    wait("Nights hidden")
                    listOf("Today", "Day", "Week", "Naps", "Nights", "Feeds").forEach { nameIsWhole(it, window) }
                    val width = size.substringAfter('w').substringBefore("dp").toInt()
                    // The tallest one keeps its full header, so at double text size it has less left.
                    val fewest = if (width >= 700) 120.dp else if (width >= 400 && size != "w448dp-h490dp") 64.dp else 40.dp
                    assertTrue("the day has $all, then ${roomForDay()}, in $window", minOf(all, roomForDay()) >= fewest)
                    compose.onNodeWithText("Show all").assertIsDisplayed()
                    toggle("Naps").performClick()
                    toggle("Feeds").performClick()
                    wait("Nothing selected")
                    compose.onNodeWithText("Show all").performClick()
                    toggle("Nights").performClick()
                    wait("Nights hidden")
                    // Two days ago is a date, which is longer than "Today".
                    repeat(2) { compose.onNodeWithContentDescription("Previous day").performClick() }
                    compose.waitUntil(10_000) { compose.onAllNodesWithText("Today").fetchSemanticsNodes().isEmpty() }
                    nameIsWhole(compose.onNode(isHeading()).fetchSemanticsNode().config[SemanticsProperties.Text].single().text, window)
                    // Week says it too.
                    compose.onNodeWithText("Week").performClick()
                    compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Previous week").fetchSemanticsNodes().isNotEmpty() }
                    nameIsWhole(compose.onNode(isHeading()).fetchSemanticsNode().config[SemanticsProperties.Text].single().text, window, lines = 2)
                    compose.onNodeWithText("Nights hidden").assertIsDisplayed()
                    toggle("Naps").performClick()
                    wait("Nothing selected")
                    compose.onNodeWithText("Show all").performClick()
                    toggle("Nights").assertIsOn()
                }
            }
        }
    }

    private companion object {
        /** The height of a line of this typeface, for text 1 dp high. */
        const val LINE_HEIGHT = 1.24f
    }
}
