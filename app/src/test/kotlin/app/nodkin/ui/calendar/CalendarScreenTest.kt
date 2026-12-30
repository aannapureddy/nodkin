package app.nodkin.ui.calendar

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.nodkin.FreshApp
import app.nodkin.NodkinApp
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.Side
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.ClockFormat
import app.nodkin.data.SaveResult
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.Today
import app.nodkin.ui.rememberTimeText
import app.nodkin.ui.theme.NodkinTheme
import java.time.Duration
import java.time.Instant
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
import org.robolectric.annotation.Config

/** The whole calendar screen with a real database. The clock can't be set, so the time zone is chosen instead. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class CalendarScreenTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val usual = TimeZone.getDefault()

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    /** Shows the calendar in a zone where it is between 2 and 3 AM whenever this runs. */
    private fun showAtNight() {
        val real = Instant.now()
        val zone = ZoneOffset.ofHours((2 - real.atZone(ZoneOffset.UTC).hour).let { if (it < -12) it + 24 else it })
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        val date = real.atZone(zone).toLocalDate()
        fun at(daysAgo: Long, hour: Int, minute: Int) = date.minusDays(daysAgo).atTime(hour, minute).toInstant(zone)
        fun sleep(id: String, from: Instant, to: Instant?, type: SleepType) = Sleep(id, from, zone, to, to?.let { zone }, type)
        runBlocking {
            listOf(
                // Two parts with 30 minutes awake between them.
                sleep("last night", at(2, 20, 0), at(1, 0, 0), SleepType.NIGHT),
                sleep("after waking", at(1, 0, 30), at(1, 6, 10), SleepType.NIGHT),
                sleep("nap", at(1, 9, 0), at(1, 10, 15), SleepType.NAP),
                sleep("tonight", at(1, 20, 30), null, SleepType.NIGHT),
            ).forEach { assertTrue(app.sleeps.save(it) is SaveResult.Saved) }
            assertEquals(null, app.feeds.save(FeedRules.typed("f", at(0, 1, 50), zone, Duration.ofMinutes(5), Duration.ZERO, Side.LEFT, real)))
        }
        val state = MainState(
            Baby("Testbaby", date.minusWeeks(12)), ClockFormat.HOURS_12, null, null, Today(date, zone, emptyList()), null, null, AlertSettings(),
        )
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    var filter by remember { mutableStateOf(CalendarFilter()) }
                    CalendarScreen(state, filter, { filter = it }, {}, {}, {}, { _, _, _ -> }, {})
                }
            }
        }
        waitFor(FEED)
    }

    private fun count(spoken: String) = compose.onAllNodesWithContentDescription(spoken, substring = true).fetchSemanticsNodes().size
    private fun waitFor(spoken: String) = compose.waitUntil(10_000) { count(spoken) > 0 }

    @Test
    fun `the whole calendar, between midnight and morning`() {
        showAtNight()
        // Today is the page that began yesterday, opened at the present.
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("1 nap, 1 h 15 min").assertIsDisplayed()
        compose.onNodeWithContentDescription(FEED).assertIsDisplayed()
        listOf("Naps", "Nights", "Feeds").forEach {
            compose.onNode(hasText(it) and isToggleable()).assertIsOn().assert(hasRole(Role.Switch))
        }

        // Nights off leaves naps and feeds.
        toggle("Nights").assertIsOff()
        compose.onNodeWithText("Nights hidden").assertIsDisplayed()
        assertEquals(listOf(0, 1, 1), listOf("Night sleep", "Nap,", FEED).map(::count))
        assertEquals(0, compose.onAllNodesWithText("Night,", substring = true).fetchSemanticsNodes().size)
        // The hidden night isn't offered as an empty stretch to add a sleep in.
        assertEquals(0, count("Add a sleep, 10:15 AM to 2"))

        toggle("Naps")
        compose.onNodeWithText("Naps and nights hidden").assertIsDisplayed()
        toggle("Feeds")
        compose.onNodeWithText("Nothing selected").assertIsDisplayed()
        compose.onNodeWithText("Show all").performClick()
        listOf("Naps", "Nights", "Feeds").forEach { compose.onNode(hasText(it) and isToggleable()).assertIsOn() }
        assertEquals(0, compose.onAllNodesWithText("Show all").fetchSemanticsNodes().size)

        // Week has no feeds, so turning off the other two leaves nothing.
        compose.onNodeWithText("Week").performClick()
        assertEquals(0, compose.onAllNodesWithText("Feeds").fetchSemanticsNodes().size)
        toggle("Naps")
        compose.onNodeWithText("Naps hidden").assertIsDisplayed()
        toggle("Nights")
        compose.onNodeWithText("Nothing selected").assertIsDisplayed()
        compose.onNodeWithText("Show all").performClick()
        compose.onNodeWithText("Day").performClick()

        // 4 h and 5 h 40 min make 9 h 40 min: the 30 minutes awake don't count.
        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Night, 9 h 40 min asleep, 1 waking, 30 min awake").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("No naps").assertIsDisplayed()
        compose.onNodeWithContentDescription("Night, 9 hours 40 minutes asleep, 1 waking, 30 minutes awake").assertIsDisplayed()
    }

    private fun toggle(name: String) = compose.onNode(hasText(name) and isToggleable()).performClick()
    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private companion object {
        const val FEED = "1:50 AM, left 5 minutes"
    }
}
