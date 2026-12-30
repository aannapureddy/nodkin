package app.nodkin.ui.setup

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nodkin.R
import app.nodkin.data.Baby
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainButton
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.QuietButton
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.backup.DataViewModel
import app.nodkin.ui.backup.rememberRestore
import app.nodkin.ui.imports.ImportScreen
import app.nodkin.ui.imports.ImportViewModel
import app.nodkin.ui.imports.PickExport
import app.nodkin.ui.theme.NodkinColors
import kotlinx.coroutines.launch

/**
 * First the baby's details, then whether to bring in earlier records. The details are saved with the
 * parent's choice, so going back or cancelling loses nothing. [onImported] gets the message to show on Home.
 */
@Composable
fun Setup(onSave: (Baby) -> Unit, onImported: (String) -> Unit) {
    val imports = viewModel<ImportViewModel>()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    val words = LocalTimeText.current
    // Saved, because Android may close the app while the file picker is open.
    var details by rememberSaveable { mutableStateOf<Baby?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }

    fun tell(message: Int) {
        scope.launch { snackbar.showSnackbar(res.getString(message), duration = SnackbarDuration.Long) }
    }

    val restore = rememberRestore(viewModel<DataViewModel>(), replaces = false, ::tell)
    val pickExport = rememberLauncherForActivityResult(PickExport()) { uri: Uri? ->
        uri?.let { imports.open(it, details, onReady = {}, onProblem = ::tell) }
    }
    // Never one left from before, whose import would save older details or none.
    val previewing = imports.preview != null && imports.baby == details
    BackHandler(choosing) {
        if (!previewing) choosing = false
        imports.close()
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        // Sits above the buttons, so it never hides them.
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = if (choosing) 230.dp else 160.dp)) },
    ) { insets ->
        Box(Modifier.padding(insets).consumeWindowInsets(insets)) {
            val baby = details
            when {
                baby == null || !choosing -> BabyForm(
                    existing = baby,
                    onSave = {
                        details = it
                        choosing = true
                    },
                    setup = true,
                    onRestore = restore,
                )
                previewing -> ImportScreen(
                    model = imports,
                    onImport = {
                        imports.save(
                            onDone = { sleeps, feeds -> onImported(res.getString(R.string.imported, words.records(sleeps, feeds))) },
                            onProblem = ::tell,
                        )
                    },
                    onCancel = imports::close,
                )
                else -> EarlierRecords(
                    onImport = { pickExport.launch(PickExport.AnyFile) },
                    onRestore = restore,
                    onSkip = {
                        imports.close()
                        onSave(baby)
                    },
                )
            }
        }
    }
}

@Composable
private fun EarlierRecords(onImport: () -> Unit, onRestore: () -> Unit, onSkip: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 32.dp, bottom = 16.dp),
            Arrangement.spacedBy(20.dp),
        ) {
            ScreenTitle(stringResource(R.string.earlier_records))
            Text(stringResource(R.string.earlier_records_text), color = NodkinColors.Quiet)
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            MainButton(stringResource(R.string.import_huckleberry), onImport)
            OutlineButton(stringResource(R.string.restore_nodkin), onRestore, Modifier.fillMaxWidth())
            QuietButton(stringResource(R.string.skip_for_now), onSkip)
        }
    }
}
