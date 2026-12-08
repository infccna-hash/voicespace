package app.voicespace.player

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Post
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.post.ListenEvent
import app.voicespace.data.post.PostRepository
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import app.voicespace.audio.VisualEnvelope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PlayerUi(
    val post: Post? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val error: String? = null,
    /** Drives the post's visual; loaded in the background when a post starts. */
    val envelope: app.voicespace.audio.VisualEnvelope? = null,
    /** When [positionMs] was sampled (SystemClock.elapsedRealtime), for smooth 60 fps visuals. */
    val positionSampledAt: Long = 0,
    /** The whole queue played to its end. */
    val ended: Boolean = false,
    /** Which list is playing (e.g. "for_you"), and where in it. */
    val queueKey: String? = null,
    val queueIndex: Int = 0,
    val queueSize: Int = 0,
) {
    /** Playback position now, extrapolated between the 5-per-second position updates. */
    fun livePositionMs(nowMs: Long = SystemClock.elapsedRealtime()): Long =
        if (!isPlaying) positionMs
        else (positionMs + ((nowMs - positionSampledAt) * speed).toLong()).coerceAtMost(durationMs.coerceAtLeast(positionMs))
}

/**
 * App-wide entry point to playback. Talks to [PlaybackService] through a MediaController, so the
 * same player keeps going in the background, from the notification, and from car or headset
 * buttons. A feed hands over a whole queue; ExoPlayer moves to the next post on its own, even
 * with the screen off. Every post played is reported as a finish, skip or partial listen, which
 * is what the For You algorithm learns from.
 */
@Singleton
class PlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val posts: PostRepository,
    private val auth: AuthRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(PlayerUi())
    val ui = _ui.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var ticker: Job? = null
    private var queue: List<Post> = emptyList()

    /** Connects to the service once (starting it if needed) and reuses the controller. */
    private suspend fun controller(): MediaController {
        val future = controllerFuture ?: MediaController.Builder(
            context, SessionToken(context, ComponentName(context, PlaybackService::class.java)),
        ).buildAsync().also { f ->
            controllerFuture = f
            f.addListener({ runCatching { f.get() }.onSuccess { c -> c.addListener(listener) } }, ContextCompat.getMainExecutor(context))
        }
        return suspendCancellableCoroutine { cont ->
            future.addListener(
                { runCatching { future.get() }.fold({ cont.resume(it) }, { cont.resumeWithException(it) }) },
                ContextCompat.getMainExecutor(context),
            )
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
        override fun onPlayerError(error: PlaybackException) {
            _ui.update { it.copy(isPlaying = false, isLoading = false, error = "Couldn't play this post.") }
        }
    }

    // ── listening signals ──────────────────────────────────────────────────────────────────

    private var trackedId: String? = null
    private var trackedDuration = 0L
    private var maxPosition = 0L
    private var reachedEnd = false
    private val finishedIds = HashSet<String>()

    private fun startTracking(post: Post) {
        trackedId = post.id; trackedDuration = post.durationMs; maxPosition = 0; reachedEnd = false
    }

    /** Reports how the tracked post was heard, once, then stops tracking it. */
    private fun reportTracked() {
        val id = trackedId ?: return
        trackedId = null
        val duration = trackedDuration.coerceAtLeast(1)
        val completed = reachedEnd || maxPosition >= duration * 9 / 10
        val event = when {
            completed && id in finishedIds -> ListenEvent.REPLAY
            completed -> ListenEvent.FINISH
            maxPosition < SKIP_MS -> ListenEvent.SKIP
            else -> ListenEvent.LISTEN
        }
        if (completed) finishedIds += id
        val heard = if (completed) duration else maxPosition
        val userId = auth.currentUserId ?: return
        scope.launch { safeCall { posts.logListen(userId, id, event, heard) } }
    }

    // ── player state ───────────────────────────────────────────────────────────────────────

    private fun sync(p: Player) {
        // ExoPlayer moved to another post (on its own, or via next/previous buttons).
        val index = p.currentMediaItemIndex
        // Only trust the index once the player is really on our queue (not the previous one).
        val current = queue.getOrNull(index)?.takeIf { it.id == p.currentMediaItem?.mediaId }
        if (current != null && current.id != _ui.value.post?.id) {
            reportTracked()
            startTracking(current)
            _ui.update { it.copy(post = current, envelope = null, error = null, queueIndex = index, durationMs = current.durationMs) }
            fetchEnvelope(current)
        }
        val position = p.currentPosition.coerceAtLeast(0)
        if (trackedId == current?.id) maxPosition = maxOf(maxPosition, position)
        val ended = p.playbackState == Player.STATE_ENDED
        if (ended && trackedId != null) { reachedEnd = true; reportTracked() }
        _ui.update {
            it.copy(
                isPlaying = p.isPlaying,
                isLoading = p.playbackState == Player.STATE_BUFFERING,
                positionMs = if (ended) it.durationMs else position,
                positionSampledAt = SystemClock.elapsedRealtime(),
                durationMs = p.duration.takeIf { d -> d > 0 } ?: it.post?.durationMs ?: 0,
                speed = p.playbackParameters.speed,
                ended = ended,
            )
        }
        if (p.isPlaying) startTicker(p) else ticker?.cancel()
    }

    /** Position updates while playing, for progress bars and the listening signal. */
    private fun startTicker(p: Player) {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val pos = p.currentPosition.coerceAtLeast(0)
                if (trackedId != null) maxPosition = maxOf(maxPosition, pos)
                _ui.update { it.copy(positionMs = pos, positionSampledAt = SystemClock.elapsedRealtime()) }
                delay(200)
            }
        }
    }

    private fun fetchEnvelope(post: Post) = scope.launch {
        // The visual can start without it; it just stays calm until the envelope arrives.
        // One retry for a flaky network; if it still fails (or the post has none), animate
        // from the waveform rather than leaving the visual frozen.
        val env = safeCall { posts.envelope(post.id) }.getOrNull()?.takeIf { it.rms.isNotEmpty() }
            ?: run { delay(1500); safeCall { posts.envelope(post.id) }.getOrNull()?.takeIf { it.rms.isNotEmpty() } }
            ?: VisualEnvelope.fromWaveform(post.waveform, post.durationMs)
        _ui.update { if (it.post?.id == post.id) it.copy(envelope = env) else it }
    }

    // ── queue ──────────────────────────────────────────────────────────────────────────────

    /**
     * Plays [list] from [index] as the queue [key]. If that queue is already loaded, it just
     * jumps there (and adds any new posts at the end) instead of reloading.
     */
    fun playQueue(key: String, list: List<Post>, index: Int) {
        if (list.isEmpty()) return
        val i = index.coerceIn(0, list.size - 1)
        val s = _ui.value
        if (s.queueKey == key && queue.isNotEmpty() && queue.getOrNull(i)?.id == list[i].id && s.error == null) {
            syncQueue(key, list)
            withController { c ->
                if (c.currentMediaItemIndex != i) c.seekTo(i, 0)
                else if (c.playbackState == Player.STATE_ENDED) c.seekTo(i, 0)
                c.play()
            }
            return
        }
        load(key, list, i)
    }

    /** Adds posts that a feed loaded since (paging) to the end of queue [key]. */
    fun syncQueue(key: String, list: List<Post>) {
        if (_ui.value.queueKey != key || list.size <= queue.size) return
        if (queue.indices.any { queue[it].id != list.getOrNull(it)?.id }) return // the list changed shape; leave it
        val extra = list.subList(queue.size, list.size)
        val firstNew = queue.size
        queue = list.toList()
        _ui.update { it.copy(queueSize = queue.size, ended = false) }
        scope.launch {
            safeCall {
                val urls = posts.audioUrls(extra.map { it.audioPath })
                val c = controller()
                c.addMediaItems(extra.map { mediaItem(it, urls[it.audioPath] ?: posts.audioUrl(it.audioPath)) })
                // The queue had run dry: carry straight on with the new posts (hands-free listening).
                if (c.playbackState == Player.STATE_ENDED) { c.seekTo(firstNew, 0); c.play() }
            }
        }
    }

    private fun load(key: String, list: List<Post>, index: Int) {
        reportTracked()
        queue = list.toList()
        val post = list[index]
        _ui.value = PlayerUi(
            post = post, isLoading = true, durationMs = post.durationMs, speed = _ui.value.speed,
            queueKey = key, queueIndex = index, queueSize = list.size,
        )
        startTracking(post)
        fetchEnvelope(post)
        scope.launch {
            safeCall {
                val urls = posts.audioUrls(list.map { it.audioPath })
                val items = list.map { mediaItem(it, urls[it.audioPath] ?: posts.audioUrl(it.audioPath)) }
                val c = controller()
                c.setMediaItems(items, index, 0)
                c.setPlaybackSpeed(_ui.value.speed)
                c.prepare()
                c.play()
            }.onFailure { e -> _ui.update { it.copy(isLoading = false, error = e.userMessage()) } }
        }
    }

    /** One post on its own (lists). Toggles play/pause if it's already the current one. */
    fun playOrToggle(post: Post) {
        if (_ui.value.post?.id == post.id && _ui.value.error == null) { toggle(); return }
        load("single:${post.id}", listOf(post), 0)
    }

    fun toggle() = withController { c ->
        when {
            c.playbackState == Player.STATE_ENDED -> { c.seekTo(c.currentMediaItemIndex, 0); c.play() }
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }

    fun pause() = withController { it.pause() }

    /** Next post in the queue (Drive mode's big Skip button). */
    fun next() = withController { c ->
        // On the last post, jump to its end: the queue then refills (or starts over in Drive mode).
        if (c.hasNextMediaItem()) c.seekToNextMediaItem() else if (c.duration > 0) c.seekTo(c.duration)
    }

    fun seekTo(ms: Long) = withController { c ->
        c.seekTo(ms)
        _ui.update { it.copy(positionMs = ms, positionSampledAt = SystemClock.elapsedRealtime()) }
    }

    /** 1x → 1.5x → 2x → 1x. */
    fun cycleSpeed() = withController { c ->
        val next = when (_ui.value.speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        c.setPlaybackSpeed(next)
        _ui.update { it.copy(speed = next) }
    }

    /** Stops and clears the player, e.g. when the user closes the mini player. */
    fun close() {
        reportTracked()
        queue = emptyList()
        _ui.value = PlayerUi(speed = _ui.value.speed)
        withController { c -> c.stop(); c.clearMediaItems() }
    }

    /** Called when a post is deleted, so we don't keep playing it. */
    fun forget(postId: String) { if (_ui.value.post?.id == postId) close() }

    /**
     * Number of full-screen swipe feeds on screen. While above 0 the mini player hides,
     * because the feed itself shows what's playing.
     */
    private val _immersive = MutableStateFlow(0)
    val immersive = _immersive.asStateFlow()
    fun enterImmersive() = _immersive.update { it + 1 }
    fun leaveImmersive() = _immersive.update { (it - 1).coerceAtLeast(0) }

    private fun withController(block: (MediaController) -> Unit) {
        scope.launch { safeCall { block(controller()) } }
    }

    private fun mediaItem(post: Post, url: String) = MediaItem.Builder()
        .setMediaId(post.id)
        .setUri(url.toUri())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(post.title?.ifBlank { null } ?: "Voice post")
                .setArtist(post.authorHandle?.let { "@$it" } ?: "VoiceSpace")
                .setAlbumTitle(post.communityName)
                .build(),
        )
        .build()

    companion object {
        /** Moving on before this counts as a skip. */
        const val SKIP_MS = 3000L
    }
}
