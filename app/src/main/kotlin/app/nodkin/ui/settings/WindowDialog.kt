package app.nodkin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.data.ManualWindowMinutes
import app.nodkin.ui.Choices
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration

private const val STEP = 5
private const val FIRST_SUGGESTION = 90

/** Chooses between the calculated wake window and one the parent sets. */
@Composable
fun WindowDialog(current: Int?, onSave: (Int?) -> Unit, onDismiss: () -> Unit) {
    val words = LocalTimeText.current
    var manual by rememberSaveable { mutableStateOf(current != null) }
    var minutes by rememberSaveable { mutableIntStateOf(current ?: FIRST_SUGGESTION) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wake_window)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Choices(
                    label = stringResource(R.string.wake_window_why),
                    options = listOf(false to stringResource(R.string.automatic), true to stringResource(R.string.my_own)),
                    chosen = manual,
                    onChoose = { manual = it == true },
                )
                if (manual) {
                    val length = Duration.ofMinutes(minutes.toLong())
                    val spoken = words.spokenLength(length)
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        OutlineButton("−", { minutes = (minutes - STEP).coerceIn(ManualWindowMinutes) }, spoken = stringResource(R.string.shorter))
                        Text(
                            words.length(length),
                            Modifier.weight(1f).semantics {
                                contentDescription = spoken
                                liveRegion = LiveRegionMode.Polite
                            },
                            style = NodkinText.BodyBold,
                            color = NodkinColors.Text,
                            textAlign = TextAlign.Center,
                        )
                        OutlineButton("+", { minutes = (minutes + STEP).coerceIn(ManualWindowMinutes) }, spoken = stringResource(R.string.longer))
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ onSave(if (manual) minutes else null) }) { Text(stringResource(R.string.save), style = NodkinText.BodyBold) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) } },
    )
}
