package app.nodkin.ui.settings

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.nodkin.R
import app.nodkin.alerts.AlertPhone
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.alert.QuietHours
import app.nodkin.nodkin
import app.nodkin.ui.Choices
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.PickTime
import app.nodkin.ui.ValueBox
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.LocalTime

private val Leads = listOf(0, 5, 10, 15, 20, 30)
private val BedtimeLeads = listOf(15, 30, 45, 60)
private val UsualQuiet = QuietHours(LocalTime.of(20, 0), LocalTime.of(6, 0))

/** True when Android would show an alert. Checked again each time the screen comes back. */
@Composable
fun rememberAlertsAllowed(): Boolean {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(alertsAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = alertsAllowed(context)
        onPauseOrDispose {}
    }
    return allowed
}

private fun alertsAllowed(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java)
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(AlertPhone.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

@Composable
fun AlertsSection(alerts: AlertSettings, onChange: (AlertSettings) -> Unit) {
    val context = LocalContext.current
    val words = LocalTimeText.current
    val allowed = rememberAlertsAllowed()
    var choosingLead by rememberSaveable { mutableStateOf(false) }
    var choosingQuiet by rememberSaveable { mutableStateOf(false) }
    var choosingBedtimeLead by rememberSaveable { mutableStateOf(false) }
    val any = alerts.on || alerts.bedtimeOn

    fun openAndroidSettings() = context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )
    // Android stops asking after two refusals. Its settings are then the only way.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onChange(alerts) else openAndroidSettings()
    }

    Column {
        SectionTitle(stringResource(R.string.alerts))
        if (any && !allowed) {
            SettingRow(stringResource(R.string.alerts_blocked), stringResource(R.string.alerts_blocked_fix), NodkinColors.Danger) {
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (any && !context.nodkin.napAlerts.exact) {
            HorizontalDivider(color = NodkinColors.Line)
            Text(stringResource(R.string.alerts_inexact), style = NodkinText.Small, color = NodkinColors.Danger)
        }
        SwitchRow(stringResource(R.string.nap_alerts), alerts.on) { onChange(alerts.copy(on = it)) }
        if (alerts.on) {
            SettingRow(stringResource(R.string.alert_me), leadText(alerts.lead)) { choosingLead = true }
            val quiet = alerts.quiet?.let { stringResource(R.string.range, words.time(it.from), words.time(it.to)) }
            SettingRow(stringResource(R.string.quiet_hours), quiet ?: stringResource(R.string.off)) { choosingQuiet = true }
        }
        SwitchRow(stringResource(R.string.bedtime_alert), alerts.bedtimeOn, stringResource(R.string.bedtime_alert_quiet)) { onChange(alerts.copy(bedtimeOn = it)) }
        if (alerts.bedtimeOn) {
            SettingRow(stringResource(R.string.alert_before_bedtime), leadText(alerts.bedtimeLead)) { choosingBedtimeLead = true }
        }
        if (any) {
            SettingRow(stringResource(R.string.send_test), stringResource(R.string.send_test_detail)) {
                if (allowed) context.nodkin.napAlerts.sendTest() else ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        HorizontalDivider(color = NodkinColors.Line)
    }

    if (choosingLead) {
        LeadDialog(stringResource(R.string.alert_me), stringResource(R.string.lead_why), Leads, alerts.lead, onDismiss = { choosingLead = false }) {
            choosingLead = false
            onChange(alerts.copy(lead = it))
        }
    }
    if (choosingBedtimeLead) {
        LeadDialog(
            stringResource(R.string.alert_before_bedtime), stringResource(R.string.bedtime_lead_why), BedtimeLeads, alerts.bedtimeLead,
            onDismiss = { choosingBedtimeLead = false },
        ) {
            choosingBedtimeLead = false
            onChange(alerts.copy(bedtimeLead = it))
        }
    }
    if (choosingQuiet) {
        QuietDialog(alerts.quiet, onDismiss = { choosingQuiet = false }) {
            choosingQuiet = false
            onChange(alerts.copy(quiet = it))
        }
    }
}

@Composable
private fun leadText(lead: Duration): String {
    val words = LocalTimeText.current
    return if (lead.isZero) stringResource(R.string.lead_zero) else stringResource(R.string.lead_before, words.length(lead))
}

@Composable
private fun LeadDialog(title: String, why: String, leads: List<Int>, current: Duration, onDismiss: () -> Unit, onPick: (Duration) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Choices(
                    label = why,
                    options = leads.map { Duration.ofMinutes(it.toLong()) }.map { it to leadText(it) },
                    chosen = current,
                    onChoose = { lead -> lead?.let(onPick) },
                )
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) } },
    )
}

@Composable
private fun QuietDialog(current: QuietHours?, onDismiss: () -> Unit, onSave: (QuietHours?) -> Unit) {
    val words = LocalTimeText.current
    var on by remember { mutableStateOf(current != null) }
    var hours by remember { mutableStateOf(current ?: UsualQuiet) }
    var picking by remember { mutableStateOf<Boolean?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quiet_hours)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                Choices(
                    label = stringResource(R.string.quiet_why),
                    options = listOf(false to stringResource(R.string.off), true to stringResource(R.string.on)),
                    chosen = on,
                    onChoose = { on = it == true },
                )
                if (on) {
                    for ((isStart, time) in listOf(true to hours.from, false to hours.to)) {
                        val label = stringResource(if (isStart) R.string.quiet_from else R.string.quiet_to)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(label, style = NodkinText.Small, color = NodkinColors.Quiet)
                            ValueBox(words.time(time), "$label, ${words.time(time)}", { picking = isStart }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ onSave(if (on) hours else null) }, enabled = !on || hours.from != hours.to) {
                Text(stringResource(R.string.save), style = NodkinText.BodyBold)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), style = NodkinText.BodyBold) } },
    )
    picking?.let { isStart ->
        PickTime(
            title = stringResource(if (isStart) R.string.quiet_from else R.string.quiet_to),
            initial = if (isStart) hours.from else hours.to,
            onPick = {
                hours = if (isStart) hours.copy(from = it) else hours.copy(to = it)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}
