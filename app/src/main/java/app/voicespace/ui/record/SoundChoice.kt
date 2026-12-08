package app.voicespace.ui.record

import androidx.compose.ui.graphics.vector.ImageVector
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle

/**
 * One page of the swipe row on the posting screen. Scenes come first (voice + music + visual in
 * one), then the Looks (voice only). One row, one way to choose your sound.
 */
sealed class SoundChoice(
    val icon: ImageVector,
    val label: String,
    val line: String,
    val style: VisualStyle,
    val palette: VisualPalette,
) {
    data class Scene(val scene: SoundScene) : SoundChoice(scene.icon, scene.label, scene.line, scene.style, scene.palette)
    data class Look(val look: SoundLook) : SoundChoice(look.icon, look.label, look.line, look.style, look.palette)

    val isAnonymous: Boolean get() = (this as? Look)?.look == SoundLook.ANONYMOUS || (this as? Scene)?.scene?.look == SoundLook.ANONYMOUS

    companion object {
        val all: List<SoundChoice> = SoundScene.entries.map { Scene(it) } + SoundLook.entries.map { Look(it) }
        val sceneCount = SoundScene.entries.size

        /** The page for what's selected now: the scene if one is on, otherwise the look. */
        fun indexOf(scene: SoundScene?, look: SoundLook): Int =
            if (scene != null) scene.ordinal else sceneCount + look.ordinal
    }
}
