package net.simoncor.pacer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.simoncor.pacer.R
import net.simoncor.pacer.settings.ThemeMode

/** What the website has and Material has no name for. */
class Accents(val warning: Color, val highlight: Color, val activeBorder: Color)

private val DarkAccents = Accents(Color(0xFFF5A97F), Color(0xFFEED49F), Color(0xFF7AA2F7))
private val LightAccents = Accents(Color(0xFFC2500A), Color(0xFFA8640A), Color(0xFF3565C9))

val LocalAccents = staticCompositionLocalOf { DarkAccents }

// The palettes noctalia and noctalia-light of the website.
private val DarkColors = darkColorScheme(
    primary = Color(0xFF5E8EE6),
    onPrimary = Color(0xFF0A0D14),
    primaryContainer = Color(0xFF2C3444),
    onPrimaryContainer = Color(0xFF70B4FF),
    secondary = Color(0xFF70B4FF),
    onSecondary = Color(0xFF0A0D14),
    secondaryContainer = Color(0xFF2C3444),
    onSecondaryContainer = Color(0xFFFFFFFF),
    tertiary = Color(0xFFA6DA95),
    onTertiary = Color(0xFF0A0D14),
    tertiaryContainer = Color(0xFF2C3444),
    onTertiaryContainer = Color(0xFFA6DA95),
    error = Color(0xFFED8796),
    onError = Color(0xFF0A0D14),
    errorContainer = Color(0xFF402B38),
    onErrorContainer = Color(0xFFED8796),
    background = Color(0xFF0A0D14),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0A0D14),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF2C3444),
    onSurfaceVariant = Color(0xFFAEB8CC),
    surfaceTint = Color(0xFF141925),
    surfaceContainerLowest = Color(0xFF0A0D14),
    surfaceContainerLow = Color(0xFF141925),
    surfaceContainer = Color(0xFF141925),
    surfaceContainerHigh = Color(0xFF141925),
    surfaceContainerHighest = Color(0xFF2C3444),
    outline = Color(0xFF8491AB),
    outlineVariant = Color(0xFF2C3444),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF3565C9),
    onPrimary = Color(0xFFE9EDF6),
    primaryContainer = Color(0xFFDDE2EE),
    onPrimaryContainer = Color(0xFF3565C9),
    secondary = Color(0xFF1E66F5),
    onSecondary = Color(0xFFE9EDF6),
    secondaryContainer = Color(0xFFDDE2EE),
    onSecondaryContainer = Color(0xFF0A0D14),
    tertiary = Color(0xFF2F7D1F),
    onTertiary = Color(0xFFE9EDF6),
    tertiaryContainer = Color(0xFFDDE2EE),
    onTertiaryContainer = Color(0xFF2F7D1F),
    error = Color(0xFFD20F39),
    onError = Color(0xFFE9EDF6),
    errorContainer = Color(0xFFF8D9DF),
    onErrorContainer = Color(0xFFD20F39),
    background = Color(0xFFE9EDF6),
    onBackground = Color(0xFF0A0D14),
    surface = Color(0xFFE9EDF6),
    onSurface = Color(0xFF0A0D14),
    surfaceVariant = Color(0xFFDDE2EE),
    onSurfaceVariant = Color(0xFF434D63),
    surfaceTint = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFE9EDF6),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFDDE2EE),
    outline = Color(0xFF5F6A82),
    outlineVariant = Color(0xFFDDE2EE),
)

@OptIn(ExperimentalTextApi::class)
private fun maven(weight: FontWeight) =
    Font(R.font.maven_pro, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val MavenPro = FontFamily(maven(FontWeight.Normal), maven(FontWeight.Medium), maven(FontWeight.Bold))

/** Only for what comes from a terminal. */
val JetBrainsMono = FontFamily(Font(R.font.jetbrains_mono))

/** Nothing people have to read is smaller than 13, except the word in a tag. */
private fun TextStyle.read() = copy(fontFamily = MavenPro, fontSize = maxOf(fontSize.value, 13f).sp)

private fun TextStyle.title() = copy(fontFamily = MavenPro, fontWeight = FontWeight.Bold)

private val PacerTypography = Typography().run {
    Typography(
        displayLarge = displayLarge.title(),
        displayMedium = displayMedium.title(),
        displaySmall = displaySmall.title(),
        headlineLarge = headlineLarge.title(),
        headlineMedium = headlineMedium.title(),
        headlineSmall = headlineSmall.title(),
        titleLarge = titleLarge.title(),
        titleMedium = titleMedium.title(),
        titleSmall = titleSmall.title(),
        bodyLarge = bodyLarge.read(),
        bodyMedium = bodyMedium.read(),
        bodySmall = bodySmall.read(),
        labelLarge = labelLarge.read(),
        labelMedium = labelMedium.read(),
        labelSmall = labelSmall.read(),
    )
}

private val PacerShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

@Composable
fun PacerTheme(theme: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalAccents provides if (dark) DarkAccents else LightAccents) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = PacerTypography,
            shapes = PacerShapes,
            content = content,
        )
    }
}
