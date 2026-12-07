package app.voicespace.ui.onboarding

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.voicespace.ui.common.PrimaryButton
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun WelcomeScreen(onGetStarted: () -> Unit, onSignIn: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        WaveLogo(Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = "VoiceSpace logo" })
        Spacer(Modifier.height(32.dp))
        Text("VoiceSpace", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(12.dp))
        Text(
            "Say it out loud. Share ideas by voice with communities that care about the same things.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.weight(1f))
        PrimaryButton("Get started", onGetStarted)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) { Text("I already have an account") }
    }
}

@Composable
private fun WaveLogo(modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "wave").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2400), RepeatMode.Restart), label = "phase",
    )
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val bars = 13
        val gap = 10.dp.toPx()
        val barW = 10.dp.toPx()
        val total = bars * barW + (bars - 1) * gap
        val startX = (size.width - total) / 2
        for (i in 0 until bars) {
            val phase = (t * 2 * PI + i * 0.55).toFloat()
            val envelope = sin(PI * (i + 0.5) / bars).toFloat()
            val h = size.height * (0.18f + 0.82f * envelope * (0.55f + 0.45f * sin(phase)))
            drawRoundRect(
                color = color.copy(alpha = 0.55f + 0.45f * envelope),
                topLeft = Offset(startX + i * (barW + gap), (size.height - h) / 2),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2),
            )
        }
    }
}

