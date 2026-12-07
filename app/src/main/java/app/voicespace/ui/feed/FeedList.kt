package app.voicespace.ui.feed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.voicespace.data.Post
import app.voicespace.player.PlayerUi
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox

/** What a feed screen can do with its posts. */
data class FeedActions(
    val onRefresh: () -> Unit,
    val onLoadMore: () -> Unit,
    val onPlay: (Post) -> Unit,
    val onSeek: (Long) -> Unit,
    val onDelete: (Post) -> Unit,
    val onOpenAuthor: (String) -> Unit,
    val onOpenCommunity: ((String) -> Unit)?,
    /** The player ran out of posts in this feed. */
    val onQueueEnd: () -> Unit = onLoadMore,
)

/**
 * Scrolling list of post cards with pull-to-refresh and paging. [empty] is shown when the feed
 * has no posts; [header] items scroll with the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedList(
    ui: FeedUi,
    player: PlayerUi,
    myId: String?,
    actions: FeedActions,
    empty: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    header: (LazyListScope.() -> Unit)? = null,
) {
    val list = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, ui.posts.size) { if (nearEnd && ui.posts.isNotEmpty()) actions.onLoadMore() }

    PullToRefreshBox(
        isRefreshing = ui.loading && ui.posts.isNotEmpty(),
        onRefresh = actions.onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        when {
            ui.loading && ui.posts.isEmpty() && header == null -> LoadingBox()
            ui.error != null && ui.posts.isEmpty() && header == null ->
                MessageBox("Couldn't load posts", ui.error, actionLabel = "Try again", onAction = actions.onRefresh)
            else -> LazyColumn(state = list, contentPadding = PaddingValues(vertical = 6.dp), modifier = Modifier.fillMaxSize()) {
                header?.invoke(this)
                when {
                    ui.loading && ui.posts.isEmpty() -> item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() } }
                    ui.error != null && ui.posts.isEmpty() -> item {
                        MessageBox("Couldn't load posts", ui.error, actionLabel = "Try again", onAction = actions.onRefresh,
                            modifier = Modifier.padding(vertical = 24.dp))
                    }
                    ui.posts.isEmpty() -> item { Box(Modifier.fillMaxWidth().padding(vertical = 24.dp)) { empty() } }
                }
                items(ui.posts, key = { it.id }) { post ->
                    PostCard(
                        post = post,
                        player = player,
                        isMine = post.authorId == myId,
                        onPlay = { actions.onPlay(post) },
                        onSeek = actions.onSeek,
                        onOpenCommunity = actions.onOpenCommunity,
                        onOpenAuthor = actions.onOpenAuthor,
                        onDelete = { actions.onDelete(post) },
                    )
                }
                if (ui.loadingMore) item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
                if (ui.error != null && ui.posts.isNotEmpty()) item {
                    Box(Modifier.fillMaxWidth(), Alignment.Center) {
                        TextButton(onClick = actions.onRefresh) {
                            Text("Couldn't load more. Tap to retry.", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
