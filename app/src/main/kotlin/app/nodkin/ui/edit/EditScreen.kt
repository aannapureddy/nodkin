package app.nodkin.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nodkin.R
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepType
import app.nodkin.ui.Choices
import app.nodkin.ui.ConfirmDialog
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainButton
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.PickDate
import app.nodkin.ui.PickTime
import app.nodkin.ui.ProblemCard
import app.nodkin.ui.QuietButton
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.ValueBox
import app.nodkin.ui.night.WakingTimes
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Edits the sleep with [sleepId], or adds one when it is null, starting from the [offered] times. */
@Composable
fun EditScreen(sleepId: String?, offered: Gap?, onDone: () -> Unit, onOpenSleep: (Sleep) -> Unit) {
    val model = viewModel<EditViewModel>()
    LaunchedEffect(sleepId) { model.load(sleepId, offered, onMissing = onDone) }
    val draft = model.draft ?: return
    val words = LocalTimeText.current
    val isNew = sleepId == null
    val end = draft.end
    var deleting by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val title = when {
                    isNew -> R.string.add_sleep
                    draft.type == SleepType.NIGHT -> R.string.edit_night
                    else -> R.string.edit_nap
                }
                ScreenTitle(stringResource(title), Modifier.weight(1f))
                if (end != null && end > draft.start) {
                    Text(words.length(draft.clockLength(end)), style = NodkinText.BodyBold, color = NodkinColors.Sleep)
                }
            }
            WhenRow(stringResource(R.string.fell_asleep), draft.start, words.zone, model::setStart)
            if (end != null) {
                WhenRow(stringResource(R.string.woke_up), end, words.zone, model::setEnd)
            }
            model.problem?.let { ProblemCard(it, draft, onUse = model::change, onOpen = onOpenSleep) }
            if (model.isFinished && draft.type == SleepType.NIGHT) {
                val waking = model.waking
                if (waking == null) {
                    OutlineButton(stringResource(R.string.add_waking), model::offerWaking, Modifier.fillMaxWidth())
                } else {
                    Column {
                        WakingTimes(waking, draft.start, model.wakingOutside, model::changeWaking)
                        QuietButton(stringResource(R.string.dont_add_waking), { model.changeWaking(null) })
                    }
                }
            }
            Choices(
                label = stringResource(R.string.type),
                options = listOf(
                    SleepType.NAP to stringResource(R.string.type_nap),
                    SleepType.NIGHT to stringResource(R.string.type_night),
                ),
                chosen = draft.type,
                onChoose = { type -> type?.let { model.setType(it) } },
            )
            Choices(
                label = stringResource(R.string.place),
                options = listOf(
                    Place.CRIB to stringResource(R.string.place_crib),
                    Place.STROLLER to stringResource(R.string.place_stroller),
                    Place.CAR to stringResource(R.string.place_car),
                    Place.IN_ARMS to stringResource(R.string.place_arms),
                ),
                chosen = draft.place,
                onChoose = { model.change(draft.copy(place = it)) },
                optional = true,
            )
            Choices(
                label = stringResource(R.string.mood),
                options = listOf(
                    Mood.HAPPY to stringResource(R.string.mood_happy),
                    Mood.CALM to stringResource(R.string.mood_calm),
                    Mood.FUSSY to stringResource(R.string.mood_fussy),
                ),
                chosen = draft.mood,
                onChoose = { model.change(draft.copy(mood = it)) },
                optional = true,
            )
            OutlinedTextField(
                value = draft.notes,
                onValueChange = { model.change(draft.copy(notes = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.notes)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = NodkinColors.Panel,
                    focusedContainerColor = NodkinColors.Panel,
                ),
            )
            if (!isNew) {
                OutlineButton(stringResource(R.string.delete_sleep), { deleting = true }, Modifier.fillMaxWidth())
            }
        }
        Column(
            Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MainButton(
                stringResource(if (isNew) R.string.save_sleep else R.string.save_changes),
                onClick = { model.save(onDone) },
            )
            QuietButton(stringResource(R.string.cancel), onDone)
        }
    }

    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.delete_question),
            text = stringResource(R.string.delete_text),
            confirm = stringResource(R.string.delete_sleep),
            dismiss = stringResource(R.string.keep),
            onConfirm = {
                deleting = false
                model.delete(onDone)
            },
            onDismiss = { deleting = false },
        )
    }
}

/** A date and a time. The date matters: night sleeps cross midnight. With a [dayLabel], each has its own label. */
@Composable
fun WhenRow(label: String, at: Instant, zone: ZoneId, onChange: (Instant) -> Unit, dayLabel: String? = null) {
    val words = LocalTimeText.current
    val local = at.atZone(zone)
    val today = LocalDate.now(zone)
    val day = words.day(local.toLocalDate(), today)
    val time = words.time(local.toLocalTime())
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dayLabel?.let { Text(it, Modifier.weight(1f), style = NodkinText.Small, color = NodkinColors.Quiet) }
            Text(label, Modifier.weight(1f), style = NodkinText.Small, color = NodkinColors.Quiet)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ValueBox(day, stringResource(R.string.date_spoken, label, day), { pickingDate = true }, Modifier.weight(1f))
            ValueBox(time, stringResource(R.string.time_spoken, label, time), { pickingTime = true }, Modifier.weight(1f))
        }
    }
    if (pickingDate) {
        PickDate(
            initial = local.toLocalDate(),
            latest = today,
            onPick = {
                pickingDate = false
                onChange(it.atTime(local.toLocalTime()).atZone(zone).toInstant())
            },
            onDismiss = { pickingDate = false },
        )
    }
    if (pickingTime) {
        PickTime(
            title = label,
            initial = local.toLocalTime(),
            onPick = {
                pickingTime = false
                onChange(local.toLocalDate().atTime(it).atZone(zone).toInstant())
            },
            onDismiss = { pickingTime = false },
        )
    }
}
