package app.voicespace.ui.record

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.voicespace.audio.AacEncoder
import app.voicespace.audio.AudioMath
import app.voicespace.audio.PcmPreviewPlayer
import app.voicespace.audio.VoiceRecorder
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Community
import app.voicespace.data.Post
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.data.post.PostRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

enum class RecordPhase { READY, RECORDING, REVIEW, PUBLISHING }

data class RecordUi(
    val phase: RecordPhase = RecordPhase.READY,
    val communities: List<Community> = emptyList(),
    val communitiesLoaded: Boolean = false,
    val communityId: String? = null,
    val title: String = "",
    val elapsedMs: Long = 0,
    val level: Float = 0f,
    val clipMs: Long = 0,
    val waveform: List<Float> = emptyList(),   // of the whole recording, for the trim view
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val previewPositionMs: Long? = null,       // null = not previewing; else ms from clip start
    val error: String? = null,
    val published: Post? = null,
) {
    val trimmedMs: Long get() = trimEndMs - trimStartMs
    val canPublish: Boolean
        get() = phase == RecordPhase.REVIEW && communityId != null && trimmedMs >= PostRepository.MIN_DURATION_MS &&
            title.length <= PostRepository.TITLE_MAX
}

@HiltViewModel
class RecordViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val communities: CommunityRepository,
    private val posts: PostRepository,
    private val recorder: VoiceRecorder,
) : ViewModel() {
    private val _ui = MutableStateFlow(RecordUi())
    val ui = _ui.asStateFlow()

    /** The raw recording. Lives only in memory, never on disk, and is dropped after publishing. */
    private var pcm: ShortArray = ShortArray(0)
    private var recordJob: Job? = null
    private var previewJob: Job? = null

    init {
        loadCommunities()
        viewModelScope.launch {
            recorder.live.collect { live -> _ui.update { it.copy(elapsedMs = live.elapsedMs, level = live.level) } }
        }
    }

    fun loadCommunities() = viewModelScope.launch {
        safeCall { communities.joinedCommunities(auth.requireUserId()).sortedBy { it.name.lowercase() } }
            .onSuccess { list ->
                _ui.update { s ->
                    s.copy(
                        communities = list, communitiesLoaded = true,
                        communityId = s.communityId?.takeIf { id -> list.any { it.id == id } } ?: list.singleOrNull()?.id,
                    )
                }
            }
            .onFailure { e -> _ui.update { it.copy(communitiesLoaded = true, error = e.userMessage()) } }
    }

    fun selectCommunity(id: String) = _ui.update { it.copy(communityId = id, error = null) }
    fun onTitle(t: String) = _ui.update { it.copy(title = t.take(PostRepository.TITLE_MAX)) }
    fun clearPublished() = _ui.update { it.copy(published = null) }

    fun startRecording() {
        if (_ui.value.phase == RecordPhase.RECORDING) return
        stopPreview()
        _ui.update { it.copy(phase = RecordPhase.RECORDING, error = null, elapsedMs = 0, level = 0f) }
        recordJob = viewModelScope.launch {
            safeCall { recorder.record(PostRepository.MAX_DURATION_MS) }
                .onSuccess { samples -> onRecorded(samples) }
                .onFailure { e -> _ui.update { it.copy(phase = RecordPhase.READY, error = e.userMessage()) } }
        }
    }

    fun stopRecording() = recorder.stop()

    private suspend fun onRecorded(samples: ShortArray) {
        val ms = AudioMath.samplesToMs(samples.size)
        if (ms < PostRepository.MIN_DURATION_MS) {
            pcm = ShortArray(0)
            _ui.update { it.copy(phase = RecordPhase.READY, error = "That was too short. Hold on a little longer.") }
            return
        }
        pcm = samples
        val bars = withContext(Dispatchers.Default) { AudioMath.waveform(samples, 120) }
        _ui.update { it.copy(phase = RecordPhase.REVIEW, clipMs = ms, waveform = bars, trimStartMs = 0, trimEndMs = ms) }
    }

    fun setTrim(startMs: Long, endMs: Long) {
        stopPreview()
        val clip = _ui.value.clipMs
        val start = startMs.coerceIn(0, clip)
        _ui.update { it.copy(trimStartMs = start, trimEndMs = endMs.coerceIn(start, clip)) }
    }

    fun togglePreview() {
        if (previewJob?.isActive == true) { stopPreview(); return }
        val s = _ui.value
        val part = AudioMath.trim(pcm, s.trimStartMs, s.trimEndMs)
        _ui.update { it.copy(previewPositionMs = s.trimStartMs) }
        previewJob = viewModelScope.launch {
            safeCall {
                PcmPreviewPlayer.play(part, onPosition = { pos -> _ui.update { it.copy(previewPositionMs = s.trimStartMs + pos) } })
            }
            _ui.update { it.copy(previewPositionMs = null) }
        }
    }

    private fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        _ui.update { it.copy(previewPositionMs = null) }
    }

    /** Back to the start; the recording is thrown away. */
    fun discard() {
        stopPreview()
        recordJob?.cancel()
        pcm = ShortArray(0)
        _ui.update { it.copy(phase = RecordPhase.READY, clipMs = 0, waveform = emptyList(), error = null) }
    }

    fun publish() {
        val s = _ui.value
        if (!s.canPublish) return
        val communityId = s.communityId ?: return
        stopPreview()
        _ui.update { it.copy(phase = RecordPhase.PUBLISHING, error = null) }
        viewModelScope.launch {
            val file = File(context.cacheDir, "upload-${UUID.randomUUID()}.m4a")
            safeCall {
                val part = AudioMath.trim(pcm, s.trimStartMs, s.trimEndMs)
                val (waveform, envelope) = withContext(Dispatchers.Default) { AudioMath.waveform(part) to AudioMath.envelope(part) }
                AacEncoder.encode(part, file)
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                posts.publish(
                    userId = auth.requireUserId(),
                    communityId = communityId,
                    title = s.title,
                    audio = bytes,
                    durationMs = AudioMath.samplesToMs(part.size),
                    waveform = waveform,
                    envelope = envelope,
                )
            }.onSuccess { post ->
                pcm = ShortArray(0)
                _ui.update {
                    RecordUi(communities = it.communities, communitiesLoaded = true, communityId = it.communityId, published = post)
                }
            }.onFailure { e ->
                _ui.update { it.copy(phase = RecordPhase.REVIEW, error = "Couldn't publish: ${e.userMessage()}") }
            }
            // The encoded file is only a temporary upload buffer.
            withContext(Dispatchers.IO) { file.delete() }
        }
    }

    override fun onCleared() {
        recorder.stop()
        pcm = ShortArray(0)
    }
}
