package app.voicespace.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.chat.ChatRepository
import app.voicespace.data.chat.ConversationSummary
import app.voicespace.domain.Formatters
import app.voicespace.ui.common.Avatar
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.theme.Rift
import app.voicespace.ui.theme.Unbounded
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatsUi(
    val loading: Boolean = true,
    val conversations: List<ConversationSummary> = emptyList(),
    val error: String? = null,
) {
    val requests get() = conversations.filter { !it.accepted }
    val chats get() = conversations.filter { it.accepted }
    val unread get() = chats.sumOf { it.unread } + requests.size
}

@HiltViewModel
class ChatsViewModel @Inject constructor(
    private val chat: ChatRepository,
    private val auth: AuthRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(ChatsUi())
    val ui = _ui.asStateFlow()
    val myId get() = auth.currentUserId

    init {
        refresh()
        // A new message anywhere moves its chat to the top.
        viewModelScope.launch { safeCall { chat.incoming(null).collect { refresh() } } }
    }

    /** Opens (or creates) a 1:1 with [userId]; null if not allowed (e.g. blocked). */
    suspend fun startWith(userId: String): String? = safeCall { chat.start(listOf(userId)) }
        .onFailure { e -> _ui.update { it.copy(error = e.userMessage()) } }.getOrNull()

    fun refresh() = viewModelScope.launch {
        safeCall { chat.conversations() }
            .onSuccess { list -> _ui.update { it.copy(loading = false, conversations = list, error = null) } }
            .onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsScreen(onOpen: (String) -> Unit, onNew: () -> Unit, vm: ChatsViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // Coming back from a conversation: unread counts changed.
    LaunchedEffect(Unit) { vm.refresh() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(title = { Text("Chats", fontFamily = Unbounded, fontWeight = FontWeight.SemiBold) })
            when {
                ui.loading -> LoadingBox()
                ui.error != null && ui.conversations.isEmpty() ->
                    MessageBox("Couldn't load chats", ui.error, actionLabel = "Retry", onAction = { vm.refresh() })
                ui.conversations.isEmpty() -> MessageBox(
                    "No chats yet",
                    "Send someone a voice message. People who follow you get it straight away; others see it as a request.",
                    Icons.AutoMirrored.Outlined.Chat, actionLabel = "New chat", onAction = onNew,
                )
                else -> PullToRefreshBox(isRefreshing = false, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        if (ui.requests.isNotEmpty()) {
                            item { Section("Message requests · ${ui.requests.size}") }
                            items(ui.requests, key = { "r" + it.id }) { c -> ConversationRow(c, vm.myId) { onOpen(c.id) } }
                            item { Section("Chats") }
                        }
                        items(ui.chats, key = { it.id }) { c -> ConversationRow(c, vm.myId) { onOpen(c.id) } }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = onNew, containerColor = Rift.Violet,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Filled.Add, "New chat") }
    }
}

@Composable
private fun Section(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, color = Rift.Cyan,
    modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
)

@Composable
private fun ConversationRow(c: ConversationSummary, myId: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (c.isGroup || c.members.size > 1) {
            Box(Modifier.size(48.dp).background(Rift.NebulaHigh, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Groups, null, tint = Rift.Cyan)
            }
        } else {
            val other = c.members.firstOrNull()
            Avatar(other?.avatarUrl, other?.handle, 48.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                c.name, fontWeight = if (c.unread > 0 || !c.accepted) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val last = when {
                !c.accepted -> "Wants to send you voice messages"
                c.lastAt == null -> "No messages yet"
                c.lastSender == myId -> "You: 🎙 voice message · ${Formatters.duration(c.lastDuration ?: 0)}"
                else -> "🎙 Voice message · ${Formatters.duration(c.lastDuration ?: 0)}"
            }
            Text(last, color = Rift.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            (c.lastAt ?: c.createdAt)?.let { Text(Formatters.ago(it), color = Rift.Muted, fontSize = 12.sp) }
            if (c.unread > 0) {
                Box(
                    Modifier.padding(top = 4.dp).size(22.dp).background(Rift.Cyan, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(if (c.unread > 99) "99+" else "${c.unread}", color = Rift.Void, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
