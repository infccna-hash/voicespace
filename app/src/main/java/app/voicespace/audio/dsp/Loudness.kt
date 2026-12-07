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
        val sq = DoubleArray(x.size)
        for (i in x.indices) {
            var v = x[i].toDouble()
            for (f in filters) v = f.process(v)
            sq[i] = v * v
        }
        // Running sum for block means.
        val prefix = DoubleArray(sq.size + 1)
        for (i in sq.indices) prefix[i + 1] = prefix[i] + sq[i]
        val blocks = ArrayList<Double>()
        var start = 0
        while (start + block <= x.size) {
            blocks += (prefix[start + block] - prefix[start]) / block
            start += step
        }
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
        val measured = integrated(x, sr)
        if (measured.isInfinite() || measured < -55) return limit(x.copyOf(), sr = sr)
        val gainDb = min(20.0, target - measured)
        val g = 10.0.pow(gainDb / 20).toFloat()
        val out = FloatArray(x.size) { x[it] * g }
        return limit(out, sr = sr)
    }

    /**
     * Look-ahead peak limiter: gain follows the upcoming peak with a fast attack and slow
     * release, so nothing exceeds [ceiling] and there is no audible clipping.
     */
    fun limit(x: FloatArray, ceiling: Float = CEILING, sr: Int = 48_000): FloatArray {
        val look = sr * 5 / 1000                    // 5 ms
        val release = exp(-1.0 / (sr * 0.08))       // 80 ms
        // Required gain per sample, then a sliding minimum over the look-ahead window.
        val need = FloatArray(x.size) { val a = abs(x[it]); if (a > ceiling) ceiling / a else 1f }
        val ahead = FloatArray(x.size)
        val dq = ArrayDeque<Int>()
        for (i in x.size - 1 downTo 0) {
            while (dq.isNotEmpty() && need[dq.last()] >= need[i]) dq.removeLast()
            dq.addLast(i)
            while (dq.first() > i + look) dq.removeFirst()
            ahead[i] = need[dq.first()]
        }
        var g = 1.0
        for (i in x.indices) {
            val target = ahead[i].toDouble()
            g = if (target < g) target else target + (g - target) * release
            x[i] = (x[i] * g).toFloat().coerceIn(-ceiling, ceiling)
        }
        return x
    }

    fun peak(x: FloatArray): Float { var p = 0f; for (v in x) p = max(p, abs(v)); return p }
}
