package app.nodkin.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.alert.AlertPlan
import app.nodkin.core.alert.AlertPlanner
import app.nodkin.core.alert.AlertSettings
import app.nodkin.core.predict.Basis
import app.nodkin.core.predict.BedtimeEstimate
import app.nodkin.core.predict.Outlook
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.clockLength
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.OutlineButton
import app.nodkin.ui.feed.isTextLarge
import app.nodkin.ui.settings.rememberAlertsAllowed
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.Duration
import java.time.Instant

private val NapTime = NodkinText.Title.copy(fontSize = 26.sp, lineHeight = 32.sp)

/** What comes next while the baby is awake, or why there is no estimate. */
@Composable
fun NextNap(outlook: Outlook, bedtime: BedtimeEstimate?, alerts: AlertSettings, now: Instant, onUpForDay: (Sleep) -> Unit, onSetWindow: () -> Unit) {
    val words = LocalTimeText.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (outlook) {
            is Outlook.Nap -> {
                WindowBar(outlook, now)
                val label = if (now > outlook.to) R.string.next_nap_passed else R.string.next_nap
                val nap = stringResource(label, words.range(outlook.from, outlook.to))
                if (isTextLarge()) {
                    Text(nap, style = NapTime, color = NodkinColors.Sleep)
                    AlertTime(outlook, alerts, now)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(nap, Modifier.weight(1f), style = NapTime, color = NodkinColors.Sleep)
                        AlertTime(outlook, alerts, now)
                    }
                }
                bedtime?.let { BedtimeLine(it, now) }
                Reason(outlook.basis)
            }
            is Outlook.Bedtime -> if (!outlook.estimate.isOver(now)) {
                Text(bedtimeText(outlook.estimate, now), style = NapTime, color = NodkinColors.Sleep)
                val why = if (outlook.estimate.isSet) R.string.based_on_set_bedtime else R.string.based_on_recent_bedtimes
                Quiet(stringResource(why) + " " + stringResource(R.string.cues_first))
            }
            is Outlook.NightWaking -> {
                Quiet(stringResource(R.string.no_estimate_at_night))
                OutlineButton(stringResource(R.string.up_for_day), { onUpForDay(outlook.after) }, Modifier.fillMaxWidth())
            }
            Outlook.TooYoung -> Quiet(stringResource(R.string.too_early))
            Outlook.NeedsManualWindow -> {
                Quiet(stringResource(R.string.needs_window))
                OutlineButton(stringResource(R.string.set_window), onSetWindow, Modifier.fillMaxWidth())
            }
            Outlook.Asleep, Outlook.NothingLogged -> Unit
        }
    }
}

/** Why there is no estimate when the last wake-up is too long ago, and the way out. */
@Composable
fun MissingSleep(onAdd: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Quiet(stringResource(R.string.sleep_missing))
    OutlineButton(stringResource(R.string.add_past_sleep), onAdd, Modifier.fillMaxWidth())
}

/** "Bedtime 9:30 to 10:30 PM", until that has passed. */
@Composable
private fun bedtimeText(bedtime: BedtimeEstimate, now: Instant): String =
    if (now > bedtime.to) stringResource(R.string.bedtime_now) else stringResource(R.string.bedtime_range, LocalTimeText.current.range(bedtime.from, bedtime.to))

/** Tonight's bedtime, under what comes before it. */
@Composable
fun BedtimeLine(bedtime: BedtimeEstimate, now: Instant) = Text(bedtimeText(bedtime, now), color = NodkinColors.Sleep)

/** When the alert will come, if one is still due. */
@Composable
private fun AlertTime(nap: Outlook.Nap, alerts: AlertSettings, now: Instant) {
    val words = LocalTimeText.current
    val plan = AlertPlanner.plan(nap, alerts, now, words.zone, alerted = true) as? AlertPlan.At ?: return
    val text = if (rememberAlertsAllowed()) stringResource(R.string.alert_at, words.shortTime(plan.time)) else stringResource(R.string.alert_blocked)
    Text(text, style = NodkinText.Small, color = NodkinColors.Quiet, textAlign = TextAlign.End)
}

@Composable
private fun Quiet(text: String) = Text(text, style = NodkinText.Small, color = NodkinColors.Quiet)

@Composable
private fun Reason(basis: Basis) {
    val why = when {
        basis.manual -> stringResource(R.string.based_on_manual)
        basis.periods == 0 -> stringResource(R.string.based_on_age)
        else -> pluralStringResource(R.plurals.based_on_naps, basis.periods, basis.periods)
    }
    val short = if (basis.afterShortNap) stringResource(R.string.after_short_nap) else null
    Quiet(listOfNotNull(why, short, stringResource(R.string.cues_first)).joinToString(" "))
}

/** Time awake so far, filling toward the likely nap. */
@Composable
private fun WindowBar(nap: Outlook.Nap, now: Instant) {
    val words = LocalTimeText.current
    val spoken = stringResource(
        R.string.bar_spoken,
        words.spokenLength(clockLength(nap.woke, now)),
        words.range(nap.from, nap.to),
    )
    // The likely time ends four fifths of the way along, leaving room to run over.
    val whole = Duration.between(nap.woke, nap.to).toMillis() / 0.8f
    fun part(until: Instant) = (Duration.between(nap.woke, until).toMillis() / whole).coerceIn(0f, 1f)
    val shape = RoundedCornerShape(12.dp)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(shape)
            .background(NodkinColors.Panel)
            .semantics {
                contentDescription = spoken
                role = Role.Image
            },
    ) {
        val width = maxWidth
        Box(Modifier.offset(x = width * part(nap.from)).width(width * (part(nap.to) - part(nap.from))).fillMaxHeight().background(NodkinColors.Night))
        Box(Modifier.width(width * part(now)).fillMaxHeight().background(NodkinColors.Awake))
        for (edge in listOf(nap.from, nap.to)) {
            Box(Modifier.offset(x = width * part(edge) - 1.dp).width(2.dp).fillMaxHeight().background(NodkinColors.Sleep))
        }
    }
}
