package app.nodkin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.nodkin.R
import app.nodkin.ui.theme.Atkinson
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.delay

/** The current time, updated each second while the screen is visible. Only for display. */
@Composable
fun rememberNow(): State<Instant> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(Instant.now(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = Instant.now()
                delay(1000 - System.currentTimeMillis() % 1000)
            }
        }
    }
}

/** The large number on Home and Timer. Shrinks to fit when system text is large. */
@Composable
fun BigNumber(text: String, spoken: String, color: Color, max: TextUnit, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = spoken },
        style = TextStyle(
            fontFamily = Atkinson,
            fontWeight = FontWeight.Bold,
            color = color,
            letterSpacing = (-0.035).em,
            fontFeatureSettings = "tnum",
        ),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 32.sp, maxFontSize = max),
    )
}

@Composable
fun BigButton(text: String, color: Color, onColor: Color, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = 96.dp) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = height),
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = onColor),
    ) {
        Text(text, style = NodkinText.Button, textAlign = TextAlign.Center)
    }
}

@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 72.dp),
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = NodkinColors.Panel,
            disabledContentColor = NodkinColors.Quiet,
        ),
    ) {
        Text(text, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, spoken: String? = null, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 56.dp)
            .then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, NodkinColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = NodkinColors.Text),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text, style = NodkinText.BodyBold, textAlign = TextAlign.Center)
    }
}

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = NodkinColors.Quiet),
    ) {
        Text(text, style = NodkinText.Body)
    }
}

/** A short set of options. When [optional], tapping the chosen one again clears it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(
    label: String,
    options: List<Pair<T, String>>,
    chosen: T?,
    onChoose: (T?) -> Unit,
    optional: Boolean = false,
    color: Color = NodkinColors.Sleep,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = NodkinText.Small, color = NodkinColors.Quiet)
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, text) ->
                val selected = value == chosen
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(NodkinColors.Panel)
                        .selectable(selected = selected, role = Role.RadioButton) {
                            onChoose(if (selected && optional) null else value)
                        }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = color, unselectedColor = NodkinColors.Quiet),
                    )
                    Text(text, style = NodkinText.Body)
                }
            }
        }
    }
}

/** A tappable value, styled like the design's inputs. */
@Composable
fun ValueBox(text: String, spoken: String, onClick: () -> Unit, modifier: Modifier = Modifier, quiet: Boolean = false) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(NodkinColors.Line)
            .padding(2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NodkinColors.Panel)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, fontSize = 20.sp, lineHeight = 26.sp, color = if (quiet) NodkinColors.Quiet else NodkinColors.Text)
    }
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier.semantics { heading() }, style = NodkinText.Title)
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, dismiss: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, style = NodkinText.Body) },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = NodkinColors.Danger)) {
                Text(confirm, style = NodkinText.BodyBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismiss, style = NodkinText.BodyBold) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickTime(title: String, initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, LocalTimeText.current.is24Hour)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state)
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(R.string.ok), style = NodkinText.BodyBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDate(initial: LocalDate, latest: LocalDate?, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    // The Material picker works in UTC midnights, whatever the phone's zone.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                latest == null || !Instant.ofEpochMilli(utcTimeMillis).atOffset(ZoneOffset.UTC).toLocalDate().isAfter(latest)
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = {
                    state.selectedDateMillis?.let {
                        onPick(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate())
                    }
                },
            ) { Text(stringResource(R.string.ok), style = NodkinText.BodyBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) }
        },
    ) {
        DatePicker(state)
    }
}
