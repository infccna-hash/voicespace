package app.voicespace.audio.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.PI

/** Four broad tone controls in dB (-12..+12), tuned for voice. */
@kotlinx.serialization.Serializable
data class EqSettings(val bass: Float = 0f, val warmth: Float = 0f, val clarity: Float = 0f, val air: Float = 0f) {
    val isFlat get() = bass == 0f && warmth == 0f && clarity == 0f && air == 0f

    fun apply(x: FloatArray, sr: Int = 48_000): FloatArray {
        if (isFlat) return x
        val y = x.copyOf()
        if (bass != 0f) Biquad.lowShelf(120.0, sr, bass.toDouble()).processInPlace(y)
        if (warmth != 0f) Biquad.peaking(300.0, sr, 0.9, warmth.toDouble()).processInPlace(y)
        if (clarity != 0f) Biquad.peaking(3000.0, sr, 0.9, clarity.toDouble()).processInPlace(y)
        if (air != 0f) Biquad.highShelf(10_000.0, sr, air.toDouble()).processInPlace(y)
        return y
    }

    companion object { const val RANGE = 12f }
}

/**
 * Softens harsh "s" and "sh" sounds: when the 5 kHz+ band gets loud compared with the whole
 * voice, only that band is turned down, briefly.
 */
object DeEsser {
    fun process(x: FloatArray, sr: Int = 48_000): FloatArray {
        // Linkwitz-Riley crossover at 5 kHz: the two halves add back up with a flat response.
        val band = x.copyOf()
        Biquad.highPass(5000.0, sr).processInPlace(band)
        Biquad.highPass(5000.0, sr).processInPlace(band)
        val low = x.copyOf()
        Biquad.lowPass(5000.0, sr).processInPlace(low)
        Biquad.lowPass(5000.0, sr).processInPlace(low)
        val attack = exp(-1.0 / (0.001 * sr)).toFloat()
        val release = exp(-1.0 / (0.060 * sr)).toFloat()
        var envBand = 0f
        var envAll = 0f
        val out = FloatArray(x.size)
        for (i in x.indices) {
            val b = abs(band[i]); val a = abs(low[i]) + b
            envBand = if (b > envBand) attack * envBand + (1 - attack) * b else release * envBand + (1 - release) * b
            envAll = if (a > envAll) attack * envAll + (1 - attack) * a else release * envAll + (1 - release) * a
            // Sibilance: the high band carries more than ~35% of the level.
            val limit = 0.35f * envAll
            val g = if (envBand > limit && envBand > 1e-4f) (limit / envBand).toDouble().pow(0.7).toFloat().coerceIn(0.25f, 1f) else 1f
            out[i] = low[i] + band[i] * g
        }
        return out
    }
}

/** Where the voice seems to be. Keys are stored nowhere yet but kept stable. */
enum class Space(
    val key: String,
    val label: String,
    internal val room: Float,      // 0..1 → decay length
    internal val damp: Float,      // 0..1 → how fast highs die away
    internal val wet: Float,       // reverb level
    internal val preDelayMs: Int,
    internal val tailMs: Int,      // extra time added so the echo can ring out
) {
    DRY("dry", "Dry", 0f, 0f, 0f, 0, 0),
    ROOM("room", "Room", 0.45f, 0.5f, 0.16f, 8, 600),
    HALL("hall", "Hall", 0.78f, 0.4f, 0.24f, 22, 1500),
    CATHEDRAL("cathedral", "Cathedral", 0.93f, 0.25f, 0.30f, 40, 2500),
    /** Signature: a long, shimmering echo with an octave sparkle, as if it travels through the rift. */
    DIMENSION("dimension", "Dimension", 0.9f, 0.2f, 0.34f, 30, 2500);

    companion object {
        fun from(key: String?): Space = entries.firstOrNull { it.key == key } ?: DRY
    }
}

/** A Freeverb-style reverb (8 damped combs into 4 all-passes), plus the Dimension shimmer. */
object Reverb {
    private val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val ALLPASSES = intArrayOf(556, 441, 341, 225)

    /** Output is longer than [x] by the space's tail, capped so it never passes [maxSamples]. */
    fun apply(x: FloatArray, space: Space, maxSamples: Int = Int.MAX_VALUE, sr: Int = 48_000): FloatArray {
        if (space == Space.DRY || x.isEmpty()) return x
        val tail = min(space.tailMs * sr / 1000, max(0, maxSamples - x.size))
        val dry = x.copyOf(x.size + tail)
        var wet = tank(dry, space.room, space.damp, space.preDelayMs * sr / 1000, sr)
        if (space == Space.DIMENSION) {
            // Shimmer: the echo, an octave up, sent back through the tank and gently wobbled.
            val up = octaveUp(wet)
            val sparkle = tank(FloatArray(dry.size) { if (it < up.size) up[it] * 0.5f else 0f }, 0.93f, 0.15f, 0, sr)
            wet = FloatArray(dry.size) { i ->
                val wobble = 1f + 0.15f * sin(2 * PI * 0.3 * i / sr).toFloat()
                (wet[i] + sparkle[i] * 0.6f) * wobble
            }
        }
        return FloatArray(dry.size) { dry[it] + wet[it] * space.wet }
    }

    /**
     * Cheap octave-up for the shimmer: two read heads sweep a short delay line at double speed,
     * cross-fading so neither jump is heard. Rough on a dry voice, lovely inside a reverb.
     */
    internal fun octaveUp(x: FloatArray, window: Int = 2048): FloatArray {
        val out = FloatArray(x.size)
        val fade = FloatArray(window) { sin(PI * it / window).toFloat() } // 0 at the jumps
        val half = window / 2
        for (i in x.indices) {
            var y = 0f
            var p = i % window
            for (head in 0..1) {
                // The delay shrinks by one sample per sample, so this head reads at double speed.
                val j = i - (window - p)
                if (j >= 0) y += x[j] * fade[p]
                p += half; if (p >= window) p -= window
            }
            out[i] = y * 0.7f
        }
        return out
    }

    private fun tank(x: FloatArray, room: Float, damp: Float, preDelay: Int, sr: Int): FloatArray {
        val scale = sr / 44_100.0
        val feedback = 0.7f + 0.28f * room
        val combs = Array(COMBS.size) { Comb((COMBS[it] * scale).roundToInt(), feedback, damp) }
        val passes = Array(ALLPASSES.size) { AllPass((ALLPASSES[it] * scale).roundToInt()) }
        val out = FloatArray(x.size)
        for (i in x.indices) {
            val input = (if (i >= preDelay) x[i - preDelay] else 0f) * 0.015f * 8
            var s = 0f
            for (k in combs.indices) s += combs[k].process(input)
            for (k in passes.indices) s = passes[k].process(s)
            out[i] = s
        }
        return out
    }

    private class Comb(size: Int, val feedback: Float, val damp: Float) {
        private val buf = FloatArray(size); private var i = 0; private var store = 0f
        fun process(x: Float): Float {
            val y = buf[i]
            store = y * (1 - damp) + store * damp
            buf[i] = x + store * feedback
            if (++i == buf.size) i = 0
            return y
        }
    }

    private class AllPass(size: Int) {
        private val buf = FloatArray(size); private var i = 0
        fun process(x: Float): Float {
            val b = buf[i]
            buf[i] = x + b * 0.5f
            if (++i == buf.size) i = 0
            return b - x
        }
    }
}
