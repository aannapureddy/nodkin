package app.nodkin.ui.calendar

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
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
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val usual = TimeZone.getDefault()

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    @Test
    fun `between midnight and morning, today is the page that began yesterday`() {
        val real = Instant.now()
        // It is between 2 and 3 AM in this zone whenever this runs.
        val zone = ZoneOffset.ofHours((2 - real.atZone(ZoneOffset.UTC).hour).let { if (it < -12) it + 24 else it })
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        val date = real.atZone(zone).toLocalDate()
        fun at(daysAgo: Long, hour: Int, minute: Int) = date.minusDays(daysAgo).atTime(hour, minute).toInstant(zone)
        fun sleep(id: String, from: Instant, to: Instant?, type: SleepType) = Sleep(id, from, zone, to, to?.let { zone }, type)
        runBlocking {
            listOf(
                sleep("last night", at(2, 20, 0), at(1, 6, 50), SleepType.NIGHT),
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
                    CalendarScreen(state, {}, {}, {})
                }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("1:50 AM, left 5 minutes").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("1 nap, 1 h 15 min").assertIsDisplayed()
        compose.onNodeWithContentDescription("1:50 AM, left 5 minutes").assertIsDisplayed()

        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("1:50 AM, left 5 minutes").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNodeWithText("No naps").assertIsDisplayed()
    }
}
