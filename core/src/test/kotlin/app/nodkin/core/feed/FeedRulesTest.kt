package app.nodkin.core.feed

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The last-side, overlap and bottle tests from the feed spec. The data is invented. */
class FeedRulesTest {
    private val zone = ZoneId.of("America/Los_Angeles")

    private fun at(time: String, day: Int = 7): Instant = LocalDate.of(2026, 12, day).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
    private fun min(minutes: Long): Duration = Duration.ofMinutes(minutes)
    private val now = at("14:47")

    private fun breast(time: String, left: Long, right: Long, last: Side? = null) =
        FeedRules.typed(time, at(time), zone, min(left), min(right), last, now)

    private fun bottle(time: String, amount: Amount?) = Feed(time, FeedKind.BOTTLE, at(time), zone, amount = amount)

    private fun known(feed: Feed, side: Side, minutes: Long) = SideRow.Known(feed, side, min(minutes))

    @Test
    fun `11 and 12 - the last three sides, whatever bottles came between`() {
        val morning = breast("10:02", 11, 0)
        val noon = breast("12:37", 14, 9, Side.RIGHT)
        val expected = listOf(known(noon, Side.RIGHT, 9), known(noon, Side.LEFT, 14), known(morning, Side.LEFT, 11))
        assertEquals(expected, LastSides.of(listOf(morning, noon), 3, now))
        assertEquals(expected, LastSides.of(listOf(morning, bottle("08:27", Amount(90.0, VolumeUnit.ML)), noon), 3, now))
    }

    @Test
    fun `13 - each side appears once per feed`() {
        var feed = FeedTimer.start("a", Side.LEFT, at("13:00"), zone)
        feed = FeedTimer.time(feed, Side.RIGHT, at("13:05"))
        feed = FeedTimer.time(feed, Side.LEFT, at("13:13"))
        feed = FeedTimer.finish(feed, at("13:16"))
        assertEquals(listOf(known(feed, Side.LEFT, 8), known(feed, Side.RIGHT, 8)), LastSides.of(listOf(feed), 3, now))
    }

    @Test
    fun `24 - unknown order fills two of the three`() {
        val both = breast("09:00", 12, 8)
        val right = breast("06:10", 0, 10)
        val older = breast("01:00", 5, 0)
        assertEquals(listOf(SideRow.OrderNotRecorded(both), known(right, Side.RIGHT, 10)), LastSides.of(listOf(both, right, older), 3, now))
    }

    @Test
    fun `a newest feed without a side is shown, then the known ones`() {
        val none = Feed("n", FeedKind.BREAST, at("13:00"), zone, source = FeedSource.IMPORTED)
        val zero = Feed("z", FeedKind.BREAST, at("12:00"), zone, lastSide = Side.RIGHT, source = FeedSource.IMPORTED)
        val left = breast("10:00", 5, 0)
        assertEquals(listOf(SideRow.SideNotRecorded(none), known(zero, Side.RIGHT, 0), known(left, Side.LEFT, 5)), LastSides.of(listOf(left, zero, none), 3, now))
        assertEquals("only the newest", listOf(known(left, Side.LEFT, 5)), LastSides.of(listOf(left, none.copy(start = at("08:00"))), 3, now))
    }

    @Test
    fun `22 - an overlap is refused, touching is fine`() {
        val saved = breast("13:20", 10, 0)
        val typed = breast("13:15", 14, 9, Side.RIGHT)
        assertEquals(FeedProblem.Overlaps(saved), FeedRules.check(typed, null, listOf(saved), now))
        assertNull(FeedRules.check(breast("13:15", 5, 0), null, listOf(saved), now))
        assertNull(FeedRules.check(bottle("13:22", null), null, listOf(saved), now))
        val running = FeedTimer.start("r", Side.LEFT, at("14:00"), zone)
        assertEquals(FeedProblem.Overlaps(running), FeedRules.check(breast("13:55", 10, 0), null, listOf(running), now))
    }

    @Test
    fun `the side that ended last leads`() {
        // Left was timed from 13:25 to 14:00. Right was added at 13:30, with only the side.
        val left = breast("13:25", 35, 0)
        val right = breast("13:30", 0, 0, Side.RIGHT)
        assertEquals(listOf(Side.LEFT, Side.RIGHT), LastSides.of(listOf(left, right), 3, now).map { (it as SideRow.Known).side })
        val later = breast("14:01", 0, 0, Side.RIGHT)
        assertEquals(listOf(Side.RIGHT, Side.LEFT), LastSides.of(listOf(left, later), 3, now).map { (it as SideRow.Known).side })
        val noEnd = left.copy(end = null)
        assertEquals("an import without an end", listOf(noEnd, right), LastSides.of(listOf(right, noEnd), 3, now).map { it.feed })
        val running = FeedTimer.start("r", Side.LEFT, at("13:20"), zone)
        assertEquals("running", listOf(running, left, right), LastSides.of(listOf(left, right, running), 3, now).map { it.feed })
        val paused = FeedTimer.pause(running, at("13:22"))
        assertEquals("paused before the others ended", listOf(paused, left, right), LastSides.of(listOf(left, right, paused), 3, now).map { it.feed })
        val sameEnd = breast("13:50", 10, 0)
        assertEquals("a tie goes to the later start", listOf(sameEnd, left), LastSides.of(listOf(left, sameEnd), 3, now).map { it.feed })
    }

    @Test
    fun `a side is enough, and it counts as one of the last three`() {
        val right = breast("13:00", 0, 0, Side.RIGHT)
        assertNull(FeedRules.check(right, null, emptyList(), now))
        assertEquals(false to true, right.timeRecorded to right.hasNoMinutes)
        val older = breast("10:00", 11, 0)
        assertEquals(listOf(SideRow.Known(right, Side.RIGHT, null), known(older, Side.LEFT, 11)), LastSides.of(listOf(older, right), 3, now))
        // Tapping Done at once is measured, and is not the same thing.
        val tapped = FeedTimer.finish(FeedTimer.start("t", Side.LEFT, at("14:00"), zone), at("14:00"))
        assertEquals(known(tapped, Side.LEFT, 0), LastSides.sides(tapped, now).single())
    }

    @Test
    fun `zeros nobody measured stay not recorded when a side is added, and measured ones stay measured`() {
        val imported = Feed("i", FeedKind.BREAST, at("03:00"), zone, source = FeedSource.IMPORTED)
        assertEquals(true to true, imported.timeRecorded to imported.hasNoMinutes)
        val right = FeedRules.retimed(imported, imported.start, Duration.ZERO, Duration.ZERO, Side.RIGHT)
        assertEquals(listOf(SideRow.Known(right, Side.RIGHT, null)), LastSides.sides(right, now))
        val tapped = FeedTimer.finish(FeedTimer.start("t", Side.LEFT, at("14:00"), zone), at("14:00"))
        val switched = FeedRules.retimed(tapped, tapped.start, Duration.ZERO, Duration.ZERO, Side.RIGHT)
        assertEquals(listOf(known(switched, Side.RIGHT, 0)), LastSides.sides(switched, now))
    }

    @Test
    fun `finishing the timer always records its time`() {
        val odd = FeedTimer.start("t", Side.LEFT, at("14:00"), zone).copy(timeRecorded = false)
        assertEquals(min(5) to true, FeedTimer.finish(odd, at("14:05")).let { it.left to it.timeRecorded })
    }

    @Test
    fun `an import with a side but an end time is not a moment`() {
        val import = breast("13:25", 0, 0, Side.RIGHT).copy(end = at("13:40"))
        assertEquals(false, import.isMoment)
        assertEquals(true, import.copy(end = import.start).isMoment)
    }

    @Test
    fun `a feed with only a side is a moment, so nothing overlaps it`() {
        val right = breast("13:25", 0, 0, Side.RIGHT)
        val long = breast("13:20", 10, 0)
        val running = FeedTimer.start("r", Side.LEFT, at("13:00"), zone)
        assertNull(FeedRules.check(right, null, listOf(long, running), now))
        assertNull(FeedRules.check(long, null, listOf(right), now))
        assertEquals(FeedProblem.InTheFuture, FeedRules.check(breast("14:48", 0, 0, Side.RIGHT), null, emptyList(), now))
        // With minutes it is a stretch again.
        assertEquals(FeedProblem.Overlaps(long), FeedRules.check(FeedRules.retimed(right, right.start, Duration.ZERO, min(9), Side.RIGHT), right, listOf(long), now))
    }

    @Test
    fun `minutes can be added to a side and taken out again`() {
        val right = breast("13:00", 0, 0, Side.RIGHT)
        val timed = FeedRules.retimed(right, right.start, Duration.ZERO, min(9), Side.RIGHT)
        assertEquals(listOf<Any?>(true, at("13:09"), min(9)), listOf(timed.timeRecorded, timed.end, timed.right))
        val paused = timed.copy(end = at("13:12"))
        assertEquals(right, FeedRules.retimed(paused, right.start, Duration.ZERO, Duration.ZERO, Side.RIGHT))
    }

    @Test
    fun `a feed can't be left with neither side nor minutes`() {
        val right = breast("13:00", 0, 0, Side.RIGHT)
        assertEquals(FeedProblem.NoSideOrMinutes, FeedRules.check(right.copy(lastSide = null), right, emptyList(), now))
        val timed = breast("13:00", 9, 0)
        assertEquals(FeedProblem.NoSideOrMinutes, FeedRules.check(FeedRules.retimed(timed, timed.start, Duration.ZERO, Duration.ZERO, null), timed, emptyList(), now))
    }

    @Test
    fun `other reasons to refuse`() {
        assertEquals(FeedProblem.NoSideOrMinutes, FeedRules.check(breast("13:00", 0, 0), null, emptyList(), now))
        assertEquals(FeedProblem.InTheFuture, FeedRules.check(breast("14:40", 10, 0), null, emptyList(), now))
        assertEquals(FeedProblem.InTheFuture, FeedRules.check(bottle("15:00", null), null, emptyList(), now))
        assertEquals(FeedProblem.NoAmount, FeedRules.check(bottle("13:00", Amount(0.0, VolumeUnit.ML)), null, emptyList(), now))
    }

    @Test
    fun `an imported feed can be given a note whatever it lacks`() {
        val none = Feed("n", FeedKind.BREAST, at("13:00"), zone, source = FeedSource.IMPORTED)
        assertNull(FeedRules.check(none.copy(notes = "x"), none, emptyList(), now))
        val overlapping = breast("13:20", 10, 0)
        val other = breast("13:25", 10, 0)
        assertNull(FeedRules.check(overlapping.copy(notes = "x"), overlapping, listOf(other), now))
    }

    @Test
    fun `14 - editing keeps the last side and the pauses`() {
        val feed = breast("13:00", 14, 9, Side.RIGHT).copy(end = at("13:30")) // 7 minutes paused
        assertEquals(feed, FeedRules.retimed(feed, feed.start, feed.left, feed.right, feed.lastSide))
        val longer = FeedRules.retimed(feed, feed.start, min(16), min(9), Side.RIGHT)
        assertEquals(at("13:32") to Side.RIGHT, longer.end to longer.lastSide)
        assertEquals(at("13:20"), FeedRules.retimed(feed, at("12:50"), min(14), min(9), Side.RIGHT).end)
        assertEquals("one side left", Side.LEFT, FeedRules.retimed(feed, feed.start, min(14), Duration.ZERO, Side.RIGHT).lastSide)
    }

    @Test
    fun `19 - a feed across midnight counts on the day it started`() {
        val feed = FeedRules.typed("a", at("23:50"), zone, min(25), Duration.ZERO, null, at("08:00", 8))
        assertEquals(at("00:15", 8), feed.end)
        assertEquals(LocalDate.of(2026, 12, 7), feed.day)
    }

    @Test
    fun `17 and 18 - units convert and add up`() {
        val ninety = Amount(90.0, VolumeUnit.ML)
        assertEquals(Amount(3.0, VolumeUnit.OZ), ninety.to(VolumeUnit.OZ))
        assertEquals(ninety, ninety.to(VolumeUnit.ML))
        val day = listOf(Amount(3.0, VolumeUnit.OZ), Amount(60.0, VolumeUnit.ML))
        assertEquals(Amount(149.0, VolumeUnit.ML), Amount.total(day, VolumeUnit.ML))
        assertEquals(Amount(5.0, VolumeUnit.OZ), Amount.total(day, VolumeUnit.OZ))
        assertEquals(Amount(0.0, VolumeUnit.ML), Amount(5.0, VolumeUnit.ML).plus(-1))
        assertEquals(Amount(3.5, VolumeUnit.OZ), Amount(3.0, VolumeUnit.OZ).plus(1))
    }

    @Test
    fun `feeds too close to label apart are grouped from the first of them`() {
        val feeds = listOf("13:50", "13:00", "13:20", "13:26").map { bottle(it, null) }
        val groups = feeds.startingTogether(min(25))
        assertEquals(listOf(listOf("13:00", "13:20"), listOf("13:26", "13:50")), groups.map { group -> group.map { it.id } })
    }
}
