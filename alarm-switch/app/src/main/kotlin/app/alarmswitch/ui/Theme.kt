package app.alarmswitch.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.alarmswitch.R
import app.alarmswitch.core.Palette

/** The palette as Compose colours. "Lit" is on, "off" is off. */
@Immutable
data class Shades(private val palette: Palette) {
    val lit = Color(palette.lit)
    val litStep = Color(palette.litStep)
    val ink = Color(palette.ink)
    val inkSoft = Color(palette.inkSoft)
    val off = Color(palette.off)
    val offStep = Color(palette.offStep)
    val offTrack = Color(palette.offTrack)
    val offDim = Color(palette.offDim)
    val night = Color(palette.night)
    val card = Color(palette.card)
    val control = Color(palette.control)
    val moon = Color(palette.moon)
    val moonSoft = Color(palette.moonSoft)
    val dusk = Color(palette.dusk)
}

val LocalShades = staticCompositionLocalOf<Shades> { error("Wrap this in SwitchTheme") }

val shades: Shades
    @Composable get() = LocalShades.current

@OptIn(ExperimentalTextApi::class)
private fun flex(weight: Int, opticalSize: Float) = Font(
    resId = R.font.google_sans_flex,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight),
        FontVariation.Setting("opsz", opticalSize),
    ),
)

private val Reading = FontFamily(flex(450, 18f), flex(560, 18f), flex(650, 18f))
private val Display = FontFamily(flex(700, 144f))

/** Text sizes used on every screen. */
object Type {
    /** Clock times large enough to read without glasses. Digits share one width so nothing jumps. */
    val clock = TextStyle(
        fontFamily = Display, fontWeight = FontWeight(700), letterSpacing = (-0.035).em, lineHeight = 0.95.em,
        fontFeatureSettings = "tnum",
    )
    val title = TextStyle(fontFamily = Reading, fontWeight = FontWeight(650), fontSize = 28.sp, lineHeight = 34.sp)
    val heading = TextStyle(fontFamily = Reading, fontWeight = FontWeight(650), fontSize = 20.sp, lineHeight = 26.sp)
    val strong = TextStyle(fontFamily = Reading, fontWeight = FontWeight(560), fontSize = 17.sp, lineHeight = 23.sp)
    val body = TextStyle(fontFamily = Reading, fontWeight = FontWeight(450), fontSize = 16.sp, lineHeight = 23.sp)
    val small = TextStyle(fontFamily = Reading, fontWeight = FontWeight(450), fontSize = 14.sp, lineHeight = 20.sp)
    val button = TextStyle(fontFamily = Reading, fontWeight = FontWeight(650), fontSize = 17.sp, lineHeight = 22.sp)
}

@Composable
fun SwitchTheme(shades: Shades, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = shades.lit,
        onPrimary = shades.ink,
        primaryContainer = shades.lit,
        onPrimaryContainer = shades.ink,
        secondary = shades.lit,
        onSecondary = shades.ink,
        secondaryContainer = shades.control,
        onSecondaryContainer = shades.moon,
        tertiary = shades.lit,
        onTertiary = shades.ink,
        tertiaryContainer = shades.control,
        onTertiaryContainer = shades.moon,
        background = shades.night,
        onBackground = shades.moon,
        surface = shades.night,
        onSurface = shades.moon,
        surfaceVariant = shades.control,
        onSurfaceVariant = shades.moonSoft,
        surfaceContainerLowest = shades.night,
        surfaceContainerLow = shades.card,
        surfaceContainer = shades.card,
        surfaceContainerHigh = shades.card,
        surfaceContainerHighest = shades.control,
        outline = shades.moonSoft,
        outlineVariant = shades.offTrack,
    )
    CompositionLocalProvider(LocalShades provides shades) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}

/** For the few ready-made pieces, such as the time and date pickers. */
private val typography = Typography().run {
    fun TextStyle.ours() = copy(fontFamily = Reading)
    copy(
        displayLarge = displayLarge.ours(), displayMedium = displayMedium.ours(), displaySmall = displaySmall.ours(),
        headlineLarge = headlineLarge.ours(), headlineMedium = headlineMedium.ours(), headlineSmall = headlineSmall.ours(),
        titleLarge = titleLarge.ours(), titleMedium = titleMedium.ours(), titleSmall = titleSmall.ours(),
        bodyLarge = bodyLarge.ours(), bodyMedium = bodyMedium.ours(), bodySmall = bodySmall.ours(),
        labelLarge = labelLarge.ours(), labelMedium = labelMedium.ours(), labelSmall = labelSmall.ours(),
    )
}
