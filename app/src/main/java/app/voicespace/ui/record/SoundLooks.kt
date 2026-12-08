package app.voicespace.ui.record

import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.EqSettings
import app.voicespace.audio.dsp.Space
import app.voicespace.audio.dsp.VoiceEffect
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle

/**
 * One swipe = one look: a voice effect, an echo, a tone and the visual that goes with it.
 * Your clean-up, placed sounds, background and mix are kept as they are.
 */
enum class SoundLook(
    val label: String,
    val emoji: String,
    val line: String,
    private val effect: VoiceEffect,
    private val space: Space,
    private val eq: EqSettings,
    val style: VisualStyle,
    val palette: VisualPalette,
) {
    CLEAR("Clear", "✨", "Just you, cleaned up", VoiceEffect.NONE, Space.DRY, EqSettings(), VisualStyle.RIFT, VisualPalette.DEFAULT),
    DIMENSION("Other dimension", "🌀", "Your voice from beyond the rift", VoiceEffect.NONE, Space.DIMENSION, EqSettings(air = 4f), VisualStyle.RIFT, VisualPalette.NEON),
    DEEP_SPACE("Deep space", "🪐", "Vast and far away", VoiceEffect.NONE, Space.CATHEDRAL, EqSettings(bass = 3f, air = 2f), VisualStyle.AURORA, VisualPalette.OCEAN),
    STUDIO("Warm studio", "🎙️", "Close, rich, radio-host warm", VoiceEffect.NONE, Space.ROOM, EqSettings(bass = 2f, warmth = 3f, clarity = 2f), VisualStyle.ORB, VisualPalette.SUNSET),
    HALL("Concert hall", "🏛️", "On stage, filling the room", VoiceEffect.NONE, Space.HALL, EqSettings(clarity = 2f), VisualStyle.CIRCLE_PULSE, VisualPalette.FOREST),
    RADIO("Late-night radio", "📻", "Crackly broadcast", VoiceEffect.RADIO, Space.DRY, EqSettings(), VisualStyle.OSCILLOSCOPE, VisualPalette.MONO),
    ROBOT("Robot", "🤖", "Beep boop", VoiceEffect.ROBOT, Space.ROOM, EqSettings(), VisualStyle.NEON_WAVE, VisualPalette.NEON),
    GIANT("Giant", "🗿", "Deep and huge", VoiceEffect.DEEP, Space.HALL, EqSettings(bass = 2f), VisualStyle.BARS, VisualPalette.OCEAN),
    TINY("Tiny", "🐿️", "High and quick", VoiceEffect.HIGH, Space.DRY, EqSettings(), VisualStyle.PARTICLES, VisualPalette.SUNSET),
    ECHO("Canyon", "⛰️", "Shout into the valley", VoiceEffect.ECHO, Space.DRY, EqSettings(), VisualStyle.AURORA, VisualPalette.FOREST),
    PHONE("On the phone", "☎️", "Calling from far away", VoiceEffect.TELEPHONE, Space.DRY, EqSettings(), VisualStyle.MINIMAL, VisualPalette.MONO),
    ANONYMOUS("Anonymous", "🕶️", "Disguised voice", VoiceEffect.ANONYMOUS, Space.DRY, EqSettings(), VisualStyle.PARTICLES, VisualPalette.MONO);

    fun apply(base: AudioSettings): AudioSettings = base.copy(effect = effect, space = space, eq = eq)
}
