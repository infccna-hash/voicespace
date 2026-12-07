package app.voicespace.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.data.Community
import app.voicespace.data.Post
import app.voicespace.data.post.Feed
import app.voicespace.data.post.PostRepository
import app.voicespace.player.PlayerController
import app.voicespace.ui.feed.FeedActions
import app.voicespace.ui.feed.ReelEmpty
import app.voicespace.ui.feed.ReelFeed
import app.voicespace.ui.feed.FeedPager
import androidx.compose.runtime.LaunchedEffect
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.ui.common.MessageBox
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val communities: CommunityRepository,
    private val posts: PostRepository,
    val player: PlayerController,
) : ViewModel() {
    private val _joined = MutableStateFlow<List<Community>>(emptyList())
    val joined = _joined.asStateFlow()
    val myId: String? get() = auth.currentUserId

    val forYou = FeedPager(posts, viewModelScope) { Feed.ForYou }
    val following = FeedPager(posts, viewModelScope) { Feed.Following }
    val communityFeed = FeedPager(posts, viewModelScope) { Feed.MyCommunities() }

    fun refresh() {
        viewModelScope.launch {
            safeCall { communities.joinedCommunities(auth.requireUserId()) }.onSuccess { _joined.value = it }
        }
        forYou.refresh()
        following.refresh()
        communityFeed.refresh()
    }

    fun delete(post: Post) = viewModelScope.launch {
        safeCall { posts.delete(post) }.onSuccess {
            player.forget(post.id)
            forYou.remove(post.id)
            following.remove(post.id)
            communityFeed.remove(post.id)
        }
    }

    fun actions(pager: FeedPager, onOpenCommunity: (String) -> Unit, onOpenUser: (String) -> Unit) = FeedActions(
        onRefresh = { if (pager === communityFeed) refresh() else pager.refresh() },
        onLoadMore = pager::loadMore,
        onPlay = player::playOrToggle,
        onSeek = player::seekTo,
        onDelete = { delete(it) },
        onOpenAuthor = onOpenUser,
        onOpenCommunity = onOpenCommunity,
        onQueueEnd = if (pager === forYou) ({ forYou.retryEnd(); forYou.loadMore() }) else pager::loadMore,
        onHide = { post -> listOf(forYou, following, communityFeed).forEach { it.remove(post.id) } },
        onHideAuthor = { id -> listOf(forYou, following, communityFeed).forEach { it.removeAuthor(id) } },
    )
}

private val homeTabs = listOf("For You", "Following", "Communities")

@Composable
fun HomeScreen(
    onOpenCommunity: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onDiscover: () -> Unit,
    onDrive: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val joined by vm.joined.collectAsStateWithLifecycle()
    val player by vm.player.ui.collectAsStateWithLifecycle()
    val forYouUi by vm.forYou.ui.collectAsStateWithLifecycle()
    val followingUi by vm.following.ui.collectAsStateWithLifecycle()
    val communityUi by vm.communityFeed.ui.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }

    // Full-screen feeds under see-through tabs.
    Box(Modifier.fillMaxSize()) {
        when (tab) {
            // The personalised For You feed comes in phase 5.
            0 -> ReelFeed(
                ui = forYouUi,
                player = vm.player,
                playerUi = player,
                myId = vm.myId,
                actions = vm.actions(vm.forYou, onOpenCommunity, onOpenUser),
                queueKey = "for_you",
                empty = {
                    ReelEmpty(
                        "You're all caught up",
                        "You've heard everything new for you. Check back soon, or explore more communities.",
                        actionLabel = "Discover communities",
                        onAction = onDiscover,
                    )
                },
            )
            1 -> ReelFeed(
                ui = followingUi,
                player = vm.player,
                playerUi = player,
                myId = vm.myId,
                actions = vm.actions(vm.following, onOpenCommunity, onOpenUser),
                queueKey = "following",
                empty = {
                    ReelEmpty(
                        "Nothing from people you follow yet",
                        "Follow people whose voices you like and their posts will show up here.",
                    )
                },
            )
            else -> ReelFeed(
                ui = communityUi,
                player = vm.player,
                playerUi = player,
                myId = vm.myId,
                actions = vm.actions(vm.communityFeed, onOpenCommunity, onOpenUser),
                queueKey = "communities",
                empty = {
                    ReelEmpty(
                        "No posts yet",
                        "Posts from your communities will appear here. Be the first: tap Record.",
                        actionLabel = "Discover more communities",
                        onAction = onDiscover,
                    )
                },
            )
        }
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)))
                .padding(start = 40.dp, end = 44.dp, top = 6.dp, bottom = 14.dp), // room for the Drive button
            horizontalArrangement = Arrangement.Center,
        ) {
            homeTabs.forEachIndexed { i, title ->
                val selected = tab == i
                Text(
                    title,
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.6f),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 15.sp,
                    modifier = Modifier.clickable { tab = i }.padding(horizontal = 8.dp, vertical = 8.dp)
                        .semantics { this.selected = selected; role = Role.Tab }
                        .drawBehind {
                            if (selected) drawLine(
                                app.voicespace.ui.theme.Rift.Cyan,
                                androidx.compose.ui.geometry.Offset(0f, size.height + 4.dp.toPx()),
                                androidx.compose.ui.geometry.Offset(size.width, size.height + 4.dp.toPx()),
                                strokeWidth = 2.dp.toPx(),
                            )
                        },
                )
            }
        }
        androidx.compose.material3.IconButton(
            onClick = onDrive,
            modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(top = 2.dp, end = 4.dp),
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Filled.DirectionsCar, "Drive mode: hands-free listening", tint = Color.White,
            )
        }
    }
}

@Composable
fun ChatsPlaceholder() = MessageBox(
    "Voice chats are on the way",
    "Private voice messages with people you follow will live here.",
    Icons.AutoMirrored.Outlined.Chat,
)
