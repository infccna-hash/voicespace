package app.voicespace.ui.chat

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.audio.AudioMath
import app.voicespace.audio.VoiceRecorder
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.chat.ChatRepository
import app.voicespace.data.chat.ConversationMember
import app.voicespace.data.chat.Message
import app.voicespace.data.social.ReportTarget
import app.voicespace.domain.Formatters
import app.voicespace.player.PlayerController
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.social.BlockDialog
import app.voicespace.ui.social.ClipBubble
import app.voicespace.ui.social.ClipPlayer
import app.voicespace.ui.social.ComposerPhase
import app.voicespace.ui.social.ReportDialog
import app.voicespace.ui.social.SafetyToasts
import app.voicespace.ui.social.SafetyViewModel
import app.voicespace.ui.social.VoiceClips
import app.voicespace.ui.social.VoiceComposer
import app.voicespace.ui.social.rememberWithMic
import app.voicespace.ui.theme.Rift
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConversationUi(
    val id: String? = null,
    val loading: Boolean = true,
    val members: List<ConversationMember> = emptyList(),
    /** Newest first. */
    val messages: List<Message> = emptyList(),
    val endReached: Boolean = false,
    val composer: ComposerPhase = ComposerPhase.IDLE,
    val elapsedMs: Long = 0,
    val level: Float = 0f,
    val error: String? = null,
    val left: Boolean = false,
)

@HiltViewModel
class ConversationViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val chat: ChatRepository,
    private val auth: AuthRepository,
    private val recorder: VoiceRecorder,
    player: PlayerController,
) : ViewModel() {
    private val _ui = MutableStateFlow(ConversationUi())
    val ui = _ui.asStateFlow()
    val myId: String? get() = auth.currentUserId
    val clips = ClipPlayer(context, viewModelScope, onStart = { player.pause() }).apply {
        onFinished = { id -> markPlayed(id) }
    }
    private var live: Job? = null

    val me get() = _ui.value.members.firstOrNull { it.userId == myId }
    val others get() = _ui.value.members.filter { it.userId != myId }
    val isRequest get() = me?.accepted == false

    init {
        viewModelScope.launch { recorder.live.collect { l -> _ui.update { it.copy(elapsedMs = l.elapsedMs, level = l.level) } } }
    }

    fun load(id: String) {
        if (_ui.value.id == id) return
        _ui.value = ConversationUi(id = id)
        viewModelScope.launch {
            safeCall { chat.members(id) to chat.messages(id) }
                .onSuccess { (m, msgs) ->
                    _ui.update { it.copy(loading = false, members = m, messages = msgs, endReached = msgs.size < 50) }
                    if (!isRequest) markRead()
                }
                .onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
        }
        live?.cancel()
        live = viewModelScope.launch {
            safeCall {
                chat.incoming(id).collect { m ->
                    _ui.update { s -> if (s.messages.any { it.id == m.id }) s else s.copy(messages = listOf(m) + s.messages) }
                    if (!isRequest) markRead()
                }
            }
        }
    }

    fun loadOlder() {
        val s = _ui.value
        val id = s.id ?: return
        if (s.endReached || s.loading) return
        val oldest = s.messages.lastOrNull()?.createdAt ?: return
        viewModelScope.launch {
            safeCall { chat.messages(id, before = oldest) }.onSuccess { older ->
                _ui.update { it.copy(messages = it.messages + older.filter { o -> it.messages.none { m -> m.id == o.id } }, endReached = older.size < 50) }
            }
        }
    }

    private fun markRead() {
        val id = _ui.value.id ?: return
        viewModelScope.launch { safeCall { chat.markRead(auth.requireUserId(), id) } }
    }

    private fun markPlayed(messageId: String) {
        val m = _ui.value.messages.firstOrNull { it.id == messageId } ?: return
        if (m.senderId == myId) return
        viewModelScope.launch { safeCall { chat.markPlayed(messageId) } }
    }

    fun accept() {
        val id = _ui.value.id ?: return
        viewModelScope.launch {
            safeCall { chat.accept(auth.requireUserId(), id) }
                .onSuccess { _ui.update { s -> s.copy(members = s.members.map { if (it.userId == myId) it.copy(accepted = true) else it }) } }
                .onFailure { e -> _ui.update { it.copy(error = e.userMessage()) } }
        }
    }

    fun leave() {
        val id = _ui.value.id ?: return
        viewModelScope.launch {
            safeCall { chat.leave(auth.requireUserId(), id) }
                .onSuccess { _ui.update { it.copy(left = true) } }
                .onFailure { e -> _ui.update { it.copy(error = e.userMessage()) } }
        }
    }

    fun play(m: Message) = clips.toggle(m.id) { chat.audioUrl(m.audioPath) }

    fun startRecording() {
        if (_ui.value.composer != ComposerPhase.IDLE) return
        clips.stop()
        _ui.update { it.copy(composer = ComposerPhase.RECORDING, error = null) }
        viewModelScope.launch {
            safeCall { recorder.record(ChatRepository.MAX_MS) }
                .onSuccess { pcm -> if (_ui.value.composer != ComposerPhase.IDLE) send(pcm) }
                .onFailure { e -> _ui.update { it.copy(composer = ComposerPhase.IDLE, error = e.userMessage()) } }
        }
    }

    fun cancelRecording() { _ui.update { it.copy(composer = ComposerPhase.IDLE) }; recorder.stop() }

    fun finishRecording() {
        if (_ui.value.composer != ComposerPhase.RECORDING) return
        _ui.update { it.copy(composer = ComposerPhase.SENDING) }
        recorder.stop()
    }

    private suspend fun send(pcm: ShortArray) {
        val id = _ui.value.id ?: return
        _ui.update { it.copy(composer = ComposerPhase.SENDING) }
        if (AudioMath.samplesToMs(pcm.size) < 700) {
            _ui.update { it.copy(composer = ComposerPhase.IDLE, error = "That was too short.") }
            return
        }
        safeCall {
            val clip = VoiceClips.make(context, pcm)
            chat.send(auth.requireUserId(), id, clip.bytes, clip.durationMs, clip.waveform)
        }.onSuccess { m ->
            _ui.update { s -> s.copy(composer = ComposerPhase.IDLE, messages = if (s.messages.any { it.id == m.id }) s.messages else listOf(m) + s.messages) }
        }.onFailure { e -> _ui.update { it.copy(composer = ComposerPhase.IDLE, error = "Couldn't send: ${e.userMessage()}") } }
    }

    fun delete(m: Message) {
        _ui.update { s -> s.copy(messages = s.messages.filterNot { it.id == m.id }) }
        viewModelScope.launch { safeCall { chat.deleteMessage(m) } }
    }

    override fun onCleared() { recorder.stop(); clips.release() }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationScreen(
    conversationId: String,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    vm: ConversationViewModel = hiltViewModel(),
) {
    LaunchedEffect(conversationId) { vm.load(conversationId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val clip by vm.clips.state.collectAsStateWithLifecycle()
    val safety: SafetyViewModel = hiltViewModel()
    SafetyToasts(safety)
    var menu by remember { mutableStateOf(false) }
    var reportUser by remember { mutableStateOf<String?>(null) }
    var reportMessage by remember { mutableStateOf<String?>(null) }
    var blockUser by remember { mutableStateOf<ConversationMember?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Message?>(null) }
    val record = rememberWithMic { vm.startRecording() }
    LaunchedEffect(ui.left) { if (ui.left) onBack() }
    LaunchedEffect(ui.elapsedMs) {
        if (ui.composer == ComposerPhase.RECORDING && ui.elapsedMs >= ChatRepository.MAX_MS - 100) vm.finishRecording()
    }
    val others = vm.others
    val group = others.size > 1
    val title = when {
        others.isEmpty() -> "Chat"
        group -> others.take(3).joinToString(", ") { "@${it.profiles?.handle ?: "someone"}" } + if (others.size > 3) " +${others.size - 3}" else ""
        else -> "@${others[0].profiles?.handle ?: "someone"}"
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = {
                Text(
                    title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.combinedClickable(onClick = { if (!group) others.firstOrNull()?.let { onOpenUser(it.userId) } }),
                )
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Chat options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        others.forEach { o ->
                            if (group) DropdownMenuItem(text = { Text("View @${o.profiles?.handle}") }, onClick = { menu = false; onOpenUser(o.userId) })
                        }
                        if (!group) others.firstOrNull()?.let { o ->
                            DropdownMenuItem(text = { Text("Report @${o.profiles?.handle}") }, onClick = { menu = false; reportUser = o.userId })
                            DropdownMenuItem(text = { Text("Block @${o.profiles?.handle}") }, onClick = { menu = false; blockUser = o })
                        }
                        DropdownMenuItem(text = { Text(if (group) "Leave group" else "Delete chat") }, onClick = { menu = false; confirmLeave = true })
                    }
                }
            },
        )
        when {
            ui.loading -> LoadingBox()
            else -> {
                val list = rememberLazyListState()
                LaunchedEffect(list.firstVisibleItemIndex, ui.messages.size) {
                    if (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 >= ui.messages.size - 5) vm.loadOlder()
                }
                LazyColumn(
                    state = list, reverseLayout = true, modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (ui.messages.isEmpty()) item {
                        Text(
                            "Say hello with your voice. Tap the mic below.",
                            color = Rift.Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp),
                        )
                    }
                    items(ui.messages, key = { it.id }) { m ->
                        val mine = m.senderId == vm.myId
                        val sender = ui.members.firstOrNull { it.userId == m.senderId }?.profiles?.handle
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                            if (group && !mine) Text("@${sender ?: "someone"}", color = Rift.Haze, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, bottom = 2.dp))
                            Box(
                                Modifier.widthIn(max = 300.dp)
                                    .background(
                                        if (mine) Rift.Violet.copy(alpha = 0.35f) else Rift.Nebula,
                                        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (mine) 20.dp else 6.dp, bottomEnd = if (mine) 6.dp else 20.dp),
                                    )
                                    .combinedClickable(onClick = { vm.play(m) }, onLongClick = { if (mine) deleting = m else reportMessage = m.id })
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                ClipBubble(m.durationMs, m.waveform, clip, clip.id == m.id, onToggle = { vm.play(m) }, tint = if (mine) Rift.Starlight else Rift.Cyan)
                            }
                            val played = m.playedBy.keys.any { it != vm.myId }
                            Text(
                                Formatters.ago(m.createdAt) + if (mine) (if (played) " · Played" else " · Sent") else "",
                                color = Rift.Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                if (vm.isRequest) {
                    // A message request: nothing is marked read or played until you accept.
                    Column(Modifier.fillMaxWidth().background(Rift.Deep).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "$title wants to send you voice messages. They won't know you've listened until you accept.",
                            textAlign = TextAlign.Center, color = Rift.Haze,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                            OutlinedButton(onClick = { confirmLeave = true }) { Text("Decline") }
                            if (!group) others.firstOrNull()?.let { o -> OutlinedButton(onClick = { blockUser = o }) { Text("Block") } }
                            Button(onClick = vm::accept) { Text("Accept") }
                        }
                    }
                } else {
                    VoiceComposer(
                        phase = ui.composer, elapsedMs = ui.elapsedMs, level = ui.level, maxMs = ChatRepository.MAX_MS,
                        idleLabel = "Record a voice message", onRecord = record,
                        onCancel = vm::cancelRecording, onSend = vm::finishRecording,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }

    reportUser?.let { id -> ReportDialog(ReportTarget.USER, id, "this person", onDone = { reportUser = null }, vm = safety) }
    reportMessage?.let { id -> ReportDialog(ReportTarget.MESSAGE, id, "this message", onDone = { reportMessage = null }, vm = safety) }
    blockUser?.let { o ->
        BlockDialog(o.userId, o.profiles?.handle, vm = safety, onDone = { done -> blockUser = null; if (done) vm.leave() })
    }
    deleting?.let { m ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this message?") },
            text = { Text("It's removed for everyone in the chat.") },
            confirmButton = { TextButton(onClick = { deleting = null; vm.delete(m) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(if (vm.isRequest) "Decline this request?" else if (group) "Leave this group?" else "Delete this chat?") },
        text = { Text(if (group) "You'll stop getting its messages." else "It's removed from your chats. If they message you again, it starts a new chat.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; vm.leave() }) { Text(if (vm.isRequest) "Decline" else if (group) "Leave" else "Delete") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
    )
}
