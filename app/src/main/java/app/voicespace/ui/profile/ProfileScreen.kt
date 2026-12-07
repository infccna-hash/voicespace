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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import app.voicespace.data.post.Feed
import app.voicespace.data.post.PostRepository
import app.voicespace.data.social.FollowCounts
import app.voicespace.data.social.ReportTarget
import app.voicespace.data.social.SocialRepository
import app.voicespace.player.PlayerController
import app.voicespace.ui.feed.FeedActions
import app.voicespace.ui.feed.FeedList
import app.voicespace.ui.feed.FeedPager
import app.voicespace.ui.social.BlockDialog
import app.voicespace.ui.social.ReportDialog
import app.voicespace.ui.social.SafetyToasts
import app.voicespace.ui.social.SafetyViewModel
import kotlinx.coroutines.flow.update

data class ProfileUi(
    val loading: Boolean = true,
    val profile: Profile? = null,
    val communities: List<Community> = emptyList(),
    val isMe: Boolean = false,
    val counts: FollowCounts? = null,
    val following: Boolean = false,
    val blocked: Boolean = false,
    val followBusy: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val profiles: ProfileRepository,
    private val communities: CommunityRepository,
    private val social: SocialRepository,
    private val posts: PostRepository,
    val player: PlayerController,
) : ViewModel() {
    private val _ui = MutableStateFlow(ProfileUi())
    val ui = _ui.asStateFlow()
    val myId: String? get() = auth.currentUserId
    private var userId: String? = null
    val feed = FeedPager(posts, viewModelScope) { Feed.User(userId ?: auth.requireUserId()) }

    fun load(id: String?) {
        userId = id ?: auth.currentUserId
        feed.refresh()
        viewModelScope.launch {
            safeCall {
                val me = auth.requireUserId()
                val target = id ?: me
                val p = async { profiles.getProfile(target) }
                val c = async { communities.joinedCommunities(target) }
                val n = async { social.counts(target) }
                val f = async { if (target != me) social.isFollowing(me, target) else false }
                val b = async { if (target != me) social.isBlocked(me, target) else false }
                ProfileUi(
                    loading = false, profile = p.await(), communities = c.await(), isMe = target == me,
                    counts = n.await(), following = f.await(), blocked = b.await(),
                )
            }.onSuccess { _ui.value = it }
                .onFailure { e -> _ui.value = ProfileUi(loading = false, error = e.userMessage()) }
        }
    }

    fun toggleFollow() {
        val s = _ui.value
        val target = s.profile?.id ?: return
        val now = !s.following
        _ui.update {
            it.copy(following = now, followBusy = true,
                counts = it.counts?.let { c -> c.copy(followers = (c.followers + if (now) 1 else -1).coerceAtLeast(0)) })
        }
        viewModelScope.launch {
            safeCall {
                val me = auth.requireUserId()
                if (now) social.follow(me, target) else social.unfollow(me, target)
            }.onSuccess { _ui.update { it.copy(followBusy = false) } }
                .onFailure { _ui.update { s.copy(followBusy = false) } } // put it back as it was
        }
    }

    fun onBlocked() { _ui.update { it.copy(blocked = true, following = false) }; feed.refresh() }

    fun actions(onOpenCommunity: (String) -> Unit, onOpenUser: (String) -> Unit) = FeedActions(
        onRefresh = { load(userId.takeIf { it != myId }) },
        onLoadMore = feed::loadMore,
        onPlay = player::playOrToggle,
        onSeek = player::seekTo,
        onDelete = { post ->
            viewModelScope.launch { safeCall { posts.delete(post) }.onSuccess { player.forget(post.id); feed.remove(post.id) } }
        },
        onOpenAuthor = { if (it != userId) onOpenUser(it) },
        onOpenCommunity = onOpenCommunity,
        onHideAuthor = feed::removeAuthor,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    userId: String?,
    onOpenCommunity: (String) -> Unit,
    onEdit: () -> Unit,
    onSettings: () -> Unit,
    onBack: (() -> Unit)?,
    onOpenUser: (String) -> Unit = {},
    onMessage: ((String) -> Unit)? = null,
    vm: ProfileViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val feedUi by vm.feed.ui.collectAsStateWithLifecycle()
    val player by vm.player.ui.collectAsStateWithLifecycle()
    val safety: SafetyViewModel = hiltViewModel()
    SafetyToasts(safety)
    var menu by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }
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
                else if (ui.profile != null) androidx.compose.foundation.layout.Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Report @${ui.profile?.handle}") }, leadingIcon = { Icon(Icons.Outlined.Flag, null) },
                            onClick = { menu = false; reporting = true })
                        if (ui.blocked) DropdownMenuItem(text = { Text("Unblock") }, leadingIcon = { Icon(Icons.Outlined.Block, null) },
                            onClick = { menu = false; ui.profile?.let { p -> safety.unblock(p.id) { vm.load(p.id) } } })
                        else DropdownMenuItem(text = { Text("Block") }, leadingIcon = { Icon(Icons.Outlined.Block, null) },
                            onClick = { menu = false; blocking = true })
                    }
                }
            },
        )
        val p = ui.profile
        when {
            ui.loading -> LoadingBox()
            ui.error != null -> MessageBox("Couldn't load profile", ui.error, actionLabel = "Retry", onAction = { vm.load(userId) })
            p == null -> MessageBox("Profile unavailable", "This account may have been deleted.", Icons.Outlined.PersonOff)
            else -> FeedList(
                ui = feedUi,
                player = player,
                myId = vm.myId,
                actions = vm.actions(onOpenCommunity, onOpenUser),
                empty = {
                    Text(
                        if (ui.blocked) "You've blocked this person." else if (ui.isMe) "You haven't posted yet. Your voice posts will show here." else "No voice posts yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                },
                header = {
                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Avatar(p.avatarUrl, p.handle, 96.dp)
                            Spacer(Modifier.height(12.dp))
                            Text("@${p.handle}", style = MaterialTheme.typography.headlineSmall)
                            ui.counts?.let { c ->
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                    Stat(c.posts, if (c.posts == 1L) "post" else "posts")
                                    Stat(c.followers, if (c.followers == 1L) "follower" else "followers")
                                    Stat(c.following, "following")
                                }
                            }
                            if (!p.bio.isNullOrBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(p.bio, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (ui.isMe) OutlinedButton(onClick = onEdit) {
                                    Icon(Icons.Outlined.Edit, null)
                                    Spacer(Modifier.padding(3.dp))
                                    Text("Edit profile")
                                } else if (!ui.blocked) {
                                    if (ui.following) OutlinedButton(onClick = vm::toggleFollow, enabled = !ui.followBusy) { Text("Following") }
                                    else Button(onClick = vm::toggleFollow, enabled = !ui.followBusy) { Text("Follow") }
                                    if (onMessage != null) OutlinedButton(onClick = { onMessage(p.id) }) { Text("Message") }
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                    if (ui.communities.isNotEmpty()) {
                        item {
                            Text("Communities", style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                        }
                        items(ui.communities, key = { "c-" + it.id }) { c ->
                            Column(Modifier.padding(horizontal = 8.dp)) { CommunityRow(c) { onOpenCommunity(c.id) } }
                        }
                    }
                    item {
                        Text("Voice posts", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp))
                    }
                },
            )
        }
    }

    if (reporting) ui.profile?.let { ReportDialog(ReportTarget.USER, it.id, "@${it.handle}", onDone = { reporting = false }, vm = safety) }
    if (blocking) ui.profile?.let { pr ->
        BlockDialog(pr.id, pr.handle, vm = safety, onDone = { done -> blocking = false; if (done) vm.onBlocked() })
    }
}

@Composable
private fun Stat(n: Long, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(app.voicespace.domain.Formatters.count(n.toInt()), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
