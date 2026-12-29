package app.nodkin.ui.backup

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nodkin.R
import app.nodkin.data.BackupCheck
import app.nodkin.data.CheckedBackup
import app.nodkin.data.ImportEntity
import app.nodkin.nodkin
import app.nodkin.ui.ConfirmDialog
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.settings.SectionTitle
import app.nodkin.ui.settings.SettingRow
import app.nodkin.ui.theme.NodkinColors
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DataViewModel(app: Application) : AndroidViewModel(app) {
    private val nodkin = app.nodkin
    private val files = app.contentResolver

    val lastBackup = nodkin.settings.lastBackup.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A backup the parent has chosen but not yet confirmed. */
    var waiting by mutableStateOf<CheckedBackup?>(null)
    var canUndo by mutableStateOf(nodkin.backups.canUndoRestore())
        private set

    fun save(to: Uri, tell: (Int) -> Unit) = run(tell, R.string.backup_failed) {
        write(to, nodkin.backups.export())
        nodkin.settings.setLastBackup(Instant.now())
        R.string.backup_saved
    }

    fun saveCsv(to: Uri, tell: (Int) -> Unit) = run(tell, R.string.export_failed) {
        write(to, nodkin.reports.csv())
        R.string.export_saved
    }

    private suspend fun write(to: Uri, text: String) = withContext(Dispatchers.IO) {
        // "wt" empties the file first, so replacing a longer one leaves nothing behind.
        (files.openOutputStream(to, "wt") ?: throw IOException("No stream")).use { it.write(text.toByteArray()) }
    }

    fun open(from: Uri, tell: (Int) -> Unit) = run(tell, R.string.restore_failed) {
        val text = withContext(Dispatchers.IO) {
            (files.openInputStream(from) ?: throw IOException("No stream")).use { it.readBytes().decodeToString() }
        }
        when (val result = nodkin.backups.check(text)) {
            is BackupCheck.Good -> {
                waiting = result.backup
                null
            }
            BackupCheck.NotABackup -> R.string.not_a_backup
            BackupCheck.FromNewerVersion -> R.string.backup_newer
            BackupCheck.Damaged -> R.string.backup_damaged
        }
    }

    fun restore(backup: CheckedBackup, tell: (Int) -> Unit) = run(tell, R.string.restore_failed) {
        waiting = null
        nodkin.backups.restore(backup)
        canUndo = nodkin.backups.canUndoRestore()
        R.string.restored
    }

    fun undoRestore(tell: (Int) -> Unit) = run(tell, R.string.restore_failed) {
        val done = nodkin.backups.undoRestore()
        canUndo = nodkin.backups.canUndoRestore()
        if (done) R.string.restore_undone else R.string.restore_failed
    }

    fun deleteEverything() {
        viewModelScope.launch { nodkin.backups.deleteEverything() }
    }

    private fun run(tell: (Int) -> Unit, @StringRes onError: Int, work: suspend () -> Int?) {
        viewModelScope.launch {
            val message = try {
                work()
            } catch (_: IOException) {
                onError
            } catch (_: SecurityException) {
                onError
            } catch (_: IllegalStateException) {
                onError
            }
            message?.let(tell)
        }
    }
}

/**
 * Returns the action that lets the parent pick a backup, check it and confirm. [replaces] is false
 * during setup, when there is nothing to lose yet.
 */
@Composable
fun rememberRestore(model: DataViewModel, replaces: Boolean, say: (Int) -> Unit): () -> Unit {
    // Some apps label JSON files oddly, so any file can be picked. The check comes after.
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.open(it, say) }
    }
    model.waiting?.let { backup ->
        val words = LocalTimeText.current
        val made = backup.exportedAt.atZone(words.zone)
        val madeText = stringResource(R.string.date_at_time, words.date(made.toLocalDate()), words.time(made.toLocalTime()))
        val count = backup.sleeps.size
        val contents = pluralStringResource(R.plurals.restore_contents, count, madeText, count)
        ConfirmDialog(
            title = stringResource(R.string.restore_question),
            text = if (replaces) contents + "\n\n" + stringResource(R.string.restore_replaces) else contents,
            confirm = stringResource(R.string.restore_yes),
            dismiss = stringResource(R.string.cancel),
            onConfirm = { model.restore(backup, say) },
            onDismiss = { model.waiting = null },
        )
    }
    return { opener.launch(arrayOf("*/*")) }
}

@Composable
fun DataSection(
    today: LocalDate,
    lastImport: ImportEntity?,
    onImport: () -> Unit,
    onUndoImport: (String) -> Unit,
    tell: (String) -> Unit,
) {
    val model = viewModel<DataViewModel>()
    val words = LocalTimeText.current
    val res = LocalResources.current
    val lastBackup by model.lastBackup.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf(false) }
    var undoing by remember { mutableStateOf(false) }
    var undoingImport by remember { mutableStateOf(false) }
    val say: (Int) -> Unit = { tell(res.getString(it)) }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { model.save(it, say) }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let { model.saveCsv(it, say) }
    }
    val restore = rememberRestore(model, replaces = true, say)

    fun moment(at: Instant): String {
        val local = at.atZone(words.zone)
        return res.getString(R.string.day_and_time, words.day(local.toLocalDate(), today), words.time(local.toLocalTime()))
    }

    Column {
        SectionTitle(stringResource(R.string.your_data))
        SettingRow(stringResource(R.string.import_huckleberry), stringResource(R.string.import_detail), onClick = onImport)
        lastImport?.let {
            val detail = stringResource(R.string.import_undo_detail, words.records(it.count, it.feedCount), moment(Instant.ofEpochMilli(it.atMs)))
            SettingRow(stringResource(R.string.import_undo), detail) { undoingImport = true }
        }
        SettingRow(
            stringResource(R.string.back_up),
            lastBackup?.let { stringResource(R.string.back_up_last, moment(it)) } ?: stringResource(R.string.back_up_never),
        ) { saver.launch("nodkin-backup-$today.json") }
        SettingRow(stringResource(R.string.export_csv), stringResource(R.string.export_csv_detail)) { exporter.launch("nodkin-records-$today.csv") }
        SettingRow(stringResource(R.string.restore), stringResource(R.string.restore_detail)) { restore() }
        if (model.canUndo) {
            SettingRow(stringResource(R.string.undo_restore), stringResource(R.string.undo_restore_detail)) { undoing = true }
        }
        SettingRow(stringResource(R.string.delete_all), stringResource(R.string.delete_all_detail), NodkinColors.Danger) { deleting = true }
        HorizontalDivider(color = NodkinColors.Line)
    }

    if (undoingImport && lastImport != null) {
        ConfirmDialog(
            title = stringResource(R.string.import_undo_question),
            text = stringResource(R.string.import_undo_text),
            confirm = stringResource(R.string.import_undo_yes),
            dismiss = stringResource(R.string.keep),
            onConfirm = {
                undoingImport = false
                onUndoImport(lastImport.id)
            },
            onDismiss = { undoingImport = false },
        )
    }
    if (undoing) {
        ConfirmDialog(
            title = stringResource(R.string.undo_restore_question),
            text = stringResource(R.string.undo_restore_text),
            confirm = stringResource(R.string.undo_restore_yes),
            dismiss = stringResource(R.string.cancel),
            onConfirm = {
                undoing = false
                model.undoRestore(say)
            },
            onDismiss = { undoing = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.delete_all_question),
            text = stringResource(R.string.delete_all_text),
            confirm = stringResource(R.string.delete_all_yes),
            dismiss = stringResource(R.string.keep),
            onConfirm = {
                deleting = false
                model.deleteEverything()
            },
            onDismiss = { deleting = false },
        )
    }
}
