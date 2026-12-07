package app.voicespace.player

import android.content.ComponentName
import android.content.Context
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
import app.voicespace.data.post.PostRepository
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
    /** Drives the post's visual; loaded in the background when playback starts. */
    val envelope: app.voicespace.audio.VisualEnvelope? = null,
    /** When [positionMs] was sampled (SystemClock.elapsedRealtime), for smooth 60 fps visuals. */
    val positionSampledAt: Long = 0,
    /** The current post played to the end (the swipe feed then moves on). */
    val ended: Boolean = false,
) {
    /** Playback position now, extrapolated between the 5-per-second position updates. */
    fun livePositionMs(nowMs: Long = android.os.SystemClock.elapsedRealtime()): Long =
        if (!isPlaying) positionMs
        else (positionMs + ((nowMs - positionSampledAt) * speed).toLong()).coerceAtMost(durationMs.coerceAtLeast(positionMs))
}

/**
 * App-wide entry point to playback. Talks to [PlaybackService] through a MediaController,
 * so the same player keeps going in the background and from the notification.
 */
@Singleton
class PlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val posts: PostRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(PlayerUi())
    val ui = _ui.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var ticker: Job? = null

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

    private fun sync(p: Player) {
        _ui.update {
            it.copy(
                isPlaying = p.isPlaying,
                isLoading = p.playbackState == Player.STATE_BUFFERING,
                positionMs = p.currentPosition.coerceAtLeast(0),
                positionSampledAt = android.os.SystemClock.elapsedRealtime(),
                durationMs = p.duration.takeIf { d -> d > 0 } ?: it.post?.durationMs ?: 0,
                speed = p.playbackParameters.speed,
            )
        }
        if (p.playbackState == Player.STATE_ENDED) _ui.update { it.copy(isPlaying = false, positionMs = it.durationMs, ended = true) }
        else if (p.isPlaying) _ui.update { if (it.ended) it.copy(ended = false) else it }
        if (p.isPlaying) startTicker(p) else ticker?.cancel()
    }

    /** Position updates while playing, for the progress bar. */
    private fun startTicker(p: Player) {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                _ui.update {
                    it.copy(positionMs = p.currentPosition.coerceAtLeast(0), positionSampledAt = android.os.SystemClock.elapsedRealtime())
                }
                delay(200)
            }
        }
    }

    /**
     * Number of full-screen swipe feeds on screen. While above 0 the mini player hides,
     * because the feed itself shows what's playing.
     */
    private val _immersive = MutableStateFlow(0)
    val immersive = _immersive.asStateFlow()
    fun enterImmersive() = _immersive.update { it + 1 }
    fun leaveImmersive() = _immersive.update { (it - 1).coerceAtLeast(0) }

    /** Plays [post] from the start, or toggles play/pause if it's already the current one. */
    fun playOrToggle(post: Post) {
        val current = _ui.value.post
        if (current?.id == post.id && _ui.value.error == null) { toggle(); return }
        load(post)
    }

    /** Makes [post] play: starts it, or resumes it if it's already loaded and paused. */
    fun play(post: Post) {
        val s = _ui.value
        if (s.post?.id == post.id && s.error == null) {
            if (!s.isPlaying && !s.isLoading) withController { c ->
                if (c.playbackState == Player.STATE_ENDED) c.seekTo(0)
                c.play()
            }
            return
        }
        load(post)
    }

    fun pause() = withController { it.pause() }

    private fun load(post: Post) {
        _ui.value = PlayerUi(post = post, isLoading = true, durationMs = post.durationMs, speed = _ui.value.speed)
        scope.launch {
            // The visual can start without it; it just stays calm until the envelope arrives.
            safeCall { posts.envelope(post.id) }.onSuccess { env ->
                _ui.update { if (it.post?.id == post.id) it.copy(envelope = env) else it }
            }
        }
        scope.launch {
            safeCall {
                val url = posts.audioUrl(post.audioPath)
                val c = controller()
                c.setMediaItem(mediaItem(post, url))
                c.setPlaybackSpeed(_ui.value.speed)
                c.prepare()
                c.play()
            }.onFailure { e -> _ui.update { it.copy(isLoading = false, error = e.userMessage()) } }
        }
    }

    fun toggle() = withController { c ->
        when {
            c.playbackState == Player.STATE_ENDED -> { c.seekTo(0); c.play() }
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }

    fun seekTo(ms: Long) = withController { c ->
        c.seekTo(ms)
        _ui.update { it.copy(positionMs = ms, positionSampledAt = android.os.SystemClock.elapsedRealtime()) }
    }

    /** 1x → 1.5x → 2x → 1x. */
    fun cycleSpeed() = withController { c ->
        val next = when (_ui.value.speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        c.setPlaybackSpeed(next)
        _ui.update { it.copy(speed = next) }
    }

    /** Stops and clears the player, e.g. when the user closes the mini player. */
    fun close() = withController { c ->
        c.stop()
        c.clearMediaItems()
        _ui.value = PlayerUi(speed = _ui.value.speed)
    }

    /** Called when a post is deleted, so we don't keep playing it. */
    fun forget(postId: String) { if (_ui.value.post?.id == postId) close() }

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
}
