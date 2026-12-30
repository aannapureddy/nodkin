package app.nodkin.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.sleep.CalendarPages
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.Waking
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.MainState
import app.nodkin.ui.ScreenTitle
import app.nodkin.ui.night.WakingDialog
import app.nodkin.ui.rememberNow
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import java.time.LocalDate

@Composable
fun CalendarScreen(
    state: MainState,
    filter: CalendarFilter,
    onFilter: (CalendarFilter) -> Unit,
    onOpenSleep: (Sleep) -> Unit,
    onOpenFeed: (Feed) -> Unit,
    onAdd: (Gap) -> Unit,
    onMoveWaking: (Waking, Gap, (Boolean) -> Unit) -> Unit,
    onRemoveWaking: (Waking) -> Unit,
) {
    val model = viewModel<CalendarViewModel>()
    val now by rememberNow()
    val words = LocalTimeText.current
    val zone = state.today.zone
    val clockDate = now.atZone(zone).toLocalDate()
    val recent = remember(clockDate, zone) { model.sleeps(clockDate.minusDays(1), clockDate, zone) }.collectAsState(null).value ?: return
    val usualWake = state.baby?.usualWake
    // On its side or in split screen, the rows of buttons share space to leave some for the day.
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
    val short = window.height < 480.dp
    val oneRow = short && window.width >= 700.dp
    val today = CalendarPages(recent, zone, usualWake, now).today
    var week by rememberSaveable { mutableStateOf(false) }
    // Null means "today", so the calendar moves on by itself in the morning.
    var chosen by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val date = chosen ?: today
    var tapped by remember { mutableStateOf<Waking?>(null) }
    val step = if (week) 7L else 1L

    fun go(to: LocalDate) {
        chosen = to.takeIf { it < today }
    }

    val first = if (week) date.minusDays(6) else date
    val sleeps by remember(first, date, zone) { model.sleeps(first, date, zone) }.collectAsState(null)

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        val title = when {
            week && date == today -> stringResource(R.string.last_7_days)
            week -> stringResource(R.string.range, words.shortDate(first), words.shortDate(date))
            // The whole date only fits beside the buttons in a wide window.
            short && !oneRow && date < today.minusDays(1) -> words.shortDate(date)
            else -> words.day(date, today)
        }
        val withFeeds = !week && state.feeds.shown
        val arrows = @Composable {
            Arrow("‹", stringResource(if (week) R.string.earlier_week else R.string.earlier_day), true) { go(date.minusDays(step)) }
            Arrow("›", stringResource(if (week) R.string.later_week else R.string.later_day), date < today) { go(date.plusDays(step)) }
        }
        val dayOrWeek = @Composable { modifier: Modifier ->
            Row(modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
                Segment(stringResource(R.string.day), !week, Modifier.weight(1f)) { week = false }
                Segment(stringResource(R.string.week), week, Modifier.weight(1f)) { week = true }
            }
        }
        if (short) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(
                    title,
                    Modifier.weight(1.2f).semantics { heading() },
                    style = NodkinText.Title.copy(lineHeight = 1.2.em),
                    autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = NodkinText.Title.fontSize),
                    // Only a week's dates are short enough words to break well.
                    maxLines = if (week && !oneRow) 2 else 1,
                    softWrap = week && !oneRow,
                )
                arrows()
                dayOrWeek(Modifier.weight(if (oneRow) 1.2f else 1.8f))
                if (oneRow) FilterRow(filter, withFeeds, Modifier.weight(2f), onFilter)
            }
            if (!oneRow) {
                FilterRow(filter, withFeeds, Modifier.fillMaxWidth(), onFilter)
                HiddenNote(filter, withFeeds, Modifier.fillMaxWidth(), onFilter)
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                ScreenTitle(title, Modifier.weight(1f))
                arrows()
            }
            dayOrWeek(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            FilterRow(filter, withFeeds, Modifier.fillMaxWidth().padding(bottom = 4.dp), onFilter)
            HiddenNote(filter, withFeeds, Modifier.fillMaxWidth(), onFilter)
        }
        val loaded = sleeps ?: return@Column
        val nothing = filter.nothing(withFeeds)
        if (oneRow && (week || nothing)) HiddenNote(filter, withFeeds, Modifier.fillMaxWidth(), onFilter)
        if (nothing) return@Column
        val pages = CalendarPages(loaded, zone, usualWake, now)
        if (week) {
            WeekView(pages.week(date), loaded, filter, today, now) {
                week = false
                go(it)
            }
        } else {
            val page = pages.page(date)
            val feeds by remember(page) { model.feeds(page) }.collectAsState(emptyList())
            DayView(
                page, page.date == today, loaded, feeds.takeIf { withFeeds && filter.feeds }, state.prediction, now,
                onOpenSleep, onOpenFeed, onAdd, filter, headings = !short, onOpenWaking = { tapped = it },
                // Beside the totals, to leave the day as much room as possible.
                beside = { if (oneRow) HiddenNote(filter, withFeeds, Modifier.weight(1f), onFilter) },
            )
        }
    }
    tapped?.let { waking ->
        WakingDialog(
            waking,
            onMove = { to, onResult -> onMoveWaking(waking, to, onResult) },
            onRemove = {
                tapped = null
                onRemoveWaking(waking)
            },
            onDismiss = { tapped = null },
        )
    }
}

@Composable
private fun Arrow(symbol: String, spoken: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick, Modifier.size(56.dp).semantics { contentDescription = spoken }, enabled = enabled) {
        Text(symbol, fontSize = 32.sp, color = if (enabled) NodkinColors.Text else NodkinColors.Line)
    }
}

@Composable
fun Segment(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) NodkinColors.Text else NodkinColors.Panel)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = NodkinText.BodyBold,
            color = if (selected) NodkinColors.Ground else NodkinColors.Quiet,
            autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = NodkinText.BodyBold.fontSize),
            maxLines = 1,
            softWrap = false,
        )
    }
}
