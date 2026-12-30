package app.nodkin.core.predict

import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import java.time.Duration
import java.time.Instant

/** A nap the rest of the day may hold. */
data class PlannedNap(val at: Instant, val length: Duration)

class DayPlanner(private val baby: BabyFacts, private val config: PredictionConfig = PredictionConfig()) {

    /** The naps still likely today, found by repeating the prediction after each one. */
    fun restOfDay(sleeps: List<Sleep>, now: Instant): List<PlannedNap> {
        val predictor = Predictor(baby, config)
        val history = predictor.periods(sleeps)
        val evenings = Evenings(sleeps)
        val bedtime = predictor.bedtime(sleeps)?.at
        val length = usualLength(sleeps, now)
        val planned = mutableListOf<PlannedNap>()
        var outlook = predictor.outlook(sleeps)
        while (outlook is Outlook.Nap && planned.size < MOST_NAPS) {
            // A nap that is overdue could start any time now.
            val at = maxOf(outlook.at, now)
            val zone = outlook.after.endZone ?: outlook.after.startZone
            val local = at.atZone(zone)
            // Bedtime ends the plan. Without one, the evening does.
            val over = if (bedtime != null) at >= bedtime.minus(config.bedtimeMargin) else local.toLocalDate() != now.atZone(zone).toLocalDate() || local.toLocalTime() >= config.dayEnds
            if (over) break
            planned += PlannedNap(at, length)
            val woke = at.plus(length)
            val nap = Sleep("planned-${planned.size}", at, zone, woke, zone, SleepType.NAP)
            outlook = predictor.after(nap, woke, history, evenings)
        }
        return planned
    }

    /** The median length of recent naps, or an hour when there are too few to tell. */
    private fun usualLength(sleeps: List<Sleep>, now: Instant): Duration {
        val oldest = now.minus(config.history)
        val lengths = sleeps
            .filter { it.typeForEstimates == SleepType.NAP && !it.isRunning && it.start >= oldest }
            .map { it.clockLength(now).toMinutes() }
        if (lengths.size < config.fewestNapsForLength) return config.usualNap
        return Predictor.median(lengths)?.let { Duration.ofMinutes(it.toLong().coerceAtLeast(1)) } ?: config.usualNap
    }

    private companion object {
        const val MOST_NAPS = 10
    }
}
