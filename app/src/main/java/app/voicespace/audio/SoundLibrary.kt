package app.voicespace.audio

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class SoundKind { EFFECT, BED, AMBIENCE }

/** Music moods, for browsing and for Scenes. */
enum class Mood(val label: String) { CHILL("Chill"), HYPE("Hype"), EMOTIONAL("Emotional"), DARK("Dark"), FUNNY("Funny"), CINEMATIC("Cinematic") }

/** A bundled sound. Keys match the files in assets/sounds (see LICENSES.md). */
enum class Sound(val key: String, val label: String, val icon: ImageVector, val kind: SoundKind, val mood: Mood? = null) {
    APPLAUSE("applause", "Applause", Icons.Rounded.Celebration, SoundKind.EFFECT),
    DING("ding", "Ding", Icons.Rounded.NotificationsActive, SoundKind.EFFECT),
    DRUM_ROLL("drum_roll", "Drum roll", Icons.Rounded.HourglassTop, SoundKind.EFFECT),
    RIMSHOT("rimshot", "Ba-dum-tss", Icons.Rounded.TheaterComedy, SoundKind.EFFECT),
    WHOOSH("whoosh", "Whoosh", Icons.Rounded.Air, SoundKind.EFFECT),
    BOING("boing", "Boing", Icons.Rounded.SportsBasketball, SoundKind.EFFECT),
    TADA("tada", "Ta-da", Icons.Rounded.EmojiEvents, SoundKind.EFFECT),
    PORTAL("portal", "Portal", Icons.Rounded.Cyclone, SoundKind.EFFECT),
    LASER("laser", "Laser", Icons.Rounded.Bolt, SoundKind.EFFECT),
    SPARKLE("sparkle", "Sparkle", Icons.Rounded.AutoAwesome, SoundKind.EFFECT),
    RISER("riser", "Riser", Icons.Rounded.RocketLaunch, SoundKind.EFFECT),
    IMPACT("impact", "Impact", Icons.Rounded.Flare, SoundKind.EFFECT),
    AIRHORN("airhorn", "Airhorn", Icons.Rounded.Campaign, SoundKind.EFFECT),
    // Music
    SOFT_PADS("soft_pads", "Soft music", Icons.Rounded.Piano, SoundKind.BED, Mood.EMOTIONAL),
    LOFI_BEAT("lofi_beat", "Lo-fi beat", Icons.Rounded.Headphones, SoundKind.BED, Mood.CHILL),
    SYNTHWAVE("synthwave", "Synthwave", Icons.Rounded.Equalizer, SoundKind.BED, Mood.HYPE),
    NEBULA("nebula_pads", "Nebula", Icons.Rounded.BlurOn, SoundKind.BED, Mood.CINEMATIC),
    DEEP_SPACE("deep_space_drone", "Deep space", Icons.Rounded.Public, SoundKind.BED, Mood.DARK),
    HEARTBEAT("heartbeat", "Heartbeat", Icons.Rounded.MonitorHeart, SoundKind.BED, Mood.DARK),
    // Ambience
    RAIN("rain", "Rain", Icons.Rounded.WaterDrop, SoundKind.AMBIENCE),
    CAFE("cafe", "Café", Icons.Rounded.LocalCafe, SoundKind.AMBIENCE),
    CITY("city", "City", Icons.Rounded.LocationCity, SoundKind.AMBIENCE),
    NIGHT_FOREST("night_forest", "Night crickets", Icons.Rounded.NightsStay, SoundKind.AMBIENCE),
    OCEAN("ocean_waves", "Ocean", Icons.Rounded.Waves, SoundKind.AMBIENCE),
    FIREPLACE("fireplace", "Fireplace", Icons.Rounded.Fireplace, SoundKind.AMBIENCE),
    WIND("wind", "Forest wind", Icons.Rounded.Park, SoundKind.AMBIENCE),
    SPACE_HUM("space_hum", "Space hum", Icons.Rounded.SatelliteAlt, SoundKind.AMBIENCE);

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
