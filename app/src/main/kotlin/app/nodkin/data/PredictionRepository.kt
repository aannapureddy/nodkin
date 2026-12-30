package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.predict.BedtimeEstimate
import app.nodkin.core.predict.DayPlanner
import app.nodkin.core.predict.NapRecord
import app.nodkin.core.predict.Outlook
import app.nodkin.core.predict.PlannedNap
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.predict.Predictor
import app.nodkin.core.predict.ShownEstimate
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.Wakings
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** The manual wake windows the parent can choose, in minutes. */
val ManualWindowMinutes = 30..600

/** How far either side of an estimate its range can go. */
val ShownMarginMinutes = PredictionConfig().run { margin.toMinutes()..widestMargin.toMinutes() }

/** The next nap and tonight's bedtime, and what they were worked out from. */
data class Prediction(
    val outlook: Outlook,
    private val baby: Baby,
    private val config: PredictionConfig,
    private val sleeps: List<Sleep>,
    /** The date of the morning wake-up that the range was settled at. */
    val morning: LocalDate? = null,
) {
    private val predictor = Predictor(baby.facts(), config)

    /** When tonight's sleep is likely to begin, or null when there is nothing to go by or it has begun. */
    val bedtime: BedtimeEstimate? = predictor.bedtime(sleeps)

    /** The same, for the screen: gone once a sleep has run past it, which may well be the night, or once the night is over. */
    fun bedtime(now: Instant): BedtimeEstimate? = bedtime?.takeUnless { it.isOver(now) || (outlook == Outlook.Asleep && now > it.to) }

    /** The bedtime of recent nights, whether or not the parent has set one. */
    val recentBedtime: LocalTime? = predictor.recentBedtime(sleeps)

    fun restOfDay(now: Instant): List<PlannedNap> = DayPlanner(baby.facts(), config).restOfDay(sleeps, now)
}

class PredictionRepository(
    private val db: NodkinDatabase,
    private val settings: SettingsStore,
    private val clock: Clock,
) {
    /** Follows every change to the sleeps, the baby or the window. Null before setup. */
    val current: Flow<Prediction?> =
        combine(db.baby().watch(), db.sleeps().watchRecent(), db.predictions().watchAll(), settings.manualWindow) { baby, sleeps, made, manual ->
            baby?.let { predict(it.toModel(), sleeps, made, manual) }
        }

    /** Works out the outlook again and records it, so Reports can compare it with what happened. */
    suspend fun update(): Prediction? {
        val manual = settings.manualWindow.first()
        return db.withTransaction {
            val prediction = db.baby().get()?.let { predict(it.toModel(), db.sleeps().recent(), db.predictions().all(), manual) }
            (prediction?.outlook as? Outlook.Nap)?.let { record(it, prediction.morning) }
            db.predictions().deleteOrphans()
            db.predictions().fillActualStarts()
            prediction
        }
    }

    /** Notes when the parent was alerted about a waking. */
    suspend fun markAlerted(sleepId: String, at: Instant) = db.predictions().markAlerted(sleepId, at.toEpochMilli())

    private suspend fun record(nap: Outlook.Nap, morning: LocalDate?) {
        val before = db.predictions().bySleep(nap.after.id)
        val new = PredictionEntity(
            sleepId = nap.after.id,
            wokeMs = nap.woke.toEpochMilli(),
            madeMs = clock.millis(),
            predictedMs = nap.at.toEpochMilli(),
            ageOnlyMs = nap.ageOnlyWindow?.let { nap.woke.plus(it).toEpochMilli() },
            actualMs = null,
            periods = nap.basis.periods,
            medianMinutes = nap.basis.medianMinutes,
            afterShortNap = nap.basis.afterShortNap,
            manual = nap.basis.manual,
            alertedMs = before?.alertedMs,
            marginMinutes = nap.margin.toMinutes(),
            morning = morning?.toString(),
        )
        // Unchanged estimates keep the time they were first made.
        if (before?.copy(madeMs = new.madeMs, actualMs = null) != new) db.predictions().put(new)
    }

    private fun predict(baby: Baby, rows: List<SleepEntity>, made: List<PredictionEntity>, manual: Int?): Prediction {
        val fixed = PredictionConfig(manualWindow = manual?.let { Duration.ofMinutes(it.toLong()) })
        val stored = rows.map { it.toModel() }
        val sleeps = Wakings.asLogged(stored)
        val woke = sleeps.maxByOrNull { it.start }?.end
        // Only the range comes from the record. The estimate, and so the alert, stay as they were.
        val record = woke?.let { NapRecord(baby.facts(), fixed, sleeps, made.shown(), NapRecord.since(it)) }
        val margin = record?.marginAt(woke)
        val config = if (margin == null) fixed else fixed.copy(margin = margin)
        val outlook = when (val found = Predictor(baby.facts(), config).outlook(sleeps)) {
            // "Up for the day" is saved on this sleep, so it has to be the stored one.
            is Outlook.NightWaking -> Outlook.NightWaking(stored.first { it.id == found.after.id })
            else -> found
        }
        return Prediction(outlook, baby, config, sleeps, record?.morningOf(woke))
    }
}

/** What was shown after each waking, by the sleep before it. */
fun List<PredictionEntity>.shown(): Map<String, ShownEstimate> = associate { row ->
    val margin = row.marginMinutes?.let(Duration::ofMinutes) ?: PredictionConfig().margin
    row.sleepId to ShownEstimate(Instant.ofEpochMilli(row.predictedMs), row.ageOnlyMs?.let(Instant::ofEpochMilli), margin, row.morning?.let(LocalDate::parse))
}
