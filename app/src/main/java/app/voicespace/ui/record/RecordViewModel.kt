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
    /** Where your voice starts in the finished mix (after the music intro). */
    val introMs: Long = 0,
    /** There's a change to undo. */
    val canUndo: Boolean = false,
    /** A friendly one-off note (e.g. your unfinished post was brought back). */
    val notice: String? = null,
    /** Pads tapped in the recording so far (they're added where you tapped them). */
    val livePadCount: Int = 0,
    /** Headphones are connected, so pads can be heard while you record. */
    val headphones: Boolean = false,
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

    /**
     * The raw recording. In memory while you edit, plus a private copy on the phone ([drafts]) so
     * it survives Android closing the app in the background; both go when you post or discard.
     */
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
    private val finished = object : LinkedHashMap<Pair<Trim, AudioSettings>, Mix>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Trim, AudioSettings>, Mix>?) =
            size > (if (_ui.value.trimmedMs > 30_000) 1 else 6)
    }
    private var prefetchJob: Job? = null
    /** What the music, ambience and polish were before a Scene changed them (restored when you swipe off it). */
    private var beforeScene: AudioSettings? = null

    // Undo: snapshots of everything you can change, newest last.
    private data class Snapshot(
        val audio: AudioSettings, val rawSounds: List<SoundPlacement>, val look: SoundLook, val scene: SoundScene?,
        val style: VisualStyle, val palette: VisualPalette, val trimStart: Long, val trimEnd: Long,
        val beforeScene: AudioSettings?,
    )
    private val history = ArrayDeque<Snapshot>()
    private var lastCheckpointAt = 0L
    /** The control behind the last undo step, so one drag is one step but two controls are two. */
    private var lastGesture: String? = null

    /** Placed sounds in raw-recording time, so trimming never loses or shifts them. */
    private var rawSounds: List<SoundPlacement> = emptyList()
    /** Pads hit while recording, in raw-recording time. */
    private val livePads = mutableListOf<SoundPlacement>()
    private val padPlayer = app.voicespace.audio.PadPlayer(context)
    private val prefs = context.getSharedPreferences("studio", Context.MODE_PRIVATE)
    private val drafts = DraftStore(context)
    /** A sound file for the post is being read (not a background song). */
    private var importingClip = false
    private val draftIo = DraftStore.io

    // Processing caches, keyed by what they depend on, so changing one setting only redoes
    // the stages after it. Clean-up is the slow stage and rarely changes.
    private data class Trim(val start: Long, val end: Long)
    private data class CleanKey(val trim: Trim, val rumble: Boolean, val noise: Int)
    private data class ColourKey(val clean: CleanKey, val effect: VoiceEffect, val eq: EqSettings, val deEss: Boolean)
    private data class ShapeKey(val colour: ColourKey, val space: Space)
    /** A finished mix and where the voice starts in it (after any music intro). */
    private class Mix(val out: FloatArray, val introMs: Long)
    @Volatile private var cleanedCache: Pair<CleanKey, FloatArray>? = null
    @Volatile private var colouredCache: Pair<ColourKey, FloatArray>? = null
    @Volatile private var shapedCache: Pair<ShapeKey, FloatArray>? = null
    private var rendered: Deferred<Mix>? = null
    private var renderJob: Job? = null

    init {
        _ui.update { it.copy(pads = savedPads()) }
        loadCommunities()
        viewModelScope.launch { restoreDraft() }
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
        livePads.clear()
        _ui.update { it.copy(phase = RecordPhase.RECORDING, error = null, elapsedMs = 0, level = 0f, livePadCount = 0, headphones = padPlayer.headphones) }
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
        importingClip = true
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
            importingClip = false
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
                updateOwn { a -> a.copy(bed = BedSettings(CUSTOM_BED, a.bed?.volume ?: BedSettings.MUSIC)) }
                if (resume) startLoop()
                viewModelScope.launch(draftIo) { safeCall { drafts.saveMusic(bed) } }
                saveDraft()
            }.onFailure { e ->
                _ui.update { it.copy(importing = false, error = importMessage(e)) }
                if (resume) { startLoop(); render() }
            }
        }
    }

    fun useCustomBed() {
        if (customBed != null) updateOwn { a -> a.copy(bed = BedSettings(CUSTOM_BED, a.bed?.volume ?: BedSettings.MUSIC)) }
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
        val bed = customBed
        // No owner (signed out meanwhile): nothing is written.
        val state = draftState() ?: return
        viewModelScope.launch(draftIo) { safeCall { drafts.start(samples, bed); drafts.saveState(state) } }
    }

    // ── the draft on the phone

    private fun draftState(): DraftStore.State? {
        val s = _ui.value
        if (s.phase != RecordPhase.REVIEW && s.phase != RecordPhase.PUBLISHING) return null
        return DraftStore.State(
            userId = auth.currentUserId ?: return null, imported = s.imported,
            trimStartMs = s.trimStartMs, trimEndMs = s.trimEndMs, title = s.title, communityId = s.communityId,
            look = s.look, scene = s.scene, style = s.style, palette = s.palette,
            audio = s.audio, beforeScene = beforeScene, rawSounds = rawSounds, customBedName = s.customBedName,
            savedAt = System.currentTimeMillis(),
        )
    }

    private fun saveDraft() {
        val state = draftState() ?: return
        viewModelScope.launch(draftIo) { safeCall { drafts.saveState(state) } }
    }

    private fun deleteDraft() { viewModelScope.launch(draftIo) { safeCall { drafts.clear() } } }

    /** Android closed the app while you were editing: put your post back as you left it. */
    private suspend fun restoreDraft() {
        val uid = auth.currentUserId ?: return
        val d = withContext(draftIo) { safeCall { drafts.load(uid) }.getOrNull() } ?: return
        val st = d.state
        val ms = AudioMath.samplesToMs(d.voice.size)
        if (ms < PostRepository.MIN_DURATION_MS) { deleteDraft(); return }
        val bars = withContext(Dispatchers.Default) { AudioMath.waveform(d.voice, 120) }
        // A new recording or upload got there first (or is being read): that one wins, and replaces this draft.
        if (_ui.value.phase != RecordPhase.READY || pcm.isNotEmpty() || importingClip) return
        pcm = d.voice
        // A song picked just as the app came back (the picker was open when Android closed it)
        // arrives before the draft does: keep it, and use it.
        val pickedMeanwhile = d.music == null && customBed != null && _ui.value.audio.bed?.soundKey == CUSTOM_BED
        if (d.music != null) customBed = d.music
        clearCaches()
        rawSounds = st.rawSounds
        // Your own music is only there if its sound was kept too.
        fun usable(a: AudioSettings) = when {
            pickedMeanwhile -> a.copy(bed = _ui.value.audio.bed)
            a.bed?.soundKey == CUSTOM_BED && customBed == null -> a.copy(bed = null)
            else -> a
        }
        beforeScene = st.beforeScene?.let(::usable)
        history.clear()
        _ui.update {
            val start = st.trimStartMs.coerceIn(0, ms)
            it.copy(
                phase = RecordPhase.REVIEW, clipMs = ms, waveform = bars, trimStartMs = start, trimEndMs = st.trimEndMs.coerceIn(start, ms),
                imported = st.imported, title = st.title,
                communityId = st.communityId?.takeIf { id -> !it.communitiesLoaded || it.communities.any { c -> c.id == id } } ?: it.communityId,
                look = st.look, scene = st.scene, style = st.style, palette = st.palette, audio = usable(st.audio),
                customBedName = if (d.music != null) st.customBedName else it.customBedName.takeIf { customBed != null },
                pads = padsFor(st.scene),
                canUndo = false, looping = false, previewPositionMs = 0, error = null,
                notice = "Your unfinished post is back, just as you left it.",
            )
        }
        render()
    }

    fun clearNotice() = _ui.update { it.copy(notice = null) }

    fun setTrim(startMs: Long, endMs: Long) {
        checkpoint(gesture = "trim")
        val clip = _ui.value.clipMs
        val start = startMs.coerceIn(0, clip)
        _ui.update { it.copy(trimStartMs = start, trimEndMs = endMs.coerceIn(start, clip)) }
        _ui.update { it.copy(audio = withSounds(it.audio, it.trimStartMs, it.trimEndMs)) }
        render(debounceMs = 400) // trim drags fire often; wait until the finger settles
    }

    // ── sound settings

    fun setEffect(effect: VoiceEffect) = updateAudio { it.copy(effect = effect) }

    // Clean-up
    fun setNoise(level: Int) = updateOwn { it.copy(cleanUp = it.cleanUp.copy(noise = level.coerceIn(0, 3))) }
    fun setRumble(on: Boolean) = updateOwn { it.copy(cleanUp = it.cleanUp.copy(rumble = on)) }
    fun setDeEss(on: Boolean) = updateOwn { it.copy(cleanUp = it.cleanUp.copy(deEss = on)) }
    fun setLevel(on: Boolean) = updateOwn { it.copy(cleanUp = it.cleanUp.copy(level = on)) }

    // Filters and space
    fun setEq(eq: EqSettings) = updateAudio(debounceMs = 300, gesture = "eq") { it.copy(eq = eq) }
    fun setSpace(space: Space) = updateAudio { it.copy(space = space) }

    // Mixing table
    fun setVoiceLevel(v: Float) = updateAudio(debounceMs = 250, gesture = "voice") { it.copy(mix = it.mix.copy(voice = v.coerceIn(0f, MAX_FADER))) }
    fun setEffectsLevel(v: Float) = updateAudio(debounceMs = 250, gesture = "effects") { it.copy(mix = it.mix.copy(effects = v.coerceIn(0f, MAX_FADER))) }
    fun toggleMute(c: Channel) = updateAudio { a ->
        a.copy(mix = a.mix.copy(muted = if (c in a.mix.muted) a.mix.muted - c else a.mix.muted + c))
    }
    fun toggleSolo(c: Channel) = updateAudio { a -> a.copy(mix = a.mix.copy(solo = if (a.mix.solo == c) null else c)) }

    /** Drops [sound] at the current preview position (or the start), so you can place it while listening. */
    fun addSound(sound: Sound) {
        checkpoint()
        val s = _ui.value
        // The loop position is in the finished mix, which may start with a music intro and end
        // with an outro or echo tail: a tap there lands at the nearest end of your voice.
        val inMix = livePositionMs() ?: s.previewPositionMs ?: 0L
        val at = (s.trimStartMs + (inMix - s.introMs)).coerceIn(s.trimStartMs, (s.trimEndMs - 1).coerceAtLeast(s.trimStartMs))
        rawSounds = (rawSounds + SoundPlacement(sound.key, at)).sortedBy { it.atMs }
        updateAudio(saveUndo = false) { withSounds(it, s.trimStartMs, s.trimEndMs) }
    }

    fun removeSound(index: Int) {
        checkpoint()
        val s = _ui.value
        val p = s.audio.sounds.getOrNull(index) ?: return
        val i = rawSounds.indexOfFirst { it.soundKey == p.soundKey && it.atMs == p.atMs + s.trimStartMs }
        if (i >= 0) rawSounds = rawSounds.filterIndexed { k, _ -> k != i }
        updateAudio(saveUndo = false) { withSounds(it, s.trimStartMs, s.trimEndMs) }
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
                // Out loud it would leak into the mic and be heard twice; you hear it in the preview instead.
                val headphones = padPlayer.headphones
                if (headphones) sounds.load(key)?.let { padPlayer.play(it) }
                _ui.update { it.copy(livePadCount = livePads.size, headphones = headphones) }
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
        val s = _ui.value
        if (index !in s.pads.indices || Sound.from(key) == null) return
        val old = s.pads[index]
        val shown = s.pads.toMutableList().also { it[index] = key }
        _ui.update { it.copy(pads = shown) }
        val scene = s.scene
        // Saved for good is only your own soundboard, never a scene's pads in front of it.
        val saved = if (scene == null) shown else {
            val mine = savedPads().toMutableList()
            val j = mine.indexOf(old)
            if (j < 0 || scene.pads.any { it.key == old }) return // swapped a scene pad: this session only
            mine.also { it[j] = key }
        }
        prefs.edit().putString("pads", saved.joinToString(",")).apply()
    }

    /** The soundboard: a scene's own pads first (for this session only), then yours. */
    private fun padsFor(scene: SoundScene?): List<String> =
        if (scene == null) savedPads() else (scene.pads.map { it.key } + savedPads()).distinct().take(PAD_COUNT)

    /** Your soundboard as you set it up (long-press to change), or the default one. */
    private fun savedPads(): List<String> =
        prefs.getString("pads", null)?.split(',')?.filter { Sound.from(it) != null }?.takeIf { it.size == PAD_COUNT } ?: defaultPads()

    private fun defaultPads(): List<String> =
        (Sound.effects.filter { it != Sound.TADA } + Sound.effects).map { it.key }.distinct().take(PAD_COUNT)

    // ── magic, scenes, ambience, ducking, punch

    /** "Pro sound": full clean-up + levelling + Punch, or a lighter, natural touch. */
    fun toggleMagic() {
        val on = !Magic.isOn(_ui.value.audio)
        updateOwn { a -> if (on) Magic.apply(a) else a.copy(punch = 0f, cleanUp = a.cleanUp.copy(noise = 1, deEss = false)) }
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
        _ui.update { it.copy(scene = scene, look = scene.look, style = scene.style, palette = scene.palette, pads = padsFor(scene)) }
        updateAudio(debounceMs = 0, saveUndo = false) { cur -> scene.apply(base.copy(sounds = cur.sounds, mix = cur.mix)) }
    }

    fun setAmbience(sound: Sound?) = updateOwn { a -> a.copy(ambience = sound?.let { BedSettings(it.key, a.ambience?.volume ?: BedSettings.AMBIENCE) }) }

    fun setAmbienceVolume(volume: Float) = updateOwn(debounceMs = 250, gesture = "ambience") { a ->
        a.copy(ambience = a.ambience?.copy(volume = volume.coerceIn(0f, MAX_FADER)))
    }

    /** One ducking choice (on/off, speed, intro/outro...). Only that choice is yours to keep off a scene. */
    fun setDuck(change: (app.voicespace.audio.dsp.DuckSettings) -> app.voicespace.audio.dsp.DuckSettings) =
        updateOwn(debounceMs = 200) { it.copy(duck = change(it.duck)) }

    /** The "How much" slider: one drag is one undo step. */
    fun setDuckDepth(db: Float) = updateOwn(debounceMs = 200, gesture = "duck-depth") { it.copy(duck = it.duck.copy(depthDb = db)) }

    fun setPunch(amount: Float) = updateOwn(debounceMs = 250, gesture = "punch") { it.copy(punch = amount.coerceIn(0f, 1f)) }

    fun setBed(sound: Sound?) = updateOwn { a -> a.copy(bed = sound?.let { BedSettings(it.key, a.bed?.volume ?: BedSettings.MUSIC) }) }

    fun setBedVolume(volume: Float) = updateOwn(debounceMs = 250, gesture = "music") { a ->
        a.copy(bed = a.bed?.copy(volume = volume.coerceIn(0f, MAX_FADER)))
    }

    /**
     * Changes the sound and re-renders. [gesture] names a slider being dragged, so the whole drag
     * is one undo step; [saveUndo] false when the caller already saved one for this action.
     */
    private fun updateAudio(debounceMs: Long = 150, gesture: String? = null, saveUndo: Boolean = true, change: (AudioSettings) -> AudioSettings) {
        if (saveUndo) checkpoint(gesture)
        _ui.update { it.copy(audio = change(it.audio)) }
        render(debounceMs)
    }

    /**
     * A change the person made themself (music, ambience, ducking, Punch, clean-up). Unlike
     * what a scene added, it stays when they swipe off the scene.
     */
    private fun updateOwn(debounceMs: Long = 150, gesture: String? = null, change: (AudioSettings) -> AudioSettings) {
        checkpoint(gesture)
        beforeScene = beforeScene?.let(change)
        updateAudio(debounceMs, gesture, saveUndo = false, change)
    }

    // ── look

    fun setStyle(style: VisualStyle) { checkpoint(); _ui.update { it.copy(style = style) } }
    fun setPalette(palette: VisualPalette) { checkpoint(); _ui.update { it.copy(palette = palette) } }

    // ── undo

    private fun snapshot() = _ui.value.let {
        Snapshot(it.audio, rawSounds, it.look, it.scene, it.style, it.palette, it.trimStartMs, it.trimEndMs, beforeScene)
    }

    /**
     * Saves the current state before a change. [gesture]: the slider or trim handle being dragged;
     * its changes within a moment of each other are one step, so only the state before the drag is kept.
     */
    private fun checkpoint(gesture: String? = null) {
        if (_ui.value.phase != RecordPhase.REVIEW) return
        val now = android.os.SystemClock.elapsedRealtime()
        val sameDrag = gesture != null && gesture == lastGesture && now - lastCheckpointAt < 700
        lastCheckpointAt = now
        lastGesture = gesture
        if (sameDrag) return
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
        lastCheckpointAt = 0; lastGesture = null
        _ui.update {
            // The soundboard isn't undone (pad swaps are saved for good), only which scene leads it.
            it.copy(audio = s.audio, look = s.look, scene = s.scene, style = s.style, palette = s.palette,
                trimStartMs = s.trimStart, trimEndMs = s.trimEnd, pads = padsFor(s.scene), canUndo = history.isNotEmpty())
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
        synchronized(finished) { finished[trim to settings] }?.let { mix ->
            rendered = kotlinx.coroutines.CompletableDeferred(mix)
            renderJob = viewModelScope.launch {
                safeCall { onRendered(mix, trim, settings) }.onFailure { e -> renderFailed(e, retry) }
            }
            return
        }
        _ui.update { it.copy(rendering = true, renderProgress = 0f) }
        val deferred = viewModelScope.async(Dispatchers.Default) {
            delay(debounceMs)
            val shaped = shape(trim, settings, showProgress = true)
            ensureActive() // swiped on already: don't build a mix nobody will hear
            mixOf(shaped, settings)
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

    /**
     * Stages 1-3 (clean-up, colour, space) of [trim] with exactly [settings], reusing a cached
     * stage only when its key matches, so a voice made for another look is never used.
     */
    private suspend fun shape(trim: Trim, settings: AudioSettings, showProgress: Boolean = false): FloatArray {
        val c = settings.cleanUp
        val cKey = CleanKey(trim, c.rumble, c.noise)
        val clean = cleanedCache?.takeIf { it.first == cKey }?.second
            ?: VoiceProcessor.cleanUp(VoiceProcessor.toFloat(AudioMath.trim(pcm, trim.start, trim.end)), c).also { cleanedCache = cKey to it }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (showProgress) _ui.update { it.copy(renderProgress = 0.4f) }
        val colKey = ColourKey(cKey, settings.effect, settings.eq, c.deEss)
        val sKey = ShapeKey(colKey, settings.space)
        shapedCache?.takeIf { it.first == sKey }?.second?.let { return it }
        // Long clips: don't keep this middle stage (saves up to 23 MB).
        val coloured = colouredCache?.takeIf { it.first == colKey }?.second
            ?: VoiceProcessor.colour(clean, settings).also { colouredCache = if (trim.end - trim.start > 60_000) null else colKey to it }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (showProgress) _ui.update { it.copy(renderProgress = 0.6f) }
        return VoiceProcessor.space(coloured, settings.space).also { shapedCache = sKey to it }
    }

    private fun mixOf(shaped: FloatArray, settings: AudioSettings) =
        Mix(VoiceProcessor.finish(shaped, settings, loadSound), VoiceProcessor.introMs(shaped.size, settings))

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

    private suspend fun onRendered(mix: Mix, trim: Trim, settings: AudioSettings) {
        synchronized(finished) { finished[trim to settings] = mix }
        val out = mix.out
        val (env, pcmOut) = withContext(Dispatchers.Default) { AudioMath.visualEnvelope(out) to VoiceProcessor.toShort(out) }
        val curve = if (settings.bed == null && settings.ambience == null) emptyList() else withContext(Dispatchers.Default) {
            // From the voice alone (the cleaned recording), never the mix: music isn't speech.
            val voice = cleanedCache?.takeIf { it.first.trim == trim }?.second ?: FloatArray(0)
            val c = VoiceProcessor.duckCurve(voice, settings, AudioMath.msToSamples(mix.introMs), out.size)
            if (c.isEmpty()) emptyList() else List(DUCK_POINTS) { i ->
                val from = i * c.size / DUCK_POINTS; val to = maxOf(from + 1, (i + 1) * c.size / DUCK_POINTS).coerceAtMost(c.size)
                var m = 1f; for (k in from until to) m = minOf(m, c[k]); m
            }
        }
        _ui.update { it.copy(rendering = false, renderProgress = 1f, envelope = env, duckCurve = curve, mixMs = AudioMath.samplesToMs(out.size), introMs = mix.introMs) }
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
                val out = mixOf(VoiceProcessor.space(VoiceProcessor.colour(clean.second, st), st.space), st)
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
        _ui.update { it.copy(look = look, style = look.style, palette = look.palette, scene = null, pads = if (s.scene != null) padsFor(null) else it.pads) }
        updateAudio(debounceMs = 0, saveUndo = false) { cur ->
            val base = restore?.let { r -> cur.copy(bed = r.bed, ambience = r.ambience, duck = r.duck, punch = r.punch, cleanUp = r.cleanUp) } ?: cur
            look.apply(base)
        }
    }

    private suspend fun processed(): FloatArray = (rendered ?: error("Nothing recorded")).await().out

    /**
     * What gets published: the preview mix, except that Solo is only a listening aid, so with
     * Solo on the full mix (minus muted channels) is rebuilt. The voice is rebuilt for exactly
     * these settings: a cached voice from another look must never be posted (behind Anonymous
     * it could be the undisguised voice).
     */
    private suspend fun publishable(settings: AudioSettings, trim: Trim): FloatArray {
        val preview = processed()
        if (settings.mix.solo == null) return preview
        return withContext(Dispatchers.Default) {
            VoiceProcessor.finish(shape(trim, settings), settings.copy(mix = settings.mix.copy(solo = null)), loadSound)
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

    /**
     * The app went to the background: give back the memory that can be rebuilt (other looks,
     * middle processing stages), so Android is less likely to close the app while you're away.
     */
    fun onBackground() {
        if (_ui.value.phase != RecordPhase.REVIEW) return
        saveDraft()
        freeMemory()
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
        deleteDraft()
        _ui.update { it.copy(canUndo = false, notice = null, phase = RecordPhase.READY, clipMs = 0, waveform = emptyList(), envelope = null, error = null, scene = null, pads = savedPads()) }
    }

    // ── publish

    fun publish() {
        val s = _ui.value
        if (!s.canPublish) return
        val communityId = s.communityId ?: return
        saveDraft() // your latest title and choices, in case the app is closed mid-upload
        stopPreview()
        // Keep only the finished mix; the rest can be rebuilt if publishing fails.
        prefetchJob?.cancel(); colouredCache = null
        _ui.update { it.copy(phase = RecordPhase.PUBLISHING, error = null) }
        viewModelScope.launch {
            val file = File(context.cacheDir, "upload-${UUID.randomUUID()}.m4a")
            safeCall {
                val out = publishable(s.audio, Trim(s.trimStartMs, s.trimEndMs))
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
                ).also {
                    // Posted: the raw recording goes from the phone right away, before anything else.
                    withContext(draftIo) { drafts.clear() }
                }
            }.onSuccess { post ->
                pcm = ShortArray(0)
                deleteDraft()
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
