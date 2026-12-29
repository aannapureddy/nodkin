package app.nodkin.ui.feed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText

/** True when text is large enough that side-by-side content should stack, as in "Home, double text size". */
@Composable
fun isTextLarge(): Boolean = LocalDensity.current.fontScale > 1.2f

enum class FeedButtonStyle { SOLID, TINTED, OUTLINE }

@Composable
fun FeedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: FeedButtonStyle = FeedButtonStyle.TINTED,
    height: Dp = 64.dp,
    size: TextUnit = 20.sp,
    spoken: String? = null,
) {
    val (container, content, border) = when (style) {
        FeedButtonStyle.SOLID -> Triple(NodkinColors.Feed, NodkinColors.OnFeed, null)
        FeedButtonStyle.TINTED -> Triple(NodkinColors.FeedTint, NodkinColors.Text, NodkinColors.Feed)
        FeedButtonStyle.OUTLINE -> Triple(NodkinColors.Ground.copy(alpha = 0f), NodkinColors.Text, NodkinColors.Line)
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = height).then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier),
        shape = RoundedCornerShape(18.dp),
        border = border?.let { BorderStroke(2.dp, it) },
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(text, fontSize = size, lineHeight = size * 1.15f, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** Shared frame of the feed screens: a way back, a title, content that scrolls, and buttons in thumb reach. */
@Composable
fun FeedScreen(
    title: String,
    back: String,
    onBack: () -> Unit,
    announceTitle: Boolean = false,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(
                Modifier.padding(start = 16.dp, top = 12.dp).clickable(role = Role.Button, onClick = onBack).heightIn(min = 48.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(back, textDecoration = TextDecoration.Underline)
            }
            Text(
                title,
                Modifier.padding(horizontal = 24.dp).padding(top = 8.dp).semantics {
                    heading()
                    // Says "Feeding, left" or "Paused" when that changes, never the seconds.
                    if (announceTitle) liveRegion = LiveRegionMode.Polite
                },
                style = NodkinText.Title,
            )
            content()
        }
        Column(
            Modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = buttons,
        )
    }
}

/** A label with a violet value that can be tapped. */
@Composable
fun FeedRow(label: String, value: String, onClick: () -> Unit) {
    HorizontalDivider(color = NodkinColors.Line)
    val row = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(vertical = 4.dp)
    if (isTextLarge()) {
        Column(row, Arrangement.Center) {
            Text(label)
            if (value.isNotEmpty()) Text(value, color = NodkinColors.Feed)
        }
    } else {
        Row(row, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Text(value, color = NodkinColors.Feed, textAlign = TextAlign.End)
        }
    }
}
