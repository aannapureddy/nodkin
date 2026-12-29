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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.nodkin.core.sleep.Age
import app.nodkin.data.ClockFormat
import app.nodkin.ui.Choices
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.backup.DataSection
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText

private const val SAFE_SLEEP_GUIDE =
    "https://www.healthychildren.org/English/ages-stages/baby/sleep/Pages/a-Parents-Guide-to-Safe-Sleep.aspx"

@Composable
fun SettingsScreen(state: MainState, version: String, onEditBaby: () -> Unit, onClockFormat: (ClockFormat) -> Unit, tell: (String) -> Unit) {
    val browser = LocalUriHandler.current
    val words = LocalTimeText.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle(stringResource(R.string.settings))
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
        DataSection(state.today.date, tell)
        Text(stringResource(R.string.version, version), style = NodkinText.Small, color = NodkinColors.Quiet)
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
