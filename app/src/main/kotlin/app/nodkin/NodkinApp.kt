package app.nodkin

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import app.nodkin.alerts.BedtimeAlerts
import app.nodkin.alerts.FeedNotification
import app.nodkin.alerts.NapAlerts
import app.nodkin.alerts.TimerNotification
import app.nodkin.data.BackupRepository
import app.nodkin.data.FeedRepository
import app.nodkin.data.ImportRepository
import app.nodkin.data.NodkinDatabase
import app.nodkin.data.PredictionRepository
import app.nodkin.data.SettingsStore
import app.nodkin.data.ReportRepository
import app.nodkin.data.SleepRepository
import app.nodkin.ui.TimeText
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.settingsFile by preferencesDataStore("settings")

/** Holds the few objects the app shares. Small enough not to need a library for it. */
class NodkinApp : Application() {
    val db by lazy { NodkinDatabase.open(this) }
    val settings by lazy { SettingsStore(settingsFile) }
    val timerNotification by lazy { TimerNotification(this) }
    val sleeps: SleepRepository by lazy {
        SleepRepository(db, Clock.systemUTC(), ZoneId::systemDefault, onChanged = ::refresh)
    }

    /** Feeds refresh only their own notification, so they can never move a nap estimate or its alarm. */
    val feeds: FeedRepository by lazy {
        FeedRepository(db, Clock.systemUTC(), ZoneId::systemDefault, onChanged = { refreshFeeds() })
    }

    val backups by lazy {
        BackupRepository(db, settings, Clock.systemUTC(), File(filesDir, "before-restore.json"), onChanged = ::refreshAll)
    }

    val predictions by lazy { PredictionRepository(db, settings, Clock.systemUTC()) }
    val imports by lazy { ImportRepository(db, Clock.systemUTC(), onChanged = { refresh(silently = true) }) }

    val reports by lazy { ReportRepository(db, settings, Clock.systemUTC()) }
    val napAlerts by lazy { NapAlerts(this, Clock.systemUTC()) }
    val bedtimeAlerts by lazy { BedtimeAlerts(this, Clock.systemUTC(), napAlerts) }
    private val feedNotification by lazy { FeedNotification(this) }
    private val refreshing = Mutex()
    private val refreshingFeeds = Mutex()

    suspend fun refreshAll() {
        refresh()
        refreshFeeds()
    }

    /** Brings the feed notification in line with the running feed. [askNow] asks "Still feeding?" even if that is turned off. */
    suspend fun refreshFeeds(askNow: Boolean = false) = refreshingFeeds.withLock {
        val ask = settings.feeds.first().ask
        val words = TimeText.of(this, settings.clockFormat.first())
        feedNotification.update(feeds.currentlyRunning(), ask, Instant.now(), words, askNow)
    }

    /** Brings the estimate, and everything outside the app's screens, in line with the saved sleeps. */
    suspend fun refresh() = refresh(silently = false)

    /** [silently] is for imports, which never set off an alert for a time that has already passed. */
    private suspend fun refresh(silently: Boolean) = refreshing.withLock {
        val prediction = predictions.update()
        val running = sleeps.currentlyRunning()
        val words = TimeText.of(this, settings.clockFormat.first())
        timerNotification.show(running, Instant.now())
        napAlerts.checkOnLongSleep(running)
        val alerts = settings.alerts.first()
        napAlerts.update(prediction?.outlook, alerts, words, silently)
        bedtimeAlerts.update(prediction?.outlook, prediction?.bedtime, alerts, words, silently)
        napAlerts.store.handled?.let { (sleepId, at) -> predictions.markAlerted(sleepId, at) }
    }
}

val Context.nodkin: NodkinApp get() = applicationContext as NodkinApp
