package app.nodkin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.ui.Choices
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.PickTime
import app.nodkin.ui.ValueBox
import app.nodkin.ui.theme.NodkinText
import java.time.LocalTime

private val FirstSuggestion = LocalTime.of(19, 30)

/** Chooses between the bedtime learned from recent nights and one the parent sets. */
@Composable
fun BedtimeDialog(current: LocalTime?, learned: LocalTime?, onSave: (LocalTime?) -> Unit, onDismiss: () -> Unit) {
    val words = LocalTimeText.current
    var own by rememberSaveable { mutableStateOf(current != null) }
    var time by rememberSaveable { mutableStateOf(current ?: learned ?: FirstSuggestion) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.usual_bedtime_title)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Choices(
                    label = stringResource(R.string.usual_bedtime_why),
                    options = listOf(false to stringResource(R.string.automatic), true to stringResource(R.string.my_own)),
                    chosen = own,
                    onChoose = { own = it == true },
                )
                if (own) ValueBox(words.time(time), "$title, ${words.time(time)}", { picking = true }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton({ onSave(if (own) time else null) }) { Text(stringResource(R.string.save), style = NodkinText.BodyBold) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) } },
    )
    if (picking) {
        PickTime(
            title = title,
            initial = time,
            onPick = {
                picking = false
                time = it
            },
            onDismiss = { picking = false },
        )
    }
}
