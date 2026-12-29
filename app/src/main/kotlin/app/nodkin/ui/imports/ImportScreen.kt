package app.nodkin.ui.imports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.huckleberry.ImportPreview
import app.nodkin.core.huckleberry.ImportProblem
import app.nodkin.core.sleep.Sleep
import app.nodkin.ui.BigNumber
import app.nodkin.ui.Choices
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainButton
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.TimeText
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.ZoneId

/** Shows everything an import would do before any of it is saved. */
@Composable
fun ImportScreen(model: ImportViewModel, onImport: () -> Unit, onCancel: () -> Unit) {
    val preview = model.preview ?: return
    // Times are shown in the zone chosen for the file, so they match the file.
    val current = LocalTimeText.current
    val words = remember(current, preview.zone) { current.inZone(preview.zone) }
    var choosingZone by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ScreenTitle(stringResource(R.string.import_title))
            if (model.fileName.isNotEmpty()) Text(model.fileName, style = NodkinText.Small, color = NodkinColors.Quiet)
            Total(preview, words)
            Counts(preview)
            Overlaps(preview, words, model::keepSecond)
            Clashes(preview, words, model::useFile)
            Problems(preview.problems, words)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { choosingZone = true }.heightIn(min = 56.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.time_zone))
                Text(zoneName(preview.zone), color = NodkinColors.Quiet)
            }
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            val count = preview.sleeps.size
            if (count > 0) {
                Text(stringResource(R.string.import_undo_later), style = NodkinText.Small, color = NodkinColors.Quiet)
                MainButton(pluralStringResource(R.plurals.import_button, count, count), onImport)
            }
            OutlineButton(stringResource(R.string.cancel), onCancel, Modifier.fillMaxWidth())
        }
    }
    if (choosingZone) {
        ZoneDialog(onPick = {
            choosingZone = false
            model.setZone(it)
        }, onDismiss = { choosingZone = false })
    }
}

@Composable
private fun Total(preview: ImportPreview, words: TimeText) {
    val count = preview.sleeps.size
    if (count == 0) {
        Text(stringResource(if (preview.duplicates > 0) R.string.import_nothing_new else R.string.import_nothing), style = NodkinText.BodyBold)
        return
    }
    fun date(sleep: Sleep) = words.shortDate(sleep.start.atZone(preview.zone).toLocalDate())
    Column {
        BigNumber(count.toString(), count.toString(), NodkinColors.Sleep, 84.sp)
        Text(
            pluralStringResource(R.plurals.import_range, count, date(preview.sleeps.first()), date(preview.sleeps.last())),
            fontSize = 20.sp,
            lineHeight = 28.sp,
        )
    }
}

@Composable
private fun Counts(preview: ImportPreview) {
    Column {
        CountRow(stringResource(R.string.import_naps), preview.naps)
        CountRow(stringResource(R.string.import_nights), preview.nights)
        CountRow(stringResource(R.string.import_duplicates), preview.duplicates)
        preview.skipped.forEach { (type, count) ->
            CountRow(stringResource(R.string.import_skipped, type.ifEmpty { stringResource(R.string.import_no_type) }), count, quiet = true)
        }
        HorizontalDivider(color = NodkinColors.Line)
    }
}

@Composable
private fun CountRow(name: String, count: Int, quiet: Boolean = false) {
    HorizontalDivider(color = NodkinColors.Line)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f))
        Text(count.toString(), style = NodkinText.BodyBold, color = if (quiet) NodkinColors.Quiet else NodkinColors.Text)
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(NodkinColors.Panel).padding(horizontal = 20.dp, vertical = 16.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = NodkinText.BodyBold, color = NodkinColors.Awake)
        content()
    }
}

@Composable
private fun Overlaps(preview: ImportPreview, words: TimeText, onKeepSecond: (Int, Boolean) -> Unit) {
    if (preview.overlaps.isEmpty()) return
    Card(stringResource(R.string.import_overlap_title)) {
        preview.overlaps.forEach { overlap ->
            Choices(
                label = dateOf(overlap.first, words),
                options = listOf(false to words.span(overlap.first), true to words.span(overlap.second)),
                chosen = overlap.keepsSecond,
                onChoose = { onKeepSecond(overlap.key, it == true) },
            )
        }
    }
}

@Composable
private fun Clashes(preview: ImportPreview, words: TimeText, onUseFile: (Int, Boolean) -> Unit) {
    if (preview.clashes.isEmpty()) return
    Card(stringResource(R.string.import_clash_title)) {
        Text(stringResource(R.string.import_clash_text), style = NodkinText.Small)
        preview.clashes.forEach { clash ->
            val mine = clash.existing.joinToString { words.span(it) }
            if (clash.canUseFile) {
                Choices(
                    label = dateOf(clash.fromFile, words),
                    options = listOf(
                        false to stringResource(R.string.import_from_nodkin, mine),
                        true to stringResource(R.string.import_from_file, words.span(clash.fromFile)),
                    ),
                    chosen = clash.usesFile,
                    onChoose = { onUseFile(clash.key, it == true) },
                )
            } else {
                Text(stringResource(R.string.import_clash_running, words.span(clash.fromFile)), style = NodkinText.Small)
            }
        }
    }
}

@Composable
private fun Problems(problems: List<ImportProblem>, words: TimeText) {
    if (problems.isEmpty()) return
    Card(pluralStringResource(R.plurals.import_left_out, problems.size, problems.size)) {
        problems.forEach { problem ->
            val blank = stringResource(R.string.import_blank)
            val text = when (problem) {
                is ImportProblem.BadTime ->
                    stringResource(R.string.import_bad_time, problem.startText.ifEmpty { blank }, problem.endText.ifEmpty { blank })
                is ImportProblem.EndNotAfterStart -> stringResource(R.string.import_bad_order, problem.startText, problem.endText)
                is ImportProblem.InTheFuture -> stringResource(R.string.import_future, dateOf(problem.sleep, words), words.span(problem.sleep))
                is ImportProblem.Inside -> stringResource(R.string.import_inside, dateOf(problem.inner, words), words.span(problem.inner), words.span(problem.outer))
            }
            Text(text, style = NodkinText.Small)
        }
    }
}

private fun dateOf(sleep: Sleep, words: TimeText) = words.shortDate(sleep.start.atZone(words.zone).toLocalDate())

/** "Los Angeles, America": the city first, as that is what people look for. */
private fun zoneName(zone: ZoneId) = zone.id.replace('_', ' ').split('/').reversed().joinToString()

@Composable
private fun ZoneDialog(onPick: (ZoneId) -> Unit, onDismiss: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val zones = remember {
        ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }.map(ZoneId::of).sortedBy(::zoneName)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.time_zone)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.find_city)) }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(zones.filter { zoneName(it).contains(search.trim(), ignoreCase = true) }, key = { it.id }) { zone ->
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(zone) }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { Text(zoneName(zone)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) } },
    )
}
