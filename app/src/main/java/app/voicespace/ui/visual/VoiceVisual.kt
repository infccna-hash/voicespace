package app.voicespace.ui.visual

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import app.voicespace.audio.VisualEnvelope
import app.voicespace.ui.feed.Waveform
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Animated visual for a playing voice clip. [levels] is read every frame (60 fps), usually
 * from the post's [VisualEnvelope] at the current playback position. Nothing is recorded or
 * analysed on the listener's phone, so no microphone permission is needed.
 *
 * If the person turned animations off in system settings, the Minimal style is shown instead.
 */
@Composable
fun VoiceVisual(
    style: VisualStyle,
    palette: VisualPalette,
    levels: () -> VisualEnvelope.Levels,
    progress: () -> Float,
    waveform: List<Float>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val effective = if (reduceMotion) VisualStyle.MINIMAL else style

    if (effective == VisualStyle.MINIMAL) {
        Box(
            modifier.background(Brush.verticalGradient(listOf(palette.backgroundTop, palette.backgroundBottom))),
            contentAlignment = Alignment.Center,
        ) {
            Waveform(
                bars = waveform,
                progress = progress(),
                playedColor = palette.primary,
                idleColor = palette.secondary.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.35f).padding(horizontal = 24.dp),
            )
        }
        return
    }

    // Frame clock + smoothed levels. Reading these inside Canvas only redraws; no recomposition.
    val time = remember { mutableFloatStateOf(0f) }
    val smooth = remember { FloatArray(4) }
    LaunchedEffect(Unit) {
        val start = androidx.compose.runtime.withFrameNanos { it }
        while (true) androidx.compose.runtime.withFrameNanos { time.floatValue = (it - start) / 1e9f }
    }
    val shader = remember(effective) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { Shaders.forStyle(effective) }.getOrNull() else null
    }

    Canvas(modifier) {
        val t = time.floatValue
        val target = levels()
        // Fast attack, slower release: lively but not jittery.
        fun ease(i: Int, v: Float) { smooth[i] += (v - smooth[i]) * (if (v > smooth[i]) 0.45f else 0.12f) }
        ease(0, target.level); ease(1, target.low); ease(2, target.mid); ease(3, target.high)
        val lv = VisualEnvelope.Levels(smooth[0], smooth[1], smooth[2], smooth[3])

        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.setFloatUniform("res", size.width, size.height)
            shader.setFloatUniform("t", t)
            shader.setFloatUniform("level", lv.level)
            shader.setFloatUniform("low", lv.low)
            shader.setFloatUniform("mid", lv.mid)
            shader.setFloatUniform("high", lv.high)
            shader.setColorUniform("bgTop", palette.backgroundTop.toArgb())
            shader.setColorUniform("bgBottom", palette.backgroundBottom.toArgb())
            shader.setColorUniform("c1", palette.primary.toArgb())
            shader.setColorUniform("c2", palette.secondary.toArgb())
            shader.setColorUniform("c3", palette.accent.toArgb())
            drawRect(ShaderBrush(shader))
            return@Canvas
        }

        drawRect(Brush.verticalGradient(listOf(palette.backgroundTop, palette.backgroundBottom)))
        when (effective) {
            VisualStyle.RIFT -> rift(lv, t, palette)
            VisualStyle.BARS -> bars(lv, t, palette)
            VisualStyle.CIRCLE_PULSE -> circlePulse(lv, t, palette)
            VisualStyle.ORB -> orb(lv, t, palette)
            VisualStyle.PARTICLES -> particles(lv, t, palette)
            VisualStyle.AURORA -> aurora(lv, t, palette)
            VisualStyle.NEON_WAVE -> neonWave(lv, t, palette)
            VisualStyle.OSCILLOSCOPE -> oscilloscope(lv, t, palette)
            VisualStyle.MINIMAL -> Unit
        }
    }
}

/**
 * The brand portal: tilted rings that open with the bass and glow with the voice, and a wave that
 * comes through the middle, flat at the edges and alive in the rift.
 */
private fun DrawScope.rift(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    val c = center
    val unit = min(size.width, size.height)
    val open = 1f + 0.18f * lv.low + 0.08f * lv.level
    drawCircle(
        Brush.radialGradient(listOf(p.primary.copy(alpha = 0.25f + 0.45f * lv.level), Color.Transparent), c, unit * 0.55f * open),
        unit * 0.55f * open, c,
    )
    val colours = listOf(p.secondary, p.primary, p.accent)
    rotate(-14f, pivot = c) {
        for (i in 0 until 5) {
            // Rings drift outwards slowly, so the portal seems to pull you in.
            val phase = ((t * 0.08f + i / 5f) % 1f)
            val rx = unit * (0.12f + 0.38f * phase) * open
            val ry = rx * 0.36f
            drawOval(
                brush = Brush.linearGradient(colours, Offset(c.x - rx, c.y - ry), Offset(c.x + rx, c.y + ry)),
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2, ry * 2),
                alpha = (1f - phase) * (0.35f + 0.65f * lv.level),
                style = Stroke(width = 2f + 5f * (1f - phase) * (0.4f + lv.mid)),
            )
        }
    }
    val path = Path()
    val steps = 140
    for (s in 0..steps) {
        val u = s / steps.toFloat()
        // Envelope: zero at the edges, strongest inside the rift.
        val inside = kotlin.math.exp(-((u - 0.5f) * (u - 0.5f)) / 0.018f)
        val v = sin(u * 38f + t * 6f) * (0.6f * lv.mid + 0.4f * lv.level) + 0.35f * lv.high * sin(u * 91f - t * 11f)
        val y = c.y + unit * 0.22f * inside * v
        if (s == 0) path.moveTo(size.width * u, y) else path.lineTo(size.width * u, y)
    }
    drawPath(path, p.secondary.copy(alpha = 0.25f), style = Stroke(width = 10f, cap = StrokeCap.Round))
    drawPath(path, Color(0xFFEDEBFF), style = Stroke(width = 3.5f, cap = StrokeCap.Round))
}

// ── Canvas styles (all Android versions; also the fallback for the shader styles) ──────────

private fun DrawScope.bars(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    val n = 28
    val gap = size.width / n
    val w = gap * 0.62f
    for (i in 0 until n) {
        val pos = i / (n - 1f)
        // Left bars follow the bass, the middle the mids, the right the treble.
        val band = when {
            pos < 0.33f -> lv.low
            pos < 0.66f -> lv.mid
            else -> lv.high
        }
        val wiggle = 0.55f + 0.45f * sin(t * (3f + i % 5) + i * 1.7f)
        val h = size.height * (0.04f + 0.82f * (0.35f * lv.level + 0.65f * band) * wiggle)
        val x = i * gap + (gap - w) / 2
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(p.accent, p.primary), startY = size.height - h, endY = size.height),
            topLeft = Offset(x, size.height - h),
            size = Size(w, h),
            cornerRadius = CornerRadius(w / 2),
        )
    }
}

private fun DrawScope.circlePulse(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    val c = center
    val base = min(size.width, size.height) * 0.16f
    for (i in 0 until 4) {
        val phase = (t * 0.45f + i / 4f) % 1f
        val r = base + phase * min(size.width, size.height) * 0.42f
        drawCircle(p.secondary.copy(alpha = (1 - phase) * (0.25f + 0.6f * lv.level)), r, c, style = Stroke(width = 3f + 6f * lv.mid))
    }
    drawCircle(Brush.radialGradient(listOf(p.accent, p.primary), c, base * (1.2f + lv.low)), base * (1f + 0.55f * lv.low + 0.2f * lv.level), c)
}

private fun DrawScope.orb(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    val c = center
    val base = min(size.width, size.height) * (0.17f + 0.12f * lv.low + 0.07f * lv.level)
    drawCircle(Brush.radialGradient(listOf(p.accent.copy(alpha = 0.45f * (0.4f + lv.level)), Color.Transparent), c, base * 2.4f), base * 2.4f, c)
    val path = Path()
    val steps = 72
    for (s in 0..steps) {
        val a = s * 2 * PI.toFloat() / steps
        val r = base * (1 + 0.09f * sin(a * 5 + t * 1.7f) * (0.3f + lv.mid) + 0.06f * sin(a * 8 - t * 2.3f) * (0.3f + lv.high))
        val pt = Offset(c.x + r * cos(a), c.y + r * sin(a))
        if (s == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
    }
    path.close()
    drawPath(path, Brush.radialGradient(listOf(p.secondary, p.primary), c, base))
}

private fun DrawScope.particles(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    val colours = listOf(p.primary, p.secondary, p.accent)
    val n = 90
    for (i in 0 until n) {
        // Deterministic per-particle seed, so particles keep their identity frame to frame.
        val seed = (i * 7919) % 1000 / 1000f
        val angle = seed * 2 * PI.toFloat() + t * (0.15f + 0.25f * seed) * (if (i % 2 == 0) 1 else -1)
        val drift = ((t * (0.08f + 0.12f * seed) + seed) % 1f)
        val radius = min(size.width, size.height) * (0.1f + 0.5f * drift) * (1 + 0.25f * lv.low)
        val pt = Offset(center.x + radius * cos(angle), center.y + radius * sin(angle) * 0.8f)
        val r = 2f + 7f * lv.level * (0.5f + seed) + 2f * lv.high
        drawCircle(colours[i % 3].copy(alpha = (1 - drift) * (0.35f + 0.65f * lv.level)), r, pt)
    }
}

private fun DrawScope.aurora(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    listOf(p.primary, p.secondary, p.accent).forEachIndexed { i, colour ->
        val path = Path()
        val baseY = size.height * (0.32f + 0.16f * i)
        val steps = 48
        for (s in 0..steps) {
            val x = size.width * s / steps
            val u = s / steps.toFloat()
            val y = baseY + size.height * ((0.05f + 0.12f * lv.mid) * sin(u * (3f + i) + t * (0.35f + 0.2f * i) + i * 2.1f) +
                0.035f * sin(u * 9f - t * 1.2f + i * 4f))
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, colour.copy(alpha = 0.25f + 0.55f * lv.level), style = Stroke(width = size.height * (0.06f + 0.1f * lv.level), cap = StrokeCap.Round))
    }
}

private fun DrawScope.neonWave(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    fun wave(colour: Color, amp: Float, freq: Float, speed: Float, widths: List<Float>) {
        val path = Path()
        val steps = 120
        for (s in 0..steps) {
            val u = s / steps.toFloat()
            val shape = 0.55f + 0.45f * sin(u * PI.toFloat())
            val y = size.height * (0.5f + amp * shape * sin(u * 2 * PI.toFloat() * freq + t * speed))
            if (s == 0) path.moveTo(size.width * u, y) else path.lineTo(size.width * u, y)
        }
        widths.forEachIndexed { k, w ->
            drawPath(path, colour.copy(alpha = if (k == widths.lastIndex) 1f else 0.18f), style = Stroke(width = w, cap = StrokeCap.Round))
        }
    }
    val amp = 0.04f + 0.28f * lv.level
    wave(p.secondary, -amp * 0.6f, 1f + lv.mid, -1.5f, listOf(18f, 9f, 3f))
    wave(p.primary, amp, 1.4f + lv.high, 2f, listOf(26f, 12f, 4f))
}

private fun DrawScope.oscilloscope(lv: VisualEnvelope.Levels, t: Float, p: VisualPalette) {
    val grid = p.secondary.copy(alpha = 0.12f)
    for (i in 1 until 8) drawLine(grid, Offset(size.width * i / 8, 0f), Offset(size.width * i / 8, size.height), 1f)
    for (i in 1 until 6) drawLine(grid, Offset(0f, size.height * i / 6), Offset(size.width, size.height * i / 6), 1f)
    val path = Path()
    val steps = 200
    for (s in 0..steps) {
        val u = s / steps.toFloat()
        val x = u * 2 * PI.toFloat()
        val v = lv.low * sin(x * 2 + t * 3) + lv.mid * 0.6f * sin(x * 7 - t * 5) + lv.high * 0.35f * sin(x * 19 + t * 11)
        val y = size.height * (0.5f - 0.38f * lv.level * v / max(0.4f, lv.low + lv.mid + lv.high))
        if (s == 0) path.moveTo(size.width * u, y) else path.lineTo(size.width * u, y)
    }
    drawPath(path, p.primary.copy(alpha = 0.25f), style = Stroke(width = 10f))
    drawPath(path, p.primary, style = Stroke(width = 2.5f))
    // Phosphor glow dot travelling across.
    val dotX = (t * 0.3f % 1f) * size.width
    drawCircle(p.accent.copy(alpha = 0.6f), 4f + 6f * lv.level, Offset(dotX, size.height / 2))
}
