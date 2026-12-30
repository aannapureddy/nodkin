package app.nodkin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.sleep.Age
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.data.ClockFormat
import app.nodkin.data.FeedSettings
import app.nodkin.data.ImportEntity
import app.nodkin.ui.Choices
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.backup.DataSection
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.LocalTime

private const val SAFE_SLEEP_GUIDE =
    "https://www.healthychildren.org/English/ages-stages/baby/sleep/Pages/a-Parents-Guide-to-Safe-Sleep.aspx"

@Composable
fun SettingsScreen(
    state: MainState,
    version: String,
    lastImport: ImportEntity?,
    onEditBaby: () -> Unit,
    onClockFormat: (ClockFormat) -> Unit,
    onManualWindow: (Int?) -> Unit,
    onBedtime: (LocalTime?) -> Unit,
    onAlerts: (AlertSettings) -> Unit,
    onFeeds: (FeedSettings) -> Unit,
    onImport: () -> Unit,
    onUndoImport: (String) -> Unit,
    tell: (String) -> Unit,
) {
    val browser = LocalUriHandler.current
    val words = LocalTimeText.current
    var choosingWindow by rememberSaveable { mutableStateOf(false) }
    var choosingBedtime by rememberSaveable { mutableStateOf(false) }
    val learned = state.prediction?.recentBedtime
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle(stringResource(R.string.settings))
        FeedsSection(state.feeds.settings, onFeeds)
        Column {
            state.baby?.let {
                SettingRow(it.name, words.age(Age.of(it.birthDate, state.today.date)), onClick = onEditBaby)
            }
            // Can throw if the phone has no browser. Nothing useful to do then.
            SettingRow(stringResource(R.string.safe_sleep), stringResource(R.string.safe_sleep_source)) {
                runCatching { browser.openUri(SAFE_SLEEP_GUIDE) }
            }
            HorizontalDivider(color = NodkinColors.Line)
        }
        AlertsSection(state.alerts, onAlerts)
        Column {
            SectionTitle(stringResource(R.string.prediction))
            val window = state.manualWindow?.let { words.length(Duration.ofMinutes(it.toLong())) }
            SettingRow(stringResource(R.string.wake_window), window ?: stringResource(R.string.automatic)) { choosingWindow = true }
            val bedtime = state.baby?.usualBedtime
            val recent = if (learned == null) stringResource(R.string.bedtime_unknown) else stringResource(R.string.recent_bedtimes, words.time(learned))
            SettingRow(
                stringResource(R.string.usual_bedtime_title),
                bedtime?.let(words::time) ?: (stringResource(R.string.automatic) + "\n" + recent),
            ) { choosingBedtime = true }
            HorizontalDivider(color = NodkinColors.Line)
        }
        Choices(
            label = stringResource(R.string.clock),
            options = listOf(
                ClockFormat.PHONE to stringResource(R.string.clock_phone),
                ClockFormat.HOURS_12 to stringResource(R.string.clock_12),
                ClockFormat.HOURS_24 to stringResource(R.string.clock_24),
            ),
            chosen = state.clockFormat,
            onChoose = { format -> format?.let(onClockFormat) },
        )
        DataSection(state.today.date, lastImport, onImport, onUndoImport, tell)
        Text(stringResource(R.string.version, version), style = NodkinText.Small, color = NodkinColors.Quiet)
    }
    if (choosingWindow) {
        WindowDialog(
            current = state.manualWindow,
            onSave = {
                choosingWindow = false
                onManualWindow(it)
            },
            onDismiss = { choosingWindow = false },
        )
    }
    if (choosingBedtime) {
        BedtimeDialog(
            current = state.baby?.usualBedtime,
            learned = learned,
            onSave = {
                choosingBedtime = false
                onBedtime(it)
            },
            onDismiss = { choosingBedtime = false },
        )
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(bottom = 8.dp).semantics { heading() },
        style = NodkinText.Small.copy(fontWeight = FontWeight.Bold),
        color = NodkinColors.Awake,
    )
}

@Composable
fun SwitchRow(title: String, on: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) {
    HorizontalDivider(color = NodkinColors.Line)
    Row(
        Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch, onValueChange = onChange).heightIn(min = 64.dp).padding(vertical = 8.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            detail?.let { Text(it, style = NodkinText.Small, color = NodkinColors.Quiet) }
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun FeedsSection(feeds: FeedSettings, onChange: (FeedSettings) -> Unit) {
    Column {
        SectionTitle(stringResource(R.string.feeds))
        SwitchRow(stringResource(R.string.feeds_on_home), feeds.onHome) { onChange(feeds.copy(onHome = it)) }
        HorizontalDivider(color = NodkinColors.Line)
        Column(Modifier.padding(vertical = 12.dp)) {
            Choices(
                label = stringResource(R.string.bottle_units),
                options = listOf(VolumeUnit.ML to stringResource(R.string.unit_ml), VolumeUnit.OZ to stringResource(R.string.unit_oz)),
                chosen = feeds.shownUnit,
                onChoose = { unit -> unit?.let { onChange(feeds.copy(unit = it)) } },
                color = NodkinColors.Feed,
            )
        }
        SwitchRow(stringResource(R.string.ask_still_feeding), feeds.ask, stringResource(R.string.ask_still_feeding_detail)) { onChange(feeds.copy(ask = it)) }
        HorizontalDivider(color = NodkinColors.Line)
    }
}

@Composable
fun SettingRow(title: String, detail: String, color: Color = NodkinColors.Text, onClick: () -> Unit) {
    HorizontalDivider(color = NodkinColors.Line)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(title, color = color)
            Text(detail, style = NodkinText.Small, color = NodkinColors.Quiet)
        }
    }
}
