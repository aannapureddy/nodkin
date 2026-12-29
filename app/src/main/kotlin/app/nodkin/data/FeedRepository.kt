package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedProblem
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.FeedTimer
import app.nodkin.core.feed.Side
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A change to a feed, with what it was [before] so it can be undone. */
data class FeedChange(val before: Feed, val after: Feed)

sealed interface StartChange {
    data object Done : StartChange

    /** The new start is at or after the first switch, so the first side would be left with nothing. */
    data object AfterSwitch : StartChange

    data class Overlaps(val other: Feed) : StartChange
}

/**
 * The only way to change feeds. Each change is checked and saved in one transaction, then
 * [onChanged] updates the feed notification. Feeds and sleeps never change each other.
 */
class FeedRepository(
    private val db: NodkinDatabase,
    private val clock: Clock,
    private val zone: () -> ZoneId,
    private val onChanged: suspend () -> Unit,
) {
    private val dao = db.feeds()

    val running: Flow<Feed?> = dao.watchRunning().map { it?.toModel() }
    val recentBreast: Flow<List<Feed>> = dao.watchRecentBreast().map { rows -> rows.map { it.toModel() } }
    val lastBottle: Flow<Feed?> = dao.watchLastBottle().map { it?.toModel() }

    /** Every feed that started in a stretch of time, oldest first. */
    fun between(from: Instant, to: Instant): Flow<List<Feed>> =
        dao.watchBetween(from.toEpochMilli(), to.toEpochMilli()).map { rows -> rows.map { it.toModel() } }

    suspend fun currentlyRunning(): Feed? = dao.running()?.toModel()

    suspend fun byId(id: String): Feed? = dao.byId(id)?.toModel()

    /** The bottle whose amount the next one starts from. */
    suspend fun lastBottleWithAmount(): Feed? = dao.lastBottleWithAmount()?.toModel()

    /** Starts timing a side. If a feed is already running, a second tap changes nothing. */
    suspend fun start(side: Side): Feed {
        val feed = db.withTransaction {
            dao.running()?.toModel() ?: FeedTimer.start(UUID.randomUUID().toString(), side, now(), zone()).also { dao.put(it.toEntity()) }
        }
        onChanged()
        return feed
    }

    /** Switches to [side], or resumes it after a pause. */
    suspend fun time(id: String, side: Side) = change(id) { FeedTimer.time(it, side, now()) }

    suspend fun pause(id: String) = change(id) { FeedTimer.pause(it, now()) }

    suspend fun wrongSide(id: String) = change(id, FeedTimer::wrongSide)

    suspend fun stillFeeding(id: String) = change(id) { FeedTimer.stillFeeding(it, now()) }

    suspend fun changeStart(id: String, start: Instant): StartChange {
        var result: StartChange = StartChange.Done
        change(id) { feed ->
            val moved = FeedTimer.changeStart(feed, start)
            val other = moved?.let { candidate -> dao.all().map { it.toModel() }.firstOrNull { it.id != id && FeedRules.overlap(candidate, it) } }
            result = when {
                moved == null -> StartChange.AfterSwitch
                other != null && start < feed.start -> StartChange.Overlaps(other)
                else -> StartChange.Done
            }
            moved.takeIf { result == StartChange.Done }
        }
        return result
    }

    suspend fun finish(id: String) = change(id) { FeedTimer.finish(it, now()) }

    suspend fun finishAfter(id: String, length: Duration) = change(id) { FeedTimer.finishAfter(it, length, now()) }

    /** Changes a running feed. Does nothing if it has already ended, so an old tap can't change a finished one. */
    private suspend fun change(id: String, step: suspend (Feed) -> Feed?): FeedChange? {
        val change = db.withTransaction {
            val feed = dao.byId(id)?.toModel()?.takeIf { it.isRunning } ?: return@withTransaction null
            step(feed)?.copy(updatedAt = now())?.let { after ->
                dao.put(after.toEntity())
                FeedChange(feed, after)
            }
        }
        if (change != null) onChanged()
        return change
    }

    /** Saves a typed or edited feed, or returns why it can't be. */
    suspend fun save(feed: Feed): FeedProblem? {
        val problem = db.withTransaction {
            val old = dao.byId(feed.id)?.toModel()
            FeedRules.check(feed, old, dao.all().map { it.toModel() }, now()) ?: run {
                dao.put(feed.copy(updatedAt = now()).toEntity())
                null
            }
        }
        if (problem == null) onChanged()
        return problem
    }

    suspend fun delete(id: String): Feed? {
        val feed = byId(id)
        dao.delete(id)
        onChanged()
        return feed
    }

    /** Puts a feed back exactly as it was. Returns false if it would leave two feeds running. */
    suspend fun putBack(feed: Feed): Boolean {
        val done = db.withTransaction {
            val running = dao.running()
            if (feed.isRunning && running != null && running.id != feed.id) return@withTransaction false
            dao.put(feed.toEntity())
            true
        }
        if (done) onChanged()
        return done
    }

    private fun now(): Instant = clock.instant()
}
