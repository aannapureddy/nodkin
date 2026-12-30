package app.nodkin.ui.setup

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import app.nodkin.FreshApp
import app.nodkin.NodkinApp
import app.nodkin.ui.NodkinUi
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A new install, from the first screen to Home. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = NodkinApp::class, qualifiers = "w411dp-h914dp-xxhdpi")
class SetupTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<NodkinApp>()
    private val usual = TimeZone.getDefault()

    @After
    fun restoreZone() = TimeZone.setDefault(usual)

    /** Stands in for Android's file picker. Null is the parent backing out of it. */
    private var picked: Uri? = null
    private val picker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, picked as O)
            }
        }
    }

    private fun file(name: String, text: String): Uri = Uri.parse("content://test/$name").also { uri ->
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { text.byteInputStream() }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(text: String) = compose.waitUntil(10_000) { shows(text) }
    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun baby() = runBlocking { app.db.baby().get() }
    private fun sleeps() = runBlocking { app.db.sleeps().all() }

    @Test
    fun `cancel, a wrong file and going back keep the details, and importing lands on Home with an estimate`() {
        val real = Instant.now()
        // It is early afternoon in this zone whenever this runs, so there is a nap to estimate.
        val zone = ZoneOffset.ofHours((13 - real.atZone(ZoneOffset.UTC).hour).let { if (it < -11) it + 24 else it })
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        val now = LocalDateTime.ofInstant(real, zone)
        fun text(at: LocalDateTime) = at.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        fun row(from: LocalDateTime, minutes: Long) = "\"Sleep\",\"${text(from)}\",\"${text(from.plusMinutes(minutes))}\",\"%02d:%02d\",,,,,".format(minutes / 60, minutes % 60)
        val export = file(
            "export.csv",
            "\"Type\",\"Start\",\"End\",\"Duration\",\"Start Condition\",\"Start Location\",\"End Condition\",\"Notes\",\"Logged By\"\n" +
                listOf(row(now.minusHours(4), 60), row(now.minusMinutes(90), 60)).joinToString("\n"),
        )

        val restoring = StateRestorationTester(compose)
        restoring.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { NodkinUi(null, {}, null, {}) }
        }
        wait("Welcome to Nodkin")
        compose.onNode(hasText("Baby's name") and hasSetTextAction()).performTextInput("Testbaby")
        compose.onNodeWithContentDescription("Date of birth", substring = true).performClick()
        compose.onNodeWithContentDescription("Switch to text input mode").performClick()
        val born = now.toLocalDate().minusWeeks(12)
        compose.onNode(hasSetTextAction() and hasText("Date", substring = true)).performTextReplacement(born.format(DateTimeFormatter.ofPattern("MMddyyyy")))
        tap("OK")
        tap("Next")

        wait("Bring in earlier records?")
        listOf("Import from Huckleberry", "Restore a Nodkin backup", "Skip for now").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        assertNull("nothing is saved yet", baby())

        // Backing out of the picker, twice.
        tap("Import from Huckleberry")
        tap("Restore a Nodkin backup")
        compose.onNodeWithText("Skip for now").assertIsDisplayed()

        // The wrong file, for both.
        picked = file("photo.jpg", "not an export")
        tap("Import from Huckleberry")
        wait("isn't a Huckleberry export")
        compose.onNodeWithText("Skip for now").assertIsDisplayed()
        tap("Restore a Nodkin backup")
        compose.waitForIdle()
        assertNull(baby())

        // Android closing the app while the picker is open.
        restoring.emulateSavedInstanceStateRestore()
        wait("Bring in earlier records?")

        // Cancelling the preview comes back here.
        picked = export
        tap("Import from Huckleberry")
        wait("Import 2 sleeps")
        compose.onNodeWithText("Cancel").performClick()
        wait("Bring in earlier records?")
        assertEquals(0, sleeps().size)

        // Going back shows the details as entered.
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        wait("Welcome to Nodkin")
        compose.onNode(hasText("Testbaby")).assertIsDisplayed()
        tap("Next")
        wait("Bring in earlier records?")

        tap("Import from Huckleberry")
        wait("Import 2 sleeps")
        tap("Import 2 sleeps")
        wait("Start nap")
        wait("Imported 2 sleeps")
        assertEquals("Testbaby" to born.toString(), baby()?.let { it.name to it.birthDate })
        assertEquals(2, sleeps().size)
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("likely", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Alert", substring = true).performScrollTo()
    }
}
