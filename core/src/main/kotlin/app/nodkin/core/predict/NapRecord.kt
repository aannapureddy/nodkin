package app.nodkin.core.predict

import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.morningWakeUp
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** An estimate as it was shown at the time, or as it would have been. */
data class ShownEstimate(
    val napAt: Instant,
    val ageOnlyAt: Instant?,
    /** How far either side of [napAt] the range went. */
    val margin: Duration,
    /** The date of the first wake-up of the day, which [margin] was settled at, or null if none was known. */
    val morning: LocalDate? = null,
)

/** The estimate made at one waking, against when the next sleep really began. */
data class Score(
    val period: AwakePeriod,
    val napAt: Instant,
    val ageOnlyAt: Instant?,
    /** Null when the estimate was never shown, so there was no range either. */
    val margin: Duration?,
) {
    /** In whole minutes, early or late. */
    val miss: Long = missOf(napAt)
    val ageOnlyMiss: Long? = ageOnlyAt?.let(::missOf)

    private fun missOf(estimate: Instant) = Duration.between(period.woke.plus(period.length), estimate).abs().toMinutes()
}

/**
 * How close the estimates came after the wakings from [since] on, and how wide a range that
 * supports. It never changes an estimate, only the range around it.
 *
 * Where an estimate was [shown] at the time, by the id of the sleep before it, that is what gets
 * judged. Imported history never had one, so it is worked out as it would have been, using only
 * what came before.
 */
class NapRecord(
    private val baby: BabyFacts,
    private val config: PredictionConfig,
    private val sleeps: List<Sleep>,
    private val shown: Map<String, ShownEstimate>,
    since: Instant,
) {
    /** Leaves out the parent's own window, which says nothing about sleeps from before it was set. */
    private val automatic = Predictor(baby, config.copy(manualWindow = null))

    private val evenings = Evenings(sleeps)

    /** Each waking once, oldest first. Those followed by bedtime are left out. */
    val scores: List<Score> = automatic.periods(sleeps).let { periods ->
        periods.mapIndexedNotNull { index, period ->
            if (period.woke < since || !believable(period)) return@mapIndexedNotNull null
            val outlook = automatic.after(period.after, period.woke, periods.take(index), evenings)
            // It says when the night began, not when the next nap did.
            if (outlook is Outlook.Bedtime) return@mapIndexedNotNull null
            val estimate = shown[period.after.id]
            if (estimate != null) {
                Score(period, estimate.napAt, estimate.ageOnlyAt, estimate.margin)
            } else {
                (outlook as? Outlook.Nap)?.let { Score(period, it.at, it.ageOnlyWindow?.let(it.woke::plus), null) }
            }
        }
    }

    /**
     * How far either side of the estimate the range goes after waking at [woke]. It is settled at the
     * day's first wake-up (see [startsDay]) and kept all day, so it doesn't jump around. Once a range has been shown, not even
     * editing or importing older sleeps changes it before the next morning.
     */
    fun marginAt(woke: Instant): Duration {
        val up = morningBefore(woke) ?: return config.margin
        val morning = up.end!!
        // One from before the night was logged, or labelled as a night, belongs to an earlier morning.
        val today = sleeps.filter { sleep -> sleep.end?.let { it in morning..woke } ?: false }.sortedBy { it.end }
        today.firstNotNullOfOrNull { sleep -> shown[sleep.id]?.takeIf { it.morning == up.wokeOn } }?.let { return it.margin }
        val oldest = morning.minus(config.history)
        val misses = scores.filter { it.period.woke >= oldest && it.period.next.start <= morning }.map { it.miss }
        return marginFor(misses, config)
    }

    /** The date of the wake-up that the range after waking at [woke] was settled at. */
    fun morningOf(woke: Instant): LocalDate? = morningBefore(woke)?.wokeOn

    private val Sleep.wokeOn: LocalDate? get() = end?.atZone(endZone ?: startZone)?.toLocalDate()

    /** Whether the next sleep began in the range that was shown, or would have been. */
    fun inRange(score: Score): Boolean = score.miss <= (score.margin ?: marginAt(score.period.woke)).toMinutes()

    private fun morningBefore(woke: Instant): Sleep? {
        val oldest = woke.minus(config.history)
        return sleeps.filter { sleep -> sleep.end?.let { it in oldest..woke } ?: false }.sortedByDescending { it.end }.firstOrNull { startsDay(it) }
    }

    /**
     * Whether [sleep] ended with the morning wake-up. On a day without one, because the night was
     * labelled a nap or not logged, the first wake-up at 6 AM or later takes its place. Only the range
     * goes by that: calendar pages don't.
     */
    private fun startsDay(sleep: Sleep): Boolean {
        if (isMorning(sleep)) return true
        if (!sleep.wokeAfterSix) return false
        return sleeps.none { it.wokeOn == sleep.wokeOn && ((it.wokeAfterSix && it.end!! < sleep.end!!) || isMorning(it)) }
    }

    /** Each morning is judged where the baby woke, so travelling can't turn 6:30 AM into 5:30 AM. */
    private fun isMorning(sleep: Sleep): Boolean {
        val local = sleep.end?.atZone(sleep.endZone ?: sleep.startZone) ?: return false
        // The first check is only for speed.
        return (sleep.upForDay || (sleep.type == SleepType.NIGHT && sleep.wokeAfterSix)) &&
            morningWakeUp(sleeps, local.toLocalDate(), local.zone) == sleep.end
    }

    private val Sleep.wokeAfterSix: Boolean get() = end?.atZone(endZone ?: startZone)?.let { it.toLocalTime() >= SleepType.NIGHT_ENDS } ?: false

    /** Leaves out nights and gaps in logging, by the same rule the prediction learns from. */
    private fun believable(period: AwakePeriod): Boolean {
        val zone = period.after.endZone ?: period.after.startZone
        val typical = WakeWindows.on(period.woke.atZone(zone).toLocalDate(), baby)
        val longest = typical?.longest ?: config.manualWindow?.toMinutes() ?: return false
        return automatic.counts(period, longest)
    }

    companion object {
        /** How far back the scores must go: two weeks of them, each needing its own two weeks. */
        fun since(woke: Instant, config: PredictionConfig = PredictionConfig()): Instant = woke.minus(config.history.multipliedBy(2))

        /** The miss that 80% of [misses] don't exceed, rounded up to 5 minutes. */
        fun marginFor(misses: List<Long>, config: PredictionConfig = PredictionConfig()): Duration {
            if (misses.size < config.fewestScores) return config.margin
            // In whole numbers, because 0.8 can't be stored exactly.
            val position = (misses.size * config.insidePercent + 99) / 100
            val miss = misses.sorted()[position - 1]
            return Duration.ofMinutes((miss + 4) / 5 * 5).coerceIn(config.margin, config.widestMargin)
        }
    }
}
