package app.voicespace.ui.record

import androidx.compose.material.icons.rounded.*
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicespace.audio.Sound
import app.voicespace.data.post.PostRepository
import app.voicespace.domain.Formatters
import app.voicespace.ui.common.CommunityIcon
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.common.riftBackground
import app.voicespace.ui.feed.Waveform
import app.voicespace.ui.main.Chrome
import app.voicespace.ui.theme.Rift
import app.voicespace.ui.theme.Unbounded
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import app.voicespace.ui.visual.VoiceVisual
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Posting, TikTok-style: record (or upload) → swipe through sound looks, hearing each one on
 * the loop as you land on it → Next → pick a community, add a title, post.
 */
@Composable
fun RecordScreen(
    onPublished: (communityId: String) -> Unit,
    onDiscover: () -> Unit,
    onLeave: () -> Unit,
    vm: RecordViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var details by rememberSaveable { mutableStateOf(false) }
    if (ui.phase == RecordPhase.READY) details = false

    // Recording and editing are full screen: the bottom bar steps aside (so a recording can't be
    // left running in another tab).
    val editing = ui.phase == RecordPhase.RECORDING || ui.phase == RecordPhase.REVIEW || ui.phase == RecordPhase.PUBLISHING
    DisposableEffect(editing) {
        Chrome.hideBottomBar.value = editing
        if (editing) vm.player.enterImmersive() // and the mini player
        onDispose { Chrome.hideBottomBar.value = false; if (editing) vm.player.leaveImmersive() }
    }
    // The screen stays on while recording (a dark screen cuts the mic off), posting, or previewing.
    app.voicespace.ui.common.KeepScreenOn(
        ui.phase == RecordPhase.RECORDING || ui.phase == RecordPhase.PUBLISHING || (ui.phase == RecordPhase.REVIEW && ui.looping),
    )
    // The loop pauses when the app goes to the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) { vm.pauseLoop(); vm.onBackground() } else if (e == Lifecycle.Event.ON_START) vm.resumeLoop()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); vm.pauseLoop() }
    }

    var confirmDiscard by remember { mutableStateOf(false) }
    // While posting, back does nothing: leaving would cancel the upload halfway.
    BackHandler(enabled = ui.phase == RecordPhase.PUBLISHING) {}
    BackHandler(enabled = ui.phase == RecordPhase.REVIEW || ui.phase == RecordPhase.RECORDING) {
        if (details) details = false else confirmDiscard = true
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard this recording?") },
        text = { Text("It hasn't been posted and will be lost.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.stopRecording(); vm.discard() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
    )
    LaunchedEffect(ui.published) { ui.published?.let { vm.clearPublished(); onPublished(it.communityId) } }

    when {
        !ui.communitiesLoaded -> LoadingBox()
        ui.communities.isEmpty() -> MessageBox(
            "Join a community first",
            "Voice posts go into a community. Join one you like, then come back to record.",
            Icons.Rounded.Groups, actionLabel = "Discover communities", onAction = onDiscover,
        )
        ui.phase == RecordPhase.READY || ui.phase == RecordPhase.RECORDING -> CaptureScreen(ui, vm)
        details || ui.phase == RecordPhase.PUBLISHING -> DetailsScreen(ui, vm, onBack = { details = false })
        else -> LooksScreen(ui, vm, onNext = { details = true }, onClose = { confirmDiscard = true })
    }
}

// ── 1. Capture ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun CaptureScreen(ui: RecordUi, vm: RecordViewModel) {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> denied = !ok; if (ok) vm.startRecording() }
    val start = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startRecording()
        else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
    val pickClip = rememberAudioPicker { uri, _ -> vm.importClip(uri) }
    val recording = ui.phase == RecordPhase.RECORDING
    val level by animateFloatAsState(if (recording) ui.level else 0f, label = "level")
    var showPads by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().riftBackground()) {
        // The mic level drives the portal, so you can see it hearing you.
        VoiceVisual(
            style = VisualStyle.RIFT, palette = VisualPalette.DEFAULT,
            levels = {
                val l = if (recording) vm.ui.value.level.coerceIn(0f, 1f) else 0.12f
                app.voicespace.audio.VisualEnvelope.Levels(l, l * 0.9f, l * 0.7f, l * 0.5f)
            },
            progress = { 0f }, waveform = emptyList(), modifier = Modifier.fillMaxSize(),
        )
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (recording) "Recording" else "New voice post",
                fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = Rift.Starlight,
            )
            Spacer(Modifier.weight(1f))
            if (showPads) {
                PadGrid(ui, vm, big = true)
                PadHint(ui, recording)
            }
            Text(
                Formatters.duration(ui.elapsedMs), fontSize = 44.sp, fontWeight = FontWeight.Light, color = Rift.Starlight,
            )
            Text("up to ${Formatters.duration(PostRepository.MAX_DURATION_MS)}", color = Rift.Muted)
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                SideButton(Icons.Rounded.UploadFile, if (ui.importing) "Reading…" else "Upload", enabled = !recording && !ui.importing, onClick = pickClip)
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(132.dp)) {
                    Box(Modifier.size((96 + 36 * level).dp).clip(CircleShape).background(Rift.Magenta.copy(alpha = if (recording) 0.25f else 0f)))
                    Box(
                        Modifier.size(92.dp).clip(CircleShape)
                            .background(if (recording) Brush.radialGradient(listOf(Rift.Magenta, Color(0xFFB0208F))) else Brush.radialGradient(listOf(Rift.Violet, Color(0xFF5A3FD6))))
                            .border(3.dp, Rift.Cyan.copy(alpha = 0.7f), CircleShape)
                            .clickable(onClick = if (recording) vm::stopRecording else start)
                            .semantics { contentDescription = if (recording) "Stop recording" else "Start recording"; role = Role.Button },
                        contentAlignment = Alignment.Center,
                    ) { Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic, null, tint = Rift.Starlight, modifier = Modifier.size(42.dp)) }
                }
                SideButton(Icons.Rounded.GridView, "Pads", active = showPads) { showPads = !showPads }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (recording) "Tap to stop" else "Tap to record, or upload a sound you have",
                color = Rift.Haze, textAlign = TextAlign.Center,
            )
            if (denied) Text(
                "VoiceSpace needs the microphone to record. Allow it in Settings → Apps → VoiceSpace → Permissions.",
                color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
            )
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SideButton(icon: ImageVector, label: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) =
    app.voicespace.ui.common.RiftOrbButton(icon, label, onClick, active = active, enabled = enabled)


// ── 2. Looks: swipe and hear it live ──────────────────────────────────────────────────────

private enum class Tool { MUSIC, PADS, TRIM, MORE }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LooksScreen(ui: RecordUi, vm: RecordViewModel, onNext: () -> Unit, onClose: () -> Unit) {
    val row = SoundChoice.all
    val selected = SoundChoice.indexOf(ui.scene, ui.look)
    val pager = rememberPagerState(initialPage = selected) { row.size }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { vm.choose(row[it]) }
    }
    // Undo (or anything else) can change the choice; follow it.
    LaunchedEffect(selected) { if (pager.settledPage != selected) pager.scrollToPage(selected) }
    // Saved, so a sheet that opened the file picker is back (and gets the picked file) even if
    // the screen was rebuilt while the picker was open.
    var tool by rememberSaveable { mutableStateOf<Tool?>(null) }
    var studio by rememberSaveable { mutableStateOf(false) }
    if (studio) StudioScreen(ui, vm, onClose = { studio = false }, onOpenMusic = { studio = false; tool = Tool.MUSIC })

    Box(Modifier.fillMaxSize().background(Rift.Void)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            val choice = row[page]
            val current = page == pager.settledPage
            // While you swipe, every page moves; the one you land on moves with your real sound.
            val style = if (current) ui.style else choice.style
            val palette = if (current) ui.palette else choice.palette
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClickLabel = if (ui.looping) "Pause" else "Play",
                ) { vm.togglePreview() },
            ) {
                VoiceVisual(
                    style = style, palette = palette,
                    levels = {
                        val pos = vm.livePositionMs()
                        val env = vm.ui.value.envelope
                        if (current && pos != null && env != null) env.at(pos) else demoLevels()
                    },
                    progress = {
                        val pos = vm.livePositionMs() ?: 0
                        pos.toFloat() / vm.ui.value.let { if (it.mixMs > 0) it.mixMs else it.trimmedMs }.coerceAtLeast(1)
                    },
                    waveform = ui.waveform, modifier = Modifier.fillMaxSize(),
                )
                Column(
                    // The same room on both sides (the tool buttons are on the right), so it's truly centred.
                    Modifier.align(Alignment.TopCenter).padding(top = 92.dp, start = 72.dp, end = 72.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (choice is SoundChoice.Scene) "SCENE" else "VOICE",
                        color = Rift.Cyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp,
                    )
                    app.voicespace.ui.common.RiftGlyph(choice.icon, null, size = 40.dp, glow = true)
                    Text(choice.label, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, color = Color.White, textAlign = TextAlign.Center)
                    Text(choice.line, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, textAlign = TextAlign.Center)
                    if (choice.isAnonymous) Text(
                        "Disguise makes you harder to recognise, but it doesn't guarantee anonymity: what you say can still identify you.",
                        color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Top: close · Pro sound · undo; then where you are in the row, and "Mixing…".
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Discard", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                ProSoundSwitch(on = ui.magic, onToggle = vm::toggleMagic)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = vm::undo, enabled = ui.canUndo) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (ui.canUndo) Color.White else Color.White.copy(alpha = 0.3f))
                }
            }
            RowPosition(pager.currentPage, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
            androidx.compose.animation.AnimatedVisibility(ui.rendering, Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(12.dp), color = Rift.Cyan, strokeWidth = 2.dp)
                    Text("  Mixing…", color = Color.White, fontSize = 12.sp)
                }
            }
        }

        if (!ui.looping) Box(
            Modifier.align(Alignment.Center).size(84.dp).background(Color.Black.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(52.dp)) }

        // Right: four tools.
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SideButton(Icons.Rounded.LibraryMusic, "Music", active = ui.audio.bed != null || ui.audio.ambience != null) { tool = Tool.MUSIC }
            SideButton(Icons.Rounded.GridView, "Pads", active = ui.audio.sounds.isNotEmpty()) { tool = Tool.PADS }
            SideButton(Icons.Rounded.ContentCut, "Trim", active = ui.trimStartMs > 0 || ui.trimEndMs < ui.clipMs) { tool = Tool.TRIM }
            SideButton(Icons.Rounded.MoreHoriz, "More") { tool = Tool.MORE }
        }

        // Bottom: where you are in the loop, retake, next.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp)) {
            Text("Swipe ← → for scenes and voices",
                color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp))
            LinearProgressIndicator(
                progress = { ((ui.previewPositionMs ?: 0).toFloat() / (if (ui.mixMs > 0) ui.mixMs else ui.trimmedMs).coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = Rift.Cyan, trackColor = Color.White.copy(alpha = 0.2f), drawStopIndicator = {},
            )
            ui.error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            ui.notice?.let {
                LaunchedEffect(it) { kotlinx.coroutines.delay(5_000); vm.clearNotice() }
                Text(it, color = Rift.Cyan, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = vm::discard) {
                    Icon(Icons.Rounded.Refresh, null, tint = Color.White); Text("  Retake", color = Color.White)
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.clip(RoundedCornerShape(28.dp))
                        .background(Brush.horizontalGradient(listOf(Rift.Violet, Rift.Magenta)))
                        .clickable(enabled = ui.trimmedMs >= PostRepository.MIN_DURATION_MS, onClick = onNext)
                        .padding(horizontal = 32.dp, vertical = 14.dp)
                        .semantics { role = Role.Button },
                ) { Text("Next", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
            }
        }
    }

    tool?.let { t -> ToolSheet(t, ui, vm, onDismiss = { tool = null }, onOpenStudio = { tool = null; studio = true }) }
}

/** "Pro sound ✓": clean-up, even volume and Punch in one switch. On by default. */
@Composable
private fun ProSoundSwitch(on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (on) Brush.horizontalGradient(listOf(Rift.Violet, Rift.Magenta)) else Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.45f))))
            .border(1.dp, if (on) Rift.Cyan.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.3f), RoundedCornerShape(50))
            .toggleable(value = on, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (on) Icons.Rounded.Check else Icons.Rounded.AutoFixHigh, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(" Pro sound", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** "SCENES · VOICES" with dots for the group you're in. */
@Composable
private fun RowPosition(page: Int, modifier: Modifier = Modifier) {
    val inScenes = page < SoundChoice.sceneCount
    val count = if (inScenes) SoundChoice.sceneCount else SoundChoice.all.size - SoundChoice.sceneCount
    val index = if (inScenes) page else page - SoundChoice.sceneCount
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SCENES", fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold, color = if (inScenes) Color.White else Color.White.copy(alpha = 0.4f))
            Text("  ·  ", fontSize = 10.sp, color = Color.White.copy(alpha = 0.4f))
            Text("VOICES", fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold, color = if (!inScenes) Color.White else Color.White.copy(alpha = 0.4f))
        }
        Row(Modifier.padding(top = 4.dp)) {
            repeat(count) { i ->
                Box(Modifier.padding(2.dp).size(if (i == index) 7.dp else 4.dp).clip(CircleShape)
                    .background(if (i == index) Rift.Cyan else Color.White.copy(alpha = 0.4f)))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolSheet(tool: Tool, ui: RecordUi, vm: RecordViewModel, onDismiss: () -> Unit, onOpenStudio: () -> Unit) {
    // Opens straight to full height, and scrolls when the controls are taller than the screen
    // (a sheet taller than the screen that can't scroll jitters at the top).
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Rift.Deep, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            when (tool) {
                Tool.MUSIC -> MusicPanel(ui, vm, onOpenStudio)
                Tool.PADS -> {
                    SheetTitle("Soundboard", "Tap a pad while it plays to drop the sound in right there. Long-press to swap a pad.")
                    PadGrid(ui, vm, big = false)
                    if (ui.audio.sounds.isNotEmpty()) {
                        Text("In your clip (tap to remove)", color = Rift.Haze, modifier = Modifier.padding(top = 12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ui.audio.sounds.forEachIndexed { i, p ->
                                val snd = Sound.from(p.soundKey)
                                AssistChip(onClick = { vm.removeSound(i) },
                                    leadingIcon = { app.voicespace.ui.common.RiftGlyph(snd?.icon ?: Icons.Rounded.GraphicEq, null, size = 16.dp) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, "Remove", modifier = Modifier.size(16.dp)) },
                                    label = { Text(Formatters.duration(p.atMs)) })
                            }
                        }
                    }
                }
                Tool.TRIM -> {
                    SheetTitle("Trim", "Drag the ends to keep the best part.")
                    TrimPanel(ui, vm)
                }
                Tool.MORE -> {
                    SheetTitle("Visual", "How your post moves on screen.")
                    ChipRow(VisualStyle.entries, selected = ui.style, label = { it.label }, onSelect = vm::setStyle, enabled = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp)) {
                        VisualPalette.entries.forEach { p ->
                            val sel = p == ui.palette
                            Box(
                                Modifier.size(42.dp).clip(CircleShape).background(Brush.linearGradient(listOf(p.primary, p.accent)))
                                    .border(if (sel) 3.dp else 0.dp, Color.White, CircleShape)
                                    .clickable { vm.setPalette(p) }
                                    .semantics { contentDescription = "${p.label} colours" + if (sel) ", selected" else "" },
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .background(Brush.horizontalGradient(listOf(Rift.Nebula, Rift.NebulaHigh)))
                            .border(1.dp, Rift.Cyan.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                            .clickable(onClickLabel = "Open the studio", onClick = onOpenStudio)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        app.voicespace.ui.common.RiftGlyph(Icons.Rounded.Tune, null, size = 26.dp, glow = true)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("Studio", fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Rift.Starlight)
                            Text("Faders, clean-up, tone, echo and fine ducking. For when you want full control.", color = Rift.Muted, fontSize = 12.sp)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Rift.Haze)
                    }
                }
            }
        }
    }
}

/** The one place to choose music and ambience. Fine ducking settings live in the Studio. */
@Composable
private fun MusicPanel(ui: RecordUi, vm: RecordViewModel, onOpenStudio: () -> Unit) {
    SheetTitle("Music & ambience", "Music goes down while you talk and comes back up when you pause.")
    val pickBed = rememberAudioPicker { uri, name -> vm.importBed(uri, name) }
    val key = ui.audio.bed?.soundKey
    Text("Music", color = Rift.Haze, fontWeight = FontWeight.Medium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(selected = key == null, onClick = { vm.setBed(null) }, label = { Text("None") })
        Sound.beds.forEach { b ->
            FilterChip(selected = key == b.key, onClick = { vm.setBed(b) },
                leadingIcon = { app.voicespace.ui.common.RiftGlyph(b.icon, null, size = 16.dp) },
                label = { Text(b.label + (b.mood?.let { m -> " · ${m.label}" } ?: "")) })
        }
        ui.customBedName?.let { n -> FilterChip(selected = key == CUSTOM_BED, onClick = vm::useCustomBed,
            leadingIcon = { app.voicespace.ui.common.RiftGlyph(Icons.Rounded.MusicNote, null, size = 16.dp) }, label = { Text(n) }) }
        AssistChip(onClick = pickBed, enabled = !ui.importing,
            leadingIcon = { app.voicespace.ui.common.RiftGlyph(Icons.Rounded.FolderOpen, null, size = 16.dp) },
            label = { Text(if (ui.importing) "Loading…" else "From my phone") })
    }
    ui.audio.bed?.let { bed -> LabeledSlider("Music volume", bed.volume, 0f..MAX_FADER, vm::setBedVolume) }

    Text("Ambience", color = Rift.Haze, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 14.dp))
    val amb = ui.audio.ambience?.soundKey
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(selected = amb == null, onClick = { vm.setAmbience(null) }, label = { Text("None") })
        Sound.ambiences.forEach { a -> FilterChip(selected = amb == a.key, onClick = { vm.setAmbience(a) },
            leadingIcon = { app.voicespace.ui.common.RiftGlyph(a.icon, null, size = 16.dp) }, label = { Text(a.label) }) }
    }
    ui.audio.ambience?.let { a -> LabeledSlider("Ambience volume", a.volume, 0f..MAX_FADER, vm::setAmbienceVolume) }

    if (ui.audio.bed != null || ui.audio.ambience != null) {
        DuckingControls(ui, vm, simple = true)
        TextButton(onClick = onOpenStudio) { Text("More ducking options in the Studio") }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, valueText: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Rift.Haze, fontSize = 13.sp, modifier = Modifier.weight(1f))
        valueText?.let { Text(it, color = Rift.Muted, fontSize = 12.sp) }
    }
    androidx.compose.material3.Slider(value = value, onValueChange = onChange, valueRange = range)
}

/** On/off, how much, how fast, and the curve itself, drawn under the voice. */
@Composable
internal fun DuckingControls(ui: RecordUi, vm: RecordViewModel, simple: Boolean = false) {
    val d = ui.audio.duck
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Radio ducking", color = Rift.Starlight, fontWeight = FontWeight.SemiBold)
            Text("You talk: music goes down. You stop: it comes back up.", color = Rift.Muted, fontSize = 12.sp)
        }
        androidx.compose.material3.Switch(checked = d.on, onCheckedChange = { on -> vm.setDuck { it.copy(on = on) } })
    }
    if (!d.on) return
    // The curve: full height = full music. It dips where you speak.
    if (ui.duckCurve.isNotEmpty()) {
        val curve = ui.duckCurve
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(56.dp).padding(vertical = 6.dp).clip(RoundedCornerShape(8.dp)).background(Rift.Nebula)) {
            // Drawn on the finished mix's timeline: music intro, your kept voice, outro.
            val w = size.width / curve.size
            val mixMs = ui.mixMs.coerceAtLeast(1).toFloat()
            ui.waveform.takeIf { it.isNotEmpty() && ui.clipMs > 0 }?.let { bars ->
                val barMs = ui.clipMs.toFloat() / bars.size
                val bw = size.width * barMs / mixMs
                bars.forEachIndexed { i, v ->
                    val t = i * barMs
                    if (t < ui.trimStartMs || t >= ui.trimEndMs) return@forEachIndexed
                    val x = (ui.introMs + t - ui.trimStartMs) / mixMs * size.width
                    drawRect(Rift.Cyan.copy(alpha = 0.25f), androidx.compose.ui.geometry.Offset(x, size.height * (1 - v)), androidx.compose.ui.geometry.Size(bw * 0.7f, size.height * v))
                }
            }
            val path = androidx.compose.ui.graphics.Path()
            curve.forEachIndexed { i, g ->
                val x = i * w; val y = size.height * (1 - g) * 0.9f + 2f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Rift.Magenta, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
        }
        Text("Pink line = music level. Blue = your voice.", color = Rift.Muted, fontSize = 11.sp)
    }
    if (simple) return
    LabeledSlider(
        "How much", -d.depthDb, -app.voicespace.audio.dsp.DuckSettings.MAX_DB..-app.voicespace.audio.dsp.DuckSettings.MIN_DB,
        { vm.setDuckDepth(-it) }, valueText = "${d.depthDb.toInt()} dB",
    )
    Text("How fast", color = Rift.Haze, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        app.voicespace.audio.dsp.DuckSpeed.entries.forEach { sp ->
            FilterChip(selected = d.speed == sp, onClick = { vm.setDuck { it.copy(speed = sp) } }, label = { Text(sp.label) })
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Checkbox(checked = d.introOutro, onCheckedChange = { on -> vm.setDuck { it.copy(introOutro = on) } })
        Text("Music intro and outro (plays before you start and after you finish)", color = Rift.Haze, fontSize = 13.sp)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Checkbox(checked = d.effects, onCheckedChange = { on -> vm.setDuck { it.copy(effects = on) } })
        Text("Duck sound effects too", color = Rift.Haze, fontSize = 13.sp)
    }
}

/** 12 pads, 4 × 3. Long-press one to choose its sound. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PadGrid(ui: RecordUi, vm: RecordViewModel, big: Boolean) {
    var editing by remember { mutableStateOf<Int?>(null) }
    val view = androidx.compose.ui.platform.LocalView.current // a small tick on every tap, so you feel it land
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ui.pads.chunked(4).forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { c, key ->
                    val index = r * 4 + c
                    val snd = Sound.from(key)
                    val hit = ui.padHit == key
                    Column(
                        Modifier.weight(1f).height(if (big) 64.dp else 72.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (hit) Brush.radialGradient(listOf(Rift.Cyan, Rift.Violet)) else Brush.linearGradient(listOf(Rift.Nebula, Rift.NebulaHigh)))
                            .border(1.dp, if (hit) Rift.Cyan else Rift.Starlight.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                            .combinedClickable(
                                onClick = {
                                    // Not while recording out loud: the mic would hear the buzz.
                                    if (ui.phase != RecordPhase.RECORDING || ui.headphones) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                    vm.firePad(key)
                                },
                                onLongClick = { editing = index },
                            )
                            .semantics { contentDescription = "${snd?.label ?: key} pad"; role = Role.Button },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        app.voicespace.ui.common.RiftGlyph(snd?.icon ?: Icons.Rounded.GraphicEq, null, size = 22.dp, brush = if (hit) androidx.compose.ui.graphics.SolidColor(Color.White) else app.voicespace.ui.common.RiftLight)
                        Text(snd?.label ?: key, color = Color.White, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    editing?.let { i ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Pad ${i + 1}") },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Sound.effects.forEach { snd ->
                        FilterChip(selected = ui.pads.getOrNull(i) == snd.key, onClick = { vm.setPad(i, snd.key); editing = null },
                            leadingIcon = { app.voicespace.ui.common.RiftGlyph(snd.icon, null, size = 16.dp) }, label = { Text(snd.label) })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text("Done") } },
        )
    }
}

/** Under the pads on the recording screen: what happens to a tap, and whether you'll hear it now. */
@Composable
private fun PadHint(ui: RecordUi, recording: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (recording && ui.livePadCount > 0) {
            Text(
                if (ui.livePadCount == 1) "1 pad added" else "${ui.livePadCount} pads added",
                color = Rift.Cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        val silent = recording && !ui.headphones
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Icon(
                if (silent) Icons.Rounded.HeadsetOff else Icons.Rounded.Headphones, null,
                tint = if (silent) Rift.Starlight else Rift.Muted, modifier = Modifier.size(16.dp),
            )
            Text(
                when {
                    silent -> "  Silent while you record, so the mic doesn't catch them. They're added where you tap; you'll hear them when you play it back."
                    recording -> "  You hear pads in your headphones. They're added where you tap."
                    else -> "  Tap pads while you record: they're added where you tap. Use headphones to hear them as you go."
                },
                color = if (silent) Rift.Starlight else Rift.Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SheetTitle(title: String, line: String) {
    Text(title, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Rift.Starlight)
    Text(line, color = Rift.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
}

@Composable
private fun TrimPanel(ui: RecordUi, vm: RecordViewModel) {
    val clip = ui.clipMs.coerceAtLeast(1)
    Box(Modifier.fillMaxWidth().height(64.dp)) {
        val keepStart = ui.trimStartMs.toFloat() / clip
        val keepEnd = ui.trimEndMs.toFloat() / clip
        Waveform(
            bars = ui.waveform.mapIndexed { i, v -> val at = (i + 0.5f) / ui.waveform.size; if (at < keepStart || at > keepEnd) v * 0.35f else v },
            // The loop plays the finished mix: take off the music intro, and hold at the ends.
            progress = ui.previewPositionMs?.let { (ui.trimStartMs + (it - ui.introMs).coerceIn(0, ui.trimmedMs)).toFloat() / clip } ?: 0f,
            playedColor = Rift.Cyan, idleColor = Rift.Cyan.copy(alpha = 0.35f), modifier = Modifier.fillMaxSize(),
        )
    }
    RangeSlider(
        value = ui.trimStartMs.toFloat()..ui.trimEndMs.toFloat(),
        onValueChange = { r -> vm.setTrim(r.start.toLong(), r.endInclusive.toLong()) },
        valueRange = 0f..clip.toFloat(),
        modifier = Modifier.systemGestureExclusion(), // keep the back gesture off the handles
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(Formatters.duration(ui.trimStartMs), color = Rift.Haze, fontSize = 12.sp)
        Text("Length ${Formatters.duration(ui.trimmedMs)}", color = Rift.Starlight, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(Formatters.duration(ui.trimEndMs), color = Rift.Haze, fontSize = 12.sp)
    }
    if (ui.trimmedMs < PostRepository.MIN_DURATION_MS) Text("Keep at least 1 second.", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
}

// ── 3. Details and post ───────────────────────────────────────────────────────────────────

@Composable
private fun DetailsScreen(ui: RecordUi, vm: RecordViewModel, onBack: () -> Unit) {
    val busy = ui.phase == RecordPhase.PUBLISHING
    Column(Modifier.fillMaxSize().background(Rift.Void).imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = onBack, enabled = !busy) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to editing", tint = Color.White) }
            Text("Post", fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = Rift.Starlight)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 96.dp, height = 140.dp).clip(RoundedCornerShape(16.dp)).clickable { vm.togglePreview() }) {
                    VoiceVisual(
                        style = ui.style, palette = ui.palette,
                        levels = { val p = vm.livePositionMs(); val e = vm.ui.value.envelope; if (p != null && e != null) e.at(p) else demoLevels() },
                        progress = { 0f }, waveform = ui.waveform, modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        app.voicespace.ui.common.RiftGlyph(ui.look.icon, null, size = 18.dp)
                        Text(ui.look.label, color = Rift.Starlight, fontWeight = FontWeight.SemiBold)
                    }
                    Text(Formatters.duration(ui.trimmedMs), color = Rift.Muted)
                    Text(if (ui.looping) "Tap to pause" else "Tap to listen", color = Rift.Cyan, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = ui.title, onValueChange = vm::onTitle, enabled = !busy, singleLine = true,
                label = { Text("Say what it's about (optional)") },
                supportingText = { Text("${ui.title.length} / ${PostRepository.TITLE_MAX}") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Text("Post to", color = Rift.Haze, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                ui.communities.forEach { c ->
                    FilterChip(
                        selected = c.id == ui.communityId, enabled = !busy, onClick = { vm.selectCommunity(c.id) },
                        leadingIcon = { CommunityIcon(c.iconUrl, c.name, 20.dp) }, label = { Text(c.name) },
                    )
                }
            }
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        }
        Column(Modifier.padding(20.dp)) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(if (ui.canPublish) Brush.horizontalGradient(listOf(Rift.Violet, Rift.Magenta)) else Brush.horizontalGradient(listOf(Rift.Nebula, Rift.Nebula)))
                    .clickable(enabled = ui.canPublish && !ui.rendering && !busy, onClick = vm::publish)
                    .padding(vertical = 16.dp)
                    .semantics { role = Role.Button },
                contentAlignment = Alignment.Center,
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                else Text(if (ui.communityId == null) "Pick a community" else "Post", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
            Text(
                "Effects are applied on your phone. Only the finished clip is uploaded.",
                color = Rift.Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
internal fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, enabled: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        items.forEach { item ->
            FilterChip(selected = item == selected, onClick = { onSelect(item) }, label = { Text(label(item)) }, enabled = enabled)
        }
    }
}

/** Gentle fake levels so the style can be judged before previewing. */
private fun demoLevels(): app.voicespace.audio.VisualEnvelope.Levels {
    val t = System.nanoTime() / 1e9
    fun w(speed: Double, phase: Double) = (0.45 + 0.3 * kotlin.math.sin(t * speed + phase)).toFloat()
    return app.voicespace.audio.VisualEnvelope.Levels(w(2.1, 0.0), w(1.3, 1.0), w(2.9, 2.0), w(4.1, 3.0))
}
