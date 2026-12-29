package app.nodkin.data

import androidx.room.withTransaction
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.report.RecordsCsv
import app.nodkin.core.report.Report
import app.nodkin.core.report.Reports
import app.nodkin.core.report.ShownEstimate
import app.nodkin.core.sleep.Day
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn

class ReportRepository(private val db: NodkinDatabase, private val settings: SettingsStore, private val clock: Clock) {

    /** The [length] days up to [today]. Null before setup. */
    fun watch(today: Day, length: Int): Flow<Report?> =
        combine(db.baby().watch(), db.sleeps().watchAll(), db.predictions().watchAll(), settings.manualWindow) { baby, sleeps, log, manual ->
            baby?.let {
                val config = PredictionConfig(manualWindow = manual?.let { minutes -> Duration.ofMinutes(minutes.toLong()) })
                val shown = log.associate { row ->
                    row.sleepId to ShownEstimate(Instant.ofEpochMilli(row.predictedMs), row.ageOnlyMs?.let(Instant::ofEpochMilli))
                }
                Reports(it.toModel().facts(), config)
                    .report(sleeps.map(SleepEntity::toModel), shown, today.date, length, today.zone, clock.instant())
            }
        }.flowOn(Dispatchers.Default)

    /** Every sleep and feed as a spreadsheet. The mark at the front tells Excel that it is Unicode. */
    suspend fun csv(): String {
        val (sleeps, feeds) = db.withTransaction { db.sleeps().all() to db.feeds().all() }
        return "\uFEFF" + RecordsCsv.write(sleeps.map { it.toModel() }, feeds.map { it.toModel() }, clock.instant())
    }
}
