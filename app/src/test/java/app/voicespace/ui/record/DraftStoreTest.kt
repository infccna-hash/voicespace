package app.voicespace.ui.record

import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.BedSettings
import app.voicespace.audio.dsp.Channel
import app.voicespace.audio.dsp.CleanUpSettings
import app.voicespace.audio.dsp.DuckSettings
import app.voicespace.audio.dsp.DuckSpeed
import app.voicespace.audio.dsp.EqSettings
import app.voicespace.audio.dsp.MixSettings
import app.voicespace.audio.dsp.SoundPlacement
import app.voicespace.audio.dsp.Space
import app.voicespace.audio.dsp.VoiceEffect
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DraftStoreTest {
    private val dir = Files.createTempDirectory("draft").toFile().resolve("draft")
    private val store = DraftStore(dir)

    private val audio = AudioSettings(
        cleanUp = CleanUpSettings(noise = 3, rumble = false, deEss = false, level = true),
        effect = VoiceEffect.entries.last(), eq = EqSettings(bass = 2f, air = -1f), space = Space.entries.last(),
        sounds = listOf(SoundPlacement("airhorn", 1234)), bed = BedSettings(CUSTOM_BED, 0.6f),
        mix = MixSettings(voice = 1.2f, muted = setOf(Channel.EFFECTS), solo = Channel.VOICE),
        ambience = BedSettings("rain", 0.3f), duck = DuckSettings(depthDb = -18f, speed = DuckSpeed.SMOOTH, effects = true), punch = 0.5f,
    )
    private fun state(user: String = "u1") = DraftStore.State(
        userId = user, imported = true, trimStartMs = 500, trimEndMs = 4500, title = "Hello", communityId = "c1",
        look = SoundLook.entries.last(), scene = SoundScene.entries.first(), style = VisualStyle.entries.last(),
        palette = VisualPalette.entries.last(), audio = audio, beforeScene = AudioSettings(), rawSounds = listOf(SoundPlacement("laser", 2000)),
        customBedName = "My song", savedAt = NOW,
    )
    private companion object { const val NOW = 1_800_000_000_000L }

    @Test fun aDraftComesBackExactly() {
        // An odd length and more than one write chunk.
        val voice = ShortArray(100_001) { (it * 37 % 65_536 - 32_768).toShort() }
        val music = FloatArray(50_000) { ((it % 200) - 100) / 128f }
        store.start(voice, music)
        store.saveState(state())
        val d = store.load("u1", now = NOW + 60_000)!!
        assertEquals(state(), d.state)
        assertArrayEquals(voice, d.voice)
        assertEquals(music.size, d.music!!.size)
        for (i in music.indices) assertEquals(music[i], d.music!![i], 1f / 16_000)
    }

    @Test fun someoneElsesDraftIsDeletedNotShown() {
        store.start(ShortArray(48_000), null)
        store.saveState(state(user = "u1"))
        assertNull(store.load("u2", now = NOW))
        assertFalse("files deleted", dir.exists())
        assertNull(store.load("u1"))
    }

    @Test fun clearingRemovesEverything() {
        store.start(ShortArray(48_000), FloatArray(48_000))
        store.saveState(state())
        store.clear()
        assertFalse(dir.exists())
        assertNull(store.load("u1"))
    }

    @Test fun anOldDraftIsDeletedNotBroughtBack() {
        store.start(ShortArray(48_000), null)
        store.saveState(state())
        assertNull(store.load("u1", now = NOW + DraftStore.MAX_AGE_MS + 1))
        assertFalse("files deleted", dir.exists())
    }

    @Test fun aDraftFromTheFutureIsDeleted() {
        // The phone's clock was changed: don't keep it forever.
        store.start(ShortArray(48_000), null)
        store.saveState(state())
        assertNull(store.load("u1", now = NOW - 60_000))
        assertFalse(dir.exists())
    }

    @Test fun appStartDropsOldOrOtherPeoplesDraftsOnly() {
        store.start(ShortArray(48_000), null)
        store.saveState(state(user = "u1"))
        store.dropIfStale("u1", now = NOW + 60_000)
        assertTrue("a fresh draft of yours stays", dir.exists())
        store.dropIfStale("u2", now = NOW + 60_000)
        assertFalse("someone else's goes", dir.exists())
        store.start(ShortArray(48_000), null)
        store.saveState(state(user = "u1"))
        store.dropIfStale("u1", now = NOW + DraftStore.MAX_AGE_MS + 1)
        assertFalse("an old one goes", dir.exists())
    }

    @Test fun noStateMeansNoDraft() {
        // The sound was written but the app was closed before the choices were: nothing half-made comes back.
        store.start(ShortArray(48_000), null)
        assertNull(store.load("u1"))
        assertFalse(dir.exists())
    }
}
