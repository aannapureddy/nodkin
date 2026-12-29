package app.nodkin.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedProblem
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FeedRepositoryTest {
    private class FakeClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }

    private val la = ZoneId.of("America/Los_Angeles")
    private val clock = FakeClock(Instant.parse("2030-05-01T17:00:00Z"))
    private var changes = 0
    private lateinit var db: NodkinDatabase
    private lateinit var feeds: FeedRepository

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NodkinDatabase::class.java).build()
        feeds = FeedRepository(db, clock, { la }, { changes++ })
    }

    @After
    fun close() = db.close()

    private fun later(minutes: Long) {
        clock.now += Duration.ofMinutes(minutes)
    }

    private fun typed(id: String, minutesAgo: Long, left: Long, right: Long = 0, last: Side? = null) =
        FeedRules.typed(id, clock.now - Duration.ofMinutes(minutesAgo), la, Duration.ofMinutes(left), Duration.ofMinutes(right), last, clock.now)

    @Test
    fun `5 - a feed is saved from the first tap and keeps counting while the app is closed`() = runTest {
        feeds.start(Side.LEFT)
        later(10)
        val reopened = FeedRepository(db, clock, { la }, {}).currentlyRunning()
        assertEquals(Duration.ofMinutes(10), reopened?.time(Side.LEFT, clock.now))
    }

    @Test
    fun `quick double taps make one feed and one switch`() = runTest {
        val started = listOf(async { feeds.start(Side.LEFT) }, async { feeds.start(Side.RIGHT) }).awaitAll()
        assertEquals(1, started.distinctBy { it.id }.size)
        later(5)
        val id = started.first().id
        assertNotNull(feeds.time(id, Side.RIGHT))
        feeds.time(id, Side.RIGHT)
        assertEquals(2, feeds.byId(id)?.spans?.size)
    }

    @Test
    fun `finishing can be undone as if Done was never tapped`() = runTest {
        val feed = feeds.start(Side.LEFT)
        later(5)
        val change = feeds.finish(feed.id)!!
        assertFalse(change.after.isRunning)
        later(1)
        assertTrue(feeds.putBack(change.before))
        assertEquals(Duration.ofMinutes(6), feeds.currentlyRunning()?.total(clock.now))
        assertNull("nothing left to finish twice", feeds.finish(feed.id)?.let { feeds.finish(feed.id) })
    }

    @Test
    fun `an old undo never leaves two feeds running`() = runTest {
        val feed = feeds.start(Side.LEFT)
        later(5)
        val change = feeds.finish(feed.id)!!
        later(1)
        val second = feeds.start(Side.RIGHT)
        assertFalse(feeds.putBack(change.before))
        assertEquals(second.id, feeds.currentlyRunning()?.id)
        assertFalse(feeds.byId(feed.id)!!.isRunning)
    }

    @Test
    fun `an overlapping feed is refused and nothing is saved`() = runTest {
        val saved = typed("a", 60, 20)
        assertNull(feeds.save(saved))
        val before = changes
        val problem = feeds.save(typed("b", 65, 14, 9, Side.RIGHT))
        assertEquals("a", (problem as FeedProblem.Overlaps).other.id)
        assertNull(feeds.byId("b"))
        assertEquals(before, changes)
    }

    @Test
    fun `a deleted feed can be put back`() = runTest {
        feeds.save(typed("a", 60, 20))
        val saved = feeds.byId("a")!!
        assertEquals(saved, feeds.delete("a"))
        assertNull(feeds.byId("a"))
        feeds.putBack(saved)
        assertEquals(saved, feeds.byId("a"))
    }

    @Test
    fun `the last bottle with an amount is remembered in its own unit`() = runTest {
        fun bottle(id: String, minutesAgo: Long, amount: Amount?) =
            Feed(id, FeedKind.BOTTLE, clock.now - Duration.ofMinutes(minutesAgo), la, amount = amount)
        feeds.save(bottle("a", 90, Amount(3.5, VolumeUnit.OZ)))
        feeds.save(bottle("b", 30, null))
        assertEquals(Amount(3.5, VolumeUnit.OZ), feeds.lastBottleWithAmount()?.amount)
        assertEquals("b", feeds.lastBottle.first()?.id)
    }
}
