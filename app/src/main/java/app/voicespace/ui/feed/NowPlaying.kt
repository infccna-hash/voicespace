package app.voicespace.ui.feed

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicespace.audio.VisualEnvelope
import app.voicespace.domain.Formatters
import app.voicespace.player.PlayerController
import app.voicespace.ui.common.Avatar
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import app.voicespace.ui.visual.VoiceVisual

/** Full-screen player: the post's visual, in sync with the audio, plus controls. */
@Composable
fun NowPlaying(player: PlayerController, onDismiss: () -> Unit) {
    val ui by player.ui.collectAsStateWithLifecycle()
    val post = ui.post ?: run { onDismiss(); return }
    val palette = VisualPalette.from(post.visualPalette)
    val handle = post.authorHandle ?: "someone"
    var dragging by remember { mutableStateOf<Float?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = onDismiss)
        Box(Modifier.fillMaxSize()) {
            VoiceVisual(
                style = VisualStyle.from(post.visualStyle),
                palette = palette,
                // Read every frame: position is extrapolated between player updates.
                levels = {
                    val env = player.ui.value.envelope
                    if (env == null) VisualEnvelope.Levels.SILENT else env.at(player.ui.value.livePositionMs())
                },
                progress = { player.ui.value.let { if (it.durationMs > 0) it.livePositionMs().toFloat() / it.durationMs else 0f } },
                waveform = post.waveform,
                modifier = Modifier.fillMaxSize(),
            )
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.KeyboardArrowDown, "Close full screen", tint = Color.White) }
                    Text(
                        post.communityName ?: "",
                        color = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(48.dp))
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(post.authorAvatarUrl, handle, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            post.title?.ifBlank { null } ?: "@$handle",
                            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (post.title?.isNotBlank() == true) Text("@$handle", color = Color.White.copy(alpha = 0.75f))
                    }
                }
                Spacer(Modifier.height(16.dp))
                val duration = ui.durationMs.coerceAtLeast(1)
                Slider(
                    value = dragging ?: (ui.positionMs.toFloat() / duration).coerceIn(0f, 1f),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = { dragging?.let { player.seekTo((it * duration).toLong()) }; dragging = null },
                    colors = SliderDefaults.colors(thumbColor = palette.primary, activeTrackColor = palette.primary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val shown = dragging?.let { (it * duration).toLong() } ?: ui.positionMs
                    Text(Formatters.duration(shown), color = Color.White.copy(alpha = 0.8f))
                    Text(Formatters.duration(ui.durationMs), color = Color.White.copy(alpha = 0.8f))
                }
                ui.error?.let { Text(it, color = Color(0xFFFFB4AB), modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = player::cycleSpeed, modifier = Modifier.width(72.dp)) {
                        Text(if (ui.speed % 1f == 0f) "${ui.speed.toInt()}x" else "${ui.speed}x", color = Color.White)
                    }
                    Spacer(Modifier.width(16.dp))
                    FilledIconButton(
                        onClick = player::toggle,
                        modifier = Modifier.size(72.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = palette.primary, contentColor = Color.White),
                    ) {
                        when {
                            ui.isLoading -> CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                            ui.isPlaying -> Icon(Icons.Rounded.Pause, "Pause", Modifier.size(36.dp))
                            else -> Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(36.dp))
                        }
                    }
                    Spacer(Modifier.width(88.dp))
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
