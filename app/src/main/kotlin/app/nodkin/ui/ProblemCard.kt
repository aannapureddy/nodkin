package app.nodkin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.nodkin.R
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.SleepProblem
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText

/** Says plainly why a sleep can't be saved and offers a way to fix it. */
@Composable
fun ProblemCard(problem: SleepProblem, tried: Sleep, onUse: (Sleep) -> Unit, onOpen: (Sleep) -> Unit) {
    val words = LocalTimeText.current
    val text = when (problem) {
        SleepProblem.EndNotAfterStart -> stringResource(R.string.problem_end)
        SleepProblem.InTheFuture -> stringResource(R.string.problem_future)
        is SleepProblem.AnotherIsRunning ->
            stringResource(R.string.problem_running, words.time(problem.running.start, problem.running.startZone))
        is SleepProblem.Overlaps -> stringResource(R.string.problem_overlap, words.span(problem.other))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(NodkinColors.Panel)
            .padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, style = NodkinText.Body, color = NodkinColors.Danger)
        if (problem is SleepProblem.Overlaps) {
            problem.suggestion?.let { fixed ->
                val end = fixed.end
                val label = if (fixed.start != tried.start) {
                    stringResource(R.string.fix_start, words.time(fixed.start, fixed.startZone))
                } else {
                    stringResource(R.string.fix_end, words.time(end ?: fixed.start, fixed.endZone ?: fixed.startZone))
                }
                OutlineButton(label, onClick = { onUse(fixed) }, modifier = Modifier.fillMaxWidth())
            }
            OutlineButton(
                stringResource(R.string.fix_other),
                onClick = { onOpen(problem.other) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
