package app.nodkin.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.R
import app.nodkin.core.sleep.SleepType
import app.nodkin.ui.QuietButton
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText

/** What the calendar shows. Kept only while the app is open, so nothing stays hidden by accident. */
data class CalendarFilter(val naps: Boolean = true, val nights: Boolean = true, val feeds: Boolean = true) {
    fun shows(type: SleepType) = if (type == SleepType.NAP) naps else nights
}

/** On and off buttons for each kind of entry. Week has no feeds, so [withFeeds] is false there. */
@Composable
fun FilterRow(filter: CalendarFilter, withFeeds: Boolean, modifier: Modifier = Modifier, onChange: (CalendarFilter) -> Unit) {
    Row(modifier, Arrangement.spacedBy(8.dp)) {
        val each = Modifier.weight(1f)
        Toggle(stringResource(R.string.filter_naps), NodkinColors.Sleep, filter.naps, each) { onChange(filter.copy(naps = it)) }
        Toggle(stringResource(R.string.filter_nights), NodkinColors.Night, filter.nights, each) { onChange(filter.copy(nights = it)) }
        if (withFeeds) Toggle(stringResource(R.string.feeds), NodkinColors.Feed, filter.feeds, each) { onChange(filter.copy(feeds = it)) }
    }
}

/** Says what is hidden, with a way back, so nothing looks lost. */
@Composable
fun HiddenNote(filter: CalendarFilter, withFeeds: Boolean, modifier: Modifier = Modifier, onChange: (CalendarFilter) -> Unit) {
    hidden(filter, withFeeds)?.let {
        Row(modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(stringResource(it), Modifier.weight(1f), style = NodkinText.BodyBold)
            QuietButton(stringResource(R.string.show_all), { onChange(CalendarFilter()) })
        }
    }
}

fun CalendarFilter.nothing(withFeeds: Boolean) = !naps && !nights && !(withFeeds && feeds)

private fun hidden(filter: CalendarFilter, withFeeds: Boolean): Int? {
    val feeds = filter.feeds || !withFeeds
    return when {
        filter.nothing(withFeeds) -> R.string.nothing_selected
        filter.naps && filter.nights -> if (feeds) null else R.string.feeds_hidden
        filter.naps -> if (feeds) R.string.nights_hidden else R.string.nights_and_feeds_hidden
        filter.nights -> if (feeds) R.string.naps_hidden else R.string.naps_and_feeds_hidden
        else -> R.string.naps_and_nights_hidden
    }
}

/** The square is the color its entries have below: filled when on, empty when off. */
@Composable
private fun Toggle(text: String, color: Color, on: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .clip(shape)
            .then(if (on) Modifier.background(NodkinColors.Panel) else Modifier.border(2.dp, NodkinColors.Line, shape))
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp)
            .padding(horizontal = 6.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        val square = Modifier.size(16.dp).clip(RoundedCornerShape(4.dp))
        Box(if (on) square.entry(color) else square.border(2.dp, NodkinColors.Quiet, RoundedCornerShape(4.dp)))
        Text(
            text,
            Modifier.weight(1f, fill = false),
            style = NodkinText.BodyBold,
            color = if (on) NodkinColors.Text else NodkinColors.Quiet,
            autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = NodkinText.BodyBold.fontSize),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** The color of a kind of entry. Night is dark, so it gets an edge that shows up on any background. */
fun Modifier.entry(color: Color, shape: Shape = RoundedCornerShape(4.dp)): Modifier =
    background(color, shape).then(if (color == NodkinColors.Night) Modifier.border(1.dp, NodkinColors.Sleep, shape) else Modifier)
