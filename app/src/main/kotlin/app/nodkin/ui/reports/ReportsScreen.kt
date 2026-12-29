package app.nodkin.ui.reports

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nodkin.R
import app.nodkin.core.predict.PredictionConfig
import app.nodkin.core.report.Accuracy
import app.nodkin.core.sleep.Day
import app.nodkin.nodkin
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.calendar.Segment
import app.nodkin.ui.rememberNow
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private val Lengths = listOf(7, 14, 30)

/** Fewer sleeps than this say more about luck than about the predictions. */
private const val FEWEST_SLEEPS = 5

class ReportsViewModel(app: Application) : AndroidViewModel(app) {
    private val reports = app.nodkin.reports
    fun report(today: Day, length: Int) = reports.watch(today, length)
}

@Composable
fun ReportsScreen(today: LocalDate, zone: ZoneId) {
    val model = viewModel<ReportsViewModel>()
    val words = LocalTimeText.current
    var length by rememberSaveable { mutableIntStateOf(Lengths.first()) }
    // Worked out again each minute, so a running sleep keeps counting.
    val minute = rememberNow().value.truncatedTo(ChronoUnit.MINUTES)
    val report = remember(today, zone, length, minute) { model.report(Day(today, zone), length) }.collectAsState(null).value

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ScreenTitle(stringResource(R.string.reports))
            Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
                Lengths.forEach { days ->
                    Segment(pluralStringResource(R.plurals.report_days, days, days), days == length, Modifier.weight(1f)) { length = days }
                }
            }
        }
        if (report == null) return@Column
        if (report.days.all { it.asleep.isZero }) {
            Text(stringResource(R.string.report_empty), color = NodkinColors.Quiet)
            return@Column
        }
        AccuracySection(report.accuracy)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.total_sleep))
            SleepChart(report.days, report.sleepPerDay, today)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Figures(
                listOf(
                    stringResource(R.string.naps_a_day) to report.napsPerDay?.let { stringResource(R.string.one_decimal, it) },
                    stringResource(R.string.average_nap) to report.napLength?.let(words::length),
                ),
            )
            Text(stringResource(R.string.averages_note), style = NodkinText.Small, color = NodkinColors.Quiet)
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.semantics { heading() }, style = NodkinText.BodyBold)

@Composable
private fun AccuracySection(accuracy: Accuracy?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(R.string.accuracy))
        if (accuracy == null || accuracy.sleeps < FEWEST_SLEEPS) {
            Text(stringResource(R.string.accuracy_too_few), style = NodkinText.Small, color = NodkinColors.Quiet)
            return@Column
        }
        val longest = maxOf(accuracy.medianError, accuracy.ageOnlyMedianError ?: 0.0, 1.0)
        ErrorBar(stringResource(R.string.app_name_plain), accuracy.medianError, longest, NodkinColors.Sleep)
        accuracy.ageOnlyMedianError?.let { ErrorBar(stringResource(R.string.age_alone), it, longest, NodkinColors.Quiet) }
        val range = PredictionConfig().margin.multipliedBy(2).toMinutes().toInt()
        Text(
            stringResource(R.string.accuracy_text) + " " +
                pluralStringResource(R.plurals.accuracy_inside, accuracy.sleeps, accuracy.insideRange, accuracy.sleeps, range),
            style = NodkinText.Small,
            color = NodkinColors.Quiet,
        )
        Text(stringResource(R.string.accuracy_caveat), style = NodkinText.Small, color = NodkinColors.Quiet)
    }
}

@Composable
private fun ErrorBar(name: String, minutes: Double, longest: Double, color: Color) {
    Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(name, Modifier.weight(1f))
            val rounded = minutes.roundToInt()
            Text(pluralStringResource(R.plurals.minutes_off, rounded, rounded), style = NodkinText.BodyBold)
        }
        Box(
            Modifier
                .fillMaxWidth((minutes / longest).toFloat().coerceIn(0.01f, 1f))
                .height(16.dp)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                .background(color),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Figures(figures: List<Pair<String, String?>>) {
    HorizontalDivider(color = NodkinColors.Line)
    // Side by side, or one under the other when the text is large.
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(40.dp), Arrangement.spacedBy(12.dp)) {
        figures.forEach { (name, value) ->
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(name, style = NodkinText.Small, color = NodkinColors.Quiet)
                Text(value ?: stringResource(R.string.not_yet), style = NodkinText.Title)
            }
        }
    }
}
