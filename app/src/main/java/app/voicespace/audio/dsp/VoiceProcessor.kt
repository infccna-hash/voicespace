package app.voicespace.audio.dsp

/** A sound effect placed at a point in the clip. */
data class SoundPlacement(val soundKey: String, val atMs: Long, val gain: Float = 0.8f)

/** A background bed laid under the whole clip. */
data class BedSettings(val soundKey: String, val volume: Float = 0.25f)

/** Everything the person chose in the recorder for how their voice sounds. */
data class AudioSettings(
    val cleanUp: Boolean = true,
    val effect: VoiceEffect = VoiceEffect.NONE,
    val sounds: List<SoundPlacement> = emptyList(),
    val bed: BedSettings? = null,
)

/**
 * The whole on-device chain, on float samples in -1..1 at 48 kHz:
 *   clean-up (high-pass 80 Hz + noise reduction) → voice effect → loudness to -16 LUFS
 *   → sound effects and background bed mixed in → peak limiter at -1 dBFS.
 * [loadSound] returns a sound's samples (48 kHz mono) by key.
 */
object VoiceProcessor {
    const val SR = 48_000

    fun process(
        voice: FloatArray,
        settings: AudioSettings,
        loadSound: (String) -> FloatArray?,
        onProgress: (Float) -> Unit = {},
    ): FloatArray {
        onProgress(0.05f)
        val cleaned = if (settings.cleanUp) cleanUp(voice) else voice
        onProgress(0.4f)
        val voiced = VoiceEffects.apply(cleaned, settings.effect)
        onProgress(0.75f)
        val out = finish(voiced, settings, loadSound)
        onProgress(1f)
        return out
    }

    /** Stage 1, the slow one (cache it): 80 Hz high-pass (24 dB/oct) and noise reduction. */
    fun cleanUp(voice: FloatArray): FloatArray {
        val x = voice.copyOf()
        Biquad.highPass(80.0, SR).processInPlace(x)
        Biquad.highPass(80.0, SR).processInPlace(x)
        return NoiseSuppressor.process(x)
    }

    /** Stage 3: loudness (with clean-up on), sounds and bed, then the limiter. */
    fun finish(voiced: FloatArray, settings: AudioSettings, loadSound: (String) -> FloatArray?): FloatArray {
        val levelled = if (settings.cleanUp) Loudness.normalise(voiced) else voiced
        return Loudness.limit(mix(levelled, settings, loadSound))
    }

    /** Adds placed sounds and the looped bed (with short fades) on top of [voice]. */
    fun mix(voice: FloatArray, settings: AudioSettings, loadSound: (String) -> FloatArray?): FloatArray {
        val out = voice.copyOf()
        settings.bed?.let { bed ->
            val loop = loadSound(bed.soundKey)
            if (loop != null && loop.isNotEmpty()) {
                val fade = SR / 2
                for (i in out.indices) {
                    val env = minOf(1f, i / fade.toFloat(), (out.size - 1 - i) / fade.toFloat()).coerceAtLeast(0f)
                    out[i] += loop[i % loop.size] * bed.volume * env
                }
            }
        }
        for (s in settings.sounds) {
            val sound = loadSound(s.soundKey) ?: continue
            val start = (s.atMs * SR / 1000).toInt().coerceIn(0, out.size)
            for (j in sound.indices) {
                val i = start + j
                if (i >= out.size) break
                out[i] += sound[j] * s.gain
            }
        }
        return out
    }

    fun toFloat(pcm: ShortArray): FloatArray = FloatArray(pcm.size) { pcm[it] / 32768f }
    fun toShort(x: FloatArray): ShortArray =
        ShortArray(x.size) { (x[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
}
