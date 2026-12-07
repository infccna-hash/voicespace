package app.voicespace.ui.feed

import androidx.compose.ui.draw.clip

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.voicespace.data.Post
import app.voicespace.domain.Formatters
import app.voicespace.player.PlayerUi
import app.voicespace.ui.common.Avatar

/**
 * A post in a list: author, community, title, play button + waveform, duration and counts.
 * [player] is the app-wide player state, used to show progress when this post is playing.
 */
@Composable
fun PostCard(
    post: Post,
    player: PlayerUi,
    isMine: Boolean,
    onPlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenCommunity: ((String) -> Unit)?,
    onOpenAuthor: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSheet: () -> Unit = {},
    onReport: () -> Unit = {},
    onBlock: () -> Unit = {},
) {
    val isCurrent = player.post?.id == post.id
    val duration = if (isCurrent && player.durationMs > 0) player.durationMs else post.durationMs
    val progress = if (isCurrent && duration > 0) player.positionMs.toFloat() / duration else 0f
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val handle = post.authorHandle ?: "someone"

    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(post.authorAvatarUrl, handle, 36.dp, Modifier.clickable { onOpenAuthor(post.authorId) })
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "@$handle",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.clickable { onOpenAuthor(post.authorId) },
                    )
                    val community = post.communityName
                    Row {
                        if (community != null) {
                            Text(
                                community,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                                    .then(if (onOpenCommunity != null) Modifier.clickable { onOpenCommunity(post.communityId) } else Modifier),
                            )
                            Text(" · ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            Formatters.ago(post.createdAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Post options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (isMine) DropdownMenuItem(
                            text = { Text("Delete post") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menu = false; confirmDelete = true },
                        ) else {
                            DropdownMenuItem(text = { Text("Report post") }, onClick = { menu = false; onReport() })
                            DropdownMenuItem(text = { Text("Block @${post.authorHandle ?: "user"}") }, onClick = { menu = false; onBlock() })
                        }
                    }
                }
            }

            post.title?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 10.dp))
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                FilledIconButton(onClick = onPlay, shape = CircleShape, modifier = Modifier.size(44.dp)) {
                    when {
                        isCurrent && player.isLoading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        isCurrent && player.isPlaying -> Icon(Icons.Filled.Pause, "Pause")
                        else -> Icon(Icons.Filled.PlayArrow, "Play")
                    }
                }
                Spacer(Modifier.width(10.dp))
                Waveform(
                    bars = post.waveform,
                    progress = progress,
                    playedColor = MaterialTheme.colorScheme.primary,
                    idleColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.weight(1f).height(36.dp).semantics { contentDescription = "Waveform" },
                    onSeek = if (isCurrent) { f -> onSeek((f * duration).toLong()) } else null,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (isCurrent && player.positionMs > 0) Formatters.duration(player.positionMs) else Formatters.duration(post.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open reactions and voice comments", onClick = onOpenSheet)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Count(Icons.Outlined.EmojiEmotions, post.reactions, "reactions")
                Count(Icons.Outlined.ChatBubbleOutline, post.comments, "comments")
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this post?") },
            text = { Text("The recording is removed for everyone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Count(icon: androidx.compose.ui.graphics.vector.ImageVector, n: Int, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { contentDescription = "$n $label" }) {
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(app.voicespace.ui.common.formatCount(n), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
