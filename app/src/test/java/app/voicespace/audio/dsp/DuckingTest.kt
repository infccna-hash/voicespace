package app.voicespace.audio.dsp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class DuckingTest {
    private val sr = 48_000
    private val rnd = Random(7)

    /** A "voice": speech-like tone where [talk] says so, faint room noise elsewhere. */
    private fun voice(seconds: Double, talk: (Double) -> Boolean) = FloatArray((seconds * sr).toInt()) { i ->
        val t = i.toDouble() / sr
        val noise = (rnd.nextFloat() - 0.5f) * 0.002f
        if (talk(t)) (0.3 * sin(2 * Math.PI * 180 * t) * (0.7 + 0.3 * sin(2 * Math.PI * 4 * t))).toFloat() + noise else noise
    }

    private fun gainAt(curve: FloatArray, t: Double) = curve[(t * 1000 / Ducking.FRAME_MS).toInt().coerceIn(0, curve.size - 1)]
    private fun db(g: Float) = 20 * log10(g)

    @Test fun silenceLeavesMusicAtFullLevel() {
        val c = Ducking.curve(voice(3.0) { false }, DuckSettings())
        assertTrue(c.all { it > 0.99f })
    }

    @Test fun musicDipsUnderSpeechAndComesBackAfter() {
        val v = voice(6.0) { it in 1.0..2.5 }
        val c = Ducking.curve(v, DuckSettings(depthDb = -15f))
        assertTrue("full at the start (intro)", gainAt(c, 0.5) > 0.98f)
        assertEquals(-15.0, db(gainAt(c, 2.0)).toDouble(), 1.5)
        assertTrue("back up in the long pause after", gainAt(c, 5.5) > 0.95f)
    }

    @Test fun dipStartsBeforeTheFirstWord() {
        val v = voice(4.0) { it in 1.0..3.0 }
        val c = Ducking.curve(v, DuckSettings(depthDb = -15f))
        assertTrue("already going down at the first syllable: ${gainAt(c, 1.0)}", gainAt(c, 1.0) < 0.6f)
    }

    @Test fun noPumpingBetweenWords() {
        // Words of 200 ms with 200 ms gaps for 3 s.
        val v = voice(5.0) { t -> t in 1.0..4.0 && ((t - 1.0) % 0.4) < 0.2 }
        val c = Ducking.curve(v, DuckSettings(depthDb = -15f))
        val middle = (1.6..3.6).let { r -> (0 until c.size).filter { it * 0.01 in r }.map { c[it] } }
        assertTrue("stays down between words, max ${db(middle.max())} dB", db(middle.max()) < -12f)
    }

    @Test fun shortPausesStayDownLongPausesSwell() {
        val v = voice(9.0) { t -> t in 1.0..2.0 || t in 2.4..3.8 || t in 6.5..7.5 }
        val c = Ducking.curve(v, DuckSettings(depthDb = -15f, speed = DuckSpeed.NORMAL))
        assertTrue("0.4 s pause stays ducked", db(gainAt(c, 2.2)) < -10f)
        assertTrue("2.7 s pause swells back up", gainAt(c, 5.6) > 0.9f)
    }

    @Test fun depthIsAdjustableAndOffMeansNoDucking() {
        val v = voice(3.0) { it in 0.5..2.5 }
        assertEquals(-6.0, db(gainAt(Ducking.curve(v, DuckSettings(depthDb = -6f)), 1.5)).toDouble(), 1.0)
        assertEquals(-24.0, db(gainAt(Ducking.curve(v, DuckSettings(depthDb = -24f)), 1.5)).toDouble(), 1.5)
        assertTrue(Ducking.curve(v, DuckSettings(on = false)).all { it == 1f })
    }

    @Test fun theMixActuallyDucksTheMusicLane() {
        val v = voice(6.0) { it in 1.0..3.0 }
        val tone = FloatArray(sr) { (0.5 * sin(2 * Math.PI * 440 * it / sr)).toFloat() }
        // Mute the voice so the output is just the (ducked) music.
        val settings = AudioSettings(
            cleanUp = CleanUpSettings(level = false), bed = BedSettings("m", 0.5f),
            mix = MixSettings(muted = setOf(Channel.VOICE)), duck = DuckSettings(depthDb = -15f, introOutro = false),
        )
        val out = VoiceProcessor.finish(v, settings, { tone })
        fun rms(from: Double, to: Double): Double {
            var s = 0.0; val a = (from * sr).toInt(); val b = (to * sr).toInt()
            for (i in a until b) s += out[i] * out[i]
            return 20 * log10(sqrt(s / (b - a)))
        }
        val talking = rms(1.5, 2.5); val pause = rms(4.5, 5.0)
        assertTrue("music ${pause - talking} dB lower under speech", pause - talking > 12)
    }

    @Test fun ambienceDucksGentlerThanMusic() {
        val v = voice(4.0) { it in 1.0..3.0 }
        val tone = FloatArray(sr) { (0.5 * sin(2 * Math.PI * 300 * it / sr)).toFloat() }
        fun level(s: AudioSettings): Double {
            val out = VoiceProcessor.finish(v, s.copy(cleanUp = CleanUpSettings(level = false), mix = MixSettings(muted = setOf(Channel.VOICE)), duck = DuckSettings(introOutro = false)), { tone })
            var sum = 0.0; for (i in (2.0 * sr).toInt() until (2.5 * sr).toInt()) sum += out[i] * out[i]
            return sum
        }
        assertTrue(level(AudioSettings(ambience = BedSettings("a", 0.5f))) > level(AudioSettings(bed = BedSettings("m", 0.5f))) * 2)
    }

    @Test fun radioIntroAndOutro() {
        // Speech from the very first sample to the very last.
        val v = voice(3.0) { true }
        val tone = FloatArray(sr) { (0.5 * sin(2 * Math.PI * 440 * it / sr)).toFloat() }
        val settings = AudioSettings(cleanUp = CleanUpSettings(level = false), bed = BedSettings("m", 0.5f))
        val out = VoiceProcessor.finish(v, settings, { tone })
        val intro = DuckSettings.INTRO_MS * sr / 1000; val outro = DuckSettings.OUTRO_MS * sr / 1000
        assertEquals("music added before and after", v.size + intro + outro, out.size)
        assertEquals(DuckSettings.INTRO_MS.toLong(), VoiceProcessor.introMs(v.size, settings))
        fun rms(from: Double, to: Double): Double {
            var s = 0.0; val a = (from * sr).toInt(); val b = (to * sr).toInt()
            for (i in a until b) s += out[i] * out[i]
            return 20 * log10(sqrt(s / (b - a)) + 1e-9)
        }
        // Music alone in the intro is louder than music under the voice would be on its own;
        // after the last word it comes back up, then fades to silence at the very end.
        val musicDuckedC = Ducking.curve(FloatArray(intro).let { it + v + FloatArray(outro) }, DuckSettings())
        assertTrue("full in the intro", musicDuckedC[30] > 0.95f)
        assertTrue("down under the voice", musicDuckedC[(1.2 + 1.5).times(100).toInt()] < 0.3f)
        assertTrue("back up after the last word", musicDuckedC[(1.2 + 3.0 + 1.5).times(100).toInt()] > 0.9f)
        assertTrue("fades out at the end", rms(out.size.toDouble() / sr - 0.05, out.size.toDouble() / sr) < rms(4.6, 4.9) - 15)
        // Without music there is no padding.
        assertEquals(v.size, VoiceProcessor.finish(v, AudioSettings(cleanUp = CleanUpSettings(level = false)), { null }).size)
    }

    @Test fun displayCurveLinesUpWithTheMix() {
        // The line drawn on screen is made from the voice alone (no padded copy), shifted by the
        // intro; it must match the curve the mix really uses.
        val v = voice(4.0) { it in 0.5..1.8 || it in 2.6..3.5 }
        val settings = AudioSettings(cleanUp = CleanUpSettings(level = false), bed = BedSettings("m", 0.5f))
        val (intro, outro) = VoiceProcessor.padding(v.size, settings)
        val mixSamples = intro + v.size + outro
        val shown = VoiceProcessor.duckCurve(v, settings, intro, mixSamples)
        val real = Ducking.curve(FloatArray(intro).let { it + v + FloatArray(outro) }, settings.duck)
        assertEquals(real.size, shown.size)
        val worst = shown.indices.maxOf { kotlin.math.abs(shown[it] - real[it]) }
        assertTrue("display curve off by $worst", worst < 0.05f)
    }

    @Test fun levellingIntoTheMixBufferMatchesNormalise() {
        // finish() now levels the voice straight into the mix buffer; same result as before.
        val v = voice(3.0) { it in 0.4..2.5 }.map { it * 0.2f }.toFloatArray()
        val out = VoiceProcessor.finish(v, AudioSettings(cleanUp = CleanUpSettings(level = true)), { null })
        val expected = Loudness.limit(Loudness.normalise(v))
        assertEquals(expected.size, out.size)
        assertEquals(Loudness.integrated(expected), Loudness.integrated(out), 0.2)
    }

    @Test fun punchEvensOutLoudAndQuietParts() {
        val x = FloatArray(2 * sr) { i ->
            val a = if (i < sr) 0.8f else 0.1f
            (a * sin(2 * Math.PI * 200 * i / sr)).toFloat()
        }
        fun ratio(y: FloatArray): Double {
            fun r(a: Int, b: Int): Double { var s = 0.0; for (i in a until b) s += y[i] * y[i]; return sqrt(s / (b - a)) }
            return 20 * log10(r(sr / 4, sr * 3 / 4) / r(sr * 5 / 4, sr * 7 / 4))
        }
        val before = ratio(x); val after = ratio(Compressor.punch(x, 0.8f))
        assertTrue("loud/quiet gap shrinks: $before → $after dB", after < before - 4)
        assertArrayEquals(x, Compressor.punch(x, 0f), 0f)
    }
}
