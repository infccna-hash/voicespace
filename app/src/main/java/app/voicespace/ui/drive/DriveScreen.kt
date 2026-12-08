package app.voicespace.ui.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.audio.VisualEnvelope
import app.voicespace.data.post.Feed
import app.voicespace.data.post.PostRepository
import app.voicespace.player.PlayerController
import app.voicespace.ui.feed.FeedPager
import app.voicespace.ui.theme.Rift
import app.voicespace.ui.theme.Unbounded
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import app.voicespace.ui.visual.VoiceVisual
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val DRIVE_QUEUE = "drive"

/**
 * Hands-free listening: plays For You non-stop, one post after another, and refills itself.
 * The queue lives in the player, so it keeps going with the screen off, and the car's or
 * headset's next/pause buttons work. Lives in the ViewModel, so it survives the screen sleeping.
 */
@HiltViewModel
class DriveViewModel @Inject constructor(
    posts: PostRepository,
    val player: PlayerController,
) : ViewModel() {
    val feed = FeedPager(posts, viewModelScope) { Feed.ForYou }

    init {
        feed.refresh()
        viewModelScope.launch {
            // Start once the first page arrives; add later pages to the queue.
            var started = false
            feed.ui.collect { ui ->
                if (ui.posts.isEmpty()) return@collect
                if (!started) { started = true; player.playQueue(DRIVE_QUEUE, ui.posts, 0) }
                else player.syncQueue(DRIVE_QUEUE, ui.posts)
            }
        }
        viewModelScope.launch {
            // Near the end of what's loaded (or out of posts): fetch more.
            player.ui.collect { s ->
                if (s.queueKey != DRIVE_QUEUE) return@collect
                if (s.ended) { feed.retryEnd(); feed.loadMore() }
                else if (s.queueIndex >= s.queueSize - 3) feed.loadMore()
            }
        }
    }
}

@Composable
fun DriveScreen(onExit: () -> Unit, vm: DriveViewModel = hiltViewModel()) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val feed by vm.feed.ui.collectAsStateWithLifecycle()
    val view = LocalView.current
    DisposableEffect(Unit) {
        // The screen stays on while driving; the mini player hides (this screen shows it all).
        view.keepScreenOn = true
        vm.player.enterImmersive()
        onDispose { view.keepScreenOn = false; vm.player.leaveImmersive() }
    }
    val post = ui.post?.takeIf { ui.queueKey == DRIVE_QUEUE }
    val palette = VisualPalette.from(post?.visualPalette)

    Box(Modifier.fillMaxSize().background(Rift.Void)) {
        // The visual, calm and dimmed so it never distracts.
        if (post != null) VoiceVisual(
            style = VisualStyle.from(post.visualStyle),
            palette = palette,
            levels = {
                val s = vm.player.ui.value
                val env = s.envelope
                if (env == null) VisualEnvelope.Levels.SILENT else env.at(s.livePositionMs()).let {
                    VisualEnvelope.Levels(it.level * 0.6f, it.low * 0.6f, it.mid * 0.6f, it.high * 0.6f)
                }
            },
            progress = { 0f },
            waveform = post.waveform,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Rift.Void.copy(alpha = 0.6f), Rift.Void.copy(alpha = 0.2f), Rift.Void.copy(alpha = 0.85f)))))

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Drive mode", fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = Rift.Cyan, modifier = Modifier.weight(1f))
                BigButton(Icons.Rounded.Close, "Exit drive mode", size = 56, onClick = { vm.player.pause(); onExit() }, filled = false)
            }
            Spacer(Modifier.weight(1f))
            when {
                post != null -> {
                    Text(
                        "@${post.authorHandle ?: "someone"}",
                        fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, color = Rift.Starlight,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    post.title?.ifBlank { null }?.let {
                        Text(it, fontSize = 22.sp, color = Rift.Haze, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                    post.communityName?.let { Text(it, fontSize = 18.sp, color = Rift.Muted, modifier = Modifier.padding(top = 6.dp)) }
                    Spacer(Modifier.height(18.dp))
                    LinearProgressIndicator(
                        progress = { if (ui.durationMs > 0) (ui.positionMs.toFloat() / ui.durationMs).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = Rift.Cyan, trackColor = Rift.Starlight.copy(alpha = 0.15f), drawStopIndicator = {},
                    )
                }
                feed.loading -> Text("Finding posts for you…", fontSize = 24.sp, color = Rift.Haze)
                feed.error != null -> Text(feed.error ?: "", fontSize = 20.sp, color = Rift.Haze)
                else -> Text("You're all caught up. New posts will play as soon as they arrive.", fontSize = 22.sp, color = Rift.Haze)
            }
            Spacer(Modifier.height(36.dp))
            // Huge targets: easy to hit without looking for long.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                if (ui.isLoading && post != null) Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Rift.Cyan, modifier = Modifier.size(64.dp))
                } else BigButton(
                    if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (ui.isPlaying) "Pause" else "Play", size = 120, onClick = vm.player::toggle, enabled = post != null,
                )
                BigButton(Icons.Rounded.SkipNext, "Skip to the next post", size = 120, onClick = vm.player::next, enabled = post != null, filled = false)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Skips teach your For You feed what you'd rather not hear. Keep your eyes on the road.",
                fontSize = 14.sp, color = Rift.Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BigButton(icon: ImageVector, label: String, size: Int, onClick: () -> Unit, enabled: Boolean = true, filled: Boolean = true) {
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .background(if (filled) Brush.radialGradient(listOf(Rift.Violet, Color(0xFF5A3FD6))) else Brush.radialGradient(listOf(Rift.Nebula, Rift.Nebula)))
            .border(2.dp, if (filled) Rift.Cyan.copy(alpha = 0.6f) else Rift.Line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (enabled) Rift.Starlight else Rift.Muted, modifier = Modifier.size((size * 0.45f).dp)) }
}
