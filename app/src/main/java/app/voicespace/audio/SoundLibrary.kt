package app.voicespace.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.ByteOrder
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
    BOING("boing", "Boing", "🌀", SoundKind.EFFECT),
    TADA("tada", "Ta-da", "🎺", SoundKind.EFFECT),
    SOFT_PADS("soft_pads", "Soft music", "🎹", SoundKind.BED),
    LOFI_BEAT("lofi_beat", "Lo-fi beat", "🎧", SoundKind.BED),
    RAIN("rain", "Rain", "🌧️", SoundKind.BED);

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

    private fun decode(asset: String): FloatArray {
        val extractor = MediaExtractor()
        context.assets.openFd(asset).use { fd -> extractor.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
        try {
            extractor.selectTrack(0)
            val format = extractor.getTrackFormat(0)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            val out = ArrayList<FloatArray>()
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                while (true) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                            } else {
                                codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0); extractor.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (o >= 0) {
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        val shorts = buf.asShortBuffer()
                        val frames = shorts.remaining() / channels
                        out += FloatArray(frames) { f ->
                            var s = 0f
                            for (c in 0 until channels) s += shorts.get(f * channels + c)
                            s / channels / 32768f
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            val total = out.sumOf { it.size }
            val all = FloatArray(total)
            var p = 0
            for (chunk in out) { chunk.copyInto(all, p); p += chunk.size }
            return all
        } finally {
            extractor.release()
        }
    }
}
