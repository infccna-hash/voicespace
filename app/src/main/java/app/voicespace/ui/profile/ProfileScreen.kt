package app.voicespace.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Community
import app.voicespace.data.Profile
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.data.profile.ProfileRepository
import app.voicespace.ui.common.Avatar
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.communities.CommunityRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileUi(
    val loading: Boolean = true,
    val profile: Profile? = null,
    val communities: List<Community> = emptyList(),
    val isMe: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val profiles: ProfileRepository,
    private val communities: CommunityRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(ProfileUi())
    val ui = _ui.asStateFlow()

    fun load(userId: String?) = viewModelScope.launch {
        safeCall {
            val me = auth.requireUserId()
            val id = userId ?: me
            val p = async { profiles.getProfile(id) }
            val c = async { communities.joinedCommunities(id) }
            ProfileUi(loading = false, profile = p.await(), communities = c.await(), isMe = id == me)
        }.onSuccess { _ui.value = it }
            .onFailure { e -> _ui.value = ProfileUi(loading = false, error = e.userMessage()) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    userId: String?,
    onOpenCommunity: (String) -> Unit,
    onEdit: () -> Unit,
    onSettings: () -> Unit,
    onBack: (() -> Unit)?,
    vm: ProfileViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // Reload on every visit so edits show up when returning from Edit profile.
    LaunchedEffect(userId) { vm.load(userId) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {},
            navigationIcon = {
                if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            },
            actions = {
                if (ui.isMe) IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
            },
        )
        val p = ui.profile
        when {
            ui.loading -> LoadingBox()
            ui.error != null -> MessageBox("Couldn't load profile", ui.error, actionLabel = "Retry", onAction = { vm.load(userId) })
            p == null -> MessageBox("Profile unavailable", "This account may have been deleted.", Icons.Outlined.PersonOff)
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(p.avatarUrl, p.handle, 96.dp)
                        Spacer(Modifier.height(12.dp))
                        Text("@${p.handle}", style = MaterialTheme.typography.headlineSmall)
                        if (!p.bio.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(p.bio, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (ui.isMe) {
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onEdit) {
                                    Icon(Icons.Outlined.Edit, null)
                                    Spacer(Modifier.padding(3.dp))
                                    Text("Edit profile")
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
                item {
                    Text(
                        "Communities",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
                if (ui.communities.isEmpty()) {
                    item {
                        Text(
                            "Not in any communities yet.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                }
                items(ui.communities, key = { it.id }) { c ->
                    Column(Modifier.padding(horizontal = 8.dp)) { CommunityRow(c) { onOpenCommunity(c.id) } }
                }
                item {
                    Text(
                        "Posts",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp),
                    )
                    Text(
                        "No voice posts yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
        }
    }
}
