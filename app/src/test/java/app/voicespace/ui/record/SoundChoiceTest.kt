package app.voicespace.ui.record

import app.voicespace.audio.dsp.AudioSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundChoiceTest {
    @Test fun scenesComeFirstThenVoices() {
        val row = SoundChoice.all
        assertEquals(SoundScene.entries.size + SoundLook.entries.size, row.size)
        assertTrue(row.take(SoundChoice.sceneCount).all { it is SoundChoice.Scene })
        assertTrue(row.drop(SoundChoice.sceneCount).all { it is SoundChoice.Look })
    }

    @Test fun indexFindsTheSelectedPage() {
        val clear = SoundChoice.indexOf(null, SoundLook.CLEAR)
        assertEquals(SoundChoice.Look(SoundLook.CLEAR), SoundChoice.all[clear])
        // A scene wins over its look.
        val hype = SoundChoice.indexOf(SoundScene.HYPE, SoundLook.CLEAR)
        assertEquals(SoundChoice.Scene(SoundScene.HYPE), SoundChoice.all[hype])
    }

    @Test fun anonymousIsFlaggedInBothForms() {
        assertTrue(SoundChoice.Look(SoundLook.ANONYMOUS).isAnonymous)
        assertTrue(SoundChoice.Scene(SoundScene.CONFESSION).isAnonymous)
        assertTrue(!SoundChoice.Scene(SoundScene.HYPE).isAnonymous)
    }

    @Test fun proSoundIsOnAfterMagicAndScenesSetTheirOwnMusic() {
        val base = SoundLook.CLEAR.apply(AudioSettings())
        assertTrue(Magic.isOn(Magic.apply(base)))
        assertNotNull(SoundScene.RADIO_HOST.apply(base).bed)
        assertNull(SoundScene.COMEDY.apply(base).bed)
    }
}
