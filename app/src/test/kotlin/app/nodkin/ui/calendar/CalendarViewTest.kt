package app.nodkin.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.Side
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.Predictor
import app.nodkin.core.sleep.CalendarPages
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.ClockFormat
import app.nodkin.data.Prediction
import app.nodkin.data.facts
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.TimeText
import app.nodkin.ui.rememberTimeText
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinTheme
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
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
    fun `a past nap can be added without finding a gap`() {
        var added: Gap? = null
        show(listOf(lastNight, nap), "07T18:00", onAdd = { added = it })
        compose.onNodeWithText("Add a past nap").assertIsDisplayed().performClick()
        // 10:15 AM to 6 PM is the longest stretch.
        assertEquals(Gap(at("07T13:50"), at("07T14:20")), added)
    }

    @Test
    fun `a past nap goes by her own bedtime`() {
        val now = at("07T20:30")
        val sleeps = listOf(lastNight, sleep("07T06:55", "07T18:40", SleepType.NAP))
        val baby = Baby("Testbaby", monday.minusMonths(6), usualBedtime = LocalTime.of(19, 0))
        val prediction = Prediction(Predictor(baby.facts()).outlook(sleeps), baby, PredictionConfig(), sleeps)
        var added: Gap? = null
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    DayView(CalendarPages(sleeps, zone, null, now).page(monday), true, sleeps, null, prediction, now, {}, {}, { added = it })
                }
            }
        }
        compose.onNodeWithText("Add a past nap").performClick()
        // 6:40 to 8 PM would be daytime, but a sleep from 6:30 PM on is a night, so all of 6:40 to 8:30 counts.
        assertEquals(Gap(at("07T19:20"), at("07T19:50")), added)
    }

    @Test
    fun `with little room the button floats, and the end of the day can be scrolled clear of it`() {
        val height = mutableStateOf(300.dp)
        val sleeps = listOf(lastNight)
        val feed = FeedRules.typed("late", at("08T05:50"), zone, Duration.ofMinutes(9), Duration.ZERO, Side.LEFT, at("20T12:00"))
        val pages = CalendarPages(sleeps, zone, null, at("08T05:58"))
        var added = 0
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    Box(Modifier.height(height.value).width(360.dp)) {
                        DayView(pages.page(monday), true, sleeps, listOf(feed), null, at("08T05:58"), {}, {}, { added++ })
                    }
                }
            }
        }
        val plus = compose.onNodeWithContentDescription("Add a past nap").getBoundsInRoot()
        assertEquals(listOf(312.dp, 252.dp, 360.dp, 300.dp), listOf(plus.left, plus.top, plus.right, plus.bottom))
        compose.onNodeWithContentDescription("Add a past nap").performClick()
        assertEquals(1, added)
        compose.onNode(hasScrollAction()).performTouchInput { repeat(20) { swipeUp() } }
        val last = compose.onNodeWithContentDescription("5:50 AM, left 9 minutes").getBoundsInRoot()
        assertTrue("$last above $plus", last.bottom <= plus.top)
        height.value = 400.dp
        val wide = compose.onNodeWithText("Add a past nap").getBoundsInRoot()
        assertTrue("$wide", wide.height >= 48.dp && wide.bottom == 400.dp)
    }

    @Test
    fun `with nothing to add the button says so`() {
        show(listOf(sleep("06T20:00", null, SleepType.NIGHT)), "07T07:30")
        compose.onNodeWithText("Add a past nap").assertIsNotEnabled()
    }

    @Test
    fun `with nothing to add the floating button says so too`() {
        val asleep = listOf(sleep("06T20:00", null, SleepType.NIGHT))
        val pages = CalendarPages(asleep, zone, null, at("07T07:30"))
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    Box(Modifier.height(300.dp).width(360.dp)) {
                        DayView(pages.page(monday), true, asleep, null, null, at("07T07:30"), {}, {}, {})
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Add a past nap").assertIsNotEnabled()
    }

    @Test
    fun `only the next nap is likely, and the rest are rough guesses, drawn and spoken`() {
        val now = at("07T09:00")
        val sleeps = listOf(lastNight)
        val baby = Baby("Testbaby", monday.minusMonths(6))
        val prediction = Prediction(Predictor(baby.facts()).outlook(sleeps), baby, PredictionConfig(), sleeps)
        val times = prediction.restOfDay(now).map { it.at }
        assertTrue("$times", times.size > 2)
        val feeds = mutableStateOf<List<Feed>?>(null)
        val fontScale = mutableStateOf(1f)
        val pages = CalendarPages(sleeps, zone, null, now)
        lateinit var words: TimeText
        compose.setContent {
            NodkinTheme {
                words = rememberTimeText(ClockFormat.HOURS_12, zone)
                CompositionLocalProvider(LocalTimeText provides words, LocalDensity provides Density(LocalDensity.current.density, fontScale.value)) {
                    Box(Modifier.width(312.dp)) { DayView(pages.page(monday), true, sleeps, feeds.value, prediction, now, {}, {}, {}) }
                }
            }
        }
        for (scale in listOf(1f, 2f)) {
            fontScale.value = scale
            for (withFeeds in listOf(false, true)) {
                feeds.value = if (withFeeds) emptyList() else null
                compose.waitForIdle()
                times.forEachIndexed { index, time ->
                    val spoken = if (index == 0) "Likely around" else "Rough guess, around"
                    val drawn = if (withFeeds) (if (index == 0) "Likely " else "Rough guess ") + words.shortTime(time) else "$spoken ${words.time(time)}"
                    val shown = mutableListOf<TextLayoutResult>()
                    compose.onNodeWithContentDescription("$spoken ${words.time(time)}").assert(hasText(drawn))
                        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(shown) }
                    assertFalse("$drawn at $scale", shown.single().hasVisualOverflow)
                }
            }
        }
    }

    @Test
    fun `planned naps hide with naps`() {
        val now = at("07T09:00")
        val sleeps = listOf(lastNight)
        val baby = Baby("Testbaby", monday.minusMonths(6))
        val prediction = Prediction(Predictor(baby.facts()).outlook(sleeps), baby, PredictionConfig(), sleeps)
        val filter = mutableStateOf(CalendarFilter())
        val pages = CalendarPages(sleeps, zone, null, now)
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    DayView(pages.page(monday), true, sleeps, null, prediction, now, {}, {}, {}, filter.value)
                }
            }
        }
        fun planned() = listOf("Likely", "Rough guess").sumOf { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().size }
        assertTrue(planned() > 0)
        filter.value = CalendarFilter(naps = false)
        assertEquals(0, planned())
    }

    @Test
    fun `the week leaves out what is hidden, drawn and spoken`() {
        val sleeps = listOf(lastNight, nap, tonight)
        val now = at("08T12:00")
        val pages = CalendarPages(sleeps, zone, null, now)
        val filter = mutableStateOf(CalendarFilter())
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    WeekView(pages.week(pages.today), sleeps, filter.value, pages.today, now) {}
                }
            }
        }
        fun colors(spoken: String): List<Boolean> {
            val column = compose.onNodeWithContentDescription(spoken).captureToImage().toPixelMap()
            val seen = (0 until column.height).map { column[column.width / 2, it] }.toSet()
            return listOf(NodkinColors.Sleep in seen, NodkinColors.Night in seen)
        }
        assertEquals(listOf(true, true), colors("Monday, December 7, 1 nap, 1 hour 15 minutes, Night, 10 hours 10 minutes asleep"))
        filter.value = CalendarFilter(nights = false)
        assertEquals(listOf(true, false), colors("Monday, December 7, 1 nap, 1 hour 15 minutes"))
        filter.value = CalendarFilter(naps = false)
        assertEquals(listOf(false, true), colors("Monday, December 7, Night, 10 hours 10 minutes asleep"))
    }

    @Test
    fun `the buttons keep their whole names on a narrow screen at double text size`() {
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent {
            NodkinTheme { FilterRow(CalendarFilter(), true, Modifier.width(272.dp)) {} }
        }
        listOf("Naps", "Nights", "Feeds").forEach { name ->
            val shown = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(name, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(shown) }
            assertFalse(name, shown.single().didOverflowWidth)
        }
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

    @Test
    fun `two nights that begin on one page after a trip are both listed`() {
        // Slept in Paris, seen from Los Angeles: to bed at 12:30 AM one night, and at 8:30 PM the next.
        val paris = ZoneId.of("Europe/Paris")
        fun night(from: String, to: String) = LocalDateTime.parse("2026-12-$from").atZone(paris).toInstant().let {
            Sleep(from, it, paris, LocalDateTime.parse("2026-12-$to").atZone(paris).toInstant(), paris, SleepType.NIGHT)
        }
        val sleeps = listOf(night("08T00:30", "08T06:50"), night("08T20:30", "09T06:50"))
        val now = at("10T12:00")
        val pages = CalendarPages(sleeps, zone, null, now)
        val week = mutableStateOf(false)
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    if (week.value) {
                        WeekView(pages.week(pages.today), sleeps, CalendarFilter(), pages.today, now) {}
                    } else {
                        Box(Modifier.height(560.dp)) { DayView(pages.page(monday), false, sleeps, null, null, now, {}, {}, {}) }
                    }
                }
            }
        }
        val nights = listOf("Night, 6 hours 20 minutes asleep", "Night, 10 hours 20 minutes asleep")
        nights.forEach { compose.onNodeWithContentDescription(it).assertIsDisplayed() }
        week.value = true
        compose.onNodeWithContentDescription("Monday, December 7, No naps, " + nights.joinToString()).assertExists()
    }
}
