package app.nodkin.ui.edit

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepProblem
import app.nodkin.core.sleep.SleepType
import app.nodkin.core.sleep.Wakings
import app.nodkin.data.SaveResult
import app.nodkin.nodkin
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.launch

class EditViewModel(app: Application) : AndroidViewModel(app) {
    private val sleeps = app.nodkin.sleeps
    private var typeChosen = false
    private var usualBedtime: LocalTime? = null

    var draft by mutableStateOf<Sleep?>(null)
        private set
    var problem by mutableStateOf<SleepProblem?>(null)
        private set

    /** A waking being added to a saved night sleep. */
    var waking by mutableStateOf<Gap?>(null)
        private set
    var wakingOutside by mutableStateOf(false)
        private set

    /** Only for a sleep that is saved and over. */
    var isFinished by mutableStateOf(false)
        private set

    fun load(id: String?, offered: Gap?, onMissing: () -> Unit) {
        if (draft != null) return
        viewModelScope.launch {
            if (id == null) {
                usualBedtime = sleeps.usualBedtime()
                val zone = ZoneId.systemDefault()
                val end = offered?.to ?: Instant.now().truncatedTo(ChronoUnit.MINUTES)
                draft = Sleep(
                    id = UUID.randomUUID().toString(),
                    start = offered?.from ?: end.minus(Duration.ofMinutes(30)),
                    startZone = zone,
                    end = end,
                    endZone = zone,
                    createdAt = Instant.now(),
                ).labelled(usualBedtime)
            } else {
                val sleep = sleeps.byId(id)
                typeChosen = true
                isFinished = sleep?.isRunning == false
                // A running sleep opened here is being given its wake time.
                draft = if (sleep != null && sleep.isRunning) {
                    sleep.copy(end = Instant.now().truncatedTo(ChronoUnit.MINUTES), endZone = ZoneId.systemDefault())
                } else {
                    sleep
                }
                if (sleep == null) onMissing()
            }
        }
    }

    fun change(sleep: Sleep) {
        draft = sleep
        problem = null
    }

    fun setStart(at: Instant) {
        val old = draft ?: return
        // For a new sleep, the nap or night guess follows the start until the parent picks one.
        val moved = old.copy(start = at)
        change(if (typeChosen) moved else moved.labelled(usualBedtime))
    }

    fun setEnd(at: Instant) {
        draft?.let { change(it.copy(end = at)) }
    }

    fun setType(type: SleepType) {
        typeChosen = true
        draft?.let { change(it.chosen(type)) }
        if (type == SleepType.NAP) changeWaking(null)
    }

    fun offerWaking() {
        draft?.let { sleep -> changeWaking(sleep.end?.let { Wakings.suggest(sleep.start, it) }) }
    }

    fun changeWaking(to: Gap?) {
        waking = to
        wakingOutside = false
    }

    fun save(onSaved: () -> Unit) {
        val sleep = draft ?: return
        viewModelScope.launch {
            val added = waking
            when (val result = if (added == null) sleeps.save(sleep) else sleeps.addWaking(sleep, added.from, added.to)) {
                null -> wakingOutside = true
                is SaveResult.Saved -> onSaved()
                is SaveResult.Rejected -> problem = result.problem
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val sleep = draft ?: return
        viewModelScope.launch {
            sleeps.delete(sleep.id)
            onDeleted()
        }
    }
}
