package app.voicespace.ui.feed

import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Post
import app.voicespace.data.post.Feed
import app.voicespace.data.post.PostRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedUi(
    val posts: List<Post> = emptyList(),
    val loading: Boolean = true,      // first page / refresh
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val error: String? = null,
)

/** Offset paging over one feed, owned by a ViewModel (pass its viewModelScope). */
class FeedPager(
    private val repo: PostRepository,
    private val scope: CoroutineScope,
    private val feed: () -> Feed,
) {
    private val _ui = MutableStateFlow(FeedUi())
    val ui = _ui.asStateFlow()
    private var job: Job? = null

    fun refresh() {
        job?.cancel()
        _ui.update { it.copy(loading = true, error = null) }
        job = scope.launch {
            safeCall { repo.feed(feed(), offset = 0) }
                .onSuccess { page ->
                    _ui.value = FeedUi(posts = page, loading = false, endReached = page.size < PostRepository.PAGE_SIZE)
                }
                .onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.endReached || s.error != null) return
        _ui.update { it.copy(loadingMore = true) }
        job = scope.launch {
            safeCall { repo.feed(feed(), offset = s.posts.size, loaded = s.posts.map { it.id }) }
                .onSuccess { page ->
                    _ui.update { cur ->
                        val known = cur.posts.mapTo(HashSet()) { it.id }
                        cur.copy(
                            posts = cur.posts + page.filter { it.id !in known },
                            loadingMore = false,
                            endReached = page.size < PostRepository.PAGE_SIZE,
                        )
                    }
                }
                .onFailure { e -> _ui.update { it.copy(loadingMore = false, error = e.userMessage()) } }
        }
    }

    /** For feeds that refill themselves (For You): allow another try after reaching the end. */
    /** Ask again at the end of the list (also after a failed attempt, e.g. a moment offline). */
    fun retryEnd() = _ui.update { it.copy(endReached = false, error = null) }

    fun removeAuthor(authorId: String) = _ui.update { s -> s.copy(posts = s.posts.filterNot { it.authorId == authorId }) }

    fun remove(postId: String) = _ui.update { s -> s.copy(posts = s.posts.filterNot { it.id == postId }) }
}
