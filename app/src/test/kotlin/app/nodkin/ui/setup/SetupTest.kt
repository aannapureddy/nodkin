package app.nodkin.ui.setup

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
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
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import app.nodkin.FreshApp
import app.nodkin.NodkinApp
import app.nodkin.core.sleep.SleepType
import app.nodkin.data.Baby
import app.nodkin.data.toEntity
import app.nodkin.ui.NodkinUi
import app.nodkin.ui.imports.ImportViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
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

    private lateinit var now: LocalDateTime

    private fun export(): Uri {
        fun text(at: LocalDateTime) = at.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        fun row(from: LocalDateTime, minutes: Long) = "\"Sleep\",\"${text(from)}\",\"${text(from.plusMinutes(minutes))}\",\"%02d:%02d\",,,,,".format(minutes / 60, minutes % 60)
        return file(
            "export.csv",
            "\"Type\",\"Start\",\"End\",\"Duration\",\"Start Condition\",\"Start Location\",\"End Condition\",\"Notes\",\"Logged By\"\n" +
                listOf(row(now.minusHours(4), 60), row(now.minusMinutes(90), 60)).joinToString("\n"),
        )
    }

    /** It is early afternoon in this zone whenever this runs, so there is a nap to estimate. */
    @Before
    fun makeItAfternoon() {
        val real = Instant.now()
        val zone = ZoneOffset.ofHours((13 - real.atZone(ZoneOffset.UTC).hour).let { if (it < -11) it + 24 else it })
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        now = LocalDateTime.ofInstant(real, zone)
    }

    private val screen: @Composable () -> Unit = {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { NodkinUi(null, {}, null, {}) }
    }
    private val born get() = now.toLocalDate().minusWeeks(12)

    private fun enterDetails(name: String = "Testbaby") {
        wait("Welcome to Nodkin")
        compose.onNode(hasText("Baby's name") and hasSetTextAction()).performTextInput(name)
        enterBirth(born)
        tap("Next")
        wait("Bring in earlier records?")
    }

    private fun enterBirth(date: LocalDate) {
        compose.onNodeWithContentDescription("Date of birth", substring = true).performClick()
        compose.onNodeWithContentDescription("Switch to text input mode").performClick()
        compose.onNode(hasSetTextAction() and hasText("Date", substring = true)).performTextReplacement(date.format(DateTimeFormatter.ofPattern("MMddyyyy")))
        tap("OK")
    }

    /** Gives reading a file, which hops between threads, time to reach the screen. */
    private fun letItFinish() = repeat(20) {
        Thread.sleep(50)
        compose.waitForIdle()
    }

    private fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `cancel, a wrong file and going back keep the details, and importing lands on Home with an estimate`() {
        val export = export()
        val restoring = StateRestorationTester(compose)
        restoring.setContent(screen)
        enterDetails()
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
        back()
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

    @Test
    fun `skipping saves the details and opens Home`() {
        compose.setContent(screen)
        enterDetails()
        tap("Skip for now")
        wait("Start nap")
        assertEquals("Testbaby" to born.toString(), baby()?.let { it.name to it.birthDate })
    }

    @Test
    fun `a backup can be restored from the three choices`() {
        runBlocking { app.db.baby().put(Baby("Restored", born).toEntity(Instant.now())) }
        picked = file("backup.json", runBlocking { app.backups.export().also { app.backups.deleteEverything() } })
        compose.setContent(screen)
        enterDetails()
        tap("Restore a Nodkin backup")
        wait("Restore this backup?")
        compose.onNode(hasText("Restore") and hasClickAction()).performClick()
        wait("Start nap")
        assertEquals("Restored", baby()?.name)
    }

    @Test
    fun `back in the preview returns to the choices`() {
        val export = export()
        compose.setContent(screen)
        enterDetails()
        picked = export
        tap("Import from Huckleberry")
        wait("Import 2 sleeps")
        back()
        wait("Bring in earlier records?")
        assertEquals(false, shows("Import 2 sleeps"))
    }

    @Test
    fun `a file that opens slowly never brings back details corrected since`() {
        val export = export()
        val slow = Uri.parse("content://test/slow.csv")
        val arrived = CountDownLatch(1)
        shadowOf(app.contentResolver).registerInputStreamSupplier(slow) {
            arrived.await(20, TimeUnit.SECONDS)
            checkNotNull(app.contentResolver.openInputStream(export))
        }
        compose.setContent(screen)
        enterDetails("Tset")
        picked = slow
        tap("Import from Huckleberry")
        back()
        wait("Welcome to Nodkin")
        compose.onNode(hasText("Tset") and hasSetTextAction()).performTextReplacement("Testbaby")
        tap("Next")
        wait("Bring in earlier records?")
        arrived.countDown()
        letItFinish()
        assertEquals("the parent left that file", true, shows("Skip for now"))

        picked = export
        tap("Import from Huckleberry")
        wait("Import 2 sleeps")
        tap("Import 2 sleeps")
        wait("Start nap")
        assertEquals("Testbaby", baby()?.name)
    }

    @Test
    fun `a file still being read is dropped when the parent goes back`() {
        val export = export()
        val slow = Uri.parse("content://test/slow.csv")
        val arrived = CountDownLatch(1)
        shadowOf(app.contentResolver).registerInputStreamSupplier(slow) {
            arrived.await(20, TimeUnit.SECONDS)
            checkNotNull(app.contentResolver.openInputStream(export))
        }
        compose.setContent(screen)
        enterDetails()
        picked = slow
        tap("Import from Huckleberry")
        back()
        wait("Welcome to Nodkin")
        tap("Next")
        wait("Bring in earlier records?")
        arrived.countDown()
        letItFinish()
        assertEquals(true, shows("Skip for now"))
    }

    @Test
    fun `a preview left behind before deleting everything doesn't come back in setup`() {
        runBlocking { app.db.baby().put(Baby("Earlier", born).toEntity(Instant.now())) }
        val model = ViewModelProvider(compose.activity)[ImportViewModel::class.java]
        compose.setContent(screen)
        wait("Start nap")
        val export = export()
        compose.runOnUiThread { model.open(export, onReady = {}, onProblem = {}) }
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            model.preview != null
        }
        runBlocking { app.backups.deleteEverything() }

        enterDetails()
        assertEquals(true, shows("Skip for now"))
        picked = export
        tap("Import from Huckleberry")
        wait("Import 2 sleeps")
        tap("Import 2 sleeps")
        wait("Start nap")
        assertEquals("Testbaby", baby()?.name)
        assertEquals(2, sleeps().size)
    }

    @Test
    fun `closing right after a change leaves no preview`() {
        val model = ViewModelProvider(compose.activity)[ImportViewModel::class.java]
        val export = export()
        val details = Baby("Testbaby", born, usualBedtime = LocalTime.of(now.hour, 0).minusHours(1))
        compose.runOnUiThread { model.open(export, details, onReady = {}, onProblem = {}) }
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            model.preview != null
        }
        assertEquals("the bedtime typed in setup counts", true, checkNotNull(model.preview).sleeps.sleeps.any { it.type == SleepType.NIGHT })
        compose.runOnUiThread {
            model.setZone(ZoneOffset.UTC)
            model.close()
        }
        letItFinish()
        assertNull(model.preview)
    }
}
