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
import app.nodkin.data.ImportRepository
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
class ImportViewModel @JvmOverloads constructor(app: Application, private val imports: ImportRepository = app.nodkin.imports) : AndroidViewModel(app) {
    private val files = app.contentResolver

    /** [baby] is given during setup, while the details are not saved yet. */
    private class Source(val file: HuckleberryFile, val name: String, val baby: Baby?)

    /** A preview never appears with another file's name or details, because they change together. */
    private class Shown(val source: Source, val preview: FilePreview)

    private var source: Source? = null
    private var shown by mutableStateOf<Shown?>(null)
    private var zone: ZoneId = ZoneId.systemDefault()
    private var choices = ImportChoices()
    private var reading: Job? = null

    val latest = imports.latest.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val preview: FilePreview? get() = shown?.preview
    val fileName: String get() = shown?.source?.name.orEmpty()

    /** The details the preview was made with during setup, or null once the baby is saved. */
    val baby: Baby? get() = shown?.source?.baby
    var withSleeps by mutableStateOf(true)
    var withFeeds by mutableStateOf(true)

    /**
     * Reads the file and makes a preview. Nothing is saved yet. [baby] is given during setup, when the
     * details are not saved yet. Opening another file stops one that is still being read.
     */
    fun open(uri: Uri, baby: Baby? = null, onReady: () -> Unit, onProblem: (Int) -> Unit) {
        reading?.cancel()
        reading = viewModelScope.launch {
            val problem = try {
                val text = withContext(Dispatchers.IO) { read(uri) }
                val file = text?.let { withContext(Dispatchers.Default) { HuckleberryFile.read(it) } }
                if (file == null) {
                    R.string.not_huckleberry
                } else {
                    val opened = Source(file, withContext(Dispatchers.IO) { name(uri) }, baby)
                    val here = ZoneId.systemDefault()
                    val made = imports.preview(file, here, ImportChoices(), baby)
                    source = opened
                    shown = Shown(opened, made)
                    zone = here
                    choices = ImportChoices()
                    withSleeps = true
                    withFeeds = true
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

    /** Saves the preview exactly as shown. Another file opened in the meantime stays open. */
    fun save(onDone: (sleeps: Int, feeds: Int) -> Unit, onProblem: (Int) -> Unit) {
        val saving = shown ?: return
        val sleeps = if (withSleeps) saving.preview.sleeps.sleeps.size else 0
        val feeds = if (withFeeds) saving.preview.feeds.feeds.size else 0
        viewModelScope.launch {
            if (imports.save(saving.preview, withSleeps, withFeeds, saving.source.baby)) {
                if (source === saving.source) close()
                onDone(sleeps, feeds)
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

    /** Closes the preview. A file still being read is not affected. */
    fun close() {
        source = null
        shown = null
    }

    /** Closes the preview, and stops a file that is still being read. */
    fun stop() {
        reading?.cancel()
        close()
    }

    private fun change(update: (ImportChoices) -> ImportChoices) {
        choices = update(choices)
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        val from = source ?: return
        val made = imports.preview(from.file, zone, choices, from.baby)
        // It may have been closed in the meantime.
        if (source === from) shown = Shown(from, made)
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
