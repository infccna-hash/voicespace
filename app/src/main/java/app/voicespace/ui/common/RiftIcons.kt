package app.voicespace.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voicespace.ui.theme.Rift

/**
 * The app's icon look: rounded line icons filled with the Rift light (cyan → violet → magenta),
 * with an optional soft glow behind. Used instead of emoji so every icon belongs to one family.
 */
@Composable
fun RiftGlyph(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    glow: Boolean = false,
    brush: Brush = RiftLight,
) {
    Box(
        modifier.size(size * 1.5f).then(
            if (glow) Modifier.drawBehind {
                drawCircle(Brush.radialGradient(listOf(Rift.Violet.copy(alpha = 0.55f), Color.Transparent)), radius = this.size.minDimension * 0.6f)
            } else Modifier,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription,
            tint = Color.White,
            modifier = Modifier.size(size)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithCache {
                    onDrawWithContent {
                        drawContent()
                        drawRect(brush, blendMode = BlendMode.SrcAtop)
                    }
                },
        )
    }
}

/** Diagonal Rift light for glyphs. */
val RiftLight: Brush = Brush.linearGradient(listOf(Rift.Cyan, Rift.Violet, Rift.Magenta))

/**
 * Round glass button with a light ring and a glowing glyph; lit up when [active].
 * Label underneath, small, for side rails.
 */
@Composable
fun RiftOrbButton(
    icon: ImageVector,
    label: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 48.dp,
) {
    Column(
        modifier.semantics(mergeDescendants = true) { role = Role.Button; label?.let { contentDescription = it } },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.size(size)
                .drawBehind {
                    if (active) drawCircle(Brush.radialGradient(listOf(Rift.Magenta.copy(alpha = 0.45f), Color.Transparent)), radius = this.size.minDimension * 0.8f)
                }
                .clip(CircleShape)
                .background(
                    if (active) Brush.radialGradient(listOf(Rift.Violet.copy(alpha = 0.9f), Color(0xFF3A2580)))
                    else Brush.radialGradient(listOf(Rift.NebulaHigh.copy(alpha = 0.85f), Rift.Void.copy(alpha = 0.75f))),
                )
                .border(1.dp, if (active) Brush.linearGradient(listOf(Rift.Cyan, Rift.Magenta)) else Brush.linearGradient(listOf(Rift.Cyan.copy(alpha = 0.45f), Rift.Violet.copy(alpha = 0.25f), Rift.Magenta.copy(alpha = 0.45f))), CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (!enabled) Icon(icon, null, tint = Rift.Muted, modifier = Modifier.size(size * 0.46f))
            else if (active) Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.46f))
            else RiftGlyph(icon, null, size = size * 0.46f)
        }
        if (label != null) Text(
            label, color = if (active) Rift.Starlight else Color.White.copy(alpha = 0.85f), fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
