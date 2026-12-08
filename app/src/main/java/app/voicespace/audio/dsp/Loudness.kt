package app.voicespace.audio.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Integrated loudness (ITU-R BS.1770-4, mono, 48 kHz) and normalisation. */
object Loudness {
    const val TARGET_LUFS = -16.0
    const val CEILING = 0.891f          // -1 dBFS
    private const val ABSOLUTE_GATE = -70.0

    /** Integrated loudness in LUFS, or -Infinity for silence / clips shorter than 400 ms. */
    fun integrated(x: FloatArray, sr: Int = 48_000): Double {
        val block = sr * 400 / 1000
        val step = block / 4                     // 75% overlap
        if (x.size < block) return Double.NEGATIVE_INFINITY
        val filters = Biquad.kWeighting48k()
        // Energy per 100 ms step, computed as we go (no full-length buffers: a 2-minute clip
        // would otherwise need two extra 46 MB arrays). A 400 ms block is 4 steps.
        val steps = DoubleArray(x.size / step)
        for (i in 0 until steps.size * step) {
            var v = x[i].toDouble()
            for (f in filters) v = f.process(v)
            steps[i / step] += v * v
        }
        val blocks = ArrayList<Double>()
        for (b in 0..steps.size - 4) blocks += (steps[b] + steps[b + 1] + steps[b + 2] + steps[b + 3]) / block
        fun lufs(ms: Double) = -0.691 + 10 * log10(ms)
        val aboveAbs = blocks.filter { it > 0 && lufs(it) > ABSOLUTE_GATE }
        if (aboveAbs.isEmpty()) return Double.NEGATIVE_INFINITY
        val relGate = lufs(aboveAbs.average()) - 10
        val gated = aboveAbs.filter { lufs(it) > relGate }
        return lufs(gated.average())
    }

    /**
     * Scales [x] to [target] LUFS, then limits peaks to [CEILING]. Near-silent clips are left
     * alone (no point boosting noise by 40 dB). Gain is capped at +20 dB.
     */
    fun normalise(x: FloatArray, target: Double = TARGET_LUFS, sr: Int = 48_000): FloatArray {
        val g = normaliseGain(x, target, sr)
        val out = FloatArray(x.size)
        for (i in x.indices) out[i] = x[i] * g
        return limit(out, sr = sr)
    }

    /**
     * Look-ahead peak limiter: gain follows the upcoming peak with a fast attack and slow
     * release, so nothing exceeds [ceiling] and there is no audible clipping.
     */
    /** The gain [normalise] applies before limiting: up to +20 dB; silence and noise are left as they are. */
    fun normaliseGain(x: FloatArray, target: Double = TARGET_LUFS, sr: Int = 48_000): Float {
        val measured = integrated(x, sr)
        if (measured.isInfinite() || measured < -55) return 1f
        return 10.0.pow(min(20.0, target - measured) / 20).toFloat()
    }

    fun limit(x: FloatArray, ceiling: Float = CEILING, sr: Int = 48_000): FloatArray {
        val look = sr * 5 / 1000                    // 5 ms
        val release = exp(-1.0 / (sr * 0.08))       // 80 ms
        // Required gain per sample, then a sliding minimum over the look-ahead window, computed
        // in one forward pass (samples ahead of i are still untouched) with no extra buffers.
        fun need(j: Int): Float { val a = abs(x[j]); return if (a > ceiling) ceiling / a else 1f }
        val dq = ArrayDeque<Int>()
        var next = 0
        var g = 1.0
        for (i in x.indices) {
            while (next < x.size && next <= i + look) {
                val nv = need(next)
                while (dq.isNotEmpty() && need(dq.last()) >= nv) dq.removeLast()
                dq.addLast(next); next++
            }
            while (dq.first() < i) dq.removeFirst()
            val target = need(dq.first()).toDouble()
            g = if (target < g) target else target + (g - target) * release
            x[i] = (x[i] * g).toFloat().coerceIn(-ceiling, ceiling)
        }
        return x
    }

    fun peak(x: FloatArray): Float { var p = 0f; for (v in x) p = max(p, abs(v)); return p }
}
