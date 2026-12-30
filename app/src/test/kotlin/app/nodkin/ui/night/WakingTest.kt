package app.nodkin.ui.night

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.nodkin.FreshApp
import app.nodkin.MainActivity
import app.nodkin.NodkinApp
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.Side
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.Waking
import app.nodkin.data.Baby
import app.nodkin.data.SaveResult
import app.nodkin.data.toEntity
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Wakings in the whole app, on an invented morning: it is 7:10 AM and the baby woke at 6:40. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class WakingTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val usual = TimeZone.getDefault()
    private val now = Instant.now()
    private lateinit var zone: ZoneOffset
    private lateinit var today: LocalDate

    /** The clock can't be set, so the time zone is chosen instead. In whole minutes, or Java quietly uses GMT. */
    @Before
    fun makeItMorning() {
        var minutes = 7 * 60 + 10 - now.atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay() / 60
        if (minutes < -12 * 60) minutes += 24 * 60
        zone = ZoneOffset.ofTotalSeconds(minutes * 60)
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        assertEquals(zone, ZoneId.systemDefault().rules.getOffset(now))
        today = now.atZone(zone).toLocalDate()
        runBlocking { app.db.baby().put(Baby("Testbaby", today.minusWeeks(16)).toEntity(now)) }
    }

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    private fun at(daysAgo: Long, time: String): Instant = today.minusDays(daysAgo).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
    private fun save(from: Instant, to: Instant, notes: String = "", type: SleepType = SleepType.NIGHT) = runBlocking {
        (app.sleeps.save(Sleep("$from", from, zone, to, zone, type, notes = notes)) as SaveResult.Saved).sleep
    }

    private fun stored() = runBlocking { app.db.sleeps().all() }.sortedBy { it.startMs }
    private fun spans() = stored().map { Instant.ofEpochMilli(it.startMs) to it.endMs?.let(Instant::ofEpochMilli) }
    private fun alert() = checkNotNull(app.napAlerts.store.due).let { listOf(it.napAt, it.alertAt) }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() ||
        compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(text: String) = compose.waitUntil(10_000) { shows(text) }
    private fun tap(text: String) = compose.onNode((hasText(text) or hasContentDescription(text)) and hasClickAction()).performClick()

    private fun openLastNight() {
        wait("Calendar")
        compose.onNodeWithText("Calendar").performClick()
        wait("Previous day")
        compose.onNodeWithContentDescription("Previous day").performClick()
    }

    @Test
    fun `the calendar shows wakings, and removing one can be undone exactly`() {
        save(at(1, "20:30"), at(0, "01:10"), notes = "First")
        save(at(0, "01:35"), at(0, "04:20"), notes = "Second")
        save(at(0, "04:40"), at(0, "06:40"))
        val before = stored()
        val alert = alert()
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("Night, 9 h 25 min asleep, 2 wakings, 45 min awake")
            assertEquals("a screen reader hears whole words", 1, compose.onAllNodesWithContentDescription("Night, 9 hours 25 minutes asleep, 2 wakings, 45 minutes awake").fetchSemanticsNodes().size)
            compose.onNodeWithText("Awake 25 min", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            assertEquals("no add button in a waking", false, shows("Add a sleep, 1:10"))

            compose.onNodeWithContentDescription("Awake 25 minutes, 1:10 to 1:35 AM", substring = true).performClick()
            wait("Edit waking")
            tap("Remove waking")
            wait("Waking removed")
            wait("Night, 9 h 50 min asleep, 1 waking, 20 min awake")
            assertEquals(listOf(at(1, "20:30") to at(0, "04:20"), at(0, "04:40") to at(0, "06:40")), spans())
            assertEquals("First\nSecond", stored().first().notes)
            assertEquals(alert, alert())

            tap("Undo")
            wait("Night, 9 h 25 min asleep, 2 wakings, 45 min awake")
            assertEquals(before, stored())
            assertEquals(alert, alert())
        }
    }

    @Test
    fun `undo leaves a night alone that has changed since`() = runBlocking {
        val waking = Waking(save(at(1, "20:30"), at(0, "02:00")), save(at(0, "02:20"), at(0, "06:40")))
        val removed = checkNotNull(app.sleeps.removeWaking(waking))
        app.sleeps.save(removed.joined.copy(notes = "Added later"))
        val changed = stored()
        assertEquals(false, app.sleeps.putBackWaking(removed))
        assertEquals(changed, stored())
        assertNull("the waking is gone", app.sleeps.removeWaking(waking))
        assertEquals(changed, stored())
    }

    private fun pick(label: String, hour: Int, minute: Int) {
        compose.onNode(hasContentDescription("$label, ", substring = true) and hasClickAction()).performScrollTo().performClick()
        wait("OK")
        // The dial's own numbers, because dragging a clock hand can't be done here.
        compose.onAllNodesWithContentDescription("$hour o'clock").onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Select minutes").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("$minute minutes").onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        tap("OK")
        compose.waitUntil(10_000) { !shows("OK") }
    }

    @Test
    fun `adding a waking on the edit screen splits the sleep, once the times are inside it`() {
        val whole = save(at(1, "20:30"), at(0, "06:40"), notes = "New blanket")
        val alert = alert()
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("Night, 10 h 10 min asleep")
            assertEquals(false, shows("waking"))
            compose.onAllNodesWithContentDescription("Night sleep, 8:30 PM to 6:40 AM", substring = true).onFirst().performScrollTo().performClick()
            wait("Add a waking")
            compose.onNodeWithText("Add a waking").performScrollTo().performClick()
            wait("Asleep again")

            pick("Asleep again", 1, 0)
            compose.onNodeWithText("Save changes").performClick()
            wait("Pick times inside this sleep.")
            assertEquals("nothing is saved", listOf(whole.start to whole.end), spans())

            pick("Awake from", 2, 0)
            pick("Asleep again", 2, 20)
            compose.onNodeWithText("Save changes").performClick()
            wait("Night, 9 h 50 min asleep, 1 waking, 20 min awake")
            assertEquals(listOf(at(1, "20:30") to at(0, "02:00"), at(0, "02:20") to at(0, "06:40")), spans())
            assertEquals(listOf("New blanket", ""), stored().map { it.notes })
            assertEquals(alert, alert())
        }
    }

    @Test
    fun `editing a waking moves both sleeps`() {
        save(at(1, "20:30"), at(0, "02:00"))
        save(at(0, "02:20"), at(0, "06:40"))
        val ids = stored().map { it.id }
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("1 waking, 20 min awake")
            compose.onNodeWithContentDescription("Awake 20 minutes, 2:00 to 2:20 AM", substring = true).performScrollTo().performClick()
            wait("Edit waking")
            tap("Edit waking")
            wait("Asleep again")
            pick("Asleep again", 7, 0)
            tap("Save")
            wait("Pick times inside this sleep.")
            pick("Asleep again", 2, 40)
            tap("Save")
            wait("1 waking, 40 min awake")
            assertEquals(listOf(at(1, "20:30") to at(0, "02:00"), at(0, "02:40") to at(0, "06:40")), spans())
            assertEquals(ids, stored().map { it.id })
        }
    }

    @Test
    fun `a short waking is easy to tap, hides with Nights and is read out in Week`() {
        save(at(1, "20:30"), at(0, "02:00"))
        save(at(0, "02:08"), at(0, "06:40"))
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("1 waking, 8 min awake")
            val waking = compose.onNodeWithContentDescription("Awake 8 minutes, 2:00 to 2:08 AM", substring = true).performScrollTo()
            assertTrue("${waking.getBoundsInRoot().height}", waking.getBoundsInRoot().height >= 39.dp)
            val nights = compose.onNode(hasText("Nights") and isToggleable())
            nights.performClick()
            compose.waitUntil(10_000) { !shows("Awake 8") }
            nights.performClick()
            wait("Awake 8 minutes")
            compose.onNodeWithText("Week").performClick()
            wait("Night, 10 hours 2 minutes asleep, 1 waking, 8 minutes awake")
        }
    }

    @Test
    fun `choosing Nap drops a waking that was being added`() {
        save(at(1, "20:30"), at(0, "06:40"))
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("Night, 10 h 10 min asleep")
            compose.onAllNodesWithContentDescription("Night sleep, 8:30 PM to 6:40 AM", substring = true).onFirst().performScrollTo().performClick()
            wait("Add a waking")
            compose.onNodeWithText("Add a waking").performScrollTo().performClick()
            wait("Asleep again")
            fun choose(type: String) = compose.onNode(hasText(type) and isSelectable()).performScrollTo().performClick()
            choose("Nap")
            compose.waitUntil(10_000) { !shows("Asleep again") && !shows("Add a waking") }
            choose("Night")
            wait("Add a waking")
            assertEquals(false, shows("Asleep again"))
        }
    }

    @Test
    fun `naps and unfinished sleeps don't offer a waking, and a feed doesn't make one`() {
        save(at(1, "13:00"), at(1, "14:00"), type = SleepType.NAP)
        save(at(1, "20:30"), at(0, "06:40"))
        runBlocking { app.feeds.save(FeedRules.typed("f", at(0, "02:00"), zone, Duration.ofMinutes(9), Duration.ZERO, Side.LEFT, now)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("Night, 10 h 10 min asleep")
            wait("2:00 AM, left 9 minutes")
            assertEquals(false, shows("Awake") || shows("waking"))
            compose.onNodeWithContentDescription("Nap, 1:00 to 2:00 PM", substring = true).performScrollTo().performClick()
            wait("Woke up")
            assertEquals(false, shows("Add a waking"))
        }
    }

    @Test
    fun `the Nights report lists each night with its wakings and no judgement`() {
        save(at(2, "20:30"), at(1, "06:40"))
        save(at(1, "20:30"), at(0, "01:10"))
        save(at(0, "01:35"), at(0, "06:40"))
        ActivityScenario.launch(MainActivity::class.java).use {
            wait("Reports")
            compose.onNodeWithText("Reports").performClick()
            wait("Nights")
            compose.onNode(hasText("Nights") and hasClickAction()).performScrollTo().performClick()
            wait("Night by night")
            compose.onNodeWithContentDescription("Yesterday, Night, 9 hours 45 minutes asleep, 1 waking, 25 minutes awake").performScrollTo().assertIsDisplayed()
            wait("Night, 10 hours 10 minutes asleep")
            listOf("score", "target", "good night", "goal", "0 wakings").forEach { assertEquals(it, false, shows(it)) }
        }
    }

    @Test
    fun `stop and start record a waking with no question, and Up for the day doesn't`() = runBlocking {
        // Asleep since 1:35, after a stop at 1:10. These are the same calls the buttons and the notification make.
        save(at(1, "20:30"), at(0, "01:10"))
        val running = (app.sleeps.save(Sleep("late", at(0, "01:35"), zone, type = SleepType.NIGHT)) as SaveResult.Saved).sleep
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("1 waking, 25 min awake")
            compose.onAllNodesWithContentDescription("Night sleep, 1:35 AM to now", substring = true).onFirst().performScrollTo().performClick()
            wait("Baby is awake")
            assertEquals("a running sleep opens its timer", false, shows("Add a waking"))
        }
        app.sleeps.stop(running.id)
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(stored().last().endMs)
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("1 waking, 25 min awake")
        }
        Unit
    }

    @Test
    fun `a short waking leaves room to tap the sleep that just began after it`() {
        save(at(1, "20:30"), at(0, "06:50"))
        runBlocking { app.sleeps.save(Sleep("late", at(0, "06:55"), zone, type = SleepType.NIGHT)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            // Until the wake-up is logged, the page turns at 6 AM, so both sides of this are on today's.
            wait("Calendar")
            compose.onNodeWithText("Calendar").performClick()
            wait("Awake 5 minutes")
            val before = compose.onNodeWithContentDescription("Night sleep, 8:30 PM", substring = true).fetchSemanticsNode()
            val waking = compose.onNodeWithContentDescription("Awake 5 minutes", substring = true).fetchSemanticsNode()
            val minute = before.size.height / 50f
            val covered = waking.positionInRoot.y + waking.size.height - (before.positionInRoot.y + 55 * minute)
            // About 15 minutes so far. A third of that at most.
            assertTrue("covers ${covered / minute} minutes", covered / minute in 0f..6f)
        }
    }

    @Test
    fun `after removing two wakings in a row, Undo brings back the second`() {
        save(at(1, "20:30"), at(0, "01:10"))
        save(at(0, "01:35"), at(0, "04:20"))
        save(at(0, "04:40"), at(0, "06:40"))
        ActivityScenario.launch(MainActivity::class.java).use {
            openLastNight()
            wait("2 wakings")
            fun remove(waking: String) {
                compose.onNodeWithContentDescription(waking, substring = true).performScrollTo().performClick()
                wait("Edit waking")
                tap("Remove waking")
            }
            remove("Awake 25 minutes")
            wait("Night, 9 h 50 min asleep, 1 waking")
            remove("Awake 20 minutes")
            wait("10 h 10 min asleep")
            // The night can change on screen a moment before the message does.
            repeat(20) {
                Thread.sleep(25)
                compose.waitForIdle()
            }
            assertEquals(1, compose.onAllNodesWithText("Undo").fetchSemanticsNodes().size)
            tap("Undo")
            wait("Night, 9 h 50 min asleep, 1 waking")
            assertEquals(listOf(at(1, "20:30") to at(0, "04:20"), at(0, "04:40") to at(0, "06:40")), spans())
        }
    }
}
