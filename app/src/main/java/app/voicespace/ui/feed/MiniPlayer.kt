package app.voicespace.ui.feed

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicespace.domain.Formatters
import app.voicespace.player.PlayerController
import app.voicespace.ui.common.Avatar
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(val player: PlayerController) : ViewModel()

/** Strip above the bottom bar while something is loaded in the player. */
@Composable
fun MiniPlayer(vm: PlayerViewModel = hiltViewModel()) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val immersive by vm.player.immersive.collectAsStateWithLifecycle()
    val post = ui.post ?: return
    if (immersive > 0) return // the full-screen feed shows what's playing
    val handle = post.authorHandle ?: "someone"
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (expanded) NowPlaying(vm.player, onDismiss = { expanded = false })

    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Open full screen player") { expanded = true },
    ) {
        Column {
            LinearProgressIndicator(
                progress = { if (ui.durationMs > 0) (ui.positionMs.toFloat() / ui.durationMs).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                drawStopIndicator = {},
            )
            Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(post.authorAvatarUrl, handle, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        post.title?.ifBlank { null } ?: "@$handle",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        ui.error ?: "${Formatters.duration(ui.positionMs)} / ${Formatters.duration(ui.durationMs)}" +
                            (post.communityName?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ui.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = vm.player::cycleSpeed) {
                    Text(if (ui.speed % 1f == 0f) "${ui.speed.toInt()}x" else "${ui.speed}x")
                }
                IconButton(onClick = vm.player::toggle) {
                    when {
                        ui.isLoading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        ui.isPlaying -> Icon(Icons.Rounded.Pause, "Pause")
                        else -> Icon(Icons.Rounded.PlayArrow, "Play")
                    }
                }
                IconButton(onClick = vm.player::close) { Icon(Icons.Rounded.Close, "Close player") }
            }
        }
    }
}
