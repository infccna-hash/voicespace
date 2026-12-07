package app.voicespace.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Plays raw PCM from memory for the "preview before publishing" step. Cancel to stop. */
object PcmPreviewPlayer {

    /** Plays [pcm] and reports the position (ms from the start of [pcm]) while playing. */
    suspend fun play(pcm: ShortArray, onPosition: (Long) -> Unit, sampleRate: Int = AudioMath.SAMPLE_RATE) =
        withContext(Dispatchers.IO) {
            if (pcm.isEmpty()) return@withContext
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            try {
                track.play()
                val chunk = sampleRate / 20
                var pos = 0
                while (coroutineContext.isActive && pos < pcm.size) {
                    val n = track.write(pcm, pos, minOf(chunk, pcm.size - pos))
                    if (n < 0) break
                    pos += n
                    onPosition(AudioMath.samplesToMs(track.playbackHeadPosition))
                }
                // Let the buffered tail play out, still reporting progress.
                while (coroutineContext.isActive && track.playbackHeadPosition < pcm.size) {
                    onPosition(AudioMath.samplesToMs(track.playbackHeadPosition))
                    kotlinx.coroutines.delay(30)
                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) break
                }
            } finally {
                runCatching { track.pause(); track.flush(); track.stop() }
                track.release()
            }
        }
}
