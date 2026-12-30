package app.nodkin.ui.reports

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.nodkin.core.report.DayTotal
import app.nodkin.core.report.Report
import app.nodkin.core.sleep.Night
import app.nodkin.data.ClockFormat
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.rememberTimeText
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinTheme
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Invented totals: every day has 3 h 15 min of naps and 9 h 40 min at night. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h914dp-xxhdpi")
class SleepAmountsTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 8)
    private val naps = Duration.ofMinutes(195)
    private val night = Duration.ofMinutes(580)
    private val report = Report((6L downTo 0).map { DayTotal(today.minusDays(it), 3, naps, night) }, naps + night, naps, night, 3.0, Duration.ofMinutes(65), null, listOf(Night(today.minusDays(1), night, emptyList())))

    @Before
    fun show() = compose.setContent {
        NodkinTheme {
            CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, ZoneId.of("America/Los_Angeles"))) {
                Column(Modifier.verticalScroll(rememberScrollState())) { SleepAmounts(report, today) }
            }
        }
    }

    /** The share of a full day's bar in each color, from top to bottom. */
    private fun bar(spoken: String): Pair<Int, Int> {
        val pixels = compose.onNodeWithContentDescription(spoken).performScrollTo().captureToImage().toPixelMap()
        val column = (0 until pixels.height).map { pixels[pixels.width / 2, it] }
        val first = column.count { it == NodkinColors.Sleep }
        val second = column.count { it == NodkinColors.Night }
        return (first * 100.0 / (first + second)).toInt() to (second * 100.0 / (first + second)).toInt()
    }

    @Test
    fun `all splits each day in two and writes both amounts out`() {
        val (nap, dark) = bar("Monday, December 7, 3 naps, 3 hours 15 minutes, Night 9 hours 40 minutes")
        assertEquals("195 of 775 minutes", listOf(25, 74), listOf(nap, dark))
        compose.onNodeWithText("Average 12 h 55 min a day").assertIsDisplayed()
        compose.onNodeWithContentDescription("Yesterday, 3 naps, 3 hours 15 minutes, Night 9 hours 40 minutes").performScrollTo().assertIsDisplayed()
    }

    /** Drawn above each bar, and left out of what a screen reader says, so checked here. */
    @Test
    fun `the hours above the bars belong to the chosen view`() {
        val day = report.days.first()
        assertEquals(listOf(3.25, 9.67, 12.92), listOf(SleepView.NAPS, SleepView.NIGHTS, SleepView.ALL).map { Math.round(it.hours(day) * 100) / 100.0 })
    }

    @Test
    fun `naps shows only naps`() {
        choose("Naps")
        compose.onNodeWithText("Average 3 h 15 min a day").assertIsDisplayed()
        assertEquals(100 to 0, bar("Monday, December 7, 3 naps, 3 hours 15 minutes"))
        compose.onNodeWithContentDescription("Yesterday, 3 naps, 3 hours 15 minutes").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `nights shows only nights`() {
        choose("Nights")
        compose.onNodeWithText("Average 9 h 40 min a day").assertIsDisplayed()
        // The bar's thin edge is in the other color.
        assertTrue(bar("Monday, December 7, Night 9 hours 40 minutes").second >= 98)
        compose.onNodeWithContentDescription("Yesterday, Night, 9 hours 40 minutes asleep").performScrollTo().assertIsDisplayed()
    }

    private fun choose(view: String) = compose.onNodeWithText(view).performClick()
}
