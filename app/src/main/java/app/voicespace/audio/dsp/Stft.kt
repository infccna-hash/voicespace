package app.voicespace.audio.dsp

/**
 * Short-time Fourier analysis/resynthesis with sqrt-Hann windows (75% overlap by default;
 * 50% also reconstructs perfectly).
 * [process] is called once per frame with the spectrum (bins 0..size/2) to modify in place.
 */
class Stft(val size: Int = 1024, val hop: Int = size / 4) {
    private val fft = Fft(size)
    private val window = Fft.sqrtHann(size)
    // sqrt-Hann² overlapped at size/hop sums to (size/hop)/2; scale the output back by its inverse.
    private val norm = hop.toDouble() * 2 / size

    fun run(x: FloatArray, process: (re: DoubleArray, im: DoubleArray, frame: Int) -> Unit): FloatArray {
        val padded = x.size + 2 * size
        val out = DoubleArray(padded)
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        var frame = 0
        var pos = 0
        while (pos + size <= padded) {
            for (i in 0 until size) {
                val src = pos + i - size
                re[i] = if (src in x.indices) x[src] * window[i] else 0.0
                im[i] = 0.0
            }
            fft.forward(re, im)
            process(re, im, frame)
            // Keep the spectrum Hermitian so the output is real.
            for (k in 1 until size / 2) { re[size - k] = re[k]; im[size - k] = -im[k] }
            im[0] = 0.0; im[size / 2] = 0.0
            fft.inverse(re, im)
            for (i in 0 until size) out[pos + i] += re[i] * window[i] * norm
            pos += hop
            frame++
        }
        return FloatArray(x.size) { out[it + size].toFloat() }
    }

    /** Number of frames [run] will produce for [length] samples. */
    fun frames(length: Int): Int = (length + 2 * size - size) / hop + 1

    /** Energy of each windowed frame, as [run] frames them, computed in the time domain (Parseval). */
    fun frameEnergies(x: FloatArray): DoubleArray = DoubleArray(frames(x.size)) { f ->
        var e = 0.0
        val start = f * hop - size
        for (i in 0 until size) {
            val src = start + i
            if (src in x.indices) { val v = x[src] * window[i]; e += v * v }
        }
        e
    }

    /** Spectrum of one frame, as [run] would see it. */
    fun spectrum(x: FloatArray, frame: Int, re: DoubleArray, im: DoubleArray) {
        val start = frame * hop - size
        for (i in 0 until size) {
            val src = start + i
            re[i] = if (src in x.indices) x[src] * window[i] else 0.0
            im[i] = 0.0
        }
        fft.forward(re, im)
    }
}
