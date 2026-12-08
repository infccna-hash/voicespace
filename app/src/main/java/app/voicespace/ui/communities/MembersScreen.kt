package app.voicespace.ui.communities

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.MemberRole
import app.voicespace.data.MemberWithProfile
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.ui.common.Avatar
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.main.MembersRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MembersUi(
    val loading: Boolean = true,
    val members: List<MemberWithProfile> = emptyList(),
    val myRole: MemberRole? = null,
    val myId: String? = null,
    val error: String? = null,
)

@HiltViewModel
class MembersViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val auth: AuthRepository,
    private val repo: CommunityRepository,
) : ViewModel() {
    private val communityId = savedState.toRoute<MembersRoute>().communityId
    private val _ui = MutableStateFlow(MembersUi())
    val ui = _ui.asStateFlow()

    init { load() }

    fun load() = viewModelScope.launch {
        safeCall {
            val uid = auth.requireUserId()
            val members = repo.members(communityId)
            val me = members.firstOrNull { it.userId == uid && !it.banned }
            Triple(members, me?.let { MemberRole.from(it.role) }, uid)
        }.onSuccess { (members, role, uid) ->
            // Only moderators see banned members.
            val visible = if (role?.canModerate == true) members else members.filter { !it.banned }
            _ui.update { it.copy(loading = false, members = visible, myRole = role, myId = uid, error = null) }
        }.onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
    }

    fun setBanned(userId: String, banned: Boolean) = act { repo.setBanned(communityId, userId, banned) }
    fun setModerator(userId: String, mod: Boolean) = act { repo.setRole(communityId, userId, if (mod) "moderator" else "member") }

    private fun act(block: suspend () -> Unit) = viewModelScope.launch {
        safeCall { block() }
            .onSuccess { load() }
            .onFailure { e -> _ui.update { it.copy(error = e.userMessage()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembersScreen(onBack: () -> Unit, onOpenUser: (String) -> Unit, vm: MembersViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var confirmBan by remember { mutableStateOf<MemberWithProfile?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Members") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
        when {
            ui.loading -> LoadingBox()
            ui.members.isEmpty() -> MessageBox("No members", null)
            else -> LazyColumn {
                items(ui.members, key = { it.userId }) { m ->
                    val role = MemberRole.from(m.role)
                    val handle = m.profiles?.handle ?: "deleted"
                    ListItem(
                        headlineContent = { Text("@$handle") },
                        supportingContent = {
                            Text(
                                when {
                                    m.banned -> "Banned"
                                    role == MemberRole.OWNER -> "Owner"
                                    role == MemberRole.MODERATOR -> "Moderator"
                                    else -> "Member"
                                },
                                color = if (m.banned) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        leadingContent = { Avatar(m.profiles?.avatarUrl, handle, 40.dp) },
                        trailingContent = {
                            val canAct = m.userId != ui.myId && role != MemberRole.OWNER && when (ui.myRole) {
                                MemberRole.OWNER -> true
                                MemberRole.MODERATOR -> role == MemberRole.MEMBER
                                else -> false
                            }
                            if (canAct) MemberMenu(
                                member = m,
                                isOwner = ui.myRole == MemberRole.OWNER,
                                onBan = { confirmBan = m },
                                onUnban = { vm.setBanned(m.userId, false) },
                                onSetModerator = { vm.setModerator(m.userId, it) },
                            )
                        },
                        modifier = Modifier.clickable { onOpenUser(m.userId) },
                    )
                }
            }
        }
    }

    confirmBan?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmBan = null },
            title = { Text("Ban @${m.profiles?.handle}?") },
            text = { Text("They'll be removed from the community and won't be able to rejoin or see its posts.") },
            confirmButton = { TextButton(onClick = { vm.setBanned(m.userId, true); confirmBan = null }) { Text("Ban") } },
            dismissButton = { TextButton(onClick = { confirmBan = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MemberMenu(
    member: MemberWithProfile,
    isOwner: Boolean,
    onBan: () -> Unit,
    onUnban: () -> Unit,
    onSetModerator: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Moderation options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (member.banned) {
                DropdownMenuItem(text = { Text("Unban") }, onClick = { open = false; onUnban() })
            } else {
                if (isOwner) {
                    val isMod = MemberRole.from(member.role) == MemberRole.MODERATOR
                    DropdownMenuItem(
                        text = { Text(if (isMod) "Remove moderator" else "Make moderator") },
                        onClick = { open = false; onSetModerator(!isMod) },
                    )
                }
                DropdownMenuItem(text = { Text("Ban from community") }, onClick = { open = false; onBan() })
            }
        }
    }
}
