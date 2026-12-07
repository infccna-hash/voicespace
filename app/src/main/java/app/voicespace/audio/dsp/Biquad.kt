package app.voicespace.audio.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Second-order IIR filter (RBJ Audio EQ Cookbook), Direct Form I. */
class Biquad private constructor(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double,
) {
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }

    fun processInPlace(buf: FloatArray) { for (i in buf.indices) buf[i] = process(buf[i].toDouble()).toFloat() }

    companion object {
        private fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

        fun highPass(fc: Double, sr: Int, q: Double = 0.7071): Biquad {
            val w = 2 * PI * fc / sr; val c = cos(w); val alpha = sin(w) / (2 * q)
            return make((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        fun lowPass(fc: Double, sr: Int, q: Double = 0.7071): Biquad {
            val w = 2 * PI * fc / sr; val c = cos(w); val alpha = sin(w) / (2 * q)
            return make((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        /** Band-pass with 0 dB peak gain. */
        fun bandPass(fc: Double, sr: Int, q: Double): Biquad {
            val w = 2 * PI * fc / sr; val c = cos(w); val alpha = sin(w) / (2 * q)
            return make(alpha, 0.0, -alpha, 1 + alpha, -2 * c, 1 - alpha)
        }

        fun peaking(fc: Double, sr: Int, q: Double, gainDb: Double): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * fc / sr; val c = cos(w); val alpha = sin(w) / (2 * q)
            return make(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
        }

        fun highShelf(fc: Double, sr: Int, gainDb: Double, q: Double = 0.7071): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * fc / sr; val c = cos(w); val s = sin(w)
            val alpha = s / (2 * q); val sa = 2 * sqrt(a) * alpha
            return make(
                a * ((a + 1) + (a - 1) * c + sa), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - sa),
                (a + 1) - (a - 1) * c + sa, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - sa,
            )
        }

        fun lowShelf(fc: Double, sr: Int, gainDb: Double, q: Double = 0.7071): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * fc / sr; val c = cos(w); val s = sin(w)
            val alpha = s / (2 * q); val sa = 2 * sqrt(a) * alpha
            return make(
                a * ((a + 1) - (a - 1) * c + sa), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - sa),
                (a + 1) + (a - 1) * c + sa, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - sa,
            )
        }

        /** The two K-weighting stages of ITU-R BS.1770 at 48 kHz (coefficients from the standard). */
        fun kWeighting48k(): List<Biquad> = listOf(
            Biquad(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585),
            Biquad(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621),
        )
    }
}
