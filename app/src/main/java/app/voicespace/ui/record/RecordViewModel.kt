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
const val PAD_COUNT = 12
private const val DUCK_POINTS = 120

/** Sound key for the person's own background sound. */
const val CUSTOM_BED = "custom_bed"
/** Longest own background sound kept (it loops). */
/** A background loops, so it never needs to be longer than the longest post. */
const val MAX_BED_MS = 2 * 60_000L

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
    /** The swipe-through look currently applied. */
    val look: SoundLook = SoundLook.CLEAR,
    /** The result is looping in the preview. */
    val looping: Boolean = false,
    /** The one-tap scene in use, if any (cleared when you swipe to another look). */
    val scene: SoundScene? = null,
    /** The 12 soundboard pads (sound keys). */
    val pads: List<String> = emptyList(),
    /** Ducking curve for display, 0..1 (1 = full music), or empty when there's no music. */
    val duckCurve: List<Float> = emptyList(),
    /** A pad was just hit (for a flash), with its key. */
    val padHit: String? = null,
    /** Length of the finished mix (the voice plus any music intro and outro). */
    val mixMs: Long = 0,
    /** There's a change to undo. */
    val canUndo: Boolean = false,
) {
    val magic: Boolean get() = Magic.isOn(audio)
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
    val player: app.voicespace.player.PlayerController,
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
    /** Loops the processed clip; swapping looks crossfades in place. */
    private val loop = app.voicespace.audio.LoopPlayer()
    /** The person wants the loop playing (it starts again once the next render is ready). */
    private var wantLoop = false
    private var loopTicker: Job? = null
    /** Finished mixes by settings, so swiping back to a look is instant. */
    private val finished = object : LinkedHashMap<Pair<Trim, AudioSettings>, FloatArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Trim, AudioSettings>, FloatArray>?) =
            size > (if (_ui.value.trimmedMs > 30_000) 1 else 6)
    }
    private var prefetchJob: Job? = null
    /** What the music, ambience and polish were before a Scene changed them (restored when you swipe off it). */
    private var beforeScene: AudioSettings? = null

    // Undo: snapshots of everything you can change, newest last.
    private data class Snapshot(
        val audio: AudioSettings, val rawSounds: List<SoundPlacement>, val look: SoundLook, val scene: SoundScene?,
        val style: VisualStyle, val palette: VisualPalette, val trimStart: Long, val trimEnd: Long,
        val beforeScene: AudioSettings?, val pads: List<String>,
    )
    private val history = ArrayDeque<Snapshot>()
    private var lastCheckpointAt = 0L

    /** Placed sounds in raw-recording time, so trimming never loses or shifts them. */
    private var rawSounds: List<SoundPlacement> = emptyList()
    /** Pads hit while recording, in raw-recording time. */
    private val livePads = mutableListOf<SoundPlacement>()
    private val padPlayer = app.voicespace.audio.PadPlayer(context)
    private val prefs = context.getSharedPreferences("studio", Context.MODE_PRIVATE)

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
        _ui.update { it.copy(pads = savedPads()) }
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
        livePads.clear()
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
        freeMemory() // make room: decoding a song needs a lot of memory for a moment
        // Play again as soon as it's mixed in, so you hear your music straight away.
        val resume = _ui.value.phase == RecordPhase.REVIEW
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
                updateAudio { a -> a.copy(bed = BedSettings(CUSTOM_BED, a.bed?.volume ?: BedSettings.MUSIC)) }
                if (resume) startLoop()
            }.onFailure { e ->
                _ui.update { it.copy(importing = false, error = importMessage(e)) }
                if (resume) { startLoop(); render() }
            }
        }
    }

    fun useCustomBed() {
        if (customBed != null) updateAudio { a -> a.copy(bed = BedSettings(CUSTOM_BED, a.bed?.volume ?: BedSettings.MUSIC)) }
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
                look = SoundLook.CLEAR, style = SoundLook.CLEAR.style, palette = SoundLook.CLEAR.palette,
                scene = null, audio = it.audio.copy(sounds = emptyList()))
        }
        // Pads hit while recording become placed sounds (only for recordings, not uploads).
        rawSounds = if (imported) emptyList() else livePads.filter { p -> p.atMs < ms }.sortedBy { it.atMs }
        livePads.clear()
        _ui.update { it.copy(audio = withSounds(it.audio, 0, ms)) }
        wantLoop = true
        // "Pro sound" (Magic) is on from the start; most people want it.
        history.clear(); beforeScene = null
        _ui.update { it.copy(looping = true, previewPositionMs = 0, canUndo = false, audio = Magic.apply(SoundLook.CLEAR.apply(it.audio))) }
        render()
    }

    fun setTrim(startMs: Long, endMs: Long) {
        checkpoint(coalesce = true)
        val clip = _ui.value.clipMs
        val start = startMs.coerceIn(0, clip)
        _ui.update { it.copy(trimStartMs = start, trimEndMs = endMs.coerceIn(start, clip)) }
        _ui.update { it.copy(audio = withSounds(it.audio, it.trimStartMs, it.trimEndMs)) }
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
        checkpoint()
        val s = _ui.value
        // The loop position is in the finished mix, which may start with a music intro.
        val inMix = livePositionMs() ?: s.previewPositionMs ?: 0L
        val at = s.trimStartMs + (inMix - introMs()).coerceAtLeast(0)
        rawSounds = (rawSounds + SoundPlacement(sound.key, at)).sortedBy { it.atMs }
        updateAudio { withSounds(it, s.trimStartMs, s.trimEndMs) }
    }

    fun removeSound(index: Int) {
        checkpoint()
        val s = _ui.value
        val p = s.audio.sounds.getOrNull(index) ?: return
        val i = rawSounds.indexOfFirst { it.soundKey == p.soundKey && it.atMs == p.atMs + s.trimStartMs }
        if (i >= 0) rawSounds = rawSounds.filterIndexed { k, _ -> k != i }
        updateAudio { withSounds(it, s.trimStartMs, s.trimEndMs) }
    }

    private fun introMs(): Long {
        val s = _ui.value
        return VoiceProcessor.introMs(AudioMath.msToSamples(s.trimmedMs), s.audio)
    }

    /** The placed sounds that fall inside the kept part, timed from its start. */
    private fun withSounds(a: AudioSettings, trimStart: Long, trimEnd: Long) = a.copy(
        sounds = rawSounds.filter { it.atMs in trimStart until trimEnd }.map { it.copy(atMs = it.atMs - trimStart) },
    )

    // ── soundboard pads

    /** Tap a pad: while recording it's marked at that moment; while previewing it's dropped in where you are. */
    fun firePad(key: String) {
        val sound = Sound.from(key) ?: return
        val s = _ui.value
        when (s.phase) {
            RecordPhase.RECORDING -> {
                livePads += SoundPlacement(key, s.elapsedMs)
                // Out loud it would leak into the mic; you hear it in the preview instead.
                if (padPlayer.headphones) sounds.load(key)?.let { padPlayer.play(it) }
            }
            RecordPhase.REVIEW -> {
                addSound(sound)
                sounds.load(key)?.let { padPlayer.play(it) }
            }
            else -> sounds.load(key)?.let { padPlayer.play(it) }
        }
        _ui.update { it.copy(padHit = key) }
        viewModelScope.launch { delay(180); _ui.update { if (it.padHit == key) it.copy(padHit = null) else it } }
    }

    fun setPad(index: Int, key: String) {
        val pads = _ui.value.pads.toMutableList()
        if (index !in pads.indices || Sound.from(key) == null) return
        pads[index] = key
        _ui.update { it.copy(pads = pads) }
        prefs.edit().putString("pads", pads.joinToString(",")).apply()
    }

    val padsWithHeadphones: Boolean get() = padPlayer.headphones

    /** Your soundboard as you set it up (long-press to change), or the default one. */
    private fun savedPads(): List<String> =
        prefs.getString("pads", null)?.split(',')?.filter { Sound.from(it) != null }?.takeIf { it.size == PAD_COUNT } ?: defaultPads()

    private fun defaultPads(): List<String> =
        (Sound.effects.filter { it != Sound.TADA } + Sound.effects).map { it.key }.distinct().take(PAD_COUNT)

    // ── magic, scenes, ambience, ducking, punch

    /** "Pro sound": full clean-up + levelling + Punch, or a lighter, natural touch. */
    fun toggleMagic() {
        checkpoint()
        beforeScene = null // you've made the sound your own
        updateAudio { a ->
            if (Magic.isOn(a)) a.copy(punch = 0f, cleanUp = a.cleanUp.copy(noise = 1, deEss = false)) else Magic.apply(a)
        }
    }

    /** A page of the swipe row was chosen. */
    fun choose(choice: SoundChoice) = when (choice) {
        is SoundChoice.Scene -> applyScene(choice.scene)
        is SoundChoice.Look -> selectLook(choice.look)
    }

    fun applyScene(scene: SoundScene?) {
        if (scene == null) { beforeScene = null; _ui.update { it.copy(scene = null) }; return }
        if (scene == _ui.value.scene) return
        checkpoint()
        // Remember the sound from before the first scene, to put it back if you swipe off.
        val base = beforeScene ?: _ui.value.audio.also { beforeScene = it }
        // Its pads go first on the soundboard (for this session only).
        val pads = (scene.pads.map { it.key } + savedPads()).distinct().take(PAD_COUNT)
        _ui.update { it.copy(scene = scene, look = scene.look, style = scene.style, palette = scene.palette, pads = pads) }
        updateAudio(debounceMs = 0) { cur -> scene.apply(base.copy(sounds = cur.sounds, mix = cur.mix)) }
    }

    fun setAmbience(sound: Sound?) = updateAudio { a -> beforeScene = null; a.copy(ambience = sound?.let { BedSettings(it.key, a.ambience?.volume ?: BedSettings.AMBIENCE) }) }

    fun setAmbienceVolume(volume: Float) = updateAudio(debounceMs = 250) { a ->
        a.copy(ambience = a.ambience?.copy(volume = volume.coerceIn(0f, MAX_FADER)))
    }

    fun setDuck(duck: app.voicespace.audio.dsp.DuckSettings) = updateAudio(debounceMs = 200) { beforeScene = null; it.copy(duck = duck) }

    fun setPunch(amount: Float) = updateAudio(debounceMs = 250) { beforeScene = null; it.copy(punch = amount.coerceIn(0f, 1f)) }

    fun setBed(sound: Sound?) = updateAudio { a ->
        beforeScene = null
        a.copy(bed = sound?.let { BedSettings(it.key, a.bed?.volume ?: BedSettings.MUSIC) })
    }

    fun setBedVolume(volume: Float) = updateAudio(debounceMs = 250) { a ->
        a.copy(bed = a.bed?.copy(volume = volume.coerceIn(0f, MAX_FADER)))
    }

    private fun updateAudio(debounceMs: Long = 150, change: (AudioSettings) -> AudioSettings) {
        checkpoint(coalesce = true)
        _ui.update { it.copy(audio = change(it.audio)) }
        render(debounceMs)
    }

    // ── look

    fun setStyle(style: VisualStyle) { checkpoint(); _ui.update { it.copy(style = style) } }
    fun setPalette(palette: VisualPalette) { checkpoint(); _ui.update { it.copy(palette = palette) } }

    // ── undo

    private fun snapshot() = _ui.value.let {
        Snapshot(it.audio, rawSounds, it.look, it.scene, it.style, it.palette, it.trimStartMs, it.trimEndMs, beforeScene, it.pads)
    }

    /**
     * Saves the current state before a change. [coalesce]: part of a continuous gesture (a slider
     * or trim drag), so only the state before the gesture is kept.
     */
    private fun checkpoint(coalesce: Boolean = false) {
        if (_ui.value.phase != RecordPhase.REVIEW) return
        val now = android.os.SystemClock.elapsedRealtime()
        val within = now - lastCheckpointAt < 700
        lastCheckpointAt = now
        if (coalesce && within) return
        val s = snapshot()
        if (history.lastOrNull() == s) return
        history.addLast(s)
        if (history.size > 50) history.removeFirst()
        _ui.update { it.copy(canUndo = true) }
    }

    fun undo() {
        val now = snapshot()
        var s = history.removeLastOrNull()
        while (s != null && s == now) s = history.removeLastOrNull()
        if (s == null) { _ui.update { it.copy(canUndo = false) }; return }
        rawSounds = s.rawSounds
        beforeScene = s.beforeScene
        lastCheckpointAt = 0
        _ui.update {
            it.copy(audio = s.audio, look = s.look, scene = s.scene, style = s.style, palette = s.palette,
                trimStartMs = s.trimStart, trimEndMs = s.trimEnd, pads = s.pads, canUndo = history.isNotEmpty())
        }
        render()
    }

    // ── processing

    private fun clearCaches() {
        renderJob?.cancel(); rendered?.cancel(); rendered = null
        prefetchJob?.cancel(); synchronized(finished) { finished.clear() }
        cleanedCache = null; colouredCache = null; shapedCache = null
    }

    /** Re-processes the trimmed clip with the current settings in the background. */
    private fun render(debounceMs: Long = 0, retry: Boolean = true) {
        renderJob?.cancel()
        rendered?.cancel()
        val s = _ui.value
        if (pcm.isEmpty()) return
        val trim = Trim(s.trimStartMs, s.trimEndMs)
        val settings = s.audio
        synchronized(finished) { finished[trim to settings] }?.let { out ->
            rendered = kotlinx.coroutines.CompletableDeferred(out)
            renderJob = viewModelScope.launch { onRendered(out, trim, settings) }
            return
        }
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
            // Long clips: don't keep this middle stage (saves up to 23 MB).
            val coloured = colouredCache?.takeIf { it.first == colKey }?.second
                ?: VoiceProcessor.colour(clean, settings).also { colouredCache = if (trim.end - trim.start > 60_000) null else colKey to it }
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
                    safeCall { onRendered(out, trim, settings) }.onFailure { e -> renderFailed(e, retry) }
                }
                .onFailure { e -> renderFailed(e, retry) }
        }
    }

    /** Out of memory: free every cache and try once more; otherwise say what to do. */
    private fun renderFailed(e: Throwable, retry: Boolean) {
        if (e is kotlinx.coroutines.CancellationException) return
        if (e is OutOfMemoryError) {
            freeMemory()
            if (retry) { render(retry = false); return }
            _ui.update {
                it.copy(rendering = false, error = "Your phone ran out of memory for this. Try trimming the clip, or remove the music.")
            }
            return
        }
        _ui.update { it.copy(rendering = false, error = "Couldn't apply the effect: ${e.userMessage()}") }
    }

    /** Drops everything that can be rebuilt (keeps the recording and the clean-up). */
    private fun freeMemory() {
        prefetchJob?.cancel()
        synchronized(finished) { finished.clear() }
        colouredCache = null; shapedCache = null
        System.gc()
    }

    private suspend fun onRendered(out: FloatArray, trim: Trim, settings: AudioSettings) {
        synchronized(finished) { finished[trim to settings] = out }
        val (env, pcmOut) = withContext(Dispatchers.Default) { AudioMath.visualEnvelope(out) to VoiceProcessor.toShort(out) }
        val curve = if (settings.bed == null && settings.ambience == null) emptyList() else withContext(Dispatchers.Default) {
            // From the voice alone (the cleaned recording), never the mix: music isn't speech.
            val voice = cleanedCache?.takeIf { it.first.trim == trim }?.second ?: FloatArray(0)
            val c = VoiceProcessor.duckCurve(voice, settings)
            if (c.isEmpty()) emptyList() else List(DUCK_POINTS) { i ->
                val from = i * c.size / DUCK_POINTS; val to = maxOf(from + 1, (i + 1) * c.size / DUCK_POINTS).coerceAtMost(c.size)
                var m = 1f; for (k in from until to) m = minOf(m, c[k]); m
            }
        }
        _ui.update { it.copy(rendering = false, renderProgress = 1f, envelope = env, duckCurve = curve, mixMs = AudioMath.samplesToMs(out.size)) }
        loop.setClip(pcmOut)
        if (wantLoop && !loop.isPlaying) startLoop()
        prefetchNeighbours(trim)
    }

    /** Prepares the looks either side of the current one, so the next swipe sounds instantly. */
    private fun prefetchNeighbours(trim: Trim) {
        prefetchJob?.cancel()
        val s = _ui.value
        if (s.trimmedMs > 30_000 || s.phase != RecordPhase.REVIEW) return
        val clean = cleanedCache ?: return
        val row = SoundChoice.all
        val i = SoundChoice.indexOf(s.scene, s.look)
        val wanted = listOfNotNull(row.getOrNull(i + 1), row.getOrNull(i - 1), row.getOrNull(i + 2))
            .map { settingsFor(it, s.audio) }
            .filter { st -> synchronized(finished) { finished[trim to st] } == null }
        if (wanted.isEmpty()) return
        prefetchJob = viewModelScope.launch(Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> freeMemory() }) {
            for (st in wanted) {
                if (clean.first.trim != trim || clean.first.noise != st.cleanUp.noise || clean.first.rumble != st.cleanUp.rumble) return@launch
                val out = VoiceProcessor.finish(VoiceProcessor.space(VoiceProcessor.colour(clean.second, st), st.space), st, loadSound)
                ensureActive()
                synchronized(finished) { finished[trim to st] = out }
            }
        }
    }

    // ── sound looks (swipe)

    /** The settings [choose] would produce for [choice], without choosing it (for prefetching). */
    private fun settingsFor(choice: SoundChoice, cur: AudioSettings): AudioSettings = when (choice) {
        is SoundChoice.Scene -> choice.scene.apply((beforeScene ?: cur).copy(sounds = cur.sounds, mix = cur.mix))
        is SoundChoice.Look -> choice.look.apply(
            beforeScene?.let { r -> cur.copy(bed = r.bed, ambience = r.ambience, duck = r.duck, punch = r.punch, cleanUp = r.cleanUp) } ?: cur,
        )
    }

    fun selectLook(look: SoundLook) {
        val s = _ui.value
        if (look == s.look && s.scene == null) return
        checkpoint()
        // Coming off a scene: its music, ambience and polish go; yours come back.
        val restore = beforeScene
        beforeScene = null
        _ui.update { it.copy(look = look, style = look.style, palette = look.palette, scene = null, pads = if (s.scene != null) savedPads() else it.pads) }
        updateAudio(debounceMs = 0) { cur ->
            val base = restore?.let { r -> cur.copy(bed = r.bed, ambience = r.ambience, duck = r.duck, punch = r.punch, cleanUp = r.cleanUp) } ?: cur
            look.apply(base)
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

    /** Exact loop position for smooth visuals, or null when not playing. */
    fun livePositionMs(): Long? = if (loop.isPlaying) loop.positionMs else null

    fun togglePreview() {
        if (wantLoop) stopPreview() else { wantLoop = true; startLoop() }
    }

    private fun startLoop() {
        wantLoop = true
        if (loop.durationMs == 0L) { _ui.update { it.copy(looping = true, previewPositionMs = 0) }; return } // starts when ready
        player.pause()
        loop.play()
        _ui.update { it.copy(looping = true) }
        if (loopTicker?.isActive != true) loopTicker = viewModelScope.launch {
            while (true) {
                if (loop.isPlaying) _ui.update { it.copy(previewPositionMs = loop.positionMs) }
                delay(33)
            }
        }
    }

    /** Pauses while the app is in the background; [resumeLoop] continues if it was playing. */
    fun pauseLoop() { loop.pause() }
    fun resumeLoop() { if (wantLoop && _ui.value.phase == RecordPhase.REVIEW) startLoop() }

    private fun stopPreview() {
        wantLoop = false
        previewJob?.cancel()
        previewJob = null
        loop.pause()
        loopTicker?.cancel()
        _ui.update { it.copy(previewPositionMs = null, looping = false) }
    }

    /** Back to the start; the recording is thrown away. */
    fun discard() {
        stopPreview()
        recordJob?.cancel()
        clearCaches()
        pcm = ShortArray(0)
        rawSounds = emptyList()
        history.clear(); beforeScene = null
        _ui.update { it.copy(canUndo = false, phase = RecordPhase.READY, clipMs = 0, waveform = emptyList(), envelope = null, error = null, scene = null, pads = savedPads()) }
    }

    // ── publish

    fun publish() {
        val s = _ui.value
        if (!s.canPublish) return
        val communityId = s.communityId ?: return
        stopPreview()
        // Keep only the finished mix; the rest can be rebuilt if publishing fails.
        prefetchJob?.cancel(); colouredCache = null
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
                history.clear(); beforeScene = null; rawSounds = emptyList()
                _ui.update {
                    RecordUi(
                        communities = it.communities, communitiesLoaded = true, communityId = it.communityId,
                        style = it.style, palette = it.palette, published = post,
                        pads = savedPads(), // the soundboard is yours; it survives each post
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
        loop.release()
        recorder.stop()
        pcm = ShortArray(0)
        clearCaches()
    }
}
