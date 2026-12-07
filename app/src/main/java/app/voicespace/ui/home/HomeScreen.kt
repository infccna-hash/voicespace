package app.voicespace.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import app.voicespace.ui.feed.FeedList
import app.voicespace.ui.feed.FeedPager
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.LaunchedEffect
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.ui.common.CommunityIcon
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

    val following = FeedPager(posts, viewModelScope) { Feed.Following }
    val communityFeed = FeedPager(posts, viewModelScope) { Feed.MyCommunities() }

    fun refresh() {
        viewModelScope.launch {
            safeCall { communities.joinedCommunities(auth.requireUserId()) }.onSuccess { _joined.value = it }
        }
        following.refresh()
        communityFeed.refresh()
    }

    fun delete(post: Post) = viewModelScope.launch {
        safeCall { posts.delete(post) }.onSuccess {
            player.forget(post.id)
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
    )
}

private val homeTabs = listOf("For You", "Following", "Communities")

@Composable
fun HomeScreen(
    onOpenCommunity: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onDiscover: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    var tab by rememberSaveable { mutableIntStateOf(2) }
    val joined by vm.joined.collectAsStateWithLifecycle()
    val player by vm.player.ui.collectAsStateWithLifecycle()
    val followingUi by vm.following.ui.collectAsStateWithLifecycle()
    val communityUi by vm.communityFeed.ui.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            homeTabs.forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                // The full-screen For You feed comes in phase 5.
                0 -> MessageBox(
                    "Your For You feed is warming up",
                    "Soon, voice posts picked for you will play here, one per screen. For now, see the Communities tab.",
                    Icons.Outlined.GraphicEq,
                )
                1 -> FeedList(
                    ui = followingUi,
                    player = player,
                    myId = vm.myId,
                    actions = vm.actions(vm.following, onOpenCommunity, onOpenUser),
                    empty = {
                        MessageBox(
                            "Nothing from people you follow yet",
                            "Follow people whose voices you like and their posts will show up here.",
                            Icons.Outlined.People,
                        )
                    },
                )
                else -> FeedList(
                    ui = communityUi,
                    player = player,
                    myId = vm.myId,
                    actions = vm.actions(vm.communityFeed, onOpenCommunity, onOpenUser),
                    header = if (joined.isEmpty()) null else { { item(key = "joined") { JoinedRow(joined, onOpenCommunity) } } },
                    empty = {
                        MessageBox(
                            "No posts yet",
                            "Posts from your communities will appear here. Be the first: tap Record.",
                            Icons.Outlined.Mic,
                            actionLabel = "Discover more communities",
                            onAction = onDiscover,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun JoinedRow(joined: List<Community>, onOpenCommunity: (String) -> Unit) {
    Column {
        Text(
            "Your communities",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 8.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(joined, key = { it.id }) { c ->
                Column(
                    Modifier.width(72.dp).clickable { onOpenCommunity(c.id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CommunityIcon(c.iconUrl, c.name, 60.dp)
                    Text(
                        c.name,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
fun ChatsPlaceholder() = MessageBox(
    "Voice chats are on the way",
    "Private voice messages with people you follow will live here.",
    Icons.AutoMirrored.Outlined.Chat,
)
