package app.voicespace.audio

import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.BedSettings
import app.voicespace.audio.dsp.Space
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SoundFeaturesTest {
    private val sr = 48_000

    /** Voice-like: a buzz at [f0] with harmonics, [rate] syllables per second. */
    private fun voice(f0: Double, rate: Double = 3.0, seconds: Double = 6.0) = FloatArray((sr * seconds).toInt()) { i ->
        val t = i.toDouble() / sr
        val syl = sin(2 * PI * rate * t).coerceAtLeast(0.0)
        var v = 0.0
        for (h in 1..10) v += sin(2 * PI * f0 * h * t) / h
        (0.2 * syl * v).toFloat()
    }

    @Test fun `twelve values between -1 and 1`() {
        val f = SoundFeatures.compute(voice(150.0), AudioSettings())
        assertEquals(SoundFeatures.SIZE, f.size)
        assertTrue(f.all { it in -1f..1f })
    }

    @Test fun `a deeper voice scores lower on pitch`() {
        val deep = SoundFeatures.compute(voice(95.0), AudioSettings())[3]
        val high = SoundFeatures.compute(voice(240.0), AudioSettings())[3]
        assertTrue("deep=$deep high=$high", deep < high - 0.5f)
    }

    @Test fun `faster talking scores higher on pace`() {
        val slow = SoundFeatures.compute(voice(150.0, rate = 1.5), AudioSettings())[4]
        val fast = SoundFeatures.compute(voice(150.0, rate = 4.5), AudioSettings())[4]
        assertTrue("slow=$slow fast=$fast", fast > slow + 0.4f)
    }

    @Test fun `studio choices are part of the fingerprint`() {
        val plain = SoundFeatures.compute(voice(150.0), AudioSettings())
        val produced = SoundFeatures.compute(voice(150.0), AudioSettings(bed = BedSettings("rain"), space = Space.DIMENSION))
        assertEquals(-1f, plain[6]); assertEquals(1f, produced[6])
        assertEquals(-1f, plain[8]); assertEquals(1f, produced[8])
    }

    @Test fun `silence and tiny clips don't crash`() {
        assertEquals(SoundFeatures.SIZE, SoundFeatures.compute(FloatArray(sr), AudioSettings()).size)
        assertEquals(SoundFeatures.SIZE, SoundFeatures.compute(FloatArray(10), AudioSettings()).size)
    }

    @Test fun `vector literal is what pgvector expects`() {
        assertEquals("[1.000,-0.500,0.000]", SoundFeatures.toVector(listOf(1f, -0.5f, 0f)))
    }
}
