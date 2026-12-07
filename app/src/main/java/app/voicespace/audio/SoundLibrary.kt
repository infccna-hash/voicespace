package app.voicespace.audio

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class SoundKind { EFFECT, BED }

/** A bundled sound. Keys match the files in assets/sounds (see LICENSES.md). */
enum class Sound(val key: String, val label: String, val emoji: String, val kind: SoundKind) {
    APPLAUSE("applause", "Applause", "👏", SoundKind.EFFECT),
    DING("ding", "Ding", "🔔", SoundKind.EFFECT),
    DRUM_ROLL("drum_roll", "Drum roll", "🥁", SoundKind.EFFECT),
    RIMSHOT("rimshot", "Ba-dum-tss", "🎭", SoundKind.EFFECT),
    WHOOSH("whoosh", "Whoosh", "💨", SoundKind.EFFECT),
    BOING("boing", "Boing", "🤸", SoundKind.EFFECT),
    TADA("tada", "Ta-da", "🎺", SoundKind.EFFECT),
    PORTAL("portal", "Portal", "🌀", SoundKind.EFFECT),
    LASER("laser", "Laser", "⚡", SoundKind.EFFECT),
    SPARKLE("sparkle", "Sparkle", "✨", SoundKind.EFFECT),
    RISER("riser", "Riser", "🚀", SoundKind.EFFECT),
    IMPACT("impact", "Impact", "💥", SoundKind.EFFECT),
    SOFT_PADS("soft_pads", "Soft music", "🎹", SoundKind.BED),
    LOFI_BEAT("lofi_beat", "Lo-fi beat", "🎧", SoundKind.BED),
    RAIN("rain", "Rain", "🌧️", SoundKind.BED),
    DEEP_SPACE("deep_space_drone", "Deep space", "🪐", SoundKind.BED),
    NEBULA("nebula_pads", "Nebula", "🌌", SoundKind.BED),
    OCEAN("ocean_waves", "Ocean", "🌊", SoundKind.BED),
    NIGHT_FOREST("night_forest", "Night forest", "🌙", SoundKind.BED),
    WIND("wind", "Wind", "🍃", SoundKind.BED),
    SYNTHWAVE("synthwave", "Synthwave", "🌆", SoundKind.BED),
    HEARTBEAT("heartbeat", "Heartbeat", "💓", SoundKind.BED);

    companion object {
        fun from(key: String): Sound? = entries.firstOrNull { it.key == key }
        val effects get() = entries.filter { it.kind == SoundKind.EFFECT }
        val beds get() = entries.filter { it.kind == SoundKind.BED }
    }
}

/** Decodes bundled sounds to float samples (48 kHz mono) once and keeps them in memory. */
@Singleton
class SoundLibrary @Inject constructor(@ApplicationContext private val context: Context) {
    private val cache = ConcurrentHashMap<String, FloatArray>()

    fun load(key: String): FloatArray? {
        if (Sound.from(key) == null) return null
        cache[key]?.let { return it }
        return runCatching { decode("sounds/$key.flac") }.getOrNull()?.also { cache[key] = it }
    }

    private fun decode(asset: String): FloatArray = AudioDecoder.decodeAsset(context, asset)
}
