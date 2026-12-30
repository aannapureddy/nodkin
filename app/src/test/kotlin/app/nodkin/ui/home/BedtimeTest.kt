package app.nodkin.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.Predictor
import app.nodkin.core.sleep.CalendarPages
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.ClockFormat
import app.nodkin.data.Prediction
import app.nodkin.data.facts
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.calendar.CalendarFilter
import app.nodkin.ui.calendar.DayView
import app.nodkin.ui.rememberTimeText
import app.nodkin.ui.theme.NodkinTheme
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tonight's bedtime on Home and in the day's plan, after invented nights that began at 9:30, 10:00 and 10:10 PM. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h914dp-xxhdpi")
class BedtimeTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("America/Los_Angeles")
    private val config = PredictionConfig(manualWindow = Duration.ofMinutes(80))
    private fun at(text: String): Instant = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant()
    private fun sleep(from: String, to: String?) = Sleep(from, at(from), zone, to?.let(::at), to?.let { zone }, SleepType.guess(at(from), zone))
    private val nights = listOf(sleep("07T21:30", "08T06:30"), sleep("08T22:00", "09T06:30"), sleep("09T22:10", "10T06:30"))
    private fun prediction(last: Sleep, own: LocalTime? = null) = (nights + last).let {
        val baby = Baby("Test", LocalDate.of(2026, 9, 1), usualBedtime = own)
        Prediction(Predictor(baby.facts(), config).outlook(it), baby, config, it)
    }

    private val now = mutableStateOf(at("10T19:05"))
    private fun showHome(prediction: Prediction) = compose.setContent {
        NodkinTheme {
            CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                Column { NextNap(prediction.outlook, prediction.bedtime(now.value), AlertSettings(), now.value, {}, {}) }
            }
        }
    }

    @Test
    fun `under the next nap`() {
        showHome(prediction(sleep("10T18:15", "10T19:00")))
        compose.onNodeWithText("Nap 8:05 to 8:35 PM").assertExists()
        compose.onNodeWithText("Bedtime 9:30 to 10:30 PM").assertExists()
        compose.onNodeWithText("recent bedtimes", substring = true).assertDoesNotExist()
        now.value = at("10T22:31")
        compose.onNodeWithText("Bedtime, any time now").assertExists()
        now.value = at("11T04:00")
        compose.onNodeWithText("Bedtime, any time now").assertDoesNotExist()
    }

    @Test
    fun `in the nap's place once bedtime is next`() {
        showHome(prediction(sleep("10T19:40", "10T20:25")))
        compose.onNodeWithText("Bedtime 9:15 to 10:15 PM").assertExists()
        compose.onNodeWithText("Based on recent bedtimes and the last wake-up.", substring = true).assertExists()
        assertEquals(0, compose.onAllNodesWithText("Nap", substring = true).fetchSemanticsNodes().size)
        now.value = at("10T22:15")
        compose.onNodeWithText("Bedtime 9:15 to 10:15 PM").assertExists()
        now.value = at("10T22:16")
        compose.onNodeWithText("Bedtime, any time now").assertExists()
    }

    @Test
    fun `gone by morning when the night wasn't logged`() {
        val last = sleep("10T19:40", "10T20:25")
        val prediction = prediction(last)
        now.value = at("11T03:44")
        val day = mutableStateOf(false)
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    val pages = CalendarPages(nights + last, zone, null, now.value)
                    if (day.value) {
                        Box(Modifier.height(560.dp)) { DayView(pages.page(pages.today), true, nights + last, null, prediction, now.value, {}, {}, {}) }
                    } else {
                        Column { NextNap(prediction.outlook, prediction.bedtime(now.value), AlertSettings(), now.value, {}, {}) }
                    }
                }
            }
        }
        fun shown() = compose.onAllNodesWithText("edtime", substring = true).fetchSemanticsNodes().size
        assertEquals("the estimate and its reason", 2, shown())
        day.value = true
        assertEquals(1, shown())
        now.value = at("11T03:45")
        assertEquals(0, shown())
        day.value = false
        assertEquals(0, shown())
    }

    @Test
    fun `a sleep that runs past it takes it off the calendar too`() {
        val asleep = sleep("10T19:50", null)
        val prediction = prediction(asleep)
        now.value = at("10T22:30")
        val pages = CalendarPages(nights + asleep, zone, null, now.value)
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    Box(Modifier.height(560.dp)) { DayView(pages.page(pages.today), true, nights + asleep, null, prediction, now.value, {}, {}, {}) }
                }
            }
        }
        compose.onNodeWithContentDescription("Bedtime around 10:00 PM").assertExists()
        now.value = at("10T22:31")
        assertNull(prediction.bedtime(now.value))
        assertEquals(0, compose.onAllNodesWithText("edtime", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `once passed, the calendar puts it at the present, and only today`() {
        val nap = sleep("10T19:40", "10T20:25")
        val prediction = prediction(nap)
        now.value = at("10T22:10")
        val isToday = mutableStateOf(true)
        val pages = CalendarPages(nights + nap, zone, null, now.value)
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    Box(Modifier.height(560.dp)) { DayView(pages.page(pages.today), isToday.value, nights + nap, null, prediction, now.value, {}, {}, {}) }
                }
            }
        }
        val before = compose.onNodeWithContentDescription("Bedtime around 9:45 PM").getUnclippedBoundsInRoot().top
        now.value = at("10T23:10")
        val after = compose.onNodeWithContentDescription("Bedtime, any time now").getUnclippedBoundsInRoot().top
        // 72 dp an hour, from 10:10 to 11:10 PM.
        assertEquals(72f, (after - before).value, 1f)
        isToday.value = false
        assertEquals(0, compose.onAllNodesWithText("edtime", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `with a bedtime of her own`() {
        showHome(prediction(sleep("10T17:45", "10T18:30"), own = LocalTime.of(20, 0)))
        compose.onNodeWithText("Bedtime 7:20 to 8:20 PM").assertExists()
        compose.onNodeWithText("Based on your set bedtime and the last wake-up.", substring = true).assertExists()
    }

    @Test
    fun `the day's plan ends with it`() {
        val nap = sleep("10T18:15", "10T19:00")
        val prediction = prediction(nap)
        val filter = mutableStateOf(CalendarFilter())
        val pages = CalendarPages(nights + nap, zone, null, now.value)
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    Box(Modifier.height(560.dp)) { DayView(pages.page(pages.today), true, nights + nap, null, prediction, now.value, {}, {}, {}, filter.value) }
                }
            }
        }
        compose.onNodeWithText("Likely around 8:20 PM").assertExists()
        compose.onNodeWithContentDescription("Bedtime around 10:00 PM").assertExists()
        filter.value = CalendarFilter(nights = false)
        compose.onNodeWithContentDescription("Bedtime around 10:00 PM").assertDoesNotExist()
    }

    @Test
    fun `while napping it is the usual one, and settings always show what was learned`() {
        val napping = prediction(sleep("10T19:20", null), own = LocalTime.of(21, 0))
        assertEquals(at("10T21:00") to LocalTime.of(22, 0), napping.bedtime?.at to napping.recentBedtime)
        assertNull(prediction(sleep("10T20:40", null)).bedtime)
    }
}
