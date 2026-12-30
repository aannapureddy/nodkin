package app.nodkin.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
    fun `a night by bedtime alone is asked about after 4 hours on the timer`() {
        val zone = makeIt("23:20")
        val start = now.minus(Duration.ofMinutes(255))
        runBlocking { app.sleeps.save(Sleep("n", start, zone).labelled(LocalTime.of(19, 30))) }
        assertEquals(SleepType.NIGHT, runBlocking { app.sleeps.byId("n") }?.type)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Asleep since", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Fix the start or discard").performClick()
            wait("Still asleep?")
        }
    }

    private fun openCalendar() {
        wait("Calendar")
        compose.onNodeWithText("Calendar").performClick()
        wait("Day")
    }

    /** How much of the day can be seen, on a phone lying on its side. */
    private fun roomForDay(): Dp {
        compose.waitForIdle()
        return compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
            .maxOf { with(it.layoutInfo.density) { it.size.height.toDp() } }
    }

    /** The size its name is drawn at, once it is sure to be whole and on one line. */
    private fun nameIsWhole(name: String, window: String) {
        val shown = mutableListOf<TextLayoutResult>()
        compose.onAllNodesWithText(name, useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(shown) }
        val text = shown.single()
        assertTrue("$name in $window", !text.didOverflowWidth && text.lineCount == 1 && text.size.width > 0)
        val size = text.layoutInput.style.fontSize
        assertTrue("$name is $size in $window", size.value * RuntimeEnvironment.getFontScale() >= 11f)
    }

    /** A phone on its side, one with a large display size, split screen above and below, and side by side. */
    @Test
    fun `in a short window the buttons can be read and the day keeps its room`() {
        makeIt("15:00")
        for (size in listOf("w914dp-h411dp-land", "w997dp-h448dp-land", "w800dp-h360dp-land", "w640dp-h360dp-land", "w448dp-h470dp", "w411dp-h440dp", "w490dp-h448dp-land")) {
            for (scale in listOf(1f, 2f)) {
                RuntimeEnvironment.setQualifiers("$size-xxhdpi")
                RuntimeEnvironment.setFontScale(scale)
                val window = "$size x$scale"
                ActivityScenario.launch(MainActivity::class.java).use {
                    openCalendar()
                    val all = roomForDay()
                    toggle("Nights").performClick()
                    wait("Nights hidden")
                    listOf("Day", "Week", "Naps", "Nights", "Feeds").forEach { nameIsWhole(it, window) }
                    val fewest = if (size.substringAfter('w').substringBefore("dp").toInt() >= 700) 120.dp else 64.dp
                    assertTrue("the day has $all, then ${roomForDay()}, in $window", minOf(all, roomForDay()) >= fewest)
                    compose.onNodeWithText("Show all").assertIsDisplayed()
                    // Week and an empty page say it too.
                    compose.onNodeWithText("Week").performClick()
                    wait("Last 7 days")
                    compose.onNodeWithText("Nights hidden").assertIsDisplayed()
                    toggle("Naps").performClick()
                    wait("Nothing selected")
                    compose.onNodeWithText("Show all").performClick()
                    toggle("Nights").assertIsOn()
                }
            }
        }
    }
}
