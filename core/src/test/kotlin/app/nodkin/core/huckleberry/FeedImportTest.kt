package app.nodkin.core.huckleberry

import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.LastSides
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.SideRow
import app.nodkin.core.feed.VolumeUnit
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rows are the invented ones from the spec. */
class FeedImportTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = at("2026-12-07T10:00")
    private val header = """"Type","Start","End","Duration","Start Condition","Start Location","End Condition","Notes","Logged By""""
    private val rows = """
        "Feed","2026-12-07 09:00","2026-12-07 09:20","00:20","00:08R","Breast","00:12L",,
        "Feed","2026-12-07 06:10","2026-12-07 06:20","00:10","00:10R","Breast",,,
        "Feed","2026-12-07 03:00",,,,"Breast",,,
        "Feed","2026-12-07 01:00",,,"Breast Milk","Bottle","3oz",,
        "Feed","2026-12-07 00:30",,,"Formula","Bottle",,,
        "Feed","2026-12-06 22:00","2026-12-06 22:00","00:00","00:00R","Breast",,,
    """.trimIndent()

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()
    private fun min(minutes: Long): Duration = Duration.ofMinutes(minutes)
    private fun file(rows: String) = checkNotNull(HuckleberryFile.read("$header\n$rows"))
    private fun preview(rows: String, existing: List<Feed> = emptyList()) = FeedImport.preview(file(rows), zone, existing, now)

    @Test
    fun `6 feeds, 1 with both sides, 1 with no side and 1 bottle with no amount`() {
        val preview = preview(rows)
        assertEquals(6, preview.feeds.size)
        assertEquals(listOf(1, 1, 1), listOf(preview.orderNotRecorded, preview.noSide, preview.noAmount))
        assertTrue(preview.problems.isEmpty() && preview.overlapping.isEmpty() && file(rows).skipped.isEmpty())
        val (blank, bottle) = preview.feeds.filter { it.kind == FeedKind.BOTTLE }
        assertEquals(null to Contents.FORMULA, blank.amount to blank.contents)
        assertEquals(Amount(3.0, VolumeUnit.OZ) to Contents.BREAST_MILK, bottle.amount to bottle.contents)
    }

    @Test
    fun `24 - the last sides never guess an order`() {
        val feeds = preview(rows).feeds
        val both = feeds.last()
        assertEquals(min(12) to min(8), both.left to both.right)
        assertNull(both.lastSide)
        val morning = feeds.first { it.start == at("2026-12-07T06:10") }
        assertEquals(listOf(SideRow.OrderNotRecorded(both), SideRow.Known(morning, Side.RIGHT, min(10))), LastSides.of(feeds, 3, now))
        val zero = feeds.first()
        val noSide = feeds.first { it.start == at("2026-12-07T03:00") }
        assertEquals("only minutes in the file count as recorded", listOf(false, true, true), listOf(noSide, zero, morning).map { it.timeRecorded })
        assertEquals("a side with no minutes still counts", listOf(SideRow.Known(zero, Side.RIGHT, min(0))), LastSides.sides(zero, now))
    }

    @Test
    fun `25 - the same file again adds nothing, even after edits`() {
        val saved = preview(rows).feeds
        val again = preview(rows, saved)
        assertEquals(0 to 6, again.feeds.size to again.duplicates)
        val edited = saved.map {
            when {
                it.kind == FeedKind.BOTTLE && it.amount == null -> it.copy(amount = Amount(2.0, VolumeUnit.OZ))
                it.end != null && it.lastSide == null -> it.copy(lastSide = Side.LEFT, left = min(14))
                else -> it
            }
        }
        assertEquals(0 to 6, preview(rows, edited).let { it.feeds.size to it.duplicates })
        val longer = "$rows\n\"Feed\",\"2026-12-07 09:40\",,,\"Formula\",\"Bottle\",\"60ml\",,"
        assertEquals(listOf(at("2026-12-07T09:40")), preview(longer, saved).feeds.map { it.start })
    }

    @Test
    fun `two bottles in one minute are both kept, exact copies are not`() {
        val milk = """"Feed","2026-12-07 01:00",,,"Breast Milk","Bottle","60ml",,"""
        val formula = """"Feed","2026-12-07 01:00",,,"Formula","Bottle","30.5 ml",,"""
        val first = preview("$milk\n$formula\n$milk")
        assertEquals(2 to 1, first.feeds.size to first.duplicates)
        assertEquals(1 to 1, preview("$milk\n$formula", first.feeds.take(1)).let { it.feeds.size to it.duplicates })
    }

    @Test
    fun `a side remembered during a feed in the file is the same feed`() {
        val sideOnly = FeedRules.typed("mine", at("2026-12-07T09:07"), zone, min(0), min(0), Side.RIGHT, now)
        val preview = preview(rows, listOf(sideOnly))
        assertEquals(listOf(at("2026-12-07T09:00")), preview.alreadyLogged.map { it.start })
    }

    @Test
    fun `a feed already logged in Nodkin is kept, and the file's copy is listed`() {
        val timed = FeedRules.typed("mine", at("2026-12-07T09:03"), zone, min(11), min(8), Side.RIGHT, now)
        val bottle = Feed("b", FeedKind.BOTTLE, at("2026-12-07T01:05"), zone, amount = Amount(90.0, VolumeUnit.ML))
        val preview = preview(rows, listOf(timed, bottle))
        assertEquals(4, preview.feeds.size)
        assertEquals(listOf(at("2026-12-07T01:00"), at("2026-12-07T09:00")), preview.alreadyLogged.map { it.start })
        val later = bottle.copy(start = at("2026-12-07T01:06"))
        assertEquals("more than 5 minutes apart is another bottle", 6, preview(rows, listOf(later)).feeds.size)
        val running = FeedTimer.start("r", Side.LEFT, at("2026-12-07T09:10"), zone)
        assertEquals(5, preview(rows, listOf(running)).feeds.size)
    }

    @Test
    fun `feeds that overlap each other are kept and listed`() {
        val other = """"Feed","2026-12-07 09:10","2026-12-07 09:30","00:20","00:20L","Breast",,,"""
        val touching = """"Feed","2026-12-07 06:20","2026-12-07 06:25","00:05","00:05L","Breast",,,"""
        val preview = preview("$rows\n$other\n$touching")
        assertEquals(8, preview.feeds.size)
        assertEquals(listOf(at("2026-12-07T09:00"), at("2026-12-07T09:10")), preview.overlapping.map { it.start })
    }

    @Test
    fun `rows that make no sense are listed, not guessed`() {
        val preview = preview(
            """
            "Feed","soon",,,"Formula","Bottle","60ml",,
            "Feed","2026-12-07 09:00","later","00:20","00:20L","Breast",,,
            "Feed","2026-12-07 09:00","2026-12-07 08:00","00:20","00:20L","Breast",,,
            "Feed","2026-12-07 10:01",,,"Formula","Bottle","60ml",,
            "Feed","2026-12-07 08:00",,,"Goat milk","Bottle","0ml","Spat up",
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                FeedImportProblem.BadTime("soon", ""),
                FeedImportProblem.BadTime("2026-12-07 09:00", "later"),
                FeedImportProblem.EndBeforeStart("2026-12-07 09:00", "2026-12-07 08:00"),
            ),
            preview.problems.take(3),
        )
        assertTrue(preview.problems[3] is FeedImportProblem.InTheFuture)
        val odd = preview.feeds.single()
        assertEquals(null to "Spat up\nGoat milk", odd.amount to odd.notes)
    }

    @Test
    fun `a feed that is neither breast nor bottle is skipped`() {
        val file = file(""""Feed","2026-12-07 08:00",,,,,,,""")
        assertEquals(0 to mapOf("Feed" to 1), file.feeds.size to file.skipped)
    }

    @Test
    fun `an hour that happens twice follows the logged duration`() {
        // Clocks went back at 2:00 AM on November 1, 2026.
        val feed = preview(""""Feed","2026-11-01 01:50","2026-11-01 01:10","00:20","00:20L","Breast",,,""").feeds.single()
        assertEquals(min(20), Duration.between(feed.start, feed.end))
    }
}
