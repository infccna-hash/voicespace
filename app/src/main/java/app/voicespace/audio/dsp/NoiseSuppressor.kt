package app.voicespace.audio.dsp

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Spectral-gating noise reduction. The noise profile is the average spectrum of the quietest
 * 10% of frames (pauses between words). Each bin then gets a Wiener-style gain, smoothed over
 * time and frequency to avoid "musical noise", with a floor so speech never sounds gated.
 */
object NoiseSuppressor {
    private const val SIZE = 1024
    /** Strength 1..3 → (how far noise may be pushed down, how hard to subtract). */
    private val LEVELS = mapOf(1 to (0.3 to 1.2), 2 to (0.12 to 1.6), 3 to (0.05 to 2.2))

    /** [strength]: 0 off, 1 light, 2 medium (default), 3 strong. */
    fun process(x: FloatArray, strength: Int = 2): FloatArray {
        if (strength <= 0 || x.size < SIZE * 4) return x.copyOf()
        val (FLOOR, OVER_SUBTRACT) = LEVELS.getValue(strength.coerceIn(1, 3))
        val stft = Stft(SIZE, SIZE / 2)
        val bins = SIZE / 2 + 1

        // Noise profile: average spectrum of the quietest 10% of frames. Frame energies are
        // computed in the time domain, so only those quiet frames need an FFT.
        val energies = stft.frameEnergies(x)
        val quiet = energies.indices.sortedBy { energies[it] }.take(max(1, energies.size / 10))
        val noise = DoubleArray(bins)
        val re = DoubleArray(SIZE); val im = DoubleArray(SIZE)
        for (f in quiet) {
            stft.spectrum(x, f, re, im)
            for (k in 0 until bins) noise[k] += re[k] * re[k] + im[k] * im[k]
        }
        for (k in 0 until bins) noise[k] /= quiet.size

        // Apply smoothed gains.
        val prevGain = DoubleArray(bins) { 1.0 }
        val gain = DoubleArray(bins)
        return stft.run(x) { re, im, _ ->
            for (k in 0 until bins) {
                val p = re[k] * re[k] + im[k] * im[k]
                val snr = (p - OVER_SUBTRACT * noise[k]) / (p + 1e-12)
                gain[k] = sqrt(snr.coerceIn(0.0, 1.0)).coerceAtLeast(FLOOR)
            }
            // Smooth across neighbouring bins, then over time (fast up, slower down).
            for (k in 0 until bins) {
                val l = gain[max(0, k - 1)]; val r = gain[minOf(bins - 1, k + 1)]
                val g = 0.25 * l + 0.5 * gain[k] + 0.25 * r
                val smoothed = if (g > prevGain[k]) 0.6 * g + 0.4 * prevGain[k] else 0.3 * g + 0.7 * prevGain[k]
                prevGain[k] = smoothed
                re[k] *= smoothed; im[k] *= smoothed
            }
        }
    }
}
