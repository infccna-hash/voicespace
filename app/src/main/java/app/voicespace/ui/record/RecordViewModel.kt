package app.voicespace.ui.record

import android.content.Context
import android.net.Uri
import app.voicespace.audio.AudioDecoder
import app.voicespace.audio.AudioImportException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.voicespace.audio.AacEncoder
import app.voicespace.audio.AudioMath
import app.voicespace.audio.PcmPreviewPlayer
import app.voicespace.audio.Sound
import app.voicespace.audio.SoundLibrary
import app.voicespace.audio.VisualEnvelope
import app.voicespace.audio.VoiceRecorder
import app.voicespace.audio.dsp.AudioSettings
import app.voicespace.audio.dsp.BedSettings
import app.voicespace.audio.dsp.SoundPlacement
import app.voicespace.audio.dsp.VoiceEffect
import app.voicespace.audio.dsp.Channel
import app.voicespace.audio.dsp.EqSettings
import app.voicespace.audio.dsp.Space
import app.voicespace.audio.dsp.VoiceProcessor
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Community
import app.voicespace.data.Post
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.data.post.PostRepository
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

/** Faders go a little above unity (about +3.5 dB). */
const val MAX_FADER = 1.5f
/** Sound key for the person's own background sound. */
const val CUSTOM_BED = "custom_bed"
/** Longest own background sound kept (it loops). */
const val MAX_BED_MS = 3 * 60_000L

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
    val waveform: List<Float> = emptyList(),   // of the whole raw recording, for the trim view
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val previewPositionMs: Long? = null,       // null = not previewing; else ms within the trimmed clip
    // Sound
    val audio: AudioSettings = AudioSettings(),
    val rendering: Boolean = false,            // processing the clip with the current settings
    val renderProgress: Float = 0f,
    val envelope: VisualEnvelope? = null,      // of the processed clip, drives the live visual
    // Look
    val style: VisualStyle = VisualStyle.RIFT,
    val palette: VisualPalette = VisualPalette.DEFAULT,
    val error: String? = null,
    val published: Post? = null,
    /** Reading a file picked from the phone. */
    val importing: Boolean = false,
    /** The clip came from a file rather than the microphone. */
    val imported: Boolean = false,
    /** Name of the person's own background sound, once they've picked one. */
    val customBedName: String? = null,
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
    private val sounds: SoundLibrary,
) : ViewModel() {
    private val _ui = MutableStateFlow(RecordUi())
    val ui = _ui.asStateFlow()

    /** The raw recording. Lives only in memory, never on disk, and is dropped after publishing. */
    private var pcm: ShortArray = ShortArray(0)
    private var recordJob: Job? = null
    /** The person's own background sound (48 kHz mono, loudness-matched to the library). */
    @Volatile private var customBed: FloatArray? = null
    private val loadSound: (String) -> FloatArray? = { key -> if (key == CUSTOM_BED) customBed else sounds.load(key) }
    private var previewJob: Job? = null

    // Processing caches, keyed by what they depend on, so changing one setting only redoes
    // the stages after it. Clean-up is the slow stage and rarely changes.
    private data class Trim(val start: Long, val end: Long)
    private data class CleanKey(val trim: Trim, val rumble: Boolean, val noise: Int)
    private data class ColourKey(val clean: CleanKey, val effect: VoiceEffect, val eq: EqSettings, val deEss: Boolean)
    private data class ShapeKey(val colour: ColourKey, val space: Space)
    @Volatile private var cleanedCache: Pair<CleanKey, FloatArray>? = null
    @Volatile private var colouredCache: Pair<ColourKey, FloatArray>? = null
    @Volatile private var shapedCache: Pair<ShapeKey, FloatArray>? = null
    private var rendered: Deferred<FloatArray>? = null
    private var renderJob: Job? = null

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

    // ── recording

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

    // ── importing from the phone

    /**
     * Uses an audio file from the phone as the post, instead of recording. It then goes through
     * the same studio (trim, clean-up, effects, mix). Only the first [PostRepository.MAX_DURATION_MS]
     * is used; longer files can be trimmed to the best part.
     */
    fun importClip(uri: Uri) {
        if (_ui.value.importing || _ui.value.phase == RecordPhase.RECORDING) return
        stopPreview()
        _ui.update { it.copy(importing = true, error = null) }
        viewModelScope.launch {
            safeCall {
                withContext(Dispatchers.Default) {
                    VoiceProcessor.toShort(AudioDecoder.decode(context, uri, PostRepository.MAX_DURATION_MS))
                }
            }.onSuccess { samples ->
                _ui.update { it.copy(importing = false) }
                onRecorded(samples, imported = true)
            }.onFailure { e -> _ui.update { it.copy(importing = false, error = importMessage(e)) } }
        }
    }

    /** Uses an audio file from the phone as the background, looped under the voice. */
    fun importBed(uri: Uri, name: String?) {
        if (_ui.value.importing) return
        stopPreview()
        _ui.update { it.copy(importing = true, error = null) }
        viewModelScope.launch {
            safeCall {
                withContext(Dispatchers.Default) {
                    val x = AudioDecoder.decode(context, uri, MAX_BED_MS)
                    if (x.size < AudioMath.SAMPLE_RATE) throw AudioImportException("That sound is too short for a background (under 1 second).")
                    VoiceProcessor.loopReady(x)
                }
            }.onSuccess { bed ->
                customBed = bed
                _ui.update { it.copy(importing = false, customBedName = name?.substringBeforeLast('.')?.take(40) ?: "My sound") }
                updateAudio { a -> a.copy(bed = BedSettings(CUSTOM_BED, a.bed?.volume ?: 0.25f)) }
            }.onFailure { e -> _ui.update { it.copy(importing = false, error = importMessage(e)) } }
        }
    }

    fun useCustomBed() {
        if (customBed != null) updateAudio { a -> a.copy(bed = BedSettings(CUSTOM_BED, a.bed?.volume ?: 0.25f)) }
    }

    private fun importMessage(e: Throwable) =
        if (e is AudioImportException) e.message ?: "That file couldn't be used." else e.userMessage()

    private suspend fun onRecorded(samples: ShortArray, imported: Boolean = false) {
        val ms = AudioMath.samplesToMs(samples.size)
        if (ms < PostRepository.MIN_DURATION_MS) {
            pcm = ShortArray(0)
            val msg = if (imported) "That sound is too short to post." else "That was too short. Hold on a little longer."
            _ui.update { it.copy(phase = RecordPhase.READY, error = msg) }
            return
        }
        pcm = samples
        clearCaches()
        val bars = withContext(Dispatchers.Default) { AudioMath.waveform(samples, 120) }
        _ui.update {
            it.copy(phase = RecordPhase.REVIEW, clipMs = ms, waveform = bars, trimStartMs = 0, trimEndMs = ms, imported = imported,
                audio = it.audio.copy(sounds = emptyList()))
        }
        render()
    }

    fun setTrim(startMs: Long, endMs: Long) {
        stopPreview()
        val clip = _ui.value.clipMs
        val start = startMs.coerceIn(0, clip)
        _ui.update { it.copy(trimStartMs = start, trimEndMs = endMs.coerceIn(start, clip)) }
        render(debounceMs = 400) // trim drags fire often; wait until the finger settles
    }

    // ── sound settings

    fun setEffect(effect: VoiceEffect) = updateAudio { it.copy(effect = effect) }

    // Clean-up
    fun setNoise(level: Int) = updateAudio { it.copy(cleanUp = it.cleanUp.copy(noise = level.coerceIn(0, 3))) }
    fun setRumble(on: Boolean) = updateAudio { it.copy(cleanUp = it.cleanUp.copy(rumble = on)) }
    fun setDeEss(on: Boolean) = updateAudio { it.copy(cleanUp = it.cleanUp.copy(deEss = on)) }
    fun setLevel(on: Boolean) = updateAudio { it.copy(cleanUp = it.cleanUp.copy(level = on)) }

    // Filters and space
    fun setEq(eq: EqSettings) = updateAudio(debounceMs = 300) { it.copy(eq = eq) }
    fun setSpace(space: Space) = updateAudio { it.copy(space = space) }

    // Mixing table
    fun setVoiceLevel(v: Float) = updateAudio(debounceMs = 250) { it.copy(mix = it.mix.copy(voice = v.coerceIn(0f, MAX_FADER))) }
    fun setEffectsLevel(v: Float) = updateAudio(debounceMs = 250) { it.copy(mix = it.mix.copy(effects = v.coerceIn(0f, MAX_FADER))) }
    fun toggleMute(c: Channel) = updateAudio { a ->
        a.copy(mix = a.mix.copy(muted = if (c in a.mix.muted) a.mix.muted - c else a.mix.muted + c))
    }
    fun toggleSolo(c: Channel) = updateAudio { a -> a.copy(mix = a.mix.copy(solo = if (a.mix.solo == c) null else c)) }

    /** Drops [sound] at the current preview position (or the start), so you can place it while listening. */
    fun addSound(sound: Sound) {
        val at = _ui.value.previewPositionMs ?: 0L
        updateAudio { it.copy(sounds = (it.sounds + SoundPlacement(sound.key, at)).sortedBy { s -> s.atMs }) }
    }

    fun removeSound(index: Int) = updateAudio { it.copy(sounds = it.sounds.filterIndexed { i, _ -> i != index }) }

    fun setBed(sound: Sound?) = updateAudio { a ->
        a.copy(bed = sound?.let { BedSettings(it.key, a.bed?.volume ?: 0.25f) })
    }

    fun setBedVolume(volume: Float) = updateAudio(debounceMs = 250) { a ->
        a.copy(bed = a.bed?.copy(volume = volume.coerceIn(0f, MAX_FADER)))
    }

    private fun updateAudio(debounceMs: Long = 150, change: (AudioSettings) -> AudioSettings) {
        stopPreview()
        _ui.update { it.copy(audio = change(it.audio)) }
        render(debounceMs)
    }

    // ── look

    fun setStyle(style: VisualStyle) = _ui.update { it.copy(style = style) }
    fun setPalette(palette: VisualPalette) = _ui.update { it.copy(palette = palette) }

    // ── processing

    private fun clearCaches() {
        renderJob?.cancel(); rendered?.cancel(); rendered = null
        cleanedCache = null; colouredCache = null; shapedCache = null
    }

    /** Re-processes the trimmed clip with the current settings in the background. */
    private fun render(debounceMs: Long = 0) {
        renderJob?.cancel()
        rendered?.cancel()
        val s = _ui.value
        if (pcm.isEmpty()) return
        val trim = Trim(s.trimStartMs, s.trimEndMs)
        val settings = s.audio
        _ui.update { it.copy(rendering = true, renderProgress = 0f) }
        val deferred = viewModelScope.async(Dispatchers.Default) {
            delay(debounceMs)
            val raw = VoiceProcessor.toFloat(AudioMath.trim(pcm, trim.start, trim.end))
            val c = settings.cleanUp
            val cKey = CleanKey(trim, c.rumble, c.noise)
            val clean = cleanedCache?.takeIf { it.first == cKey }?.second
                ?: VoiceProcessor.cleanUp(raw, c).also { cleanedCache = cKey to it }
            ensureActive()
            _ui.update { it.copy(renderProgress = 0.4f) }
            val colKey = ColourKey(cKey, settings.effect, settings.eq, c.deEss)
            val coloured = colouredCache?.takeIf { it.first == colKey }?.second
                ?: VoiceProcessor.colour(clean, settings).also { colouredCache = colKey to it }
            ensureActive()
            _ui.update { it.copy(renderProgress = 0.6f) }
            val sKey = ShapeKey(colKey, settings.space)
            val shaped = shapedCache?.takeIf { it.first == sKey }?.second
                ?: VoiceProcessor.space(coloured, settings.space).also { shapedCache = sKey to it }
            ensureActive()
            _ui.update { it.copy(renderProgress = 0.8f) }
            VoiceProcessor.finish(shaped, settings, loadSound)
        }
        rendered = deferred
        renderJob = viewModelScope.launch {
            safeCall { deferred.await() }
                .onSuccess { out ->
                    val env = withContext(Dispatchers.Default) { AudioMath.visualEnvelope(out) }
                    _ui.update { it.copy(rendering = false, renderProgress = 1f, envelope = env) }
                }
                .onFailure { e ->
                    if (e !is kotlinx.coroutines.CancellationException) {
                        _ui.update { it.copy(rendering = false, error = "Couldn't apply the effect: ${e.userMessage()}") }
                    }
                }
        }
    }

    private suspend fun processed(): FloatArray = (rendered ?: error("Nothing recorded")).await()

    /**
     * What gets published: the preview mix, except that Solo is only a listening aid, so with
     * Solo on the full mix (minus muted channels) is rebuilt from the cached shaped voice.
     */
    private suspend fun publishable(settings: AudioSettings): FloatArray {
        val preview = processed()
        if (settings.mix.solo == null) return preview
        val shaped = shapedCache?.second ?: return preview
        return withContext(Dispatchers.Default) {
            VoiceProcessor.finish(shaped, settings.copy(mix = settings.mix.copy(solo = null)), loadSound)
        }
    }

    // ── preview

    fun togglePreview() {
        if (previewJob?.isActive == true) { stopPreview(); return }
        _ui.update { it.copy(previewPositionMs = 0) }
        previewJob = viewModelScope.launch {
            safeCall {
                val out = VoiceProcessor.toShort(processed())
                PcmPreviewPlayer.play(out, onPosition = { pos -> _ui.update { it.copy(previewPositionMs = pos) } })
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
        clearCaches()
        pcm = ShortArray(0)
        _ui.update { it.copy(phase = RecordPhase.READY, clipMs = 0, waveform = emptyList(), envelope = null, error = null) }
    }

    // ── publish

    fun publish() {
        val s = _ui.value
        if (!s.canPublish) return
        val communityId = s.communityId ?: return
        stopPreview()
        _ui.update { it.copy(phase = RecordPhase.PUBLISHING, error = null) }
        viewModelScope.launch {
            val file = File(context.cacheDir, "upload-${UUID.randomUUID()}.m4a")
            safeCall {
                val out = publishable(s.audio)
                val part = VoiceProcessor.toShort(out)
                val (waveform, envelope) = withContext(Dispatchers.Default) {
                    val env = if (s.audio.mix.solo == null) _ui.value.envelope else null
                    AudioMath.waveform(part) to (env ?: AudioMath.visualEnvelope(out))
                }
                // The sound fingerprint the For You algorithm matches against listeners' taste.
                val fingerprint = withContext(Dispatchers.Default) { app.voicespace.audio.SoundFeatures.compute(out, s.audio) }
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
                    effect = s.audio.effect.key,
                    visualStyle = s.style.key,
                    visualPalette = s.palette.key,
                    soundFeatures = fingerprint,
                )
            }.onSuccess { post ->
                pcm = ShortArray(0)
                clearCaches()
                _ui.update {
                    RecordUi(
                        communities = it.communities, communitiesLoaded = true, communityId = it.communityId,
                        style = it.style, palette = it.palette, published = post,
                    )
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
        clearCaches()
    }
}
