package app.voicespace.audio

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * Stored with each post (posts.envelope) and animated by listeners in sync with playback.
 * Values are 0..100 integers to keep the JSON small (about 15 KB per minute).
 */
@Serializable
data class VisualEnvelope(
    val v: Int = 1,
    val fps: Int = AudioMath.ENVELOPE_FPS,
    val rms: List<Int> = emptyList(),
    val low: List<Int> = emptyList(),
    val mid: List<Int> = emptyList(),
    val high: List<Int> = emptyList(),
) {
    /** Levels in 0..1 at [ms], interpolated between frames. */
    fun at(ms: Long): Levels {
        if (rms.isEmpty()) return Levels.SILENT
        val pos = ms.coerceAtLeast(0) * fps / 1000.0
        val i = pos.toInt().coerceAtMost(rms.size - 1)
        val j = (i + 1).coerceAtMost(rms.size - 1)
        val f = (pos - i).toFloat().coerceIn(0f, 1f)
        fun lerp(list: List<Int>): Float =
            if (list.isEmpty()) 0f else (list[i.coerceAtMost(list.size - 1)] * (1 - f) + list[j.coerceAtMost(list.size - 1)] * f) / 100f
        return Levels(lerp(rms), lerp(low), lerp(mid), lerp(high))
    }

    data class Levels(val level: Float, val low: Float, val mid: Float, val high: Float) {
        companion object { val SILENT = Levels(0f, 0f, 0f, 0f) }
    }

    companion object {
        fun quantise(values: List<Float>): List<Int> = values.map { (it * 100).roundToInt().coerceIn(0, 100) }
    }
}
