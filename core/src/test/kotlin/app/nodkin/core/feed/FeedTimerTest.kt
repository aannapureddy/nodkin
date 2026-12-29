package app.nodkin.core.feed

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timing tests from the feed spec. The data is invented. */
class FeedTimerTest {
    private val zone = ZoneId.of("America/Los_Angeles")

    private fun at(time: String): Instant = LocalDate.of(2026, 12, 7).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
    private fun time(minutes: Long, seconds: Long = 0): Duration = Duration.ofSeconds(minutes * 60 + seconds)
    private fun start(side: Side, time: String) = FeedTimer.start("a", side, at(time), zone)
    private fun Feed.on(side: Side, time: String) = FeedTimer.time(this, side, at(time))
    private fun Feed.pause(time: String) = FeedTimer.pause(this, at(time))
    private fun Feed.done(time: String) = FeedTimer.finish(this, at(time))

    /** Left at 3:02:00 PM, switched at 3:08:20. */
    private val switched = start(Side.LEFT, "15:02:00").on(Side.RIGHT, "15:08:20")

    @Test
    fun `1 - times each side and the total`() {
        val now = at("15:20:24")
        assertEquals(time(6, 20), switched.time(Side.LEFT, now))
        assertEquals(time(12, 4), switched.time(Side.RIGHT, now))
        assertEquals(time(18, 24), switched.total(now))
    }

    @Test
    fun `2 - a pause isn't counted`() {
        val feed = switched.pause("15:20:24").on(Side.RIGHT, "15:22:24").done("15:25:24")
        assertEquals(time(15, 4), feed.right)
        assertEquals(time(21, 24), feed.left + feed.right)
        assertEquals(at("15:25:24"), feed.end)
        assertEquals(Side.RIGHT, feed.lastSide)
        assertFalse(feed.isRunning)
    }

    @Test
    fun `3 - done after a pause ends when it was paused`() {
        val feed = switched.pause("15:20:24").done("16:00:00")
        assertEquals(time(18, 24), feed.left + feed.right)
        assertEquals(at("15:20:24"), feed.end)
    }

    @Test
    fun `4 - wrong side moves the current stretch and keeps timing`() {
        val moved = FeedTimer.wrongSide(switched)
        val now = at("15:20:24")
        assertEquals(time(18, 24), moved.time(Side.LEFT, now))
        assertEquals(Duration.ZERO, moved.time(Side.RIGHT, now))
        assertEquals(Side.LEFT, moved.currentSide)
        assertFalse(moved.isPaused)
        assertEquals(time(19, 24), moved.time(Side.LEFT, at("15:21:24")))
        assertEquals("moving it back", switched, FeedTimer.wrongSide(moved))
    }

    @Test
    fun `wrong side takes a pause along but leaves earlier stretches`() {
        val feed = start(Side.LEFT, "15:00:00").on(Side.RIGHT, "15:05:00").on(Side.LEFT, "15:10:00")
            .pause("15:12:00").on(Side.LEFT, "15:20:00")
        val moved = FeedTimer.wrongSide(feed)
        val now = at("15:21:00")
        assertEquals(time(5), moved.time(Side.LEFT, now))
        assertEquals(time(8), moved.time(Side.RIGHT, now))
    }

    @Test
    fun `7 - a quick accidental side is dropped`() {
        val feed = start(Side.LEFT, "15:00:00").on(Side.RIGHT, "15:00:04").done("15:09:04")
        assertEquals(Duration.ZERO to time(9), feed.left to feed.right)
        assertEquals(Side.RIGHT, feed.lastSide)
        val lastTap = start(Side.LEFT, "15:00:00").on(Side.RIGHT, "15:09:00").done("15:09:04")
        assertEquals(Triple(time(9), Duration.ZERO, Side.LEFT), Triple(lastTap.left, lastTap.right, lastTap.lastSide))
        val short = start(Side.LEFT, "15:00:00").done("15:00:03")
        assertEquals("a whole feed is never dropped", time(0, 3), short.left)
    }

    @Test
    fun `8 - a forgotten timer is cut to the time picked`() {
        val feed = start(Side.RIGHT, "15:08:00")
        assertEquals(at("16:08:00"), FeedTimer.askAt(feed, at("15:30:00")))
        assertFalse(FeedTimer.isForgotten(feed, at("16:07:59")))
        assertTrue(FeedTimer.isForgotten(feed, at("16:08:00")))
        val ended = FeedTimer.finishAfter(feed, time(10), at("16:20:00"))
        assertEquals(time(10), ended.right)
        assertEquals(at("15:18:00"), ended.end)
    }

    @Test
    fun `cutting a stretch keeps the other side and any pause`() {
        val feed = switched.pause("15:10:20").on(Side.RIGHT, "15:20:20")
        val ended = FeedTimer.finishAfter(feed, time(5), at("17:00:00"))
        assertEquals(time(6, 20) to time(5), ended.left to ended.right)
        assertEquals(at("15:23:20"), ended.end)
    }

    @Test
    fun `9 - still feeding asks again an hour later`() {
        val feed = FeedTimer.stillFeeding(start(Side.RIGHT, "15:08:00"), at("16:08:00"))
        assertFalse(FeedTimer.isForgotten(feed, at("17:07:59")))
        assertEquals(at("17:08:00"), FeedTimer.askAt(feed, at("16:30:00")))
    }

    @Test
    fun `10 - switching starts the hour again and a pause holds it`() {
        val feed = start(Side.RIGHT, "15:08:00").on(Side.LEFT, "15:50:00")
        assertEquals(at("16:50:00"), FeedTimer.askAt(feed, at("16:00:00")))
        val paused = feed.pause("16:00:00")
        assertNull(FeedTimer.askAt(paused, at("18:00:00")))
        assertFalse(FeedTimer.isForgotten(paused, at("18:00:00")))
        assertEquals(at("18:50:00"), FeedTimer.askAt(paused.on(Side.LEFT, "18:00:00"), at("18:00:00")))
    }

    @Test
    fun `the start can move, but not past the first switch`() {
        val earlier = FeedTimer.changeStart(switched, at("15:00:00"))
        assertEquals(time(8, 20), earlier?.time(Side.LEFT, at("15:20:00")))
        assertEquals(at("15:00:00"), earlier?.start)
        assertEquals(time(3, 20), FeedTimer.changeStart(switched, at("15:05:00"))?.time(Side.LEFT, at("15:20:00")))
        assertNull(FeedTimer.changeStart(switched, at("15:08:20")))
    }

    @Test
    fun `a later start skips a pause it covers`() {
        val feed = start(Side.LEFT, "15:00:00").pause("15:02:00").on(Side.LEFT, "15:05:00")
        val now = at("15:10:00")
        assertEquals(time(4), FeedTimer.changeStart(feed, at("15:06:00"))?.time(Side.LEFT, now))
        assertEquals(time(6), FeedTimer.changeStart(feed, at("15:01:00"))?.time(Side.LEFT, now))
        assertEquals("inside the pause", time(5), FeedTimer.changeStart(feed, at("15:03:00"))?.time(Side.LEFT, now))
        assertEquals("earlier", time(8), FeedTimer.changeStart(feed, at("14:59:00"))?.time(Side.LEFT, now))
    }

    @Test
    fun `a repeated tap changes nothing`() {
        assertEquals(switched, switched.on(Side.RIGHT, "15:09:00"))
        val paused = switched.pause("15:10:00")
        assertEquals(paused, paused.pause("15:11:00"))
    }

    @Test
    fun `a clock moved back never gives a negative time`() {
        val before = at("14:00:00")
        assertEquals(Duration.ZERO, start(Side.LEFT, "15:00:00").total(before))
        val feed = FeedTimer.finish(FeedTimer.time(start(Side.LEFT, "15:00:00"), Side.RIGHT, before), before)
        assertEquals(Duration.ZERO, feed.left + feed.right)
        assertEquals(at("15:00:00"), feed.end)
    }
}
