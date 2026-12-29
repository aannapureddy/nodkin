package app.nodkin.ui.theme

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.nodkin.R

/** Colors from the design. Amber means awake and the main action. Teal means sleep. Violet means feeds. */
object NodkinColors {
    val Ground = Color(0xFF101614)
    val Panel = Color(0xFF1B2421)
    val Line = Color(0xFF2F3B37)
    val Text = Color(0xFFEAF0EC)
    val Quiet = Color(0xFFA3B2AB)
    val Awake = Color(0xFFF4BE7E)
    val OnAwake = Color(0xFF14110B)
    val Sleep = Color(0xFF8CC7B9)
    val Night = Color(0xFF2F5A51)
    val OnSleep = Color(0xFF0B1412)
    val Danger = Color(0xFFFFA38F)
    val DangerTint = Color(0xFF3A201B)
    val Feed = Color(0xFFA48CFF)
    val FeedTint = Color(0xFF2C2650)
    val OnFeed = Color(0xFF120B2A)
}

val Atkinson = FontFamily(
    Font(R.font.atkinson_regular, FontWeight.Normal),
    Font(R.font.atkinson_bold, FontWeight.Bold),
)

object NodkinText {
    val Small = TextStyle(fontFamily = Atkinson, fontSize = 16.sp, lineHeight = 22.sp)
    val Body = TextStyle(fontFamily = Atkinson, fontSize = 18.sp, lineHeight = 24.sp)
    val BodyBold = Body.copy(fontWeight = FontWeight.Bold)
    val Title = TextStyle(fontFamily = Atkinson, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
    val Button = TextStyle(fontFamily = Atkinson, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
}

@Composable
fun NodkinTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.atkinson() = copy(fontFamily = Atkinson)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = NodkinColors.Awake,
            onPrimary = NodkinColors.OnAwake,
            primaryContainer = NodkinColors.Awake,
            onPrimaryContainer = NodkinColors.OnAwake,
            secondary = NodkinColors.Sleep,
            onSecondary = NodkinColors.OnSleep,
            secondaryContainer = NodkinColors.Line,
            onSecondaryContainer = NodkinColors.Text,
            tertiary = NodkinColors.Sleep,
            onTertiary = NodkinColors.OnSleep,
            tertiaryContainer = NodkinColors.Sleep,
            onTertiaryContainer = NodkinColors.OnSleep,
            background = NodkinColors.Ground,
            onBackground = NodkinColors.Text,
            surface = NodkinColors.Ground,
            onSurface = NodkinColors.Text,
            onSurfaceVariant = NodkinColors.Quiet,
            surfaceDim = NodkinColors.Ground,
            surfaceBright = NodkinColors.Line,
            surfaceContainerLowest = NodkinColors.Ground,
            surfaceContainerLow = NodkinColors.Panel,
            surfaceContainer = NodkinColors.Panel,
            surfaceContainerHigh = NodkinColors.Panel,
            surfaceContainerHighest = NodkinColors.Line,
            // Used by the "Saved" bar. Kept dark so it doesn't light up a dark room.
            inverseSurface = NodkinColors.Line,
            inverseOnSurface = NodkinColors.Text,
            inversePrimary = NodkinColors.Awake,
            outline = NodkinColors.Quiet,
            outlineVariant = NodkinColors.Line,
            error = NodkinColors.Danger,
        ),
        typography = Typography(
            displayLarge = base.displayLarge.atkinson(),
            displayMedium = base.displayMedium.atkinson(),
            displaySmall = base.displaySmall.atkinson(),
            headlineLarge = base.headlineLarge.atkinson(),
            headlineMedium = base.headlineMedium.atkinson(),
            headlineSmall = base.headlineSmall.atkinson(),
            titleLarge = base.titleLarge.atkinson(),
            titleMedium = base.titleMedium.atkinson(),
            titleSmall = base.titleSmall.atkinson(),
            bodyLarge = NodkinText.Body,
            bodyMedium = NodkinText.Small,
            bodySmall = base.bodySmall.atkinson(),
            labelLarge = NodkinText.Small.copy(fontWeight = FontWeight.Bold),
            labelMedium = base.labelMedium.atkinson(),
            labelSmall = base.labelSmall.atkinson(),
        ),
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides NodkinText.Body,
            content = content,
        )
    }
}
