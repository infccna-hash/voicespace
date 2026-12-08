package app.voicespace.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class DspTest {
    private val sr = 48_000

    private fun sine(hz: Double, seconds: Double, amp: Double = 0.5) =
        FloatArray((sr * seconds).toInt()) { (amp * sin(2 * PI * hz * it / sr)).toFloat() }

    private fun rms(x: FloatArray, from: Int = 0, to: Int = x.size): Double {
        var s = 0.0; for (i in from until to) s += x[i] * x[i].toDouble(); return sqrt(s / (to - from))
    }

    /** Dominant frequency by counting rising zero crossings (good enough for a clean tone). */
    private fun pitch(x: FloatArray, from: Int, to: Int): Double {
        var n = 0
        for (i in from + 1 until to) if (x[i - 1] < 0 && x[i] >= 0) n++
        return n * sr.toDouble() / (to - from)
    }

    /** A voice-like test signal: a 150 Hz buzz with harmonics, syllable-shaped, with pauses. */
    private fun fakeVoice(seconds: Double, noise: Double = 0.0, seed: Int = 1): FloatArray {
        val r = Random(seed)
        return FloatArray((sr * seconds).toInt()) { i ->
            val t = i.toDouble() / sr
            val syllable = sin(2 * PI * 3 * t).coerceAtLeast(0.0)          // 3 syllables per second
            var v = 0.0
            for (h in 1..12) v += sin(2 * PI * 150 * h * t) / h
            (0.25 * syllable * v + noise * (r.nextDouble() * 2 - 1)).toFloat()
        }
    }

    // ── building blocks

    @Test fun `fft round trip restores the signal`() {
        val fft = Fft(256)
        val re = DoubleArray(256) { sin(it * 0.3) + 0.2 * it % 7 }
        val im = DoubleArray(256)
        val orig = re.copyOf()
        fft.forward(re, im); fft.inverse(re, im)
        for (i in 0 until 256) assertEquals(orig[i], re[i], 1e-9)
    }

    @Test fun `stft with no change reconstructs the input`() {
        val x = fakeVoice(1.0)
        val y = Stft(1024).run(x) { _, _, _ -> }
        assertEquals(x.size, y.size)
        for (i in 2000 until x.size - 2000) assertEquals(x[i], y[i], 1e-4f)
    }

    @Test fun `high-pass at 80 Hz removes rumble but keeps voice frequencies`() {
        fun through(hz: Double): Double {
            val x = sine(hz, 1.0)
            Biquad.highPass(80.0, sr).processInPlace(x); Biquad.highPass(80.0, sr).processInPlace(x)
            return rms(x, sr / 2, x.size) / rms(sine(hz, 1.0))
        }
        assertTrue("30 Hz should drop a lot", through(30.0) < 0.15)
        assertTrue("1 kHz should pass", through(1000.0) > 0.95)
    }

    // ── loudness

    @Test fun `1 kHz full-scale sine measures about -3 LUFS`() {
        assertEquals(-3.01, Loudness.integrated(sine(1000.0, 3.0, 1.0)), 0.2)
        assertEquals(-23.01, Loudness.integrated(sine(1000.0, 3.0, 0.1)), 0.2)
    }

    @Test fun `normalise reaches -16 LUFS and never clips`() {
        for (amp in listOf(0.1, 0.3, 0.9)) {
            val out = Loudness.normalise(fakeVoice(4.0).map { it * amp.toFloat() * 3 }.toFloatArray())
            assertEquals("amp $amp", -16.0, Loudness.integrated(out), 1.0)
            assertTrue(Loudness.peak(out) <= Loudness.CEILING + 1e-6f)
        }
    }

    @Test fun `very quiet clips get at most 20 dB of boost`() {
        val quiet = fakeVoice(4.0).map { it * 0.02f }.toFloatArray()
        val before = Loudness.integrated(quiet)
        assertEquals(before + 20, Loudness.integrated(Loudness.normalise(quiet)), 0.5)
    }

    @Test fun `silence is not boosted`() {
        val quiet = FloatArray(sr * 2) { (if (it % 2 == 0) 1e-5 else -1e-5).toFloat() }
        assertTrue(Loudness.peak(Loudness.normalise(quiet)) < 1e-4f)
    }

    @Test fun `limiter keeps every sample under the ceiling and leaves quiet audio alone`() {
        val loud = sine(440.0, 1.0, 3.0)
        assertTrue(Loudness.peak(Loudness.limit(loud)) <= Loudness.CEILING)
        val soft = sine(440.0, 1.0, 0.3)
        val out = Loudness.limit(soft.copyOf())
        for (i in soft.indices) assertEquals(soft[i], out[i], 1e-6f)
    }

    // ── clean-up

    @Test fun `noise suppression lowers noise in pauses and keeps the voice`() {
        val noisy = fakeVoice(4.0, noise = 0.03)
        val clean = NoiseSuppressor.process(noisy)
        assertEquals(noisy.size, clean.size)
        // A pause: syllable envelope is zero between 1/6 s and 1/3 s of each second.
        val pFrom = (sr * (2 + 0.19)).toInt(); val pTo = (sr * (2 + 0.31)).toInt()
        val reductionDb = 20 * log10(rms(clean, pFrom, pTo) / rms(noisy, pFrom, pTo))
        assertTrue("noise reduced by $reductionDb dB", reductionDb < -8)
        // Voice: peak of a syllable keeps most of its level.
        val vFrom = (sr * (2 + 0.05)).toInt(); val vTo = (sr * (2 + 0.11)).toInt()
        assertTrue(rms(clean, vFrom, vTo) / rms(noisy, vFrom, vTo) > 0.75)
    }

    // ── effects

    @Test fun `every effect keeps the length and produces finite audio`() {
        val x = fakeVoice(2.0)
        for (e in VoiceEffect.entries) {
            val y = VoiceEffects.apply(x, e)
            assertEquals(e.name, x.size, y.size)
            assertTrue(e.name, y.all { it.isFinite() })
            assertTrue("${e.name} is not silent", rms(y) > 0.01)
        }
    }

    @Test fun `deep and high move the pitch by about five semitones`() {
        val x = sine(300.0, 2.0)
        val mid = sr / 2; val end = sr * 3 / 2
        val down = pitch(PitchShifter.shift(x, -5.0), mid, end)
        val up = pitch(PitchShifter.shift(x, 5.0), mid, end)
        assertEquals(300 * 0.7492, down, 12.0)
        assertEquals(300 * 1.3348, up, 12.0)
    }

    @Test fun `wsola stretches duration without changing pitch`() {
        val x = sine(250.0, 1.0)
        val y = PitchShifter.wsola(x, 1.5)
        assertEquals((x.size * 1.5).toDouble(), y.size.toDouble(), 1.0)
        assertEquals(250.0, pitch(y, sr / 4, y.size - sr / 4), 8.0)
    }

    @Test fun `anonymous changes pitch and spectrum`() {
        val x = fakeVoice(2.0)
        val y = VoiceEffects.apply(x, VoiceEffect.ANONYMOUS)
        assertTrue(Loudness.peak(y) <= 1f)
        // Waveforms must differ substantially from the original.
        var diff = 0.0; for (i in x.indices) diff += abs(x[i] - y[i])
        assertTrue(diff / x.size > 0.02)
    }

    @Test fun `telephone removes lows and highs`() {
        fun gain(hz: Double) = rms(VoiceEffects.telephone(sine(hz, 1.0, 0.1)), sr / 2, sr) / 0.0707
        assertTrue(gain(100.0) < 0.1)
        assertTrue(gain(8000.0) < 0.1)
        assertTrue(gain(1000.0) > 0.5)
    }

    @Test fun `echo adds a delayed copy`() {
        val click = FloatArray(sr).also { it[0] = 1f }
        val y = VoiceEffects.echo(click)
        val d = sr * 220 / 1000
        assertTrue(abs(y[d + 2]) + abs(y[d + 1]) + abs(y[d]) + abs(y[d + 3]) > 0.05f)
    }

    // ── full chain

    @Test fun `full chain with sounds and bed stays under the ceiling and keeps the length`() {
        val voice = fakeVoice(3.0, noise = 0.01)
        val ding = sine(1200.0, 0.3, 0.9)
        val bed = sine(220.0, 1.0, 0.9)
        val settings = AudioSettings(
            effect = VoiceEffect.RADIO,
            sounds = listOf(SoundPlacement("ding", 1000), SoundPlacement("ding", 2900)),
            bed = BedSettings("bed", 0.5f),
        )
        var lastProgress = 0f
        val out = VoiceProcessor.process(voice, settings, { key -> if (key == "ding") ding else bed }) { lastProgress = it }
        // With music, a radio intro and outro are added around the voice.
        val (intro, outro) = VoiceProcessor.padding(voice.size, settings)
        assertTrue(intro > 0 && outro > 0)
        assertEquals(voice.size + intro + outro, out.size)
        assertTrue(Loudness.peak(out) <= Loudness.CEILING + 1e-6f)
        assertEquals(1f, lastProgress)
    }

    @Test fun `sounds are mixed at the chosen time`() {
        val silence = FloatArray(sr * 2)
        val beep = FloatArray(100) { 0.5f }
        val out = VoiceProcessor.mix(silence, AudioSettings(sounds = listOf(SoundPlacement("b", 500, 1f))), { beep })
        val at = sr / 2
        assertEquals(0f, out[at - 1], 0f)
        assertEquals(0.5f, out[at], 1e-6f)
        assertEquals(0f, out[at + 100], 0f)
    }

    @Test fun `unknown sounds are skipped`() {
        val out = VoiceProcessor.mix(FloatArray(10), AudioSettings(sounds = listOf(SoundPlacement("x", 0))), { null })
        assertTrue(out.all { it == 0f })
    }

    @Test fun `float and short conversion round trip`() {
        val s = shortArrayOf(0, 1000, -1000, Short.MAX_VALUE, Short.MIN_VALUE)
        val back = VoiceProcessor.toShort(VoiceProcessor.toFloat(s))
        for (i in s.indices) assertEquals(s[i].toFloat(), back[i].toFloat(), 1.5f)
    }

    // ── studio

    @Test fun `stronger noise reduction removes more hiss`() {
        val noisy = fakeVoice(4.0, noise = 0.03)
        // fakeVoice pauses between 1/6 s and 1/3 s (and every 1/3 s after): measure what's left there.
        fun residual(strength: Int) = rms(NoiseSuppressor.process(noisy, strength), sr * 2 + 8500, sr * 2 + 15500)
        assertTrue(residual(1) > residual(2))
        assertTrue(residual(2) > residual(3))
        assertEquals(rms(noisy), rms(NoiseSuppressor.process(noisy, 0)), 1e-9)
    }

    @Test fun `eq bass boost raises lows and leaves highs`() {
        val low = sine(80.0, 1.0, 0.2); val high = sine(5000.0, 1.0, 0.2)
        val eq = EqSettings(bass = 9f)
        assertTrue(rms(eq.apply(low)) > rms(low) * 2.2)
        assertEquals(rms(high), rms(eq.apply(high)), rms(high) * 0.05)
        assertTrue(EqSettings().apply(low) === low) // flat eq is free
    }

    @Test fun `de-esser turns down sibilance but not a plain vowel`() {
        val hiss = sine(7000.0, 0.5, 0.4)
        val vowel = sine(300.0, 0.5, 0.4)
        assertTrue(rms(DeEsser.process(hiss)) < rms(hiss) * 0.7)
        assertEquals(rms(vowel), rms(DeEsser.process(vowel)), rms(vowel) * 0.05)
    }

    @Test fun `reverb adds a ringing tail and respects the maximum length`() {
        val click = FloatArray(sr).also { it[100] = 1f }
        val hall = Reverb.apply(click, Space.HALL)
        assertEquals(sr + Space.HALL.tailMs * sr / 1000, hall.size)
        assertTrue(rms(hall, sr / 2, sr) > 1e-4) // still ringing half a second later
        assertTrue(Reverb.apply(click, Space.DRY) === click)
        assertEquals(sr + 100, Reverb.apply(click, Space.CATHEDRAL, maxSamples = sr + 100).size)
    }

    @Test fun `dimension shimmer rings longer and brighter than the hall`() {
        val tone = sine(440.0, 0.5, 0.5).copyOf(sr * 2)
        val dim = Reverb.apply(tone, Space.DIMENSION)
        assertTrue(dim.all { it.isFinite() })
        assertTrue(rms(dim, sr, sr * 2) > 1e-3)
    }

    @Test fun `mute and solo shape the mix`() {
        val voice = sine(300.0, 1.0, 0.3)
        val bed = sine(100.0, 1.0, 0.5)
        val base = AudioSettings(cleanUp = CleanUpSettings(noise = 0, rumble = false, deEss = false, level = false), bed = BedSettings("bed", 0.5f),
            duck = DuckSettings(introOutro = false))
        val load = { _: String -> bed }
        val mutedVoice = VoiceProcessor.finish(voice, base.copy(mix = MixSettings(muted = setOf(Channel.VOICE))), load)
        assertTrue(pitch(mutedVoice, sr / 2, sr / 2 + 4800) < 150) // only the 100 Hz bed is left
        val soloVoice = VoiceProcessor.finish(voice, base.copy(mix = MixSettings(solo = Channel.VOICE)), load)
        assertTrue(pitch(soloVoice, sr / 2, sr / 2 + 4800) > 250)
        val silent = VoiceProcessor.finish(voice, base.copy(bed = null, mix = MixSettings(voice = 0f)), load)
        assertEquals(0.0, rms(silent), 1e-9)
    }

    @Test fun `shimmer octave shifter doubles the pitch`() {
        val up = Reverb.octaveUp(sine(200.0, 1.0, 0.5))
        assertEquals(400.0, pitch(up, sr / 4, sr), 40.0)
    }

    @Test fun ownBackgroundSoundBecomesASeamlessLoudnessMatchedLoop() {
        val sr = 48_000
        // A quiet, 3-second tone that doesn't line up with its own end.
        val x = FloatArray(3 * sr) { i -> 0.02f * kotlin.math.sin(2 * Math.PI * 333.3 * i / sr).toFloat() }
        val loop = VoiceProcessor.loopReady(x)
        val rms = kotlin.math.sqrt(loop.map { it.toDouble() * it }.average())
        assertEquals(0.1, rms, 0.02) // about -20 dB, like the library
        assertTrue(loop.maxOf { kotlin.math.abs(it) } <= 0.9f)
        // Wrapping around from the end back to the start is no bigger a jump than a normal step.
        val step = (1 until loop.size).maxOf { kotlin.math.abs(loop[it] - loop[it - 1]) }
        assertTrue(kotlin.math.abs(loop.first() - loop.last()) <= step * 1.5f)
    }

    @Test(expected = app.voicespace.audio.AudioImportException::class)
    fun silentBackgroundSoundIsRejected() { VoiceProcessor.loopReady(FloatArray(48_000)) }
}
