package app.voicespace.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.voicespace.audio.dsp.PitchShifter
import java.nio.ByteOrder

/** The file can't be used; [message] is shown to the person as is. */
class AudioImportException(message: String) : Exception(message)

/**
 * Decodes any audio file Android can play (MP3, AAC/M4A, WAV, OGG/Opus, FLAC; mono or stereo;
 * any sample rate) into 48 kHz mono float samples, the format the whole app works in.
 * Only the first [maxMs] are decoded, so a huge file can't exhaust memory.
 */
object AudioDecoder {
    fun decode(context: Context, uri: Uri, maxMs: Long): FloatArray {
        val extractor = MediaExtractor()
        try {
            runCatching { extractor.setDataSource(context, uri, null) }
                .onFailure { throw AudioImportException("That file couldn't be opened.") }
            return decode(extractor, maxMs)
        } finally {
            extractor.release()
        }
    }

    /** For bundled assets (the sound library). */
    fun decodeAsset(context: Context, path: String, maxMs: Long = 10 * 60_000): FloatArray {
        val extractor = MediaExtractor()
        try {
            context.assets.openFd(path).use { fd -> extractor.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
            return decode(extractor, maxMs)
        } finally {
            extractor.release()
        }
    }

    private fun decode(extractor: MediaExtractor, maxMs: Long): FloatArray {
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw AudioImportException("That file has no audio in it.")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false

        val codec = runCatching { MediaCodec.createDecoderByType(mime) }
            .getOrElse { throw AudioImportException("This kind of audio file isn't supported. Try MP3, M4A or WAV.") }
        val chunks = ArrayList<FloatArray>()
        var frames = 0L
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                val maxFrames = rate.toLong() * maxMs / 1000
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0 || frames >= maxFrames) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0); extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    // Mix every channel down to mono.
                    val chunk = if (floatPcm) {
                        val fb = buf.asFloatBuffer(); val n = fb.remaining() / channels
                        FloatArray(n) { f -> var s = 0f; for (c in 0 until channels) s += fb.get(f * channels + c); s / channels }
                    } else {
                        val sb = buf.asShortBuffer(); val n = sb.remaining() / channels
                        FloatArray(n) { f -> var s = 0f; for (c in 0 until channels) s += sb.get(f * channels + c); s / channels / 32768f }
                    }
                    if (chunk.isNotEmpty() && frames < maxFrames) { chunks += chunk; frames += chunk.size }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } catch (e: AudioImportException) {
            throw e
        } catch (e: Exception) {
            throw AudioImportException("That file couldn't be read. It may be damaged or protected.")
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }

        val maxFrames = (rate.toLong() * maxMs / 1000).toInt()
        val total = minOf(frames, maxFrames.toLong()).toInt()
        if (total <= 0) throw AudioImportException("That file seems to be empty.")
        val mono = FloatArray(total)
        var p = 0
        for (c in chunks) { val n = minOf(c.size, total - p); if (n <= 0) break; c.copyInto(mono, p, 0, n); p += n }
        if (rate == AudioMath.SAMPLE_RATE) return mono
        return PitchShifter.resample(mono, (mono.size.toLong() * AudioMath.SAMPLE_RATE / rate).toInt())
    }
}
