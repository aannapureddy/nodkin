package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepProblem
import app.nodkin.core.sleep.SleepRules
import app.nodkin.core.sleep.Waking
import app.nodkin.core.sleep.Wakings
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

sealed interface SaveResult {
    data class Saved(val sleep: Sleep) : SaveResult
    data class Rejected(val problem: SleepProblem) : SaveResult
}

/**
 * The only way to change sleeps. Each change is checked and saved in one transaction, then
 * [onChanged] updates everything that depends on it.
 */
class SleepRepository(
    private val db: NodkinDatabase,
    private val clock: Clock,
    private val zone: () -> ZoneId,
    private val onChanged: suspend () -> Unit,
) {
    private val dao = db.sleeps()

    val running: Flow<Sleep?> = dao.watchRunning().map { it?.toModel() }
    val lastEnded: Flow<Sleep?> = dao.watchLastEnded().map { it?.toModel() }

    fun between(from: Instant, to: Instant): Flow<List<Sleep>> =
        dao.watchBetween(from.toEpochMilli(), to.toEpochMilli()).map { rows -> rows.map { it.toModel() } }

    suspend fun currentlyRunning(): Sleep? = dao.running()?.toModel()

    suspend fun byId(id: String): Sleep? = dao.byId(id)?.toModel()

    suspend fun usualBedtime(): LocalTime? = db.baby().get()?.toModel()?.usualBedtime

    /** Starts a sleep now. If one is already running, a second tap changes nothing. */
    suspend fun start(): SaveResult {
        val now = clock.instant()
        return save(Sleep(id = UUID.randomUUID().toString(), start = now, startZone = zone(), createdAt = now).labelled(usualBedtime()))
    }

    /** Stops the sleep with this id. Does nothing if it has already ended or been deleted. */
    suspend fun stop(id: String): Sleep? {
        val stopped = db.withTransaction {
            val sleep = dao.byId(id)?.toModel()?.takeIf { it.isRunning } ?: return@withTransaction null
            val now = clock.instant()
            // Guards against the phone's clock having been moved back since the start.
            val end = maxOf(now, sleep.start.plusMillis(1))
            sleep.copy(end = end, endZone = zone(), updatedAt = now).also { dao.put(it.toEntity()) }
        }
        if (stopped != null) onChanged()
        return stopped
    }

    /** Undoes a stop, unless something else has started since. */
    suspend fun resume(id: String): SaveResult? {
        val sleep = byId(id) ?: return null
        return save(sleep.copy(end = null, endZone = null))
    }

    suspend fun save(sleep: Sleep): SaveResult {
        val result = db.withTransaction {
            val now = clock.instant()
            val from = sleep.start.toEpochMilli()
            val to = sleep.end?.toEpochMilli() ?: Long.MAX_VALUE
            val others = dao.near(from, to).map { it.toModel() }
            val candidate = SleepRules.joinSameMinute(sleep, others)
            when (val problem = SleepRules.check(candidate, others, now)) {
                null -> {
                    val saved = candidate.copy(updatedAt = now)
                    dao.put(saved.toEntity())
                    SaveResult.Saved(saved)
                }
                else -> SaveResult.Rejected(problem)
            }
        }
        if (result is SaveResult.Saved) onChanged()
        return result
    }

    /** Saves [sleep] as two, around time awake [from] one moment [to] another. Null if that isn't inside it. */
    suspend fun addWaking(sleep: Sleep, from: Instant, to: Instant): SaveResult? {
        val waking = Wakings.split(sleep, from, to, newId = UUID.randomUUID().toString()) ?: return null
        return replace(removed = null, saved = listOf(waking.before, waking.after))
    }

    /** Null if the times don't fit between the two sleeps, or one of them has changed since. */
    suspend fun moveWaking(waking: Waking, from: Instant, to: Instant): SaveResult? {
        val moved = Wakings.move(waking, from, to) ?: return null
        return replace(removed = null, saved = listOf(moved.before, moved.after), expected = listOf(waking.before, waking.after))
    }

    /** Joins the two sleeps into one, and returns it. Null if one of them has changed since. */
    suspend fun removeWaking(waking: Waking): Sleep? {
        val result = replace(removed = waking.before.id, saved = listOf(Wakings.join(waking)), expected = listOf(waking.before, waking.after))
        return (result as? SaveResult.Saved)?.sleep
    }

    /** Undoes [removeWaking] exactly, unless the [joined] sleep has been changed or deleted since. */
    suspend fun putBackWaking(waking: Waking, joined: Sleep): Boolean =
        replace(removed = null, saved = listOf(waking.before, waking.after), expected = listOf(joined), untouched = true) is SaveResult.Saved

    /**
     * Swaps sleeps in one go, so a failure can't leave half a night. Returns the last of [saved], or
     * null if [expected] is no longer what is stored. [untouched] keeps their old change times.
     */
    private suspend fun replace(removed: String?, saved: List<Sleep>, expected: List<Sleep> = emptyList(), untouched: Boolean = false): SaveResult? {
        val result = db.withTransaction {
            val now = clock.instant()
            if (expected.any { dao.byId(it.id) != it.toEntity() }) return@withTransaction null
            val ids = saved.map { it.id } + listOfNotNull(removed)
            val from = saved.minOf { it.start }.toEpochMilli()
            val to = saved.map { it.end?.toEpochMilli() ?: Long.MAX_VALUE }.max()
            val others = dao.near(from, to).map { it.toModel() }.filter { it.id !in ids }
            val stored = if (untouched) saved else saved.map { SleepRules.joinSameMinute(it, others).copy(updatedAt = now) }
            stored.forEach { sleep -> SleepRules.check(sleep, others, now)?.let { return@withTransaction SaveResult.Rejected(it) } }
            removed?.let { dao.delete(it) }
            stored.forEach { dao.put(it.toEntity()) }
            SaveResult.Saved(stored.last())
        }
        if (result is SaveResult.Saved) onChanged()
        return result
    }

    suspend fun delete(id: String) {
        dao.delete(id)
        onChanged()
    }
}
