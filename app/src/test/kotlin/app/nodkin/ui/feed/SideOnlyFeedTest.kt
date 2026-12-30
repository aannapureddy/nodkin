package app.nodkin.ui.feed

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import app.nodkin.FreshApp
import app.nodkin.NodkinApp
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedReport
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.core.sleep.CalendarPages
import app.nodkin.data.ClockFormat
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.calendar.FeedLane
import app.nodkin.ui.rememberTimeText
import app.nodkin.ui.reports.FeedReportView
import app.nodkin.ui.theme.NodkinTheme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class FreshModels(activity: ComponentActivity) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory by activity {
    override val viewModelStore = ViewModelStore()
}

/** Adds a past feed as the parent would, then looks at it everywhere it shows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class SideOnlyFeedTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()

    private fun saved() = runBlocking { app.db.feeds().all() }
    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun says(text: String) = compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun choose(side: String) = compose.onNode(hasText(side) and isSelectable()).performScrollTo().performClick()

    private enum class Page { ADD, SHOW, EDIT }

    @Test
    fun `only a side is saved, shown as not recorded, and can be given minutes later`() {
        val page = mutableStateOf(Page.ADD)
        val zone = ZoneId.systemDefault()
        val nothing = FeedActions({}, { _, _ -> }, {}, {}, {}, {})
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    val feeds by app.feeds.recentBreast.collectAsState(emptyList<Feed>())
                    when (page.value) {
                        // Each screen has its own model, as it does in the app.
                        Page.ADD, Page.EDIT -> key(page.value) {
                            val owner = remember { FreshModels(compose.activity) }
                            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                                EditFeedScreen(if (page.value == Page.ADD) null else saved().single().id, {}, { page.value = Page.SHOW }, {})
                            }
                        }
                        Page.SHOW -> Column {
                            val now = Instant.now()
                            FeedCard(FeedsState(recent = feeds), now, nothing)
                            val today = now.atZone(zone).toLocalDate()
                            FeedReportView(FeedReport.days(feeds, today, 7, VolumeUnit.ML, now), VolumeUnit.ML, today)
                            val pages = CalendarPages(emptyList(), zone, null, now)
                            Box(Modifier.fillMaxWidth().height(200.dp)) { FeedLane(pages.page(pages.today), feeds, now) {} }
                        }
                    }
                }
            }
        }

        // Neither a side nor minutes.
        compose.waitUntil(10_000) { shows("Save feed") }
        choose("Not sure")
        compose.onNodeWithText("Save feed").performClick()
        compose.waitUntil(10_000) { shows("Choose a side or add minutes.") }
        assertEquals(0, saved().size)

        choose("Right")
        compose.onNodeWithText("Save feed").performClick()
        compose.waitUntil(10_000) { says("Last side, right, time not recorded.") }
        assertEquals(null to null, saved().single().let { it.leftSeconds to it.rightSeconds })
        compose.onNodeWithText("1 feed without minutes.", substring = true).assertExists()
        assertTrue("the calendar", says("M, Right, time not recorded"))
        compose.onNodeWithText("Right, time not recorded", useUnmergedTree = true).assertExists()
        assertEquals("the calendar's letter", 1, compose.onAllNodesWithText("R", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("L", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue("the day in the report", says("1 feed, 1 without minutes"))

        page.value = Page.EDIT
        compose.waitUntil(10_000) { shows("Save changes") }
        compose.onNodeWithContentDescription("Right, min").performTextInput("9")
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil(10_000) { says("Last side, right, 9 minutes.") }
        assertEquals(0L to 540L, saved().single().let { it.leftSeconds to it.rightSeconds })
        assertEquals(0, compose.onAllNodesWithText("without minutes", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `Home shows a feed with only a side that started after the running one`() {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        fun ago(minutes: Long) = now.minus(Duration.ofMinutes(minutes))
        val running = FeedTimer.start("r", Side.LEFT, ago(35), zone)
        val right = FeedRules.typed("s", ago(30), zone, Duration.ZERO, Duration.ZERO, Side.RIGHT, now)
        val older = FeedRules.typed("o", ago(200), zone, Duration.ofMinutes(12), Duration.ZERO, Side.LEFT, now)
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    FeedCard(FeedsState(running = running, recent = listOf(right, running, older)), now, FeedActions({}, { _, _ -> }, {}, {}, {}, {}))
                }
            }
        }
        compose.onNodeWithText("Right, time not recorded", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Left, 12 min", useUnmergedTree = true).assertExists()
        assertEquals("the running side isn't listed twice", false, says("in this feed"))
    }

    @Test
    fun `Home keeps the other side of the running feed`() {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        fun ago(minutes: Long) = now.minus(Duration.ofMinutes(minutes))
        val running = FeedTimer.time(FeedTimer.start("r", Side.LEFT, ago(35), zone), Side.RIGHT, ago(5))
        compose.setContent {
            NodkinTheme {
                CompositionLocalProvider(LocalTimeText provides rememberTimeText(ClockFormat.HOURS_12, zone)) {
                    FeedCard(FeedsState(running = running, recent = listOf(running)), now, FeedActions({}, { _, _ -> }, {}, {}, {}, {}))
                }
            }
        }
        compose.onNodeWithText("Left, 30 min", useUnmergedTree = true).assertExists()
        assertEquals("the side being timed isn't listed twice", 1, compose.onAllNodesWithContentDescription("in this feed", substring = true).fetchSemanticsNodes().size)
    }
}
