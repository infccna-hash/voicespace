package app.voicespace.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.coroutines.coroutineContext
import kotlin.math.max

/**
 * Records 48 kHz mono 16-bit PCM into memory. Nothing is written to disk: the raw recording
 * only ever exists in RAM and is dropped once the clip is published or discarded.
 * Two minutes is about 11.5 MB.
 */
class VoiceRecorder @Inject constructor() {

    data class Live(val elapsedMs: Long = 0, val level: Float = 0f)

    private val _live = MutableStateFlow(Live())
    val live = _live.asStateFlow()

    @Volatile private var stopRequested = false

    fun stop() { stopRequested = true }

    /**
     * Records until [stop] is called, [maxMs] is reached or the coroutine is cancelled, and
     * returns the samples. Caller must hold RECORD_AUDIO.
     */
    @SuppressLint("MissingPermission")
    suspend fun record(maxMs: Long): ShortArray = withContext(Dispatchers.IO) {
        stopRequested = false
        _live.value = Live()
        val rate = AudioMath.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuf > 0) { "This device can't record at 48 kHz." }
        val chunk = max(minBuf / 2, rate / 20) // at least 50 ms per read, for a steady meter
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, max(minBuf, chunk * 2) * 2,
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Couldn't open the microphone." }

        val maxSamples = AudioMath.msToSamples(maxMs)
        val out = ShortArray(maxSamples)
        var total = 0
        val buffer = ShortArray(chunk)
        try {
            recorder.startRecording()
            while (coroutineContext.isActive && !stopRequested && total < maxSamples) {
                val n = recorder.read(buffer, 0, minOf(chunk, maxSamples - total))
                if (n < 0) error("Recording failed (error $n).")
                if (n == 0) continue
                buffer.copyInto(out, total, 0, n)
                total += n
                _live.value = Live(AudioMath.samplesToMs(total), AudioMath.meterLevel(buffer, n))
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        out.copyOf(total)
    }
}
