package app.voicespace.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.post.PostRepository
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Switch
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUi(
    val email: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val personalised: Boolean = true,
    val message: String? = null,
    val blocked: List<app.voicespace.data.ProfileSummary> = emptyList(),
    val muted: List<app.voicespace.data.Community> = emptyList(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val posts: PostRepository,
    private val social: app.voicespace.data.social.SocialRepository,
    private val communities: app.voicespace.data.community.CommunityRepository,
    private val export: app.voicespace.data.social.DataExport,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    supabase: SupabaseClient,
) : ViewModel() {
    private val _ui = MutableStateFlow(SettingsUi(email = supabase.auth.currentUserOrNull()?.email))
    val ui = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            safeCall { posts.personalised(auth.requireUserId()) }.onSuccess { on -> _ui.update { it.copy(personalised = on) } }
        }
        loadSafety()
    }

    private fun loadSafety() = viewModelScope.launch {
        safeCall {
            val me = auth.requireUserId()
            val blocked = social.blockedUsers(me)
            val muted = social.mutedCommunities(me).mapNotNull { id -> runCatching { communities.get(id) }.getOrNull() }
            blocked to muted
        }.onSuccess { (b, m) -> _ui.update { it.copy(blocked = b, muted = m) } }
    }

    /** Writes the "Download my data" JSON to the file the person picked. */
    fun exportTo(uri: android.net.Uri) {
        _ui.update { it.copy(busy = true, error = null, message = null) }
        viewModelScope.launch {
            safeCall {
                val json = export.build(auth.requireUserId(), _ui.value.email)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } ?: error("Couldn't write the file")
                }
            }.onSuccess { _ui.update { it.copy(busy = false, message = "Your data was saved.") } }
                .onFailure { e -> _ui.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }

    fun unblock(userId: String) {
        _ui.update { s -> s.copy(blocked = s.blocked.filterNot { it.id == userId }) }
        viewModelScope.launch { safeCall { social.unblock(auth.requireUserId(), userId) }.onFailure { loadSafety() } }
    }

    fun unmute(communityId: String) {
        _ui.update { s -> s.copy(muted = s.muted.filterNot { it.id == communityId }) }
        viewModelScope.launch { safeCall { social.setCommunityMuted(auth.requireUserId(), communityId, false) }.onFailure { loadSafety() } }
    }

    fun setPersonalised(on: Boolean) {
        _ui.update { it.copy(personalised = on, error = null) }
        viewModelScope.launch {
            safeCall { posts.setPersonalised(auth.requireUserId(), on) }
                .onFailure { e -> _ui.update { it.copy(personalised = !on, error = e.userMessage()) } }
        }
    }

    fun resetRecommendations() {
        _ui.update { it.copy(busy = true, error = null, message = null) }
        viewModelScope.launch {
            safeCall { posts.resetRecommendations() }
                .onSuccess { _ui.update { it.copy(busy = false, message = "Done. Your For You feed starts fresh.") } }
                .onFailure { e -> _ui.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }

    // On success the session flow returns the app to the welcome screen.
    fun signOut() = run { auth.signOut() }
    fun deleteAccount() = run { auth.deleteAccount() }

    private fun run(block: suspend () -> Unit) {
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            safeCall { block() }.onFailure { e -> _ui.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenLegal: (String) -> Unit = {}, vm: SettingsViewModel = hiltViewModel()) {
    val saveExport = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) vm.exportTo(uri) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionTitle("Account")
            ListItem(
                headlineContent = { Text("Email") },
                supportingContent = { Text(ui.email ?: "—") },
                leadingContent = { Icon(Icons.Outlined.Email, null) },
            )
            ListItem(
                headlineContent = { Text("Sign out") },
                leadingContent = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
                modifier = Modifier.clickable(enabled = !ui.busy, onClick = vm::signOut),
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Your For You feed")
            Text(
                "For You learns from what you listen to in VoiceSpace: what you finish, skip or replay, and how " +
                    "those posts sound. Nothing outside the app is used.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            ListItem(
                headlineContent = { Text("Personalise from my listening") },
                supportingContent = {
                    Text(if (ui.personalised) "On" else "Off: you get fresh, popular posts. Listening still stops repeats.")
                },
                leadingContent = { Icon(Icons.Outlined.AutoAwesome, null) },
                trailingContent = { Switch(checked = ui.personalised, onCheckedChange = vm::setPersonalised) },
            )
            ListItem(
                headlineContent = { Text("Reset my recommendations") },
                supportingContent = { Text("Forget my listening history and start fresh.") },
                leadingContent = { Icon(Icons.Outlined.RestartAlt, null) },
                modifier = Modifier.clickable(enabled = !ui.busy) { confirmReset = true },
            )
            ui.message?.let { Text(it, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Privacy & safety")
            ListItem(
                headlineContent = { Text("Blocked accounts") },
                supportingContent = { Text(if (ui.blocked.isEmpty()) "Nobody. Block someone from their profile or a post's ⋮ menu." else "${ui.blocked.size} blocked") },
                leadingContent = { Icon(Icons.Outlined.Block, null) },
            )
            ui.blocked.forEach { b ->
                ListItem(
                    headlineContent = { Text("@${b.handle ?: "deleted account"}") },
                    leadingContent = { app.voicespace.ui.common.Avatar(b.avatarUrl, b.handle, 32.dp) },
                    trailingContent = { TextButton(onClick = { vm.unblock(b.id) }) { Text("Unblock") } },
                    modifier = Modifier.padding(start = 24.dp),
                )
            }
            ListItem(
                headlineContent = { Text("Muted communities") },
                supportingContent = { Text(if (ui.muted.isEmpty()) "None. Muted communities don't appear in For You." else "Hidden from For You") },
                leadingContent = { Icon(Icons.AutoMirrored.Outlined.VolumeOff, null) },
            )
            ui.muted.forEach { c ->
                ListItem(
                    headlineContent = { Text(c.name) },
                    leadingContent = { app.voicespace.ui.common.CommunityIcon(c.iconUrl, c.name, 32.dp) },
                    trailingContent = { TextButton(onClick = { vm.unmute(c.id) }) { Text("Unmute") } },
                    modifier = Modifier.padding(start = 24.dp),
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Your data & legal")
            ListItem(
                headlineContent = { Text("Download my data") },
                supportingContent = { Text("Your profile, posts, comments, messages, listening history and more, as one file.") },
                leadingContent = { Icon(Icons.Outlined.Download, null) },
                modifier = Modifier.clickable(enabled = !ui.busy) { saveExport.launch("voicespace-my-data.json") },
            )
            app.voicespace.ui.legal.LegalDoc.entries.forEach { d ->
                ListItem(
                    headlineContent = { Text(d.title) },
                    leadingContent = { Icon(Icons.Outlined.Description, null) },
                    modifier = Modifier.clickable { onOpenLegal(d.key) },
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ListItem(
                headlineContent = { Text("Delete account") },
                supportingContent = { Text("Permanently delete your profile, voice posts, comments and messages.") },
                leadingContent = { Icon(Icons.Outlined.DeleteForever, null) },
                colors = ListItemDefaults.colors(
                    headlineColor = MaterialTheme.colorScheme.error,
                    leadingIconColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.clickable(enabled = !ui.busy) { confirmDelete = true },
            )
            if (ui.busy) CircularProgressIndicator(Modifier.padding(24.dp))
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset your recommendations?") },
            text = { Text("Your listening history is deleted. For You will start learning from scratch, and posts you've heard can show up again.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetRecommendations() }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete your account?") },
            text = {
                Text(
                    "This permanently deletes your profile, all your recordings, comments, reactions and messages. " +
                        "It can't be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteAccount() }) {
                    Text("Delete forever", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
)
