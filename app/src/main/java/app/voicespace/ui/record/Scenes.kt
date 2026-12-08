package app.voicespace.ui.record

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*

import app.voicespace.audio.Sound
import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.BedSettings
import app.voicespace.audio.dsp.CleanUpSettings
import app.voicespace.audio.dsp.DuckSettings
import app.voicespace.audio.dsp.DuckSpeed
import app.voicespace.audio.dsp.Space
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle

/**
 * One tap sets the look, tone, music, ducking, ambience, pads and visual together (spec §2.5.7).
 * Everything stays tweakable afterwards.
 */
enum class SoundScene(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val line: String,
    val look: SoundLook,
    private val punch: Float,
    private val music: Sound?,
    private val ambience: Sound?,
    private val duck: DuckSettings = DuckSettings(),
    private val space: Space? = null,
    /** Pads put first on the soundboard. */
    val pads: List<Sound> = emptyList(),
    val style: VisualStyle,
    val palette: VisualPalette = look.palette,
    /** The look can't be swiped away while the scene is on (Anonymous). */
    val lockLook: Boolean = false,
    private val compressOff: Boolean = false,
) {
    RADIO_HOST("Radio Host", Icons.Rounded.Radio, "Punchy voice, music that ducks and swells", SoundLook.RADIO, 0.7f, Sound.SYNTHWAVE, null,
        DuckSettings(depthDb = -16f, speed = DuckSpeed.NORMAL), style = VisualStyle.BARS, palette = VisualPalette.NEON),
    PODCAST("Late-Night Podcast", Icons.Rounded.Podcasts, "Warm and close, soft chill bed", SoundLook.STUDIO, 0.4f, Sound.LOFI_BEAT, null,
        DuckSettings(depthDb = -18f, speed = DuckSpeed.SMOOTH), style = VisualStyle.AURORA, palette = VisualPalette.SUNSET),
    STORYTELLER("Storyteller", Icons.Rounded.MenuBook, "Cinematic music, rain, a big room", SoundLook.CLEAR, 0.3f, Sound.NEBULA, Sound.RAIN,
        DuckSettings(depthDb = -16f, speed = DuckSpeed.SMOOTH), space = Space.HALL, style = VisualStyle.ORB, palette = VisualPalette.OCEAN),
    CONFESSION("Anonymous Confession", Icons.Rounded.VisibilityOff, "Disguised voice, dark ambient bed", SoundLook.ANONYMOUS, 0.3f, Sound.DEEP_SPACE, null,
        DuckSettings(depthDb = -14f, speed = DuckSpeed.SMOOTH), style = VisualStyle.PARTICLES, palette = VisualPalette.MONO, lockLook = true),
    HYPE("Hype", Icons.Rounded.Whatshot, "Loud, proud, airhorn ready", SoundLook.CLEAR, 0.8f, Sound.SYNTHWAVE, null,
        DuckSettings(depthDb = -12f, speed = DuckSpeed.SNAPPY), pads = listOf(Sound.AIRHORN, Sound.IMPACT, Sound.RISER),
        style = VisualStyle.NEON_WAVE, palette = VisualPalette.NEON),
    COMEDY("Comedy", Icons.Rounded.TheaterComedy, "No music, rimshot and applause ready", SoundLook.CLEAR, 0.4f, null, null,
        pads = listOf(Sound.RIMSHOT, Sound.APPLAUSE, Sound.BOING, Sound.TADA), style = VisualStyle.CIRCLE_PULSE, palette = VisualPalette.SUNSET),
    OTHER_DIMENSION("Other Dimension", Icons.Rounded.Cyclone, "From beyond the rift, space hum", SoundLook.DIMENSION, 0.3f, null, Sound.SPACE_HUM,
        space = Space.DIMENSION, pads = listOf(Sound.PORTAL, Sound.SPARKLE), style = VisualStyle.RIFT, palette = VisualPalette.DEFAULT),
    ASMR("Whisper ASMR", Icons.Rounded.Hearing, "Clean only, no compression, no music", SoundLook.CLEAR, 0f, null, null,
        style = VisualStyle.MINIMAL, palette = VisualPalette.MONO, compressOff = true);

    fun apply(base: AudioSettings): AudioSettings {
        val looked = look.apply(base)
        return looked.copy(
            space = space ?: looked.space,
            punch = punch,
            bed = music?.let { BedSettings(it.key, base.bed?.volume ?: BedSettings.MUSIC) },
            ambience = ambience?.let { BedSettings(it.key, base.ambience?.volume ?: BedSettings.AMBIENCE) },
            duck = duck,
            // Whisper: keep the quiet quiet (no levelling squash), but still clean it.
            cleanUp = if (compressOff) base.cleanUp.copy(level = false) else base.cleanUp,
        )
    }
}

/** "Make it sound pro": full clean-up, levelling and some punch. Keeps the look and music. */
object Magic {
    const val PUNCH = 0.5f
    fun apply(base: AudioSettings): AudioSettings = base.copy(
        cleanUp = CleanUpSettings(noise = maxOf(base.cleanUp.noise, 2), rumble = true, deEss = true, level = true),
        punch = maxOf(base.punch, PUNCH),
    )
    fun isOn(s: AudioSettings) = s.punch >= PUNCH && s.cleanUp.level && s.cleanUp.rumble && s.cleanUp.deEss && s.cleanUp.noise >= 2
}
