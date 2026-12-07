package app.voicespace.ui.feed

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.max

/**
 * Bar waveform. Bars before [progress] (0..1) use [playedColor]. With [onSeek], tapping or
 * dragging reports a position in 0..1.
 */
@Composable
fun Waveform(
    bars: List<Float>,
    progress: Float,
    playedColor: Color,
    idleColor: Color,
    modifier: Modifier = Modifier,
    onSeek: ((Float) -> Unit)? = null,
) {
    val seekModifier = if (onSeek == null) Modifier else Modifier
        .pointerInput(onSeek) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
        .pointerInput(onSeek) {
            detectHorizontalDragGestures { change, _ -> onSeek((change.position.x / size.width).coerceIn(0f, 1f)) }
        }
    Canvas(modifier.then(seekModifier)) {
        val values = bars.ifEmpty { List(48) { 0.15f } }
        val slot = size.width / values.size
        val barWidth = max(1f, slot * 0.6f)
        values.forEachIndexed { i, v ->
            val h = max(size.height * 0.08f, size.height * v.coerceIn(0f, 1f))
            val x = i * slot + (slot - barWidth) / 2
            val played = (i + 0.5f) / values.size <= progress
            drawRoundRect(
                color = if (played) playedColor else idleColor,
                topLeft = Offset(x, (size.height - h) / 2),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2),
            )
        }
    }
}
