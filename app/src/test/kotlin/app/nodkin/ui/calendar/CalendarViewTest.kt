package app.nodkin.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.Side
import app.nodkin.core.sleep.CalendarPages
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.ClockFormat
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.rememberTimeText
import app.nodkin.ui.theme.NodkinTheme
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Invented sleeps around Monday, December 7, 2026, on a screen the size of a Pixel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Real text widths, so cut-off text is noticed.
@Config(application = android.app.Application::class, qualifiers = "w411dp-h914dp-xxhdpi")
class CalendarViewTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.of(2026, 12, 7)
    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun sleep(from: String, to: String?, type: SleepType) = Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, type)

    private val lastNight = sleep("06T20:00", "07T06:50", SleepType.NIGHT)
    private val tonight = sleep("07T20:30", "08T06:40", SleepType.NIGHT)
    private val nap = sleep("07T09:00", "07T10:15", SleepType.NAP)
    private val nightFeed = FeedRules.typed("f", at("08T02:00"), zone, Duration.ofMinutes(9), Duration.ZERO, Side.LEFT, at("20T12:00"))

    /** Shows the page that is open at [now], in the space the calendar has between its header and the tabs. */
    private fun show(sleeps: List<Sleep>, now: String, feeds: List<Feed> = emptyList(), onOpenFeed: (Feed) -> Unit = {}, onAdd: (Gap) -> Unit = {}) {
        val pages = CalendarPages(sleeps, zone, null, at(now))
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    Box(Modifier.height(560.dp).padding(horizontal = 24.dp)) {
                        DayView(pages.page(pages.today), true, sleeps, feeds, null, at(now), {}, onOpenFeed, onAdd)
                    }
                }
            }
        }
    }

    @Test
    fun `the wake-up shows without scrolling, even late in the day`() {
        show(listOf(lastNight, nap), "07T18:00")
        compose.onNodeWithContentDescription("Up 6:50 AM").assertIsDisplayed()
    }

    @Test
    fun `the wake-up shows without scrolling at double text size`() {
        RuntimeEnvironment.setFontScale(2f)
        show(listOf(lastNight, nap), "07T18:00")
        compose.onNodeWithContentDescription("Up 6:50 AM").assertIsDisplayed()
    }

    @Test
    fun `2 05 AM opens on Monday's page, at the night feed`() {
        var opened: Feed? = null
        show(listOf(lastNight, nap, tonight.copy(end = null, endZone = null)), "08T02:05", listOf(nightFeed), { opened = it })
        compose.onNodeWithText("1 nap, 1 h 15 min").assertIsDisplayed()
        compose.onNodeWithContentDescription("2:00 AM, left 9 minutes").assertIsDisplayed().performClick()
        assertEquals(nightFeed, opened)
        compose.onNodeWithContentDescription("Up 6:50 AM").assertIsNotDisplayed()
    }

    @Test
    fun `midnight is marked with the new date`() {
        show(listOf(lastNight, tonight.copy(end = null, endZone = null)), "08T02:05")
        compose.onNodeWithContentDescription("Tuesday, December 8").assertIsDisplayed()
    }

    @Test
    fun `the new date is whole at double text size`() {
        RuntimeEnvironment.setFontScale(2f)
        show(listOf(lastNight), "08T02:05")
        val shown = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Dec 8").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(shown) }
        assertEquals("Dec 8".length, shown.single().getLineEnd(0, visibleEnd = true))
        assertFalse(shown.single().didOverflowWidth)
    }

    @Test
    fun `the running night's text is on screen when Day opens before morning`() {
        show(listOf(lastNight, sleep("07T19:00", null, SleepType.NIGHT)), "08T04:00")
        compose.onNodeWithText("9 h", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the midnight line doesn't cross a sleep's text`() {
        show(listOf(lastNight, sleep("07T22:00", null, SleepType.NIGHT)), "08T02:05")
        val night = compose.onNodeWithContentDescription("Night sleep, 10:00 PM to now, 4 hours 5 minutes").getBoundsInRoot()
        val line = night.top + 144.dp
        listOf("10:00 PM to now", "4 h 5 min").forEach {
            val text = compose.onNodeWithText(it, useUnmergedTree = true).getBoundsInRoot()
            assertTrue("$it $text $line", text.bottom < line || text.top > line)
        }
    }

    @Test
    fun `a short last sleep doesn't cover the wake-up`() {
        show(listOf(sleep("06T20:00", "07T06:20", SleepType.NIGHT).copy(end = at("07T05:50")), sleep("07T06:25", "07T06:35", SleepType.NIGHT)), "07T09:00")
        val last = compose.onNodeWithContentDescription("Night sleep, 6:25 to 6:35 AM, 10 minutes").getBoundsInRoot()
        val label = compose.onNodeWithContentDescription("Up 6:35 AM").getBoundsInRoot()
        assertTrue("$last $label", last.bottom <= label.top)
    }

    @Test
    fun `adding after midnight uses the real date`() {
        var added: Gap? = null
        show(listOf(lastNight, sleep("07T20:30", "08T01:00", SleepType.NIGHT)), "08T02:05", onAdd = { added = it })
        compose.onNodeWithContentDescription("Add a sleep, 1:00 to 2:05 AM").performScrollTo().performClick()
        assertEquals(LocalDate.of(2026, 12, 8), added?.from?.atZone(zone)?.toLocalDate())
    }

    @Test
    fun `the week lines up on one start hour`() {
        val sleeps = listOf(lastNight, nap, tonight)
        val now = at("08T12:00")
        val pages = CalendarPages(sleeps, zone, null, now)
        var opened: LocalDate? = null
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    WeekView(pages.week(pages.today), sleeps, CalendarFilter(), pages.today, now) { opened = it }
                }
            }
        }
        listOf("6 AM", "12 PM", "6 PM", "12 AM").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertExists() }
        compose.onNodeWithContentDescription("Monday, December 7, 1 nap, 1 hour 15 minutes, Night, 10 hours 10 minutes asleep").performClick()
        assertEquals(monday, opened)
    }
}
