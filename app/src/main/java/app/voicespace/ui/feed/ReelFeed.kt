package app.voicespace.ui.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voicespace.audio.VisualEnvelope
import app.voicespace.data.Post
import app.voicespace.domain.Formatters
import app.voicespace.player.PlayerController
import app.voicespace.player.PlayerUi
import app.voicespace.ui.common.Avatar
import app.voicespace.ui.common.CommunityIcon
import app.voicespace.ui.theme.Rift
import app.voicespace.ui.theme.Unbounded
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import app.voicespace.ui.visual.VoiceVisual
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/**
 * Full-screen, swipe-up feed: one post per screen, its visual moving with the voice.
 * The post you land on plays by itself; tap to pause; at the end it moves to the next one.
 * [topInset] leaves room for whatever floats above (the Home tabs).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReelFeed(
    ui: FeedUi,
    player: PlayerController,
    playerUi: PlayerUi,
    myId: String?,
    actions: FeedActions,
    empty: @Composable () -> Unit,
    queueKey: String,
    modifier: Modifier = Modifier,
) {
    // Like a video: the screen stays on while a post plays here (or is loading the next one).
    app.voicespace.ui.common.KeepScreenOn(playerUi.queueKey == queueKey && (playerUi.isPlaying || playerUi.isLoading))
    DisposableEffect(Unit) {
        player.enterImmersive()
        onDispose { player.leaveImmersive() }
    }
    val posts = ui.posts
    val pager = rememberPagerState { posts.size }
    val latest by rememberUpdatedState(posts) // effects below outlive one list (paging, deletes)

    // Autoplay the post that's on screen once a swipe settles; the rest of the feed is queued
    // behind it, so playback carries on to the next post even with the screen off.
    LaunchedEffect(posts.isNotEmpty()) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
            latest.getOrNull(page)?.let { post ->
                // Coming back to the feed must not restart what's already loaded (or paused on purpose).
                if (player.ui.value.post?.id != post.id) player.playQueue(queueKey, latest, page)
            }
            if (page >= latest.size - 3) actions.onLoadMore()
        }
    }
    // New pages join the queue.
    LaunchedEffect(posts) { player.syncQueue(queueKey, posts) }
    // When the player moves on by itself (end of a post, or a car/headset "next" button), follow it.
    LaunchedEffect(Unit) {
        // player.ui is a StateFlow, not Compose state: collect it directly (snapshotFlow would
        // read it once and never see the player move on).
        player.ui.map { if (it.queueKey == queueKey) it.post?.id else null }
            .distinctUntilChanged()
            .collect { id ->
                val i = latest.indexOfFirst { it.id == id }
                if (i >= 0 && i != pager.settledPage) pager.animateScrollToPage(i)
            }
    }
    // The end of the queue: fetch more (For You refills itself).
    LaunchedEffect(Unit) {
        player.ui.map { it.ended && it.queueKey == queueKey }
            .distinctUntilChanged()
            .filter { it }
            .collect { actions.onQueueEnd() }
    }

    var sheetPost by remember { mutableStateOf<Post?>(null) }
    val safety: app.voicespace.ui.social.SafetyViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    app.voicespace.ui.social.SafetyToasts(safety)
    sheetPost?.let { p -> app.voicespace.ui.social.PostSheet(p, onDismiss = { sheetPost = null }, onOpenUser = actions.onOpenAuthor) }

    Box(modifier.fillMaxSize().background(VisualPalette.DEFAULT.backgroundTop)) {
        when {
            posts.isEmpty() && ui.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            posts.isEmpty() && ui.error != null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(ui.error, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
                TextButton(onClick = actions.onRefresh) { Text("Try again", color = Color.White) }
            }
            posts.isEmpty() -> empty()
            else -> PullToRefreshBox(isRefreshing = ui.loading, onRefresh = actions.onRefresh, modifier = Modifier.fillMaxSize()) {
                VerticalPager(state = pager, key = { posts[it].id }, modifier = Modifier.fillMaxSize()) { page ->
                    val post = posts[page]
                    ReelPage(
                        onPlay = { player.playQueue(queueKey, posts, page) },
                        onOpenSheet = { sheetPost = post },
                        safety = safety,
                        post = post,
                        player = player,
                        playerUi = playerUi,
                        isMine = post.authorId == myId,
                        actions = actions,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReelPage(
    onPlay: () -> Unit,
    onOpenSheet: () -> Unit,
    safety: app.voicespace.ui.social.SafetyViewModel,
    post: Post,
    player: PlayerController,
    playerUi: PlayerUi,
    isMine: Boolean,
    actions: FeedActions,
) {
    val isCurrent = playerUi.post?.id == post.id
    val palette = VisualPalette.from(post.visualPalette)
    val handle = post.authorHandle ?: "someone"
    var seeking by remember { mutableStateOf<Float?>(null) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }

    Box(
        Modifier.fillMaxSize().clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClickLabel = if (isCurrent && playerUi.isPlaying) "Pause" else "Play",
        ) { if (isCurrent) player.toggle() else onPlay() },
    ) {
        VoiceVisual(
            style = VisualStyle.from(post.visualStyle),
            palette = palette,
            levels = {
                val s = player.ui.value
                val env = s.envelope
                if (s.post?.id != post.id || env == null) VisualEnvelope.Levels.SILENT else env.at(s.livePositionMs())
            },
            progress = {
                val s = player.ui.value
                if (s.post?.id == post.id && s.durationMs > 0) s.livePositionMs().toFloat() / s.durationMs else 0f
            },
            waveform = post.waveform,
            modifier = Modifier.fillMaxSize(),
        )
        // Darken the bottom so white text stays readable on any palette.
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.45f).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
        )

        // Big play symbol while paused / spinner while loading.
        val paused = !isCurrent || (!playerUi.isPlaying && !playerUi.isLoading)
        AnimatedVisibility(paused, enter = fadeIn() + scaleIn(initialScale = 1.3f), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Box(Modifier.size(84.dp).background(Color.Black.copy(alpha = 0.35f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(52.dp))
            }
        }
        if (isCurrent && playerUi.isLoading) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = Color.White)
        }

        // Right-hand actions.
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(Modifier.clickable { actions.onOpenAuthor(post.authorId) }) { Avatar(post.authorAvatarUrl, handle, 48.dp) }
            Counter(Icons.Rounded.FavoriteBorder, post.reactions, "reactions", onOpenSheet)
            Counter(Icons.AutoMirrored.Rounded.Comment, post.comments, "voice comments", onOpenSheet)
            TextButton(onClick = player::cycleSpeed, enabled = isCurrent) {
                val speed = if (isCurrent) playerUi.speed else 1f
                Text(if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x", color = Color.White, fontWeight = FontWeight.Bold)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options", tint = Color.White) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (isMine) DropdownMenuItem(
                        text = { Text("Delete post") },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = { menu = false; confirmDelete = true },
                    ) else {
                        DropdownMenuItem(
                            text = { Text("Not interested") },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                            onClick = { menu = false; safety.notInterested(post.id) { actions.onHide(post) } },
                        )
                        DropdownMenuItem(
                            text = { Text("Mute ${post.communityName ?: "community"}") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.VolumeOff, null) },
                            onClick = { menu = false; safety.muteCommunity(post.communityId, post.communityName) { actions.onHide(post) } },
                        )
                        DropdownMenuItem(
                            text = { Text("Report post") },
                            leadingIcon = { Icon(Icons.Rounded.Flag, null) },
                            onClick = { menu = false; reporting = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Block @$handle") },
                            leadingIcon = { Icon(Icons.Rounded.Block, null) },
                            onClick = { menu = false; blocking = true },
                        )
                    }
                }
            }
        }

        // Bottom: who, where, what, and the scrubber.
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 72.dp)) {
                Text(
                    "@$handle",
                    color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, fontFamily = Unbounded,
                    modifier = Modifier.clickable { actions.onOpenAuthor(post.authorId) },
                )
                Text(" · ${Formatters.ago(post.createdAt)}", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            }
            post.title?.ifBlank { null }?.let {
                Text(
                    it, color = Color.White, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, end = 72.dp),
                )
            }
            post.communityName?.let { name ->
                Row(
                    Modifier.padding(top = 8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Rift.Violet.copy(alpha = 0.2f))
                        .border(1.dp, Rift.Violet.copy(alpha = 0.5f), RoundedCornerShape(50))
                        .clickable(enabled = actions.onOpenCommunity != null) { actions.onOpenCommunity?.invoke(post.communityId) }
                        .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CommunityIcon(post.communityIconUrl, name, 22.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(name, color = Color.White, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            val duration = (if (isCurrent && playerUi.durationMs > 0) playerUi.durationMs else post.durationMs).coerceAtLeast(1)
            val position = if (isCurrent) playerUi.positionMs else 0L
            Slider(
                value = seeking ?: (position.toFloat() / duration).coerceIn(0f, 1f),
                onValueChange = { seeking = it },
                onValueChangeFinished = {
                    seeking?.let { f -> if (isCurrent) player.seekTo((f * duration).toLong()) }
                    seeking = null
                },
                enabled = isCurrent,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Rift.Cyan, inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                    disabledThumbColor = Color.White.copy(alpha = 0.6f), disabledInactiveTrackColor = Color.White.copy(alpha = 0.3f),
                ),
                modifier = Modifier.height(28.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val shown = seeking?.let { (it * duration).toLong() } ?: position
                Text(Formatters.duration(shown), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                if (isCurrent && playerUi.error != null) Text(playerUi.error, color = Color(0xFFFFB4AB), fontSize = 12.sp)
                Text(Formatters.duration(duration), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
            }
        }
    }

    if (reporting) app.voicespace.ui.social.ReportDialog(
        app.voicespace.data.social.ReportTarget.POST, post.id, "this post", onDone = { reporting = false }, vm = safety,
    )
    if (blocking) app.voicespace.ui.social.BlockDialog(post.authorId, post.authorHandle, vm = safety, onDone = { done ->
        blocking = false
        if (done) actions.onHideAuthor(post.authorId)
    })

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this post?") },
            text = { Text("It will be removed for everyone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; actions.onDelete(post) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Counter(icon: androidx.compose.ui.graphics.vector.ImageVector, count: Int, what: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open $what", onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, "$count $what", tint = Color.White, modifier = Modifier.size(30.dp))
        Text(if (count > 0) "$count" else "", color = Color.White, fontSize = 12.sp)
    }
}

/** Shown on the dark swipe feed when it has nothing to play. */
@Composable
fun ReelEmpty(title: String, body: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(VisualPalette.DEFAULT.backgroundTop, VisualPalette.DEFAULT.backgroundBottom)))
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, color = Color.White.copy(alpha = 0.75f), textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onAction) { Text(actionLabel, color = VisualPalette.DEFAULT.secondary) }
        }
    }
}
