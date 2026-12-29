package app.nodkin.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.data.Baby
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainButton
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.PickDate
import app.nodkin.ui.PickTime
import app.nodkin.ui.QuietButton
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.ValueBox
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.LocalDate
import java.time.LocalTime

/** The baby's details: first-run setup when [existing] is null, otherwise an edit. */
@Composable
fun BabyForm(
    existing: Baby?,
    onSave: (Baby) -> Unit,
    onSaveAndImport: ((Baby) -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    onRestore: (() -> Unit)? = null,
) {
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var birth by rememberSaveable { mutableStateOf(existing?.birthDate) }
    var early by rememberSaveable { mutableStateOf(existing?.bornBefore37Weeks ?: false) }
    var due by rememberSaveable { mutableStateOf(existing?.dueDate) }
    var wake by rememberSaveable { mutableStateOf(existing?.usualWake) }
    var bedtime by rememberSaveable { mutableStateOf(existing?.usualBedtime) }
    val today = LocalDate.now()
    val chosenBirth = birth

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 32.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ScreenTitle(stringResource(if (existing == null) R.string.welcome else R.string.baby))
            if (existing == null) Text(stringResource(R.string.welcome_text), color = NodkinColors.Quiet)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.baby_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = NodkinColors.Panel,
                    focusedContainerColor = NodkinColors.Panel,
                ),
            )
            DateField(stringResource(R.string.birth_date), chosenBirth, latest = today) { birth = it }
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = early, role = Role.Switch, onValueChange = { early = it })
                    .heightIn(min = 56.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.born_early), Modifier.weight(1f))
                Switch(checked = early, onCheckedChange = null)
            }
            if (early) {
                DateField(stringResource(R.string.due_date), due, latest = null) { due = it }
                Text(stringResource(R.string.due_date_why), style = NodkinText.Small, color = NodkinColors.Quiet)
            }
            TimeField(stringResource(R.string.usual_wake), wake, LocalTime.of(7, 0)) { wake = it }
            TimeField(stringResource(R.string.usual_bedtime), bedtime, LocalTime.of(19, 30)) { bedtime = it }
        }
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val complete = name.isNotBlank() && chosenBirth != null && (!early || due != null)
            fun send(to: (Baby) -> Unit) {
                if (chosenBirth != null) to(Baby(name.trim(), chosenBirth, if (early) due else null, early, wake, bedtime))
            }
            MainButton(
                stringResource(if (existing == null) R.string.get_started else R.string.save),
                enabled = complete,
                onClick = { send(onSave) },
            )
            onSaveAndImport?.let {
                Spacer(Modifier.height(8.dp))
                OutlineButton(stringResource(R.string.start_with_import), { send(it) }, Modifier.fillMaxWidth(), enabled = complete)
            }
            onCancel?.let { QuietButton(stringResource(R.string.cancel), it) }
            onRestore?.let { QuietButton(stringResource(R.string.restore_at_setup), it) }
        }
    }
}

@Composable
private fun DateField(label: String, value: LocalDate?, latest: LocalDate?, onChange: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val text = value?.let { LocalTimeText.current.date(it) } ?: stringResource(R.string.choose_date)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = NodkinText.Small, color = NodkinColors.Quiet)
        ValueBox(text, "$label, $text", { picking = true }, Modifier.fillMaxWidth(), quiet = value == null)
    }
    if (picking) {
        PickDate(
            initial = value ?: LocalDate.now(),
            latest = latest,
            onPick = {
                picking = false
                onChange(it)
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun TimeField(label: String, value: LocalTime?, suggested: LocalTime, onChange: (LocalTime?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val text = value?.let { LocalTimeText.current.time(it) } ?: stringResource(R.string.not_set)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = NodkinText.Small, color = NodkinColors.Quiet)
        Row(verticalAlignment = Alignment.CenterVertically) {
            ValueBox(text, "$label, $text", { picking = true }, Modifier.weight(1f), quiet = value == null)
            if (value != null) QuietButton(stringResource(R.string.clear), { onChange(null) })
        }
    }
    if (picking) {
        PickTime(
            title = label,
            initial = value ?: suggested,
            onPick = {
                picking = false
                onChange(it)
            },
            onDismiss = { picking = false },
        )
    }
}
