package app.voicespace.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Violet = Color(0xFF7C5CFF)
private val VioletLight = Color(0xFFC8BAFF)
private val Coral = Color(0xFFFF6B6B)
private val Ink = Color(0xFF14111F)
private val InkSurface = Color(0xFF1E1A2C)
private val InkSurfaceHigh = Color(0xFF2A2540)

private val DarkColors = darkColorScheme(
    primary = VioletLight,
    onPrimary = Color(0xFF2B1A73),
    primaryContainer = Color(0xFF4A35B8),
    onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = Color(0xFFFFB3AE),
    secondaryContainer = Color(0xFF7A2E2B),
    tertiary = Color(0xFF7FE0C9),
    background = Ink,
    onBackground = Color(0xFFEAE6F4),
    surface = Ink,
    onSurface = Color(0xFFEAE6F4),
    surfaceVariant = InkSurfaceHigh,
    onSurfaceVariant = Color(0xFFC9C3D9),
    surfaceContainerLowest = Color(0xFF0F0D18),
    surfaceContainerLow = Color(0xFF1A1726),
    surfaceContainer = InkSurface,
    surfaceContainerHigh = InkSurfaceHigh,
    surfaceContainerHighest = Color(0xFF353050),
    outline = Color(0xFF938DA6),
    outlineVariant = Color(0xFF49445A),
    error = Color(0xFFFFB4AB),
)

private val LightColors = lightColorScheme(
    primary = Violet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6DEFF),
    onPrimaryContainer = Color(0xFF22005D),
    secondary = Coral,
    secondaryContainer = Color(0xFFFFDAD6),
    tertiary = Color(0xFF006B5A),
    background = Color(0xFFFCF8FF),
    surface = Color(0xFFFCF8FF),
    surfaceContainerLow = Color(0xFFF6F1FC),
    surfaceContainer = Color(0xFFF0EBF7),
    surfaceContainerHigh = Color(0xFFEAE5F1),
)

private val AppTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 0.1.sp),
    )
}

@Composable
fun VoiceSpaceTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
