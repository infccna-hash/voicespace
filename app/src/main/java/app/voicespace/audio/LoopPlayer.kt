package app.voicespace.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread

/**
 * Plays a clip from memory on repeat, and can swap in a differently processed version of it
 * while playing: the new sound continues from the same spot with a 15 ms crossfade, so
 * swiping between sound looks feels instant. Call [release] when done.
 */
class LoopPlayer(private val sampleRate: Int = AudioMath.SAMPLE_RATE) {
    @Volatile private var buffer = ShortArray(0)
    @Volatile private var fadeFrom: ShortArray? = null
    @Volatile private var playing = false
    @Volatile private var alive = true
    @Volatile private var seekTo = -1
    private val lock = Object()

    /** Next sample of [buffer] to write. */
    @Volatile private var cursor = 0
    @Volatile private var written = 0L
    private var track: AudioTrack? = null
    private var worker: Thread? = null

    val isPlaying get() = playing

    /** Where the listener is now, in ms from the start of the clip. */
    val positionMs: Long
        get() {
            val t = track ?: return 0
            val size = buffer.size
            if (size == 0) return 0
            val queued = (written - t.playbackHeadPosition.toLong().coerceAtMost(written)).toInt()
            val p = ((cursor - queued) % size + size) % size
            return AudioMath.samplesToMs(p)
        }

    val durationMs: Long get() = AudioMath.samplesToMs(buffer.size)

    /** Plays [pcm]; if already playing, crossfades to it from the same position. */
    fun setClip(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        synchronized(lock) {
            if (buffer.isNotEmpty() && playing) fadeFrom = buffer
            if (pcm.size != 0) cursor = if (buffer.isEmpty()) 0 else cursor % pcm.size
            buffer = pcm
        }
    }

    fun play() {
        if (buffer.isEmpty()) return
        ensureStarted()
        playing = true
        track?.play()
        synchronized(lock) { lock.notifyAll() }
    }

    fun pause() {
        playing = false
        runCatching { track?.pause() }
    }

    fun toggle() = if (playing) pause() else play()

    fun seek(ms: Long) { seekTo = AudioMath.msToSamples(ms) }

    fun release() {
        alive = false; playing = false
        synchronized(lock) { lock.notifyAll() }
        worker?.join(300)
        runCatching { track?.stop() }
        track?.release(); track = null
    }

    private fun ensureStarted() {
        if (track != null) return
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(minBuf, sampleRate / 10 * 2)) // ~100 ms: swaps are heard quickly
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        worker = thread(name = "loop-player", isDaemon = true) {
            val chunk = ShortArray(CHUNK)
            while (alive) {
                if (!playing) { synchronized(lock) { if (!playing && alive) lock.wait(200) }; continue }
                synchronized(lock) {
                    val buf = buffer
                    if (buf.isEmpty()) return@synchronized
                    if (seekTo >= 0) { cursor = seekTo.coerceIn(0, buf.size - 1); seekTo = -1 }
                    val old = fadeFrom
                    for (i in 0 until CHUNK) {
                        val p = (cursor + i) % buf.size
                        var v = buf[p].toInt()
                        if (old != null && i < FADE) {
                            val o = old[p % old.size].toInt()
                            v = (o + (v - o) * i / FADE)
                        }
                        chunk[i] = v.toShort()
                    }
                    fadeFrom = null
                    cursor = (cursor + CHUNK) % buf.size
                }
                val n = t.write(chunk, 0, CHUNK)
                if (n > 0) written += n else if (n < 0) break
            }
        }
    }

    private companion object {
        const val CHUNK = 960 // 20 ms
        const val FADE = 720  // 15 ms
    }
}
