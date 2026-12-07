package app.voicespace.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.voicespace.R

/**
 * "Rift": the app is a dark void and sound is the only light source. Colour and glow belong to
 * things that play; everything else stays quiet. Always dark, by design.
 */
object Rift {
    val Void = Color(0xFF07060F)
    val Deep = Color(0xFF0D0920)
    val Nebula = Color(0xFF1A1238)
    val NebulaHigh = Color(0xFF241A4A)
    val Violet = Color(0xFF8B6CFF)
    val Cyan = Color(0xFF4DEBFF)
    val Magenta = Color(0xFFFF4FD8)
    val Starlight = Color(0xFFEDEBFF)
    val Haze = Color(0xFFC9C3EA)
    val Muted = Color(0xFFA9A3C9)
    val Line = Color(0x1FEDEBFF)

    /** The signature cyan → violet → magenta sweep. */
    val spectrum = listOf(Cyan, Violet, Magenta)
    fun spectrumBrush() = Brush.horizontalGradient(spectrum)
}

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) =
    Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Headings, handles and numbers. */
val Unbounded = FontFamily(
    variable(R.font.unbounded, 400), variable(R.font.unbounded, 500),
    variable(R.font.unbounded, 600), variable(R.font.unbounded, 800),
)

/** Body text and controls. */
val Inter = FontFamily(
    variable(R.font.inter, 400), variable(R.font.inter, 500),
    variable(R.font.inter, 600), variable(R.font.inter, 700),
)

private val RiftColors = darkColorScheme(
    primary = Rift.Violet,
    onPrimary = Rift.Void,
    primaryContainer = Color(0xFF3A2A85),
    onPrimaryContainer = Rift.Starlight,
    secondary = Rift.Cyan,
    onSecondary = Rift.Void,
    secondaryContainer = Color(0xFF0E4A55),
    onSecondaryContainer = Color(0xFFD6FAFF),
    tertiary = Rift.Magenta,
    onTertiary = Rift.Void,
    tertiaryContainer = Color(0xFF5C1A50),
    onTertiaryContainer = Color(0xFFFFD8F4),
    background = Rift.Void,
    onBackground = Rift.Starlight,
    surface = Rift.Void,
    onSurface = Rift.Starlight,
    surfaceVariant = Rift.NebulaHigh,
    onSurfaceVariant = Rift.Haze,
    surfaceTint = Rift.Violet,
    surfaceContainerLowest = Color(0xFF05040B),
    surfaceContainerLow = Rift.Deep,
    surfaceContainer = Color(0xFF130E2C),
    surfaceContainerHigh = Rift.Nebula,
    surfaceContainerHighest = Rift.NebulaHigh,
    inverseSurface = Rift.Starlight,
    inverseOnSurface = Rift.Void,
    outline = Color(0xFF7D769E),
    outlineVariant = Color(0xFF332A5C),
    error = Color(0xFFFF8A9A),
    onError = Rift.Void,
    errorContainer = Color(0xFF5C1022),
    onErrorContainer = Color(0xFFFFD9DE),
    scrim = Color(0xCC000000),
)

private val RiftTypography = Typography().let { b ->
    fun TextStyle.display(w: Int, spacing: Double = -0.01) =
        copy(fontFamily = Unbounded, fontWeight = FontWeight(w), letterSpacing = (fontSize.value * spacing).sp)
    fun TextStyle.body() = copy(fontFamily = Inter, letterSpacing = (fontSize.value * 0.005).sp)
    Typography(
        displayLarge = b.displayLarge.display(800, -0.02),
        displayMedium = b.displayMedium.display(800, -0.02),
        displaySmall = b.displaySmall.display(800, -0.02),
        headlineLarge = b.headlineLarge.display(600),
        headlineMedium = b.headlineMedium.display(600),
        headlineSmall = b.headlineSmall.copy(fontSize = 22.sp).display(600),
        titleLarge = b.titleLarge.copy(fontSize = 20.sp).display(600),
        titleMedium = b.titleMedium.copy(fontFamily = Inter, fontWeight = FontWeight.SemiBold),
        titleSmall = b.titleSmall.copy(fontFamily = Inter, fontWeight = FontWeight.SemiBold),
        bodyLarge = b.bodyLarge.body(),
        bodyMedium = b.bodyMedium.body(),
        bodySmall = b.bodySmall.body(),
        labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 0.1.sp),
        labelMedium = b.labelMedium.body(),
        labelSmall = b.labelSmall.body(),
    )
}

@Composable
fun VoiceSpaceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = RiftColors, typography = RiftTypography, content = content)
}
