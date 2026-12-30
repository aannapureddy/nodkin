package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepProblem
import app.nodkin.core.sleep.SleepRules
import app.nodkin.core.sleep.SleepType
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

enum class MoveResult { MOVED, OUTSIDE, NIGHT_CHANGED }

/** What it takes to undo removing a waking. */
data class RemovedWaking(val waking: Waking, val joined: Sleep, val estimate: PredictionEntity?)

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

    /** Starts a sleep now, labeled by the clock unless the parent said which [type] it is. If one is already running, a second tap changes nothing. */
    suspend fun start(type: SleepType? = null): SaveResult {
        val now = clock.instant()
        val sleep = Sleep(id = UUID.randomUUID().toString(), start = now, startZone = zone(), createdAt = now)
        return save(if (type == null) sleep.labelled(usualBedtime()) else sleep.chosen(type))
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

    /**
     * Saves [sleep] as two, around time awake [from] one moment [to] another. Null if that isn't
     * inside it. The whole sleep is checked first, so a suggested fix is for all of it, not for a half.
     */
    suspend fun addWaking(sleep: Sleep, from: Instant, to: Instant): SaveResult? {
        val result = db.withTransaction {
            val now = clock.instant()
            val others = near(listOf(sleep)).filter { it.id != sleep.id }
            val whole = SleepRules.joinSameMinute(sleep, others)
            SleepRules.check(whole, others, now)?.let { return@withTransaction SaveResult.Rejected(it) }
            val waking = Wakings.split(whole.copy(updatedAt = now), from, to, newId = UUID.randomUUID().toString()) ?: return@withTransaction null
            dao.put(waking.before.toEntity())
            dao.put(waking.after.toEntity())
            SaveResult.Saved(waking.after)
        }
        if (result is SaveResult.Saved) onChanged()
        return result
    }

    suspend fun moveWaking(waking: Waking, from: Instant, to: Instant): MoveResult {
        val moved = Wakings.move(waking, from, to) ?: return MoveResult.OUTSIDE
        return when (replace(listOf(waking.before, waking.after), listOf(moved.before, moved.after))) {
            is SaveResult.Saved -> MoveResult.MOVED
            is SaveResult.Rejected -> MoveResult.OUTSIDE
            null -> MoveResult.NIGHT_CHANGED
        }
    }

    /** Joins the two sleeps into one. Null if one of them has changed since. */
    suspend fun removeWaking(waking: Waking): RemovedWaking? {
        val estimate = db.predictions().bySleep(waking.before.id)
        val result = replace(listOf(waking.before, waking.after), listOf(Wakings.join(waking)))
        return (result as? SaveResult.Saved)?.let { RemovedWaking(waking, it.sleep, estimate) }
    }

    /** Undoes [removeWaking] exactly, unless the joined sleep has been changed or deleted since. */
    suspend fun putBackWaking(removed: RemovedWaking): Boolean =
        replace(listOf(removed.joined), listOf(removed.waking.before, removed.waking.after), removed) is SaveResult.Saved

    /**
     * Swaps [old] for [new] in one go, so a failure can't leave half a night. Returns the last of
     * [new], or null if [old] is no longer what is stored. An [undo] keeps the old change times and
     * brings back the estimate that went with the first sleep.
     */
    private suspend fun replace(old: List<Sleep>, new: List<Sleep>, undo: RemovedWaking? = null): SaveResult? {
        val result = db.withTransaction {
            val now = clock.instant()
            if (old.any { dao.byId(it.id) != it.toEntity() }) return@withTransaction null
            val ids = (old + new).map { it.id }
            val others = near(new).filter { it.id !in ids }
            new.forEach { sleep -> SleepRules.check(sleep, others, now)?.let { return@withTransaction SaveResult.Rejected(it) } }
            old.filter { gone -> new.none { it.id == gone.id } }.forEach { dao.delete(it.id) }
            val stored = if (undo != null) new else new.map { it.copy(updatedAt = now) }
            stored.forEach { dao.put(it.toEntity()) }
            undo?.estimate?.let { db.predictions().put(it) }
            SaveResult.Saved(stored.last())
        }
        if (result is SaveResult.Saved) onChanged()
        return result
    }

    private suspend fun near(sleeps: List<Sleep>): List<Sleep> =
        dao.near(sleeps.minOf { it.start }.toEpochMilli(), sleeps.maxOf { it.end?.toEpochMilli() ?: Long.MAX_VALUE }).map { it.toModel() }

    suspend fun delete(id: String) {
        db.withTransaction {
            // The waking before the next sleep is gone with this one, so estimates must see the gap as it now is.
            val next = dao.byId(id)?.takeIf { it.type == SleepType.NIGHT }?.let { dao.nextAfter(it.startMs) }
            dao.delete(id)
            if (next?.wakingAdded == true) dao.put(next.copy(wakingAdded = false))
        }
        onChanged()
    }
}
