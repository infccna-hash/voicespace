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
import app.voicespace.ui.common.RiftLogo
import app.voicespace.ui.common.riftBackground
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun WelcomeScreen(onGetStarted: () -> Unit, onSignIn: () -> Unit) {
    Column(
        Modifier.fillMaxSize().riftBackground(androidx.compose.ui.geometry.Offset(0.5f, 0.35f))
            .safeDrawingPadding().padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        PulsingLogo(Modifier.size(220.dp))
        Spacer(Modifier.height(32.dp))
        Text("VoiceSpace", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(12.dp))
        Text(
            "Voices from another dimension. Share ideas out loud with communities that care about the same things.",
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

/** The logo, breathing slowly, as if something on the other side is about to speak. */
@Composable
private fun PulsingLogo(modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "logo").animateFloat(
        0.96f, 1.04f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "breath",
    )
    RiftLogo(modifier.graphicsLayer { scaleX = t; scaleY = t })
}
