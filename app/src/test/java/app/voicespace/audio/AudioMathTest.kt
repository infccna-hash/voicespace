package app.voicespace.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class AudioMathTest {

    private fun sine(ms: Long, amplitude: Double, hz: Double = 440.0): ShortArray {
        val n = AudioMath.msToSamples(ms)
        return ShortArray(n) { i -> (amplitude * 32767 * sin(2 * PI * hz * i / AudioMath.SAMPLE_RATE)).toInt().toShort() }
    }

    @Test
    fun `ms and samples convert both ways`() {
        assertEquals(48_000, AudioMath.msToSamples(1000))
        assertEquals(5_760_000, AudioMath.msToSamples(120_000))
        assertEquals(1000L, AudioMath.samplesToMs(48_000))
    }

    @Test
    fun `waveform has the requested bar count and stays in 0 to 1`() {
        val bars = AudioMath.waveform(sine(3000, 0.5))
        assertEquals(AudioMath.WAVEFORM_BARS, bars.size)
        assertTrue(bars.all { it in 0f..1f })
        assertEquals(1f, bars.max(), 0.001f) // scaled so the loudest bar is full height
    }

    @Test
    fun `waveform follows loudness - loud half has taller bars`() {
        val pcm = sine(1000, 0.1) + sine(1000, 0.8)
        val bars = AudioMath.waveform(pcm, 10)
        assertTrue(bars.take(5).max() < bars.drop(5).min())
    }

    @Test
    fun `silence stays flat instead of being blown up`() {
        val bars = AudioMath.waveform(ShortArray(48_000) { if (it % 2 == 0) 3 else -3 })
        assertTrue(bars.all { it < 0.01f })
    }

    @Test
    fun `waveform of a clip shorter than the bar count still has every bar`() {
        assertEquals(100, AudioMath.waveform(ShortArray(10) { 1000 }).size)
        assertEquals(100, AudioMath.waveform(ShortArray(0)).size)
    }

    @Test
    fun `envelope has 20 frames per second and covers the tail`() {
        assertEquals(20, AudioMath.envelope(sine(1000, 0.5)).size)
        assertEquals(21, AudioMath.envelope(sine(1010, 0.5)).size)
        val env = AudioMath.envelope(sine(2000, 0.5))
        assertTrue(env.all { it in 0f..1f })
        assertTrue(AudioMath.envelope(ShortArray(0)).isEmpty())
    }

    @Test
    fun `meter level maps full scale to 1 and silence to 0`() {
        assertEquals(0f, AudioMath.meterLevel(ShortArray(480)), 0f)
        assertEquals(1f, AudioMath.meterLevel(ShortArray(480) { Short.MAX_VALUE }), 0.01f)
        val quiet = AudioMath.meterLevel(sine(50, 0.01))
        val loud = AudioMath.meterLevel(sine(50, 0.5))
        assertTrue(quiet in 0f..1f && loud in 0f..1f && loud > quiet)
    }

    @Test
    fun `trim keeps the chosen range and clamps out-of-range values`() {
        val pcm = ShortArray(48_000 * 3) { (it / 48_000).toShort() } // second 0, 1, 2 hold values 0, 1, 2
        val middle = AudioMath.trim(pcm, 1000, 2000)
        assertEquals(48_000, middle.size)
        assertTrue(middle.all { it == 1.toShort() })
        assertEquals(pcm.size, AudioMath.trim(pcm, -500, 99_000).size)
        assertEquals(0, AudioMath.trim(pcm, 2500, 1000).size)
        assertArrayEquals(ShortArray(0), AudioMath.trim(ShortArray(0), 0, 1000))
    }
}
