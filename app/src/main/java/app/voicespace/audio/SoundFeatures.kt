package app.voicespace.audio

import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.Biquad
import app.voicespace.audio.dsp.Space
import app.voicespace.audio.dsp.VoiceEffect
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * A post's "sound fingerprint": 12 numbers, each roughly -1..1, that describe how it sounds.
 * The For You algorithm (migration 09) compares them with the fingerprints of what a listener
 * finished or skipped. Order matters and must never change: it is stored as vector(12).
 *
 *  0 energy        quiet ↔ loud delivery
 *  1 brightness    dark ↔ bright (treble share)
 *  2 bass          thin ↔ full (bass share)
 *  3 pitch         deep ↔ high voice
 *  4 pace          slow ↔ fast talking (syllables per second)
 *  5 pauses        continuous ↔ lots of pauses
 *  6 music bed     none ↔ background music
 *  7 voice effect  natural ↔ effected
 *  8 space         dry ↔ big echo
 *  9 sound effects none ↔ many
 * 10 length        short ↔ long
 * 11 expression    flat ↔ lively (loudness variation)
 */
object SoundFeatures {
    const val SIZE = 12
    private const val SR = AudioMath.SAMPLE_RATE

    fun compute(x: FloatArray, settings: AudioSettings, sr: Int = SR): List<Float> {
        val frame = sr / 50 // 20 ms
        val frames = x.size / frame
        if (frames < 5) return List(SIZE) { 0f }
        val rms = FloatArray(frames) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) s += x[i] * x[i]
            sqrt(s / frame).toFloat()
        }
        val top = rms.max()
        val voicedIdx = rms.indices.filter { rms[it] > top * 0.1f }
        val voiced = voicedIdx.map { rms[it] }

        val meanDb = if (voiced.isEmpty()) -60.0 else 20 * log10(voiced.average().coerceAtLeast(1e-6))
        val total = energy(x).coerceAtLeast(1e-12)
        val high = filteredEnergy(x, Biquad.highPass(3000.0, sr), Biquad.highPass(3000.0, sr)) / total
        val low = filteredEnergy(x, Biquad.lowPass(250.0, sr), Biquad.lowPass(250.0, sr)) / total
        val pitch = medianPitch(x, voicedIdx, frame, sr)
        val voicedSeconds = voiced.size * 0.02
        val pace = if (voicedSeconds < 0.5) 0.0 else syllables(rms, top) / voicedSeconds
        val pauses = 1.0 - voiced.size.toDouble() / frames
        val mean = voiced.average().takeIf { !it.isNaN() } ?: 0.0
        val cv = if (mean <= 0) 0.0 else sqrt(voiced.sumOf { (it - mean) * (it - mean) } / voiced.size) / mean
        val seconds = x.size.toDouble() / sr

        return listOf(
            map(meanDb, -40.0, -10.0),
            map(high, 0.0, 0.25),
            map(low, 0.0, 0.5),
            if (pitch == null) 0f else map(ln(pitch), ln(80.0), ln(300.0)),
            map(pace, 1.5, 6.0),
            map(pauses, 0.0, 0.6),
            if (settings.bed != null) 1f else -1f,
            if (settings.effect != VoiceEffect.NONE) 1f else -1f,
            when (settings.space) {
                Space.DRY -> -1f; Space.ROOM -> -0.5f; Space.HALL -> 0.25f; Space.CATHEDRAL -> 0.75f; Space.DIMENSION -> 1f
            },
            (2 * tanh(settings.sounds.size / 2.0) - 1).toFloat(),
            map(ln(seconds.coerceAtLeast(1.0)), ln(5.0), ln(120.0)),
            map(cv, 0.2, 1.0),
        )
    }

    /** pgvector literal for posts.sound_features. */
    fun toVector(f: List<Float>): String = f.joinToString(",", "[", "]") { "%.3f".format(java.util.Locale.ROOT, it) }

    private fun map(v: Double, lo: Double, hi: Double): Float = (2 * (v - lo) / (hi - lo) - 1).coerceIn(-1.0, 1.0).toFloat()

    private fun energy(x: FloatArray): Double { var s = 0.0; for (v in x) s += v * v; return s }

    /** Energy of [x] through the filters, sample by sample (no copy of the clip). */
    private fun filteredEnergy(x: FloatArray, vararg f: Biquad): Double {
        var s = 0.0
        for (v0 in x) { var v = v0.toDouble(); for (b in f) v = b.process(v).toFloat().toDouble(); s += v * v }
        return s
    }

    /** Rises of the loudness curve through its mid level: a rough syllable count. */
    private fun syllables(rms: FloatArray, top: Float): Int {
        var count = 0
        var above = false
        var smooth = 0f
        for (v in rms) {
            smooth = 0.6f * smooth + 0.4f * v
            if (!above && smooth > top * 0.3f) { count++; above = true }
            if (above && smooth < top * 0.18f) above = false
        }
        return count
    }

    /** Median pitch (Hz) of up to 60 voiced 40 ms windows, by normalised autocorrelation. */
    private fun medianPitch(x: FloatArray, voicedIdx: List<Int>, frame: Int, sr: Int): Double? {
        val window = frame * 2
        val minLag = sr / 350; val maxLag = sr / 70
        val step = maxOf(1, voicedIdx.size / 60)
        val pitches = ArrayList<Double>()
        for (k in voicedIdx.indices step step) {
            val start = voicedIdx[k] * frame
            if (start + window + maxLag >= x.size) continue
            var e0 = 0.0
            for (i in 0 until window) e0 += x[start + i] * x[start + i]
            if (e0 <= 0) continue
            var best = 0.0; var bestLag = 0
            for (lag in minLag..maxLag) {
                var c = 0.0; var e1 = 0.0
                for (i in 0 until window) { val b = x[start + i + lag]; c += x[start + i] * b; e1 += b * b }
                val r = c / sqrt(e0 * e1 + 1e-12)
                if (r > best) { best = r; bestLag = lag }
            }
            if (best > 0.5 && bestLag > 0) pitches += sr.toDouble() / bestLag
        }
        if (pitches.size < 3) return null
        pitches.sort()
        return pitches[pitches.size / 2]
    }
}
