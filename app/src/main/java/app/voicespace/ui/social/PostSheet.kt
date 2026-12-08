package app.voicespace.ui.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.audio.VoiceRecorder
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Post
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.social.Comment
import app.voicespace.data.social.Reaction
import app.voicespace.data.social.ReportTarget
import app.voicespace.data.social.SocialRepository
import app.voicespace.domain.Formatters
import app.voicespace.player.PlayerController
import app.voicespace.ui.common.Avatar
import app.voicespace.ui.theme.Rift
import app.voicespace.ui.theme.Unbounded
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PostSheetUi(
    val postId: String? = null,
    val loading: Boolean = true,
    val myReaction: Reaction? = null,
    val reactionCounts: Map<Reaction, Int> = emptyMap(),
    val comments: List<Comment> = emptyList(),
    val replyTo: Comment? = null,
    val composer: ComposerPhase = ComposerPhase.IDLE,
    val elapsedMs: Long = 0,
    val level: Float = 0f,
    val error: String? = null,
)

@HiltViewModel
class PostSheetViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val social: SocialRepository,
    private val recorder: VoiceRecorder,
    private val player: PlayerController,
) : ViewModel() {
    private val _ui = MutableStateFlow(PostSheetUi())
    val ui = _ui.asStateFlow()
    val myId: String? get() = auth.currentUserId

    /** Comments play here; the post pauses while one does. */
    val clips = ClipPlayer(context, viewModelScope, onStart = { player.pause() })
    private var recordJob: Job? = null

    init {
        viewModelScope.launch { recorder.live.collect { l -> _ui.update { it.copy(elapsedMs = l.elapsedMs, level = l.level) } } }
    }

    fun load(postId: String) {
        if (_ui.value.postId == postId && !_ui.value.loading && _ui.value.error == null) return
        _ui.value = PostSheetUi(postId = postId)
        viewModelScope.launch {
            safeCall {
                val me = auth.requireUserId()
                val mine = async { social.myReaction(me, postId) }
                val counts = async { social.reactionCounts(postId) }
                val comments = async { social.comments(postId) }
                Triple(mine.await(), counts.await(), comments.await())
            }.onSuccess { (mine, counts, comments) ->
                _ui.update { it.copy(loading = false, myReaction = mine, reactionCounts = counts, comments = comments) }
            }.onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    /** Tapping your current reaction removes it; tapping another switches to it. */
    fun react(r: Reaction) {
        val s = _ui.value
        val postId = s.postId ?: return
        val before = s.myReaction
        val after = if (before == r) null else r
        fun MutableMap<Reaction, Int>.bump(k: Reaction?, d: Int) { if (k != null) this[k] = ((this[k] ?: 0) + d).coerceAtLeast(0) }
        val counts = s.reactionCounts.toMutableMap().apply { bump(before, -1); bump(after, +1) }
        _ui.update { it.copy(myReaction = after, reactionCounts = counts, error = null) }
        viewModelScope.launch {
            safeCall {
                val me = auth.requireUserId()
                if (after == null) social.unreact(me, postId) else social.react(me, postId, after)
            }.onFailure { e -> _ui.update { it.copy(myReaction = before, reactionCounts = s.reactionCounts, error = e.userMessage()) } }
        }
    }

    fun replyTo(c: Comment?) = _ui.update { it.copy(replyTo = c?.let { x -> if (x.parentId != null) it.comments.firstOrNull { p -> p.id == x.parentId } else x }) }

    fun startRecording() {
        if (_ui.value.composer != ComposerPhase.IDLE) return
        clips.stop(); player.pause()
        _ui.update { it.copy(composer = ComposerPhase.RECORDING, error = null) }
        recordJob = viewModelScope.launch {
            safeCall { recorder.record(SocialRepository.COMMENT_MAX_MS) }
                .onSuccess { pcm -> if (_ui.value.composer == ComposerPhase.RECORDING || _ui.value.composer == ComposerPhase.SENDING) send(pcm) }
                .onFailure { e -> _ui.update { it.copy(composer = ComposerPhase.IDLE, error = e.userMessage()) } }
        }
    }

    fun cancelRecording() {
        _ui.update { it.copy(composer = ComposerPhase.IDLE) }
        recorder.stop()
    }

    /** Stops the recording; [startRecording]'s coroutine then uploads it. Also fires at the 60 s limit. */
    fun finishRecording() {
        if (_ui.value.composer != ComposerPhase.RECORDING) return
        _ui.update { it.copy(composer = ComposerPhase.SENDING) }
        recorder.stop()
    }

    private suspend fun send(pcm: ShortArray) {
        val s = _ui.value
        val postId = s.postId ?: return
        _ui.update { it.copy(composer = ComposerPhase.SENDING) }
        if (app.voicespace.audio.AudioMath.samplesToMs(pcm.size) < SocialRepository.COMMENT_MIN_MS) {
            _ui.update { it.copy(composer = ComposerPhase.IDLE, error = "That was too short. Say a little more.") }
            return
        }
        safeCall {
            val clip = VoiceClips.make(context, pcm)
            social.publishComment(auth.requireUserId(), postId, s.replyTo?.id, clip.bytes, clip.durationMs, clip.waveform)
        }.onSuccess { c ->
            _ui.update { it.copy(composer = ComposerPhase.IDLE, comments = it.comments + c, replyTo = null) }
        }.onFailure { e -> _ui.update { it.copy(composer = ComposerPhase.IDLE, error = "Couldn't send: ${e.userMessage()}") } }
    }

    fun play(c: Comment) = clips.toggle(c.id) { social.commentAudioUrl(c.audioPath) }

    fun delete(c: Comment) {
        _ui.update { s -> s.copy(comments = s.comments.filterNot { it.id == c.id || it.parentId == c.id }) }
        viewModelScope.launch { safeCall { social.deleteComment(c) }.onFailure { e -> _ui.update { it.copy(error = e.userMessage()) } } }
    }

    fun stopAll() { clips.stop(); if (_ui.value.composer == ComposerPhase.RECORDING) cancelRecording() }

    override fun onCleared() { recorder.stop(); clips.release() }
}

/** Reactions and voice comments for [post], sliding up over the feed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostSheet(post: Post, onDismiss: () -> Unit, onOpenUser: (String) -> Unit, vm: PostSheetViewModel = hiltViewModel()) {
    LaunchedEffect(post.id) { vm.load(post.id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val clip by vm.clips.state.collectAsStateWithLifecycle()
    var reporting by remember { mutableStateOf<Comment?>(null) }
    val record = rememberWithMic(onDenied = {}) { vm.startRecording() }
    // Hitting the 60-second limit sends it.
    LaunchedEffect(ui.elapsedMs) {
        if (ui.composer == ComposerPhase.RECORDING && ui.elapsedMs >= SocialRepository.COMMENT_MAX_MS - 100) vm.finishRecording()
    }

    ModalBottomSheet(
        onDismissRequest = { vm.stopAll(); onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Rift.Deep,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).navigationBarsPadding().imePadding()) {
            // Reactions
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Reaction.entries.forEach { r ->
                    val mine = ui.myReaction == r
                    val n = ui.reactionCounts[r] ?: 0
                    Column(
                        Modifier.clip(RoundedCornerShape(16.dp))
                            .background(if (mine) Rift.Violet.copy(alpha = 0.3f) else Rift.Nebula)
                            .border(1.dp, if (mine) Rift.Cyan else Rift.Starlight.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                            .clickable { vm.react(r) }
                            .semantics { contentDescription = "${r.label}, $n"; role = Role.Button; selected = mine }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        app.voicespace.ui.common.RiftGlyph(r.icon, null, size = 24.dp)
                        Text(if (n > 0) Formatters.count(n) else " ", fontSize = 11.sp, color = Rift.Haze)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Voice comments" + if (ui.comments.isNotEmpty()) " · ${ui.comments.size}" else "",
                fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Rift.Starlight,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    ui.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Rift.Cyan)
                    ui.comments.isEmpty() -> Text(
                        "No comments yet. Be the first voice.",
                        color = Rift.Muted, modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                    else -> {
                        // Top-level comments, each followed by its replies.
                        val ordered = remember(ui.comments) {
                            val replies = ui.comments.filter { it.parentId != null }.groupBy { it.parentId }
                            ui.comments.filter { it.parentId == null }.flatMap { listOf(it) + (replies[it.id] ?: emptyList()) }
                        }
                        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                            items(ordered, key = { it.id }) { c ->
                                CommentRow(
                                    c, isMine = c.authorId == vm.myId, clip = clip,
                                    onPlay = { vm.play(c) }, onReply = { vm.replyTo(c) }, onDelete = { vm.delete(c) },
                                    onReport = { reporting = c }, onOpenUser = onOpenUser,
                                )
                            }
                        }
                    }
                }
            }
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
            ui.replyTo?.let { r ->
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Replying to @${r.handle}", color = Rift.Cyan, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.replyTo(null) }) { Text("Cancel", color = Rift.Haze) }
                }
            }
            VoiceComposer(
                phase = ui.composer, elapsedMs = ui.elapsedMs, level = ui.level, maxMs = SocialRepository.COMMENT_MAX_MS,
                idleLabel = if (ui.replyTo != null) "Record your reply" else "Record a voice comment",
                onRecord = record, onCancel = vm::cancelRecording, onSend = vm::finishRecording,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }

    reporting?.let { c -> ReportDialog(ReportTarget.COMMENT, c.id, "this comment", onDone = { reporting = null }) }
}

@Composable
private fun CommentRow(
    c: Comment, isMine: Boolean, clip: ClipPlayer.State,
    onPlay: () -> Unit, onReply: () -> Unit, onDelete: () -> Unit, onReport: () -> Unit, onOpenUser: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val reply = c.parentId != null
    Row(Modifier.fillMaxWidth().padding(start = if (reply) 52.dp else 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
        Box(Modifier.clip(CircleShape).clickable { onOpenUser(c.authorId) }) { Avatar(c.profiles?.avatarUrl, c.handle, if (reply) 28.dp else 36.dp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("@${c.handle}", color = Rift.Starlight, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.clickable { onOpenUser(c.authorId) })
                Text(" · ${Formatters.ago(c.createdAt)}", color = Rift.Muted, fontSize = 12.sp)
            }
            ClipBubble(c.durationMs, c.waveform, clip, clip.id == c.id, onPlay, Modifier.padding(top = 4.dp))
            TextButton(onClick = onReply, contentPadding = PaddingValues(horizontal = 0.dp), modifier = Modifier.height(32.dp)) {
                Text("Reply", color = Rift.Haze, fontSize = 12.sp)
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Comment options", tint = Rift.Muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (isMine) DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; confirm = true })
                else DropdownMenuItem(text = { Text("Report") }, leadingIcon = { Icon(Icons.Rounded.Flag, null) }, onClick = { menu = false; onReport() })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete this comment?") },
        text = { Text(if (reply) "It will be removed for everyone." else "It and its replies will be removed for everyone.") },
        confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}
