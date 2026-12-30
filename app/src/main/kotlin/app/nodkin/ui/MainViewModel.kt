package app.nodkin.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.Waking
import app.nodkin.data.Baby
import app.nodkin.data.ClockFormat
import app.nodkin.data.Prediction
import app.nodkin.data.SaveResult
import app.nodkin.data.toEntity
import app.nodkin.data.toModel
import app.nodkin.nodkin
import app.nodkin.ui.calendar.CalendarFilter
import app.nodkin.ui.feed.FeedsState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Today(val date: LocalDate, val zone: ZoneId, val sleeps: List<Sleep>)

data class MainState(
    val baby: Baby?,
    val clockFormat: ClockFormat,
    val running: Sleep?,
    val lastEnded: Sleep?,
    val today: Today,
    val prediction: Prediction?,
    val manualWindow: Int?,
    val alerts: AlertSettings,
    val feeds: FeedsState = FeedsState(),
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val nodkin = app.nodkin

    /** Here, so it lasts until the app is closed and never longer. */
    var calendarFilter by mutableStateOf(CalendarFilter())

    /** Follows midnight and time zone changes while the app is open. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val today = flow {
        while (true) {
            val zone = ZoneId.systemDefault()
            emit(LocalDate.now(zone) to zone)
            delay(5_000)
        }
    }.distinctUntilChanged().flatMapLatest { (date, zone) ->
        nodkin.sleeps.between(date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant())
            .map { Today(date, zone, it) }
    }

    /** Null until everything has loaded. */
    val state: StateFlow<MainState?> = combine(
        nodkin.db.baby().watch(),
        nodkin.settings.clockFormat,
        nodkin.sleeps.running,
        nodkin.sleeps.lastEnded,
        today,
    ) { baby, clock, running, lastEnded, today ->
        MainState(baby?.toModel(), clock, running, lastEnded, today, prediction = null, manualWindow = null, alerts = AlertSettings())
    }.combine(nodkin.predictions.current) { state, prediction ->
        state.copy(prediction = prediction)
    }.combine(nodkin.settings.manualWindow) { state, window ->
        state.copy(manualWindow = window)
    }.combine(nodkin.settings.alerts) { state, alerts ->
        state.copy(alerts = alerts)
    }.combine(
        combine(nodkin.feeds.running, nodkin.feeds.recentBreast, nodkin.feeds.lastBottle, nodkin.settings.feeds, ::FeedsState),
    ) { state, feeds ->
        state.copy(feeds = feeds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Answers false if the times don't fit inside the night. */
    fun moveWaking(waking: Waking, to: Gap, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(nodkin.sleeps.moveWaking(waking, to.from, to.to) is SaveResult.Saved) }
    }

    /** Answers with the joined sleep, or null if the night has changed since it was shown. */
    fun removeWaking(waking: Waking, onResult: suspend (Sleep?) -> Unit) {
        viewModelScope.launch { onResult(nodkin.sleeps.removeWaking(waking)) }
    }

    suspend fun putBackWaking(waking: Waking, joined: Sleep): Boolean = nodkin.sleeps.putBackWaking(waking, joined)

    fun saveBaby(baby: Baby) {
        viewModelScope.launch {
            nodkin.db.baby().put(baby.toEntity(Instant.now()))
            nodkin.refresh()
        }
    }

    fun setManualWindow(minutes: Int?) {
        viewModelScope.launch {
            nodkin.settings.setManualWindow(minutes)
            nodkin.refresh()
        }
    }

    fun setAlerts(alerts: AlertSettings) {
        viewModelScope.launch {
            nodkin.settings.setAlerts(alerts)
            nodkin.refresh()
        }
    }

    fun setClockFormat(format: ClockFormat) {
        viewModelScope.launch {
            nodkin.settings.setClockFormat(format)
            nodkin.refreshAll()
        }
    }

    fun refreshOutside() {
        viewModelScope.launch { nodkin.refreshAll() }
    }

    fun start(onResult: (SaveResult) -> Unit) {
        viewModelScope.launch { onResult(nodkin.sleeps.start()) }
    }

    fun stop(id: String, onStopped: (Sleep) -> Unit) {
        viewModelScope.launch { nodkin.sleeps.stop(id)?.let(onStopped) }
    }

    fun resume(id: String) {
        viewModelScope.launch { nodkin.sleeps.resume(id) }
    }

    fun save(sleep: Sleep, onResult: (SaveResult) -> Unit) {
        viewModelScope.launch { onResult(nodkin.sleeps.save(sleep)) }
    }

    fun delete(id: String) {
        viewModelScope.launch { nodkin.sleeps.delete(id) }
    }
}
