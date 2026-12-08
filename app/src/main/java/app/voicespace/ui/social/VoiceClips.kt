package app.voicespace.ui.social

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.voicespace.audio.AacEncoder
import app.voicespace.audio.AudioMath
import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.VoiceProcessor
import app.voicespace.domain.Formatters
import app.voicespace.ui.feed.Waveform
import app.voicespace.ui.theme.Rift
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** A short voice clip ready to upload. */
class VoiceClip(val bytes: ByteArray, val durationMs: Long, val waveform: List<Float>)

/** Turns a raw recording into an upload: the default clean-up (noise, rumble, level), then AAC. */
object VoiceClips {
    suspend fun make(context: Context, pcm: ShortArray): VoiceClip = withContext(Dispatchers.Default) {
        val out = VoiceProcessor.toShort(VoiceProcessor.process(VoiceProcessor.toFloat(pcm), AudioSettings(), { null }))
        val file = File(context.cacheDir, "clip-${UUID.randomUUID()}.m4a")
        try {
            AacEncoder.encode(out, file)
            VoiceClip(file.readBytes(), AudioMath.samplesToMs(out.size), AudioMath.waveform(out, 48))
        } finally {
            file.delete()
        }
    }
}

/**
 * Plays one clip at a time (comments, chat messages) without touching the main post player's
 * queue. Owned by a ViewModel; call [release] when it's cleared.
 */
class ClipPlayer(context: Context, private val scope: CoroutineScope, private val onStart: () -> Unit = {}) {
    data class State(val id: String? = null, val playing: Boolean = false, val loading: Boolean = false, val progress: Float = 0f)

    private val player = ExoPlayer.Builder(context.applicationContext).build()
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private var ticker: Job? = null
    /** Called once when a clip plays to the end (e.g. to mark a message as played). */
    var onFinished: (String) -> Unit = {}

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                val ended = p.playbackState == Player.STATE_ENDED
                if (ended) _state.value.id?.let(onFinished)
                _state.update {
                    it.copy(
                        playing = p.isPlaying, loading = p.playbackState == Player.STATE_BUFFERING,
                        progress = if (ended) 0f else it.progress,
                    )
                }
                if (ended) _state.update { State() }
                if (p.isPlaying) tick() else ticker?.cancel()
            }
        })
    }

    /** Plays clip [id] from [url] (fetched lazily), or pauses/resumes it if it's the current one. */
    fun toggle(id: String, url: suspend () -> String) {
        if (_state.value.id == id) {
            if (player.isPlaying) player.pause() else player.play()
            return
        }
        _state.value = State(id = id, loading = true)
        onStart()
        scope.launch {
            runCatching { url() }.onSuccess { u ->
                if (_state.value.id != id) return@onSuccess
                player.setMediaItem(MediaItem.fromUri(u.toUri()))
                player.prepare()
                player.play()
            }.onFailure { _state.value = State() }
        }
    }

    fun stop() { player.stop(); _state.value = State() }

    private fun tick() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val d = player.duration
                if (d > 0) _state.update { it.copy(progress = (player.currentPosition.toFloat() / d).coerceIn(0f, 1f)) }
                delay(100)
            }
        }
    }

    fun release() { ticker?.cancel(); player.release() }
}

/** Asks for the microphone if needed, then runs [onGranted]. Returns the function to call. */
@Composable
fun rememberWithMic(onDenied: () -> Unit = {}, onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) onGranted() else onDenied() }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) onGranted()
        else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}

enum class ComposerPhase { IDLE, RECORDING, SENDING }

/**
 * The bar at the bottom of comments and chats: tap the mic to record, then send or cancel.
 * Tap-to-toggle rather than hold-to-talk, so it works with one hand and with TalkBack.
 */
@Composable
fun VoiceComposer(
    phase: ComposerPhase,
    elapsedMs: Long,
    level: Float,
    maxMs: Long,
    idleLabel: String,
    onRecord: () -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Rift.Nebula)
            .border(1.dp, Rift.Cyan.copy(alpha = if (phase == ComposerPhase.RECORDING) 0.6f else 0.2f), RoundedCornerShape(28.dp))
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (phase) {
            ComposerPhase.IDLE -> {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(enabled = enabled, onClick = onRecord)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .semantics { role = Role.Button },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(36.dp).background(Brush.radialGradient(listOf(Rift.Violet, Rift.Magenta)), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Mic, null, tint = Rift.Starlight, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Text(idleLabel, color = if (enabled) Rift.Haze else Rift.Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            ComposerPhase.RECORDING -> {
                IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Cancel recording", tint = Rift.Haze) }
                val pulse by animateFloatAsState(1f + level.coerceIn(0f, 1f) * 0.6f, label = "pulse")
                Box(Modifier.size(12.dp).scale(pulse).background(Rift.Magenta, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(
                    "${Formatters.duration(elapsedMs)} / ${Formatters.duration(maxMs)}",
                    color = Rift.Starlight, fontSize = 15.sp, modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Rift.Cyan).clickable(onClick = onSend)
                        .semantics { contentDescription = "Send"; role = Role.Button },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.Send, null, tint = Rift.Void) }
            }
            ComposerPhase.SENDING -> {
                Spacer(Modifier.width(12.dp))
                CircularProgressIndicator(Modifier.size(22.dp), color = Rift.Cyan, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Sending…", color = Rift.Haze, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
            }
        }
    }
}

/** Play button + waveform + length, for a comment or message. */
@Composable
fun ClipBubble(
    durationMs: Long,
    waveform: List<Float>,
    state: ClipPlayer.State,
    isThis: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    tint: androidx.compose.ui.graphics.Color = Rift.Cyan,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)).clickable(onClick = onToggle)
                .semantics { contentDescription = if (isThis && state.playing) "Pause" else "Play"; role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            if (isThis && state.loading) CircularProgressIndicator(Modifier.size(18.dp), color = tint, strokeWidth = 2.dp)
            else Icon(if (isThis && state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = tint)
        }
        Spacer(Modifier.width(8.dp))
        Waveform(
            bars = waveform.ifEmpty { List(24) { 0.3f } },
            progress = if (isThis) state.progress else 0f,
            playedColor = tint, idleColor = Rift.Starlight.copy(alpha = 0.3f),
            modifier = Modifier.weight(1f).height(28.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(Formatters.duration(durationMs), color = Rift.Muted, fontSize = 12.sp)
    }
}
