package app.voicespace.audio.dsp

import kotlin.math.sqrt
import kotlin.math.tanh

/** Must match the check constraint on posts.effect (migration 07). `key` is stored. */
enum class VoiceEffect(val key: String, val label: String) {
    NONE("none", "None"),
    DEEP("deep", "Deep"),
    HIGH("high", "High"),
    ROBOT("robot", "Robot"),
    ECHO("echo", "Echo"),
    RADIO("radio", "Radio"),
    TELEPHONE("telephone", "Telephone"),
    ANONYMOUS("anonymous", "Anonymous");

    companion object {
        fun from(key: String?): VoiceEffect = entries.firstOrNull { it.key == key } ?: NONE
    }
}

object VoiceEffects {
    const val SR = 48_000

    fun apply(x: FloatArray, effect: VoiceEffect): FloatArray = when (effect) {
        VoiceEffect.NONE -> x.copyOf()
        VoiceEffect.DEEP -> PitchShifter.shift(x, -5.0)
        VoiceEffect.HIGH -> PitchShifter.shift(x, 5.0)
        VoiceEffect.ROBOT -> robot(x)
        VoiceEffect.ECHO -> echo(x)
        VoiceEffect.RADIO -> radio(x)
        VoiceEffect.TELEPHONE -> telephone(x)
        // Pitch down, formants up: hard to recognise, still understandable.
        VoiceEffect.ANONYMOUS -> PitchShifter.disguise(x, semitones = -3.5, formantFactor = 1.18)
    }

    /**
     * Phase-zeroing robotisation: every STFT frame keeps its magnitudes but restarts its phase,
     * so the voice buzzes at SR / hop = 187.5 Hz with the words still clear.
     */
    fun robot(x: FloatArray): FloatArray = Stft(1024, 256).run(x) { re, im, _ ->
        for (k in 0..512) { re[k] = sqrt(re[k] * re[k] + im[k] * im[k]); im[k] = 0.0 }
    }

    /** Feedback delay: 220 ms, three or four audible repeats. */
    fun echo(x: FloatArray, delayMs: Int = 220, feedback: Float = 0.38f, wet: Float = 0.45f): FloatArray {
        val d = SR * delayMs / 1000
        val line = FloatArray(x.size)
        val damp = Biquad.lowPass(3500.0, SR)   // each repeat a bit duller, like a real room
        for (i in x.indices) {
            val back = if (i >= d) line[i - d] else 0f
            line[i] = x[i] + damp.process(back.toDouble()).toFloat() * feedback
        }
        return FloatArray(x.size) { x[it] + (line[it] - x[it]) * wet }
    }

    /** AM-radio style: 250 Hz – 4.5 kHz, a presence bump and gentle saturation. */
    fun radio(x: FloatArray): FloatArray {
        val out = x.copyOf()
        listOf(
            Biquad.highPass(250.0, SR), Biquad.highPass(250.0, SR),
            Biquad.lowPass(4500.0, SR), Biquad.lowPass(4500.0, SR),
            Biquad.peaking(1500.0, SR, 1.0, 5.0),
        ).forEach { it.processInPlace(out) }
        return saturate(out, 2.5f)
    }

    /** Phone line: steep 400 Hz – 3 kHz band with a little grit. */
    fun telephone(x: FloatArray): FloatArray {
        val out = x.copyOf()
        listOf(
            Biquad.highPass(400.0, SR), Biquad.highPass(400.0, SR), Biquad.highPass(400.0, SR),
            Biquad.lowPass(3000.0, SR), Biquad.lowPass(3000.0, SR), Biquad.lowPass(3000.0, SR),
        ).forEach { it.processInPlace(out) }
        return saturate(out, 4f)
    }

    private fun saturate(x: FloatArray, drive: Float): FloatArray {
        val n = tanh(drive)
        for (i in x.indices) x[i] = tanh(x[i] * drive) / n
        return x
    }
}
