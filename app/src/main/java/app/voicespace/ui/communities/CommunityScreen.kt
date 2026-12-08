package app.voicespace.ui.communities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import app.voicespace.data.Category
import app.voicespace.data.Community
import app.voicespace.data.MemberRole
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.data.post.Feed
import app.voicespace.data.post.FeedSort
import app.voicespace.data.post.PostRepository
import app.voicespace.player.PlayerController
import app.voicespace.ui.feed.FeedActions
import app.voicespace.ui.feed.FeedList
import app.voicespace.ui.feed.FeedPager
import androidx.compose.runtime.LaunchedEffect
import app.voicespace.ui.common.CommunityIcon
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.common.formatMembers
import app.voicespace.ui.main.CommunityRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CommunityUi(
    val loading: Boolean = true,
    val community: Community? = null,
    val role: MemberRole? = null,   // null = not a member
    val banned: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class CommunityViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val auth: AuthRepository,
    private val repo: CommunityRepository,
    private val posts: PostRepository,
    val player: PlayerController,
) : ViewModel() {
    val communityId = savedState.toRoute<CommunityRoute>().communityId
    private val _ui = MutableStateFlow(CommunityUi())
    val ui = _ui.asStateFlow()
    val myId: String? get() = auth.currentUserId

    private var sort = FeedSort.NEW
    val feed = FeedPager(posts, viewModelScope) { Feed.Community(communityId, sort) }

    init { load(); feed.refresh() }

    fun setSort(newSort: FeedSort) {
        if (newSort == sort) return
        sort = newSort
        feed.refresh()
    }

    fun actions(onOpenUser: (String) -> Unit) = FeedActions(
        onRefresh = { load(); feed.refresh() },
        onLoadMore = feed::loadMore,
        onPlay = player::playOrToggle,
        onSeek = player::seekTo,
        onDelete = { post ->
            viewModelScope.launch {
                safeCall { posts.delete(post) }.onSuccess { player.forget(post.id); feed.remove(post.id) }
            }
        },
        onOpenAuthor = onOpenUser,
        onOpenCommunity = null, // already here
        onHide = { feed.remove(it.id) },
        onHideAuthor = feed::removeAuthor,
    )

    fun load() = viewModelScope.launch {
        safeCall {
            val uid = auth.requireUserId()
            repo.get(communityId) to repo.myMembership(communityId, uid)
        }.onSuccess { (c, m) ->
            _ui.update {
                it.copy(
                    loading = false, community = c, error = if (c == null) "This community no longer exists." else null,
                    role = m?.takeIf { row -> !row.banned }?.let { row -> MemberRole.from(row.role) },
                    banned = m?.banned == true,
                )
            }
        }.onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
    }

    fun toggleMembership() {
        val s = _ui.value
        if (s.busy || s.banned || s.role == MemberRole.OWNER) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            safeCall {
                val uid = auth.requireUserId()
                if (s.role == null) repo.join(communityId, uid) else repo.leave(communityId, uid)
            }.onFailure { e -> _ui.update { it.copy(error = e.userMessage()) } }
            _ui.update { it.copy(busy = false) }
            load()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityScreen(
    onBack: () -> Unit,
    onMembers: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onRecord: () -> Unit,
    onReports: (String) -> Unit = {},
    vm: CommunityViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val feedUi by vm.feed.ui.collectAsStateWithLifecycle()
    val player by vm.player.ui.collectAsStateWithLifecycle()
    var sort by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(sort) { vm.setSort(if (sort == 1) FeedSort.TOP else FeedSort.NEW) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {},
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                if (ui.community != null) {
                    if (ui.role?.canModerate == true) IconButton(onClick = { onReports(vm.communityId) }) {
                        Icon(Icons.Outlined.Shield, "Reports to review")
                    }
                    IconButton(onClick = { onMembers(vm.communityId) }) { Icon(Icons.Outlined.Groups, "Members") }
                }
            },
        )
        val c = ui.community
        when {
            ui.loading -> LoadingBox()
            c == null -> MessageBox("Community unavailable", ui.error, actionLabel = "Back", onAction = onBack)
            else -> {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CommunityIcon(c.iconUrl, c.name, 72.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.headlineSmall)
                            Text(
                                "${Category.from(c.category).label} · ${formatMembers(c.memberCount)}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    if (c.description.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(c.description, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        when {
                            ui.banned -> Text("You've been removed from this community.", color = MaterialTheme.colorScheme.error)
                            ui.role == null -> Button(onClick = vm::toggleMembership, enabled = !ui.busy) { Text("Join") }
                            ui.role == MemberRole.OWNER -> AssistChip({}, label = { Text("Owner") }, leadingIcon = { Icon(Icons.Outlined.Shield, null) })
                            else -> {
                                OutlinedButton(onClick = vm::toggleMembership, enabled = !ui.busy) { Text("Joined · Leave") }
                                if (ui.role == MemberRole.MODERATOR) {
                                    AssistChip({}, label = { Text("Moderator") }, leadingIcon = { Icon(Icons.Outlined.Shield, null) })
                                }
                            }
                        }
                    }
                    ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                }
                Spacer(Modifier.height(12.dp))
                SecondaryTabRow(selectedTabIndex = sort) {
                    listOf("New", "Top").forEachIndexed { i, label ->
                        Tab(selected = sort == i, onClick = { sort = i }, text = { Text(label) })
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    FeedList(
                        ui = feedUi,
                        player = player,
                        myId = vm.myId,
                        actions = vm.actions(onOpenUser),
                        empty = {
                            if (ui.role != null) {
                                MessageBox("No posts yet", "Be the first to say something here.", Icons.Outlined.Mic,
                                    actionLabel = "Record a post", onAction = onRecord)
                            } else {
                                MessageBox(
                                    if (sort == 1) "No top posts this month" else "No posts yet",
                                    "Join to post and hear what people are saying.",
                                    Icons.Outlined.Mic,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}
