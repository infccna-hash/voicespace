package app.voicespace.audio.dsp

/** A sound effect placed at a point in the clip. */
@kotlinx.serialization.Serializable
data class SoundPlacement(val soundKey: String, val atMs: Long, val gain: Float = 0.8f)

/** A background bed laid under the whole clip. */
@kotlinx.serialization.Serializable
data class BedSettings(val soundKey: String, val volume: Float = MUSIC) {
    companion object {
        // Library sounds sit at -20 dB RMS. At these levels music is ~7 dB under the voice in
        // the pauses and ~19 dB under it while you talk (with the default ducking): radio levels.
        const val MUSIC = 0.7f
        const val AMBIENCE = 0.45f
    }
}

/** The clean-up controls. Noise: 0 off, 1 light, 2 medium, 3 strong. */
@kotlinx.serialization.Serializable
data class CleanUpSettings(
    val noise: Int = 2,
    val rumble: Boolean = true,
    val deEss: Boolean = true,
    val level: Boolean = true,
)

enum class Channel(val label: String) { VOICE("Voice"), BACKGROUND("Music"), AMBIENCE("Ambience"), EFFECTS("Effects") }

/** The mixing table. Music and ambience levels live in their [BedSettings.volume]. */
@kotlinx.serialization.Serializable
data class MixSettings(
    val voice: Float = 1f,
    val effects: Float = 1f,
    val muted: Set<Channel> = emptySet(),
    val solo: Channel? = null,
) {
    fun audible(c: Channel) = if (solo != null) c == solo else c !in muted
}

/** Everything the person chose in the studio for how their post sounds. */
@kotlinx.serialization.Serializable
data class AudioSettings(
    val cleanUp: CleanUpSettings = CleanUpSettings(),
    val effect: VoiceEffect = VoiceEffect.NONE,
    val eq: EqSettings = EqSettings(),
    val space: Space = Space.DRY,
    val sounds: List<SoundPlacement> = emptyList(),
    val bed: BedSettings? = null,
    val mix: MixSettings = MixSettings(),
    /** A looped atmosphere (rain, café…) on its own lane, ducked under speech like the music. */
    val ambience: BedSettings? = null,
    val duck: DuckSettings = DuckSettings(),
    /** One-knob compressor, 0 (off) to 1. */
    val punch: Float = 0f,
)

/**
 * The whole on-device chain, on float samples in -1..1 at 48 kHz, in three cacheable stages:
 *   1 clean-up:  rumble filter (80 Hz, 24 dB/oct) → noise reduction
 *   2 shape:     voice effect → tone (EQ) → de-esser → space (reverb)
 *   3 finish:    loudness to -16 LUFS → mixing table (voice, background, effects) → limiter
 * [loadSound] returns a sound's samples (48 kHz mono) by key.
 */
object VoiceProcessor {
    const val SR = 48_000
    /** Posts are at most 2 minutes, echo tails included. */
    const val MAX_SAMPLES = 120 * SR

    fun process(
        voice: FloatArray,
        settings: AudioSettings,
        loadSound: (String) -> FloatArray?,
        onProgress: (Float) -> Unit = {},
    ): FloatArray {
        onProgress(0.05f)
        val cleaned = cleanUp(voice, settings.cleanUp)
        onProgress(0.4f)
        val shaped = shape(cleaned, settings)
        onProgress(0.75f)
        val out = finish(shaped, settings, loadSound)
        onProgress(1f)
        return out
    }

    /** Stage 1, the slow one (cache it). */
    fun cleanUp(voice: FloatArray, c: CleanUpSettings): FloatArray {
        val x = voice.copyOf()
        if (c.rumble) {
            Biquad.highPass(80.0, SR).processInPlace(x)
            Biquad.highPass(80.0, SR).processInPlace(x)
        }
        return NoiseSuppressor.process(x, c.noise)
    }

    /** Stage 2: character ([colour]) then [space]. Split so each can be cached on its own. */
    fun shape(cleaned: FloatArray, s: AudioSettings): FloatArray = space(colour(cleaned, s), s.space)

    fun colour(cleaned: FloatArray, s: AudioSettings): FloatArray {
        var x = VoiceEffects.apply(cleaned, s.effect)
        x = s.eq.apply(x)
        if (s.cleanUp.deEss) x = DeEsser.process(x)
        return x
    }

    fun space(x: FloatArray, space: Space): FloatArray = Reverb.apply(x, space, MAX_SAMPLES)

    /** Stage 3: loudness, the mixing table, then the limiter. */
    fun finish(shaped: FloatArray, settings: AudioSettings, loadSound: (String) -> FloatArray?): FloatArray {
        // Every step makes at most one new full-length buffer, and never changes [shaped]
        // (it's cached): a 2-minute clip is 23 MB per copy, and phones have little memory.
        val punched = if (settings.punch > 0.01f) Compressor.punch(shaped, settings.punch) else shaped
        val m = settings.mix
        val voiceGain = if (m.audible(Channel.VOICE)) m.voice else 0f
        // Radio intro/outro: room for the music before the first word and after the last.
        val voiceSamples = punched.size
        val (intro, outro) = padding(voiceSamples, settings)
        // The one buffer for the whole mix: the voice is levelled straight into it, after the intro.
        val voice = FloatArray(intro + voiceSamples + outro)
        val level = if (settings.cleanUp.level) Loudness.normaliseGain(punched) else 1f
        for (i in 0 until voiceSamples) voice[intro + i] = punched[i] * level
        if (settings.cleanUp.level) Loudness.limit(voice)
        // Ducking follows the voice itself, before its fader, so muting the voice to check
        // the music still shows where it will dip.
        val duck = if (settings.bed != null || settings.ambience != null || settings.duck.effects)
            Ducking.curve(voice, settings.duck) else null
        for (i in intro until intro + voiceSamples) voice[i] *= voiceGain
        return Loudness.limit(mixInto(voice, settings, loadSound, duck, soundOffset = intro, fadeOutSamples = if (outro > 0) SR * 3 / 2 else SR / 2))
    }

    /** Samples of music added before and after a voice of [voiceSamples] (0, 0 without music). */
    fun padding(voiceSamples: Int, settings: AudioSettings): Pair<Int, Int> {
        val d = settings.duck
        if (settings.bed == null || !d.on || !d.introOutro) return 0 to 0
        val room = (MAX_SAMPLES - voiceSamples).coerceAtLeast(0)
        val intro = minOf(DuckSettings.INTRO_MS * SR / 1000, room / 3)
        val outro = minOf(DuckSettings.OUTRO_MS * SR / 1000, room - intro)
        return intro to outro
    }

    /** Milliseconds of music intro before the voice starts in the finished mix. */
    fun introMs(voiceSamples: Int, settings: AudioSettings): Long = padding(voiceSamples, settings).first * 1000L / SR

    /**
     * The ducking curve (10 ms steps) across a finished mix of [mixSamples] whose voice starts
     * [introSamples] in, from the voice alone, for display (no copy of the voice is made).
     */
    fun duckCurve(voice: FloatArray, settings: AudioSettings, introSamples: Int, mixSamples: Int): FloatArray =
        Ducking.curve(voice, settings.duck, frames = mixSamples / Ducking.FRAME, offsetFrames = introSamples / Ducking.FRAME)

    /**
     * Prepares a sound from the phone to be looped as a background: brought to the library's
     * loudness (about -20 dB RMS, peaks kept under 0 dB) and its end cross-faded into its start
     * so the loop has no click or jump.
     */
    fun loopReady(x: FloatArray): FloatArray {
        var sum = 0.0
        for (v in x) sum += v * v
        val rms = kotlin.math.sqrt(sum / x.size.coerceAtLeast(1)).toFloat()
        if (rms < 1e-5f) throw app.voicespace.audio.AudioImportException("That sound is silent.")
        var gain = 0.1f / rms // -20 dB
        val peak = x.maxOf { kotlin.math.abs(it) }
        if (peak * gain > 0.89f) gain = 0.89f / peak
        val fade = minOf(x.size / 4, app.voicespace.audio.AudioMath.SAMPLE_RATE / 2) // up to half a second
        val out = FloatArray(x.size - fade)
        for (i in out.indices) out[i] = x[i] * gain
        for (i in 0 until fade) {
            val t = i.toFloat() / fade
            // Equal-power: the tail fades out over the head fading in.
            out[i] = (x[i] * kotlin.math.sin(t * Math.PI.toFloat() / 2) + x[out.size + i] * kotlin.math.cos(t * Math.PI.toFloat() / 2)) * gain
        }
        return out
    }

    /** Adds placed sounds and the looped bed (with short fades) on top of [voice]. */
    fun mix(voice: FloatArray, settings: AudioSettings, loadSound: (String) -> FloatArray?, duck: FloatArray? = null): FloatArray =
        mixInto(voice.copyOf(), settings, loadSound, duck)

    /**
     * Adds the lanes onto [out] in place. [duck] is the 10 ms ducking curve from [Ducking.curve];
     * it's read per sample by interpolation, so no full-length gain buffer is needed.
     */
    private fun mixInto(
        out: FloatArray, settings: AudioSettings, loadSound: (String) -> FloatArray?, duck: FloatArray?,
        soundOffset: Int = 0, fadeOutSamples: Int = SR / 2,
    ): FloatArray {
        val m = settings.mix
        val frame = SR * Ducking.FRAME_MS / 1000
        fun duckAt(i: Int): Float {
            if (duck == null || duck.isEmpty()) return 1f
            val pos = i.toFloat() / frame - 0.5f
            val a = pos.toInt().coerceIn(0, duck.size - 1)
            val b = (a + 1).coerceAtMost(duck.size - 1)
            val t = (pos - a).coerceIn(0f, 1f)
            return duck[a] + (duck[b] - duck[a]) * t
        }
        fun lane(bed: BedSettings?, channel: Channel, duckShare: Float) {
            if (bed == null || !m.audible(channel)) return
            val loop = loadSound(bed.soundKey)
            if (loop == null || loop.isEmpty()) return
            val fadeIn = SR / 4
            for (i in out.indices) {
                val env = minOf(1f, i / fadeIn.toFloat(), (out.size - 1 - i) / fadeOutSamples.toFloat()).coerceAtLeast(0f)
                // duckShare 1 = the full dip; 0.6 = a gentler dip for ambience.
                val d = if (duck == null) 1f else duckAt(i).let { g -> if (duckShare == 1f) g else Math.pow(g.toDouble(), duckShare.toDouble()).toFloat() }
                out[i] += loop[i % loop.size] * bed.volume * env * d
            }
        }
        lane(settings.bed, Channel.BACKGROUND, 1f)
        lane(settings.ambience, Channel.AMBIENCE, 0.6f)
        val fx = if (m.audible(Channel.EFFECTS)) m.effects else 0f
        if (fx > 0f) for (s in settings.sounds) {
            val sound = loadSound(s.soundKey) ?: continue
            val start = (soundOffset + s.atMs * SR / 1000).toInt().coerceIn(0, out.size)
            for (j in sound.indices) {
                val i = start + j
                if (i >= out.size) break
                out[i] += sound[j] * s.gain * fx * (if (settings.duck.effects && duck != null) duckAt(i) else 1f)
            }
        }
        return out
    }

    fun toFloat(pcm: ShortArray): FloatArray = FloatArray(pcm.size) { pcm[it] / 32768f }
    fun toShort(x: FloatArray): ShortArray =
        ShortArray(x.size) { (x[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
}
