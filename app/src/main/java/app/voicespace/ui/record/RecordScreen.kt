package app.voicespace.ui.record

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.voicespace.audio.Sound
import app.voicespace.audio.dsp.VoiceEffect
import app.voicespace.ui.visual.VisualPalette
import app.voicespace.ui.visual.VisualStyle
import app.voicespace.ui.visual.VoiceVisual
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicespace.data.post.PostRepository
import app.voicespace.domain.Formatters
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.common.PrimaryButton
import app.voicespace.ui.feed.Waveform

@Composable
fun RecordScreen(
    onPublished: (communityId: String) -> Unit,
    onDiscover: () -> Unit,
    onLeave: () -> Unit,
    vm: RecordViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var permissionDenied by remember { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) vm.startRecording()
    }
    val start = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.startRecording()
        } else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Going back with an unpublished recording asks first, so it isn't lost by accident.
    var confirmDiscard by remember { mutableStateOf(false) }
    BackHandler(enabled = ui.phase == RecordPhase.REVIEW || ui.phase == RecordPhase.RECORDING) { confirmDiscard = true }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this recording?") },
            text = { Text("It hasn't been published and will be lost.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; vm.stopRecording(); vm.discard(); onLeave() }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }

    LaunchedEffect(ui.published) {
        ui.published?.let { vm.clearPublished(); onPublished(it.communityId) }
    }

    when {
        !ui.communitiesLoaded -> LoadingBox()
        ui.communities.isEmpty() -> MessageBox(
            "Join a community first",
            "Voice posts go into a community. Join one you like, then come back to record.",
            Icons.Outlined.Groups,
            actionLabel = "Discover communities",
            onAction = onDiscover,
        )
        else -> Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("New voice post", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            CommunityPicker(ui, vm::selectCommunity, enabled = ui.phase != RecordPhase.PUBLISHING && ui.phase != RecordPhase.RECORDING)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = ui.title,
                onValueChange = vm::onTitle,
                label = { Text("Title (optional)") },
                supportingText = { Text("${ui.title.length} / ${PostRepository.TITLE_MAX}") },
                singleLine = true,
                enabled = ui.phase != RecordPhase.PUBLISHING,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))

            when (ui.phase) {
                RecordPhase.READY, RecordPhase.RECORDING -> RecorderPanel(ui, onStart = start, onStop = vm::stopRecording)
                RecordPhase.REVIEW, RecordPhase.PUBLISHING -> ReviewPanel(ui, vm)
            }

            if (permissionDenied) {
                Text(
                    "VoiceSpace needs the microphone to record. You can allow it in your phone's Settings → Apps → VoiceSpace → Permissions.",
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            ui.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommunityPicker(ui: RecordUi, onSelect: (String) -> Unit, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    val selected = ui.communities.firstOrNull { it.id == ui.communityId }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { if (enabled) open = it }) {
        OutlinedTextField(
            value = selected?.name ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text("Post to") },
            placeholder = { Text("Choose a community") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ui.communities.forEach { c ->
                DropdownMenuItem(text = { Text(c.name) }, onClick = { onSelect(c.id); open = false })
            }
        }
    }
}

@Composable
private fun RecorderPanel(ui: RecordUi, onStart: () -> Unit, onStop: () -> Unit) {
    val recording = ui.phase == RecordPhase.RECORDING
    val level by animateFloatAsState(if (recording) ui.level else 0f, label = "level")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            "${Formatters.duration(ui.elapsedMs)} / ${Formatters.duration(PostRepository.MAX_DURATION_MS)}",
            fontSize = 34.sp,
            fontWeight = FontWeight.Light,
        )
        Spacer(Modifier.height(24.dp))
        // The ring grows with the input level, so you can see the mic is picking you up.
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(180.dp)) {
            Box(
                Modifier.size((96 + 84 * level).dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (recording) 0.18f else 0f)),
            )
            FilledIconButton(
                onClick = if (recording) onStop else onStart,
                shape = CircleShape,
                modifier = Modifier.size(96.dp),
                colors = if (recording) IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
                else IconButtonDefaults.filledIconButtonColors(),
            ) {
                Icon(if (recording) Icons.Filled.Stop else Icons.Filled.Mic, if (recording) "Stop recording" else "Start recording",
                    Modifier.size(44.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (recording) "Recording… tap to stop" else "Tap to start recording. Up to 2 minutes.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReviewPanel(ui: RecordUi, vm: RecordViewModel) {
    val busy = ui.phase == RecordPhase.PUBLISHING
    val clip = ui.clipMs.coerceAtLeast(1)
    val previewing = ui.previewPositionMs != null
    Column(Modifier.fillMaxWidth()) {
        // ── Trim
        SectionTitle("Trim")
        Box(Modifier.fillMaxWidth().height(64.dp)) {
            // Bars outside the kept range are dimmed; the played part of a preview is highlighted.
            val keepStart = ui.trimStartMs.toFloat() / clip
            val keepEnd = ui.trimEndMs.toFloat() / clip
            Waveform(
                bars = ui.waveform.mapIndexed { i, v ->
                    val at = (i + 0.5f) / ui.waveform.size
                    if (at < keepStart || at > keepEnd) v * 0.35f else v
                },
                progress = ui.previewPositionMs?.let { (ui.trimStartMs + it).toFloat() / clip } ?: 0f,
                playedColor = MaterialTheme.colorScheme.primary,
                idleColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxSize(),
            )
        }
        RangeSlider(
            value = ui.trimStartMs.toFloat()..ui.trimEndMs.toFloat(),
            onValueChange = { r -> vm.setTrim(r.start.toLong(), r.endInclusive.toLong()) },
            valueRange = 0f..clip.toFloat(),
            enabled = !busy,
            // The handles sit near the screen edges, where the system back gesture lives.
            // Without this, dragging the start handle can close the screen.
            modifier = Modifier.systemGestureExclusion(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(Formatters.duration(ui.trimStartMs), style = MaterialTheme.typography.labelMedium)
            Text("Length ${Formatters.duration(ui.trimmedMs)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            Text(Formatters.duration(ui.trimEndMs), style = MaterialTheme.typography.labelMedium)
        }
        if (ui.trimmedMs < PostRepository.MIN_DURATION_MS) {
            Text("Keep at least 1 second.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        // ── Preview (with everything applied)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = vm::togglePreview, enabled = !busy && !ui.rendering, modifier = Modifier.weight(1f)) {
                Icon(if (previewing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null)
                Text(if (previewing) " Stop" else " Preview")
            }
            OutlinedButton(onClick = vm::discard, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Refresh, null)
                Text(" Re-record")
            }
        }
        if (ui.rendering) {
            LinearProgressIndicator(
                progress = { ui.renderProgress },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text("Applying…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ── Look: live preview of the visual
        Spacer(Modifier.height(20.dp))
        SectionTitle("Look")
        val env = ui.envelope
        VoiceVisual(
            style = ui.style,
            palette = ui.palette,
            levels = {
                val pos = ui.previewPositionMs
                if (pos != null && env != null) env.at(pos) else demoLevels()
            },
            progress = { ui.previewPositionMs?.let { it.toFloat() / ui.trimmedMs.coerceAtLeast(1) } ?: 0f },
            waveform = ui.waveform,
            modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(20.dp)),
        )
        Text(
            if (previewing) "This is what listeners will see." else "Tap Preview to see it move with your voice.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(8.dp))
        ChipRow(VisualStyle.entries, selected = ui.style, label = { it.label }, onSelect = vm::setStyle, enabled = !busy)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            VisualPalette.entries.forEach { p ->
                val selected = p == ui.palette
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(p.primary, p.accent)))
                        .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable(enabled = !busy) { vm.setPalette(p) }
                        .semantics { contentDescription = "${p.label} colours" + if (selected) ", selected" else "" },
                )
            }
        }

        // ── Sound
        Spacer(Modifier.height(20.dp))
        SectionTitle("Sound")
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Clean up", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Removes background noise and rumble, and evens out the volume.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = ui.audio.cleanUp, onCheckedChange = vm::setCleanUp, enabled = !busy)
        }
        Spacer(Modifier.height(8.dp))
        Text("Voice effect", style = MaterialTheme.typography.bodyLarge)
        ChipRow(VoiceEffect.entries, selected = ui.audio.effect, label = { it.label }, onSelect = vm::setEffect, enabled = !busy)
        if (ui.audio.effect == VoiceEffect.ANONYMOUS) {
            Text(
                "Anonymous makes your voice harder to recognise, but it can't guarantee nobody will know it's you. " +
                    "What you say can still identify you.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // ── Sound effects
        Spacer(Modifier.height(16.dp))
        Text("Sound effects", style = MaterialTheme.typography.bodyLarge)
        Text(
            if (previewing) "Tap one to drop it in right now." else "Tap one to add it at the start, or tap while previewing to place it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            Sound.effects.forEach { snd ->
                AssistChip(onClick = { vm.addSound(snd) }, label = { Text("${snd.emoji} ${snd.label}") }, enabled = !busy)
            }
        }
        ui.audio.sounds.forEachIndexed { i, placed ->
            val snd = Sound.from(placed.soundKey) ?: return@forEachIndexed
            InputChip(
                selected = false,
                onClick = { vm.removeSound(i) },
                label = { Text("${snd.emoji} ${snd.label} at ${Formatters.duration(placed.atMs)}") },
                trailingIcon = { Icon(Icons.Filled.Close, "Remove ${snd.label}", Modifier.size(18.dp)) },
                enabled = !busy,
            )
        }

        // ── Background
        Spacer(Modifier.height(12.dp))
        Text("Background", style = MaterialTheme.typography.bodyLarge)
        val bed = ui.audio.bed?.let { Sound.from(it.soundKey) }
        ChipRow(listOf<Sound?>(null) + Sound.beds, selected = bed, label = { it?.let { b -> "${b.emoji} ${b.label}" } ?: "None" },
            onSelect = vm::setBed, enabled = !busy)
        ui.audio.bed?.let { b ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Volume", style = MaterialTheme.typography.bodySmall)
                Slider(value = b.volume, onValueChange = vm::setBedVolume, valueRange = 0f..0.6f, enabled = !busy,
                    modifier = Modifier.weight(1f).padding(start = 12.dp))
            }
        }

        Spacer(Modifier.height(20.dp))
        PrimaryButton("Publish", vm::publish, enabled = ui.canPublish && !ui.rendering, loading = busy)
        Text(
            "Effects are applied on your phone. Only the finished clip is uploaded; the raw recording never leaves your phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, enabled: Boolean) {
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
