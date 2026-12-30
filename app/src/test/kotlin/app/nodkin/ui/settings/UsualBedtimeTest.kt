package app.nodkin.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.nodkin.NodkinApp
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.ClockFormat
import app.nodkin.data.Prediction
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.Today
import app.nodkin.ui.rememberTimeText
import app.nodkin.ui.theme.NodkinTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Usual bedtime" in Settings, after invented nights that began at 9:30, 10:00 and 10:10 PM. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class UsualBedtimeTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("America/Los_Angeles")
    private val today = LocalDate.of(2026, 12, 10)
    private val saved = mutableListOf<LocalTime?>()
    private val nights = listOf("21:30", "22:00", "22:10").mapIndexed { index, time ->
        val start = today.minusDays(3L - index).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
        Sleep(time, start, zone, start.plusSeconds(8 * 3600), zone, SleepType.NIGHT)
    }

    private fun show(own: LocalTime? = null, nights: List<Sleep> = this.nights) {
        val baby = Baby("Test", LocalDate.of(2026, 9, 1), usualBedtime = own)
        val prediction = Prediction(Outlook.NothingLogged, baby, PredictionConfig(), nights)
        val state = MainState(baby, ClockFormat.HOURS_12, null, null, Today(today, zone, emptyList()), prediction, null, AlertSettings())
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    SettingsScreen(state, "test", null, {}, {}, {}, { saved += it }, {}, {}, {}, {}, {})
                }
            }
        }
    }

    private fun open() = compose.onNode(hasText("Usual bedtime") and hasClickAction()).performScrollTo().performClick()
    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun `Automatic shows what was learned, and her own starts from it`() {
        show()
        compose.onNodeWithText("Automatic\nRecent bedtimes: around 10:00 PM", substring = true).assertExists()
        open()
        tap("My own")
        compose.onNodeWithContentDescription("Usual bedtime, 10:00 PM").assertExists()
        tap("Save")
        assertEquals(listOf<LocalTime?>(LocalTime.of(22, 0)), saved)
    }

    @Test
    fun `a time she set is shown, can be changed, and Automatic clears it`() {
        show(own = LocalTime.of(20, 15))
        compose.onNodeWithText("8:15 PM", substring = true).assertExists()
        open()
        compose.onNodeWithContentDescription("Usual bedtime, 8:15 PM").performClick()
        compose.onNodeWithContentDescription("9 o'clock").performClick()
        tap("OK")
        compose.onNodeWithContentDescription("Usual bedtime, 9:15 PM").assertExists()
        tap("Save")
        open()
        compose.onNode(hasText("Automatic") and isSelectable()).performClick()
        tap("Save")
        assertEquals(listOf(LocalTime.of(21, 15), null), saved)
    }

    @Test
    fun `two nights aren't enough`() {
        show(nights = nights.drop(1))
        compose.onNodeWithText("Log 3 nights to see a bedtime estimate.", substring = true).assertExists()
    }
}
