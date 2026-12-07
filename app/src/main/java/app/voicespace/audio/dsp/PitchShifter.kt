package app.voicespace.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

object PitchShifter {

    /**
     * Shifts pitch by [semitones] without changing duration: time-stretch with WSOLA, then
     * resample back to the original length. Formants move with the pitch.
     */
    fun shift(x: FloatArray, semitones: Double): FloatArray {
        if (semitones == 0.0 || x.isEmpty()) return x.copyOf()
        val factor = 2.0.pow(semitones / 12)
        val stretched = wsola(x, factor)
        return resample(stretched, x.size)
    }

    /** Linear-interpolation resampling of [x] to exactly [length] samples. */
    fun resample(x: FloatArray, length: Int): FloatArray {
        if (length <= 0 || x.isEmpty()) return FloatArray(max(length, 0))
        val ratio = (x.size - 1).toDouble() / max(1, length - 1)
        // Light low-pass before shrinking, to limit aliasing when the pitch goes up.
        val src = if (ratio > 1.05) x.copyOf().also { Biquad.lowPass(20_000.0 / ratio, 48_000).processInPlace(it) } else x
        return FloatArray(length) { i ->
            val pos = i * ratio
            val j = floor(pos).toInt().coerceIn(0, src.size - 1)
            val f = (pos - j).toFloat()
            val a = src[j]; val b = src[min(j + 1, src.size - 1)]
            a + (b - a) * f
        }
    }

    /**
     * Waveform-similarity overlap-add time stretch: output is about [stretch] times as long.
     * Each next grain is taken from where it best continues the previous one, which avoids
     * the phasiness of a plain overlap-add.
     */
    fun wsola(x: FloatArray, stretch: Double, frame: Int = 1024, tolerance: Int = 256): FloatArray {
        val hs = frame / 2
        val ha = hs / stretch
        val outLen = (x.size * stretch).roundToInt() + frame
        val out = FloatArray(outLen)
        val norm = FloatArray(outLen)
        val win = FloatArray(frame) { (0.5 - 0.5 * cos(2 * PI * it / frame)).toFloat() }
        fun at(i: Int) = if (i in x.indices) x[i] else 0f

        var prevStart = 0         // where the last grain was taken from
        var k = 0
        while (true) {
            val outPos = k * hs
            if (outPos + frame > outLen) break
            val nominal = (k * ha).roundToInt()
            if (nominal - tolerance > x.size) break
            var best = nominal
            if (k > 0) {
                // Natural continuation of the previous grain: hs samples after where it started.
                val target = prevStart + hs
                var bestScore = Double.NEGATIVE_INFINITY
                var d = -tolerance
                while (d <= tolerance) {
                    val cand = nominal + d
                    var dot = 0.0; var e = 1e-9
                    var i = 0
                    while (i < hs) {           // compare the overlapping half, every 2nd sample for speed
                        val a = at(cand + i); val b = at(target + i)
                        dot += a * b; e += a * a
                        i += 2
                    }
                    val score = dot / sqrt(e)
                    if (score > bestScore) { bestScore = score; best = cand }
                    d += 8
                }
            }
            for (i in 0 until frame) {
                out[outPos + i] += at(best + i) * win[i]
                norm[outPos + i] += win[i]
            }
            prevStart = best
            k++
        }
        val n = (x.size * stretch).roundToInt()
        return FloatArray(n) { i -> if (norm[i] > 1e-3f) out[i] / norm[i] else out[i] }
    }

    /**
     * Voice disguise: pitch shifted by [semitones], then the spectral envelope (formants)
     * moved so that formants end up shifted by [formantFactor] relative to the original.
     * Shifting pitch and formants in different directions is what makes a voice hard to
     * recognise. It reduces recognisability; it does not guarantee anonymity.
     */
    fun disguise(x: FloatArray, semitones: Double, formantFactor: Double): FloatArray {
        val p = 2.0.pow(semitones / 12)
        val shifted = shift(x, semitones)            // formants now at ×p
        val warp = p / formantFactor                  // read the envelope at k·warp
        val size = 1024
        val bins = size / 2 + 1
        val fft = Fft(size)
        val lifter = 28                               // cepstral coefficients kept = envelope smoothness
        val cRe = DoubleArray(size); val cIm = DoubleArray(size)
        val env = DoubleArray(bins)
        return Stft(size, size / 2).run(shifted) { re, im, _ ->
            // Spectral envelope by cepstral smoothing of the log magnitude.
            for (k in 0 until size) {
                val kk = if (k <= size / 2) k else size - k
                cRe[k] = ln(sqrt(re[kk] * re[kk] + im[kk] * im[kk]) + 1e-9); cIm[k] = 0.0
            }
            fft.inverse(cRe, cIm)
            for (q in lifter until size - lifter + 1) { cRe[q] = 0.0; cIm[q] = 0.0 }
            fft.forward(cRe, cIm)
            for (k in 0 until bins) env[k] = exp(cRe[k])
            for (k in 0 until bins) {
                val src = k * warp
                val j = floor(src).toInt()
                val target = if (j >= bins - 1) env[bins - 1] * 0.1 else {
                    val f = src - j; env[j] * (1 - f) + env[j + 1] * f
                }
                val g = (target / (env[k] + 1e-9)).coerceIn(0.05, 8.0)
                re[k] *= g; im[k] *= g
            }
        }.also { out -> val peak = out.maxOf { abs(it) }; if (peak > 1f) for (i in out.indices) out[i] /= peak }
    }
}
