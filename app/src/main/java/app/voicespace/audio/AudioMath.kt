package app.voicespace.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pure audio helpers on 16-bit mono PCM. No Android types, so they run in unit tests. */
object AudioMath {
    const val SAMPLE_RATE = 48_000

    /** Number of waveform bars stored with each clip (spec: ~100). */
    const val WAVEFORM_BARS = 100

    /** Visual envelope rate: values per second that drive the playback visuals. */
    const val ENVELOPE_FPS = 30

    fun msToSamples(ms: Long, sampleRate: Int = SAMPLE_RATE): Int = (ms * sampleRate / 1000).toInt()
    fun samplesToMs(samples: Int, sampleRate: Int = SAMPLE_RATE): Long = samples * 1000L / sampleRate

    /**
     * [bars] peak values in 0..1, one per equal slice of [pcm], rounded to 2 decimals.
     * Scaled so the loudest bar is 1 (quiet recordings still show a visible shape), unless
     * the whole clip is near-silent, in which case bars stay small.
     */
    fun waveform(pcm: ShortArray, bars: Int = WAVEFORM_BARS): List<Float> {
        if (pcm.isEmpty() || bars <= 0) return List(max(bars, 0)) { 0f }
        val peaks = FloatArray(bars) { i ->
            val from = (i.toLong() * pcm.size / bars).toInt()
            val to = max(from + 1, ((i + 1).toLong() * pcm.size / bars).toInt()).coerceAtMost(pcm.size)
            var peak = 0
            for (j in from until to) peak = max(peak, abs(pcm[j].toInt()))
            peak / 32768f
        }
        return normalise(peaks)
    }

    /** RMS level per frame at [fps] frames per second, in 0..1, normalised like [waveform]. */
    fun envelope(pcm: ShortArray, fps: Int = ENVELOPE_FPS, sampleRate: Int = SAMPLE_RATE): List<Float> =
        envelope(FloatArray(pcm.size) { pcm[it] / 32768f }, fps, sampleRate)

    fun envelope(x: FloatArray, fps: Int = ENVELOPE_FPS, sampleRate: Int = SAMPLE_RATE): List<Float> {
        val frame = max(1, sampleRate / fps)
        if (x.isEmpty()) return emptyList()
        val frames = (x.size + frame - 1) / frame
        val rms = FloatArray(frames) { i ->
            val from = i * frame
            val to = min(x.size, from + frame)
            var sum = 0.0
            for (j in from until to) { val v = x[j].toDouble(); sum += v * v }
            sqrt(sum / (to - from)).toFloat()
        }
        return normalise(rms)
    }

    /**
     * What the listener's app animates: overall loudness plus bass (< 300 Hz), mid
     * (~300 Hz – 3 kHz) and treble (> 3 kHz) levels, [ENVELOPE_FPS] times a second.
     */
    fun visualEnvelope(x: FloatArray, sampleRate: Int = SAMPLE_RATE): VisualEnvelope {
        fun band(vararg filters: app.voicespace.audio.dsp.Biquad): List<Float> {
            val y = x.copyOf()
            filters.forEach { it.processInPlace(y) }
            return envelope(y, ENVELOPE_FPS, sampleRate)
        }
        return VisualEnvelope(
            fps = ENVELOPE_FPS,
            rms = VisualEnvelope.quantise(envelope(x, ENVELOPE_FPS, sampleRate)),
            low = VisualEnvelope.quantise(band(app.voicespace.audio.dsp.Biquad.lowPass(300.0, sampleRate))),
            mid = VisualEnvelope.quantise(band(
                app.voicespace.audio.dsp.Biquad.highPass(300.0, sampleRate),
                app.voicespace.audio.dsp.Biquad.lowPass(3000.0, sampleRate),
            )),
            high = VisualEnvelope.quantise(band(app.voicespace.audio.dsp.Biquad.highPass(3000.0, sampleRate))),
        )
    }

    /** Scale so the maximum is 1; near-silence (max below -50 dBFS) is left as is. */
    private fun normalise(values: FloatArray): List<Float> {
        val top = values.maxOrNull() ?: 0f
        val scale = if (top > SILENCE_THRESHOLD) 1f / top else 1f
        return values.map { (it * scale).coerceIn(0f, 1f).round2() }
    }

    private const val SILENCE_THRESHOLD = 0.00316f // -50 dBFS

    /** Level of a buffer for the live meter, 0..1, on a dB scale from -60 dBFS to 0. */
    fun meterLevel(buffer: ShortArray, count: Int = buffer.size): Float {
        if (count <= 0) return 0f
        var sum = 0.0
        for (i in 0 until count) { val v = buffer[i] / 32768.0; sum += v * v }
        val rms = sqrt(sum / count)
        if (rms <= 0.0) return 0f
        val db = 20 * log10(rms)
        return ((db + 60) / 60).toFloat().coerceIn(0f, 1f)
    }

    /** The part of [pcm] between [startMs] and [endMs], clamped to the clip. */
    fun trim(pcm: ShortArray, startMs: Long, endMs: Long, sampleRate: Int = SAMPLE_RATE): ShortArray {
        val from = msToSamples(startMs, sampleRate).coerceIn(0, pcm.size)
        val to = msToSamples(endMs, sampleRate).coerceIn(from, pcm.size)
        return pcm.copyOfRange(from, to)
    }

    private fun Float.round2(): Float = (this * 100).roundToInt() / 100f
}
