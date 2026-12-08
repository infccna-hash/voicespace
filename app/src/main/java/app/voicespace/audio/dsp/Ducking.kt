package app.voicespace.audio.dsp

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** How quickly the music moves out of the way and back. */
enum class DuckSpeed(val label: String, internal val downMs: Int, internal val holdMs: Int, internal val upMs: Int, internal val swellMs: Int) {
    // Pauses longer than swellMs bring the music back up, like a radio host between sentences.
    SMOOTH("Smooth", 250, 400, 900, 1200),
    NORMAL("Normal", 150, 250, 500, 700),
    SNAPPY("Snappy", 80, 150, 300, 400),
}

/**
 * Auto-ducking, the "radio" behaviour: music (and ambience) drops while you talk and comes
 * back up in the pauses. On by default whenever music is added.
 * [depthDb] is how far the music goes down under speech (-6 to -24 dB).
 */
@kotlinx.serialization.Serializable
data class DuckSettings(
    val on: Boolean = true,
    val depthDb: Float = -12f,
    val speed: DuckSpeed = DuckSpeed.NORMAL,
    /** Also duck placed sound effects (off by default: effects are meant to be heard). */
    val effects: Boolean = false,
    /**
     * Radio intro and outro: the music plays on its own for a moment before you start, and after
     * your last word it comes back up, then fades out.
     */
    val introOutro: Boolean = true,
) {
    companion object {
        const val MIN_DB = -24f
        const val MAX_DB = -6f
        const val INTRO_MS = 1200
        const val OUTRO_MS = 3000
    }
}

/**
 * Builds the ducking gain curve from where speech actually is in the (processed) voice, so it
 * stays right after trims and effects. Works offline on the whole clip, which allows a small
 * look-ahead: the music starts dipping just before the first syllable, never after it.
 */
object Ducking {
    /** Gain curve resolution: one value per 10 ms. */
    const val FRAME_MS = 10
    private const val SR = 48_000
    const val FRAME = SR * FRAME_MS / 1000

    /** True for each 10 ms frame that contains speech. */
    fun speechFrames(voice: FloatArray): BooleanArray {
        val n = voice.size / FRAME
        if (n == 0) return BooleanArray(0)
        val db = DoubleArray(n) { f ->
            var s = 0.0
            for (i in f * FRAME until (f + 1) * FRAME) s += voice[i] * voice[i]
            20 * log10(sqrt(s / FRAME) + 1e-9)
        }
        // Threshold: well above the noise floor, not too far below the loudest speech.
        val sorted = db.sorted()
        val floor = sorted[(n * 0.1).toInt().coerceIn(0, n - 1)]
        val loud = sorted[(n * 0.95).toInt().coerceIn(0, n - 1)]
        val threshold = maxOf(floor + 9.0, loud - 30.0, -55.0)
        val raw = BooleanArray(n) { db[it] > threshold }
        // Drop isolated blips shorter than 40 ms (clicks, taps).
        val out = raw.copyOf()
        var i = 0
        while (i < n) {
            if (raw[i]) {
                var j = i
                while (j < n && raw[j]) j++
                if (j - i < 4) for (k in i until j) out[k] = false
                i = j
            } else i++
        }
        return out
    }

    /**
     * Gain (linear, 0..1) per 10 ms frame for [frames] frames of music under [voice].
     * 1 = full music; [DuckSettings.depthDb] under speech.
     */
    fun curve(voice: FloatArray, s: DuckSettings, frames: Int = voice.size / FRAME, offsetFrames: Int = 0): FloatArray {
        if (!s.on) return FloatArray(frames) { 1f }
        val speech = speechFrames(voice)
        // [offsetFrames]: the voice starts that far into the music (after a radio intro).
        val target = BooleanArray(frames) { (it - offsetFrames).let { k -> k in speech.indices && speech[k] } }
        val sp = s.speed
        // Short pauses stay ducked (no pumping between words); long ones let the music swell.
        fillGaps(target, sp.swellMs / FRAME_MS)
        // Hold after speech, and look ahead before it so the first word is never masked.
        extend(target, after = sp.holdMs / FRAME_MS, before = sp.downMs / FRAME_MS)
        val low = 10f.pow(s.depthDb.coerceIn(DuckSettings.MIN_DB, DuckSettings.MAX_DB) / 20f)
        // Smooth in dB: quick down, slow up.
        val down = 1f - exp(-1f / (sp.downMs / FRAME_MS / 3f).coerceAtLeast(1f))
        val up = 1f - exp(-1f / (sp.upMs / FRAME_MS / 3f).coerceAtLeast(1f))
        val lowDb = 20 * log10(low)
        var g = 0f // dB
        return FloatArray(frames) { f ->
            val t = if (target[f]) lowDb else 0f
            g += (t - g) * (if (t < g) down else up)
            10f.pow(g / 20f)
        }
    }

    /** Per-sample gain for [length] samples, interpolated from a 10 ms [curve]. */
    fun perSample(curve: FloatArray, length: Int): FloatArray {
        if (curve.isEmpty()) return FloatArray(length) { 1f }
        return FloatArray(length) { i ->
            val pos = i.toFloat() / FRAME - 0.5f
            val a = pos.toInt().coerceIn(0, curve.size - 1)
            val b = (a + 1).coerceAtMost(curve.size - 1)
            val t = (pos - a).coerceIn(0f, 1f)
            curve[a] + (curve[b] - curve[a]) * t
        }
    }

    private fun fillGaps(x: BooleanArray, maxGap: Int) {
        var last = -1
        for (i in x.indices) if (x[i]) {
            if (last >= 0 && i - last - 1 in 1..maxGap) for (k in last + 1 until i) x[k] = true
            last = i
        }
    }

    private fun extend(x: BooleanArray, after: Int, before: Int) {
        val src = x.copyOf()
        for (i in src.indices) if (src[i]) {
            for (k in max(0, i - before)..minOf(x.size - 1, i + after)) x[k] = true
        }
    }
}

/**
 * "Punch": a one-knob compressor (0 = off, 1 = strong). Evens out loud and quiet words so the
 * voice sits forward, like radio. Threshold and ratio both follow the knob; level is restored after.
 */
object Compressor {
    fun punch(x: FloatArray, amount: Float, sr: Int = 48_000): FloatArray {
        if (amount <= 0.01f || x.isEmpty()) return x.copyOf()
        val a = amount.coerceIn(0f, 1f)
        val thresholdDb = -18f - 10f * a            // -18 .. -28 dBFS
        val ratio = 1.5f + 3.5f * a                 // 1.5:1 .. 5:1
        val attack = exp(-1.0 / (0.005 * sr)).toFloat()
        val release = exp(-1.0 / (0.120 * sr)).toFloat()
        var env = 0f
        val out = FloatArray(x.size)
        var inPeak = 0f; var outPeak = 0f
        for (i in x.indices) {
            val v = kotlin.math.abs(x[i])
            env = if (v > env) attack * env + (1 - attack) * v else release * env + (1 - release) * v
            val levelDb = 20 * log10(env + 1e-9f)
            val over = levelDb - thresholdDb
            val gainDb = if (over > 0) -over * (1 - 1 / ratio) else 0f
            out[i] = x[i] * 10f.pow(gainDb / 20f)
            inPeak = maxOf(inPeak, v); outPeak = maxOf(outPeak, kotlin.math.abs(out[i]))
        }
        // Make-up gain: back to the original peak level.
        if (outPeak > 1e-6f) { val g = inPeak / outPeak; for (i in out.indices) out[i] *= g }
        return out
    }
}
