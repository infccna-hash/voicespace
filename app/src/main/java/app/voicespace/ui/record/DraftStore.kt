package app.voicespace.ui.record

import android.content.Context
import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.SoundPlacement
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The post you're working on, kept on the phone so it survives Android closing the app in the
 * background (screen off, another app, the file picker).
 *
 * Private to the app and never backed up (no-backup folder; backups are off too), tied to the
 * account that made it, and deleted when you post or discard: the spec allows the raw recording
 * to exist only on the device, only while editing.
 */
internal class DraftStore(private val dir: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "draft"))

    private val voiceFile = File(dir, "voice.pcm")
    private val musicFile = File(dir, "music.pcm")
    private val stateFile = File(dir, "state.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    data class State(
        val userId: String,
        val imported: Boolean,
        val trimStartMs: Long,
        val trimEndMs: Long,
        val title: String,
        val communityId: String?,
        val look: SoundLook,
        val scene: SoundScene?,
        val style: VisualStyle,
        val palette: VisualPalette,
        val audio: AudioSettings,
        val beforeScene: AudioSettings?,
        val rawSounds: List<SoundPlacement>,
        val customBedName: String?,
        /** When it was last saved (ms since 1970). Old drafts are deleted, not brought back. */
        val savedAt: Long = 0,
    )

    class Draft(val state: State, val voice: ShortArray, val music: FloatArray?)

    /** A new recording: the old draft goes, this one's sound is written. */
    fun start(voice: ShortArray, music: FloatArray?) {
        clear()
        dir.mkdirs()
        writeShorts(voiceFile, voice.size) { voice[it] }
        if (music != null) saveMusic(music)
    }

    /** Your own background sound (kept as 16-bit; it's already levelled under 0 dB). */
    fun saveMusic(music: FloatArray) {
        if (!voiceFile.exists()) return // no draft to belong to
        writeShorts(musicFile, music.size) { (music[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
    }

    /** The choices (small): written whenever the app goes to the background. */
    fun saveState(state: State) {
        if (!voiceFile.exists()) return
        val tmp = File(dir, "state.tmp")
        tmp.writeText(json.encodeToString(State.serializer(), state))
        tmp.renameTo(stateFile)
    }

    /**
     * The draft [userId] left, if any. Someone else's is deleted, never shown, and so is one left
     * for more than [MAX_AGE_MS]: the recording is only meant to be on the phone while you edit.
     */
    fun load(userId: String, now: Long = System.currentTimeMillis()): Draft? {
        if (!stateFile.exists() || !voiceFile.exists()) { clear(); return null }
        val state = runCatching { json.decodeFromString(State.serializer(), stateFile.readText()) }.getOrNull()
        if (state == null || !keeps(state, userId, now)) { clear(); return null }
        val voice = readShorts(voiceFile)
        if (voice.isEmpty()) { clear(); return null }
        val music = if (musicFile.exists()) readShorts(musicFile).let { s -> FloatArray(s.size) { s[it] / 32767f } } else null
        return Draft(state, voice, music)
    }

    /**
     * At app start: deletes a draft that's too old or isn't [userId]'s, reading only the small
     * state file. So it goes on time even if you never open Record again.
     */
    fun dropIfStale(userId: String, now: Long = System.currentTimeMillis()) {
        if (!dir.exists()) return
        val state = runCatching { json.decodeFromString(State.serializer(), stateFile.readText()) }.getOrNull()
        if (state == null || !keeps(state, userId, now)) clear()
    }

    private fun keeps(state: State, userId: String, now: Long) = state.userId == userId && now - state.savedAt in 0..MAX_AGE_MS

    fun clear() { dir.deleteRecursively() }

    // In 64 KB pieces: a 2-minute clip is 11.5 MB, and a second full copy in memory isn't needed.
    private inline fun writeShorts(file: File, n: Int, sample: (Int) -> Short) {
        val tmp = File(dir, file.name + ".tmp")
        RandomAccessFile(tmp, "rw").use { raf ->
            raf.setLength(0)
            val ch = raf.channel
            val buf = ByteBuffer.allocateDirect(CHUNK * 2).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < n) {
                buf.clear()
                val end = minOf(n, i + CHUNK)
                while (i < end) buf.putShort(sample(i++))
                buf.flip()
                while (buf.hasRemaining()) ch.write(buf)
            }
        }
        tmp.renameTo(file)
    }

    private fun readShorts(file: File): ShortArray = RandomAccessFile(file, "r").use { raf ->
        val n = (raf.length() / 2).toInt()
        val out = ShortArray(n)
        val ch = raf.channel
        val buf = ByteBuffer.allocateDirect(CHUNK * 2).order(ByteOrder.LITTLE_ENDIAN)
        var i = 0
        while (i < n) {
            if (ch.read(buf) <= 0) break
            buf.flip()
            while (buf.remaining() >= 2 && i < n) out[i++] = buf.short
            buf.compact() // keeps an odd byte for the next read
        }
        out
    }

    companion object {
        private const val CHUNK = 32_768
        /** Every draft file operation, app-wide, one at a time and in order: a delete never races a write. */
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val io = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
        /** 3 days. */
        const val MAX_AGE_MS = 3 * 24 * 60 * 60 * 1000L
    }
}
