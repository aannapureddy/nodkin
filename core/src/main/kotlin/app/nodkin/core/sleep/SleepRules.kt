package app.nodkin.core.sleep

import java.time.Instant
import java.time.temporal.ChronoUnit

/** Why a sleep can't be saved. */
sealed interface SleepProblem {
    data object EndNotAfterStart : SleepProblem

    data object InTheFuture : SleepProblem

    data class AnotherIsRunning(val running: Sleep) : SleepProblem

    /** [suggestion] is the same sleep trimmed to fit beside [other], or null if no trim works. */
    data class Overlaps(val other: Sleep, val suggestion: Sleep?) : SleepProblem
}

object SleepRules {
    /**
     * Returns the first problem with saving [candidate] beside [others], or null if it is fine.
     * An entry in [others] with the same id is the old version of [candidate] and is ignored.
     */
    fun check(candidate: Sleep, others: List<Sleep>, now: Instant): SleepProblem? {
        val end = candidate.end
        if (end != null && end <= candidate.start) return SleepProblem.EndNotAfterStart
        if (candidate.start > now || (end != null && end > now)) return SleepProblem.InTheFuture

        val rest = others.filter { it.id != candidate.id }
        if (candidate.isRunning) {
            rest.firstOrNull { it.isRunning }?.let { return SleepProblem.AnotherIsRunning(it) }
        }
        val other = rest.sortedBy { it.start }.firstOrNull { overlap(candidate, it) } ?: return null
        return SleepProblem.Overlaps(other, trim(candidate, other, rest))
    }

    /**
     * Timers record seconds, but the parent picks whole minutes. A nap entered as starting at 1:50
     * should fit after one that ended at 1:50:12, so times in the same clock minute are joined.
     */
    fun joinSameMinute(candidate: Sleep, others: List<Sleep>): Sleep {
        val rest = others.filter { it.id != candidate.id }
        val before = rest.mapNotNull { it.end }.firstOrNull { it > candidate.start && sameMinute(it, candidate.start) }
        val after = candidate.end?.let { end -> rest.map { it.start }.firstOrNull { it < end && sameMinute(it, end) } }
        val joined = candidate.copy(start = before ?: candidate.start, end = after ?: candidate.end)
        val end = joined.end
        return if (end == null || end > joined.start) joined else candidate
    }

    private fun sameMinute(a: Instant, b: Instant) =
        a.truncatedTo(ChronoUnit.MINUTES) == b.truncatedTo(ChronoUnit.MINUTES)

    /** Sleeps that only touch, one ending as the next begins, do not overlap. */
    fun overlap(a: Sleep, b: Sleep): Boolean {
        val aEndsAfterBStarts = a.end?.let { it > b.start } ?: true
        val bEndsAfterAStarts = b.end?.let { it > a.start } ?: true
        return aEndsAfterBStarts && bEndsAfterAStarts
    }

    private fun trim(candidate: Sleep, other: Sleep, rest: List<Sleep>): Sleep? {
        val otherEnd = other.end
        val candidateEnd = candidate.end
        val trimmed = when {
            // The other sleep covers the start: begin when it ends.
            other.start <= candidate.start && otherEnd != null &&
                (candidateEnd == null || otherEnd < candidateEnd) ->
                candidate.copy(start = otherEnd, startZone = other.endZone ?: candidate.startZone)
            // The other sleep covers the end: finish when it begins.
            candidateEnd != null && candidate.start < other.start &&
                (otherEnd == null || otherEnd >= candidateEnd) ->
                candidate.copy(end = other.start, endZone = other.startZone)
            // One lies fully inside the other. Which one is right is the parent's call.
            else -> return null
        }
        return trimmed.takeIf { fixed -> rest.none { overlap(fixed, it) } }
    }
}
