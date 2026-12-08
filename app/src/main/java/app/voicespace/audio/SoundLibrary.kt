package app.voicespace.audio

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class SoundKind { EFFECT, BED, AMBIENCE }

/** Music moods, for browsing and for Scenes. */
enum class Mood(val label: String) { CHILL("Chill"), HYPE("Hype"), EMOTIONAL("Emotional"), DARK("Dark"), FUNNY("Funny"), CINEMATIC("Cinematic") }

/** A bundled sound. Keys match the files in assets/sounds (see LICENSES.md). */
enum class Sound(val key: String, val label: String, val emoji: String, val kind: SoundKind, val mood: Mood? = null) {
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
    AIRHORN("airhorn", "Airhorn", "📯", SoundKind.EFFECT),
    // Music
    SOFT_PADS("soft_pads", "Soft music", "🎹", SoundKind.BED, Mood.EMOTIONAL),
    LOFI_BEAT("lofi_beat", "Lo-fi beat", "🎧", SoundKind.BED, Mood.CHILL),
    SYNTHWAVE("synthwave", "Synthwave", "🌆", SoundKind.BED, Mood.HYPE),
    NEBULA("nebula_pads", "Nebula", "🌌", SoundKind.BED, Mood.CINEMATIC),
    DEEP_SPACE("deep_space_drone", "Deep space", "🪐", SoundKind.BED, Mood.DARK),
    HEARTBEAT("heartbeat", "Heartbeat", "💓", SoundKind.BED, Mood.DARK),
    // Ambience
    RAIN("rain", "Rain", "🌧️", SoundKind.AMBIENCE),
    CAFE("cafe", "Café", "☕", SoundKind.AMBIENCE),
    CITY("city", "City", "🏙️", SoundKind.AMBIENCE),
    NIGHT_FOREST("night_forest", "Night crickets", "🌙", SoundKind.AMBIENCE),
    OCEAN("ocean_waves", "Ocean", "🌊", SoundKind.AMBIENCE),
    FIREPLACE("fireplace", "Fireplace", "🔥", SoundKind.AMBIENCE),
    WIND("wind", "Forest wind", "🍃", SoundKind.AMBIENCE),
    SPACE_HUM("space_hum", "Space hum", "🛸", SoundKind.AMBIENCE);

    companion object {
        fun from(key: String): Sound? = entries.firstOrNull { it.key == key }
        val effects get() = entries.filter { it.kind == SoundKind.EFFECT }
        val beds get() = entries.filter { it.kind == SoundKind.BED }
        val ambiences get() = entries.filter { it.kind == SoundKind.AMBIENCE }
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
