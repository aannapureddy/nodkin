package app.nodkin.ui.imports

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nodkin.R
import app.nodkin.core.huckleberry.HuckleberryFile
import app.nodkin.core.huckleberry.ImportChoices
import app.nodkin.data.Baby
import app.nodkin.data.FilePreview
import app.nodkin.nodkin
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds the chosen file until the parent imports it or cancels. */
class ImportViewModel(app: Application) : AndroidViewModel(app) {
    private val imports = app.nodkin.imports
    private val files = app.contentResolver
    private var file: HuckleberryFile? = null
    private var zone: ZoneId = ZoneId.systemDefault()
    private var choices = ImportChoices()

    private var reading: Job? = null

    /** The details the preview was made with during setup, or null once the baby is saved. */
    var baby by mutableStateOf<Baby?>(null)
        private set
    val latest = imports.latest.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    var fileName by mutableStateOf("")
        private set
    var preview by mutableStateOf<FilePreview?>(null)
        private set
    var withSleeps by mutableStateOf(true)
    var withFeeds by mutableStateOf(true)

    /**
     * Reads the file and makes a preview. Nothing is saved yet. [baby] is given during setup, when the
     * details are not saved yet. Closing, or opening another file, stops one that is still being read.
     */
    fun open(uri: Uri, baby: Baby? = null, onReady: () -> Unit, onProblem: (Int) -> Unit) {
        reading?.cancel()
        reading = viewModelScope.launch {
            val problem = try {
                val text = withContext(Dispatchers.IO) { read(uri) }
                val read = text?.let { withContext(Dispatchers.Default) { HuckleberryFile.read(it) } }
                if (read == null) {
                    R.string.not_huckleberry
                } else {
                    file = read
                    this@ImportViewModel.baby = baby
                    zone = ZoneId.systemDefault()
                    choices = ImportChoices()
                    withSleeps = true
                    withFeeds = true
                    fileName = withContext(Dispatchers.IO) { name(uri) }
                    refresh()
                    null
                }
            } catch (_: IOException) {
                R.string.file_unreadable
            } catch (_: SecurityException) {
                R.string.file_unreadable
            }
            if (problem == null) onReady() else onProblem(problem)
        }
    }

    fun setZone(zone: ZoneId) {
        this.zone = zone
        change { ImportChoices() }
    }

    fun keepSecond(key: Int, second: Boolean) = change { it.copy(overlaps = it.overlaps + (key to second)) }

    fun useFile(key: Int, use: Boolean) = change { it.copy(useFile = if (use) it.useFile + key else it.useFile - key) }

    /** Saves the preview exactly as shown. */
    fun save(onDone: (sleeps: Int, feeds: Int) -> Unit, onProblem: (Int) -> Unit) {
        val shown = preview ?: return
        viewModelScope.launch {
            if (imports.save(shown, withSleeps, withFeeds, baby)) {
                onDone(if (withSleeps) shown.sleeps.sleeps.size else 0, if (withFeeds) shown.feeds.feeds.size else 0)
                close()
            } else {
                refresh()
                onProblem(R.string.import_changed)
            }
        }
    }

    fun undo(id: String, onDone: () -> Unit) {
        viewModelScope.launch {
            imports.undo(id)
            onDone()
        }
    }

    fun close() {
        reading?.cancel()
        file = null
        preview = null
        baby = null
    }

    private fun change(update: (ImportChoices) -> ImportChoices) {
        choices = update(choices)
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        val from = file ?: return
        val made = imports.preview(from, zone, choices, baby)
        // It may have been closed in the meantime.
        if (file === from) preview = made
    }

    /** The file as text, or null if it is far too big to be an export. */
    private fun read(uri: Uri): String? {
        val stream = files.openInputStream(uri) ?: throw IOException("No stream")
        val bytes = stream.use { it.readNBytes(MOST_BYTES + 1) }
        return if (bytes.size > MOST_BYTES) null else bytes.decodeToString()
    }

    private fun name(uri: Uri): String =
        files.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { row ->
            if (row.moveToFirst()) row.getString(0) else null
        }.orEmpty()

    private companion object {
        const val MOST_BYTES = 20_000_000
    }
}
