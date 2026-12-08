package app.voicespace.ui.chat

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.ProfileSummary
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.chat.ChatRepository
import app.voicespace.ui.common.Avatar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NewChatUi(
    val query: String = "",
    val results: List<ProfileSummary> = emptyList(),
    val selected: List<ProfileSummary> = emptyList(),
    val title: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val openedId: String? = null,
)

@HiltViewModel
class NewChatViewModel @Inject constructor(private val chat: ChatRepository, private val auth: AuthRepository) : ViewModel() {
    private val _ui = MutableStateFlow(NewChatUi())
    val ui = _ui.asStateFlow()
    private var search: Job? = null

    fun onQuery(q: String) {
        _ui.update { it.copy(query = q) }
        search?.cancel()
        search = viewModelScope.launch {
            delay(250)
            safeCall { chat.searchPeople(q, auth.requireUserId()) }.onSuccess { r -> _ui.update { it.copy(results = r) } }
        }
    }

    fun toggle(p: ProfileSummary) = _ui.update { s ->
        when {
            s.selected.any { it.id == p.id } -> s.copy(selected = s.selected.filterNot { it.id == p.id })
            s.selected.size >= ChatRepository.GROUP_MAX - 1 -> s.copy(error = "Groups can have up to ${ChatRepository.GROUP_MAX} people, including you.")
            else -> s.copy(selected = s.selected + p, error = null)
        }
    }

    fun onTitle(t: String) = _ui.update { it.copy(title = t.take(60)) }

    fun start() {
        val s = _ui.value
        if (s.selected.isEmpty() || s.busy) return
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            safeCall { chat.start(s.selected.map { it.id }, s.title.takeIf { s.selected.size > 1 }) }
                .onSuccess { id -> _ui.update { it.copy(busy = false, openedId = id) } }
                .onFailure { e ->
                    val msg = e.userMessage().let { m -> if ("cannot message" in m) "You can't message this person." else m }
                    _ui.update { it.copy(busy = false, error = msg) }
                }
        }
    }

    fun consumed() = _ui.update { it.copy(openedId = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatScreen(onBack: () -> Unit, onOpened: (String) -> Unit, vm: NewChatViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ui.openedId?.let { id -> androidx.compose.runtime.LaunchedEffect(id) { vm.consumed(); onOpened(id) } }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = { Text("New chat") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = ui.query, onValueChange = vm::onQuery, singleLine = true,
                label = { Text("Search by @handle") }, modifier = Modifier.fillMaxWidth(),
            )
            if (ui.selected.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                    ui.selected.forEach { p ->
                        InputChip(selected = true, onClick = { vm.toggle(p) }, label = { Text("@${p.handle}") },
                            trailingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Remove", modifier = Modifier.size(16.dp)) })
                    }
                }
            }
            if (ui.selected.size > 1) OutlinedTextField(
                value = ui.title, onValueChange = vm::onTitle, singleLine = true,
                label = { Text("Group name (optional)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            Button(
                onClick = vm::start, enabled = ui.selected.isNotEmpty() && !ui.busy,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) { Text(if (ui.selected.size > 1) "Start group chat" else "Start chat") }
            Text(
                "People who follow you get your messages straight away. Everyone else gets a request first.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.weight(1f)) {
            items(ui.results, key = { it.id }) { p ->
                val checked = ui.selected.any { it.id == p.id }
                Row(
                    Modifier.fillMaxWidth().clickable { vm.toggle(p) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(p.avatarUrl, p.handle, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("@${p.handle}", modifier = Modifier.weight(1f))
                    Checkbox(checked = checked, onCheckedChange = { vm.toggle(p) })
                }
            }
        }
    }
}
