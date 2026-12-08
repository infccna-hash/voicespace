package app.voicespace.ui.record

import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.FilterChip

import androidx.compose.foundation.layout.FlowRow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.voicespace.audio.Sound
import app.voicespace.audio.dsp.Channel
import app.voicespace.audio.dsp.EqSettings
import app.voicespace.audio.dsp.Space
import app.voicespace.audio.dsp.VoiceEffect
import app.voicespace.domain.Formatters
import app.voicespace.ui.common.riftBackground
import app.voicespace.ui.theme.Rift
import app.voicespace.ui.theme.Unbounded
import kotlin.math.log10
import kotlin.math.roundToInt

/** A summary on the recorder that opens the studio. */
@Composable
internal fun StudioCard(ui: RecordUi, enabled: Boolean, onOpen: () -> Unit) {
    val a = ui.audio
    val parts = buildList {
        add(if (a.cleanUp.noise > 0) "Clean-up ${NOISE_LABELS[a.cleanUp.noise].lowercase()}" else "No noise reduction")
        if (a.effect != VoiceEffect.NONE) add(a.effect.label)
        if (!a.eq.isFlat) add("Filters")
        if (a.space != Space.DRY) add(a.space.label)
        if (a.sounds.isNotEmpty()) add("${a.sounds.size} sound${if (a.sounds.size == 1) "" else "s"}")
        a.bed?.let { b -> (Sound.from(b.soundKey)?.label ?: ui.customBedName)?.let { add(it) } }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Rift.Nebula, Rift.NebulaHigh)))
            .border(1.dp, Rift.Cyan.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClickLabel = "Open the sound studio", onClick = onOpen)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).background(Rift.Cyan.copy(alpha = 0.15f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.GraphicEq, null, tint = Rift.Cyan)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Sound studio", fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Rift.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val NOISE_LABELS = listOf("Off", "Light", "Medium", "Strong")

/** Full-screen sound studio. Every change re-processes in the background; Preview plays the result. */
@Composable
internal fun StudioScreen(ui: RecordUi, vm: RecordViewModel, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = onClose)
        val busy = ui.phase == RecordPhase.PUBLISHING
        val previewing = ui.previewPositionMs != null
        val a = ui.audio
        Column(Modifier.fillMaxSize().riftBackground().safeDrawingPadding()) {
            // Header
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to recorder") }
                Text("Sound studio", fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = vm::togglePreview, enabled = !busy && !ui.rendering, modifier = Modifier.padding(end = 12.dp)) {
                    Icon(if (previewing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Rift.Cyan)
                    Text(if (previewing) " Stop" else " Preview", color = Rift.Cyan)
                }
            }
            if (ui.rendering) LinearProgressIndicator(progress = { ui.renderProgress }, modifier = Modifier.fillMaxWidth(), color = Rift.Cyan)
            else Spacer(Modifier.height(4.dp))

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Timeline(ui, onRemove = vm::removeSound)

                // ── Mixing table
                Text("Mixing table", fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val bedSound = a.bed?.let { Sound.from(it.soundKey) }
                    ChannelStrip(
                        Channel.VOICE, "Your voice", a.mix.voice, Rift.Cyan, a, vm, Modifier.weight(1f),
                        onLevel = vm::setVoiceLevel,
                    )
                    ChannelStrip(
                        Channel.BACKGROUND, bedSound?.label ?: ui.customBedName?.takeIf { a.bed != null } ?: "None chosen", a.bed?.volume ?: 0f, Rift.Violet, a, vm, Modifier.weight(1f),
                        onLevel = vm::setBedVolume, enabled = a.bed != null,
                    )
                    ChannelStrip(
                        Channel.AMBIENCE, a.ambience?.let { Sound.from(it.soundKey)?.label } ?: "None chosen", a.ambience?.volume ?: 0f, Rift.Starlight, a, vm, Modifier.weight(1f),
                        onLevel = vm::setAmbienceVolume, enabled = a.ambience != null,
                    )
                    ChannelStrip(
                        Channel.EFFECTS, if (a.sounds.isEmpty()) "None added" else "${a.sounds.size} sound${if (a.sounds.size == 1) "" else "s"}",
                        a.mix.effects, Rift.Magenta, a, vm, Modifier.weight(1f),
                        onLevel = vm::setEffectsLevel, enabled = a.sounds.isNotEmpty(),
                    )
                }
                a.mix.solo?.let {
                    Text(
                        "Solo is on: you hear only ${it.label.lowercase()}. Solo is just for listening; your post gets the full mix.",
                        style = MaterialTheme.typography.bodySmall, color = Rift.Cyan,
                    )
                }

                // ── Punch
                Panel("Punch") {
                    Text("Evens out loud and quiet words so your voice sits forward, like radio.", style = MaterialTheme.typography.bodySmall, color = Rift.Muted)
                    androidx.compose.material3.Slider(value = a.punch, onValueChange = vm::setPunch)
                }

                // ── Clean-up
                Panel("Clean-up") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Noise reduction")
                        Text(NOISE_LABELS[a.cleanUp.noise], color = Rift.Cyan)
                    }
                    Slider(
                        value = a.cleanUp.noise.toFloat(), onValueChange = { vm.setNoise(it.roundToInt()) },
                        valueRange = 0f..3f, steps = 2, enabled = !busy, colors = riftSlider(),
                        modifier = Modifier.semantics { stateDescription = NOISE_LABELS[a.cleanUp.noise] },
                    )
                    Toggle("Remove rumble and hum", "Cuts traffic, wind and fridge noise below 80 Hz.", a.cleanUp.rumble, vm::setRumble, !busy)
                    Toggle("Soften harsh \"s\" sounds", null, a.cleanUp.deEss, vm::setDeEss, !busy)
                    Toggle("Even out the volume", "Brings every post to the same loudness.", a.cleanUp.level, vm::setLevel, !busy)
                }

                // ── Filters
                Panel("Filters") {
                    EqSlider("Bass", a.eq.bass, !busy) { vm.setEq(a.eq.copy(bass = it)) }
                    EqSlider("Warmth", a.eq.warmth, !busy) { vm.setEq(a.eq.copy(warmth = it)) }
                    EqSlider("Clarity", a.eq.clarity, !busy) { vm.setEq(a.eq.copy(clarity = it)) }
                    EqSlider("Air", a.eq.air, !busy) { vm.setEq(a.eq.copy(air = it)) }
                    if (!a.eq.isFlat) Text(
                        "Reset filters", color = Rift.Cyan, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clickable { vm.setEq(EqSettings()) }.padding(vertical = 8.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Space")
                    ChipRow(Space.entries, selected = a.space, label = { it.label }, onSelect = vm::setSpace, enabled = !busy)
                    if (a.space == Space.DIMENSION) Text(
                        "A shimmering echo that sounds like it travels through the rift.",
                        style = MaterialTheme.typography.bodySmall, color = Rift.Muted,
                    )
                }

                // ── Voice effect
                Panel("Voice effect") {
                    ChipRow(VoiceEffect.entries, selected = a.effect, label = { it.label }, onSelect = vm::setEffect, enabled = !busy)
                    if (a.effect == VoiceEffect.ANONYMOUS) Text(
                        "Anonymous makes your voice harder to recognise, but it can't guarantee nobody will know it's you. " +
                            "What you say can still identify you.",
                        style = MaterialTheme.typography.bodySmall, color = Rift.Magenta,
                    )
                }

                // ── Sound effects
                Panel("Sound effects") {
                    Text(
                        if (previewing) "Tap one to drop it in right now." else "Tap one to add it at the start, or tap while previewing to place it.",
                        style = MaterialTheme.typography.bodySmall, color = Rift.Muted,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Sound.effects.forEach { snd ->
                            AssistChip(onClick = { vm.addSound(snd) }, leadingIcon = { app.voicespace.ui.common.RiftGlyph(snd.icon, null, size = 16.dp) }, label = { Text(snd.label) }, enabled = !busy)
                        }
                    }
                }

                // ── Background
                Panel("Music & ambience") {
                    val pickBed = rememberAudioPicker { uri, name -> vm.importBed(uri, name) }
                    val bedKey = a.bed?.soundKey
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = bedKey == null, onClick = { vm.setBed(null) }, label = { Text("None") }, enabled = !busy)
                        Sound.beds.forEach { b ->
                            FilterChip(selected = bedKey == b.key, onClick = { vm.setBed(b) }, leadingIcon = { app.voicespace.ui.common.RiftGlyph(b.icon, null, size = 16.dp) }, label = { Text(b.label) }, enabled = !busy)
                        }
                        ui.customBedName?.let { name ->
                            FilterChip(selected = bedKey == CUSTOM_BED, onClick = vm::useCustomBed, leadingIcon = { app.voicespace.ui.common.RiftGlyph(androidx.compose.material.icons.Icons.Rounded.MusicNote, null, size = 16.dp) }, label = { Text(name) }, enabled = !busy)
                        }
                        AssistChip(
                            onClick = pickBed, enabled = !busy && !ui.importing,
                            leadingIcon = { app.voicespace.ui.common.RiftGlyph(androidx.compose.material.icons.Icons.Rounded.FolderOpen, null, size = 16.dp) },
                            label = { Text(if (ui.importing) "Loading…" else "From my phone") },
                        )
                    }
                    Text(
                        "Music loops under your voice. Set its level with the Music fader above.",
                        style = MaterialTheme.typography.bodySmall, color = Rift.Muted,
                    )
                    Text("Ambience", color = Rift.Haze, modifier = Modifier.padding(top = 10.dp))
                    val ambKey = a.ambience?.soundKey
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = ambKey == null, onClick = { vm.setAmbience(null) }, label = { Text("None") }, enabled = !busy)
                        Sound.ambiences.forEach { s ->
                            FilterChip(selected = ambKey == s.key, onClick = { vm.setAmbience(s) },
                                leadingIcon = { app.voicespace.ui.common.RiftGlyph(s.icon, null, size = 16.dp) }, label = { Text(s.label) }, enabled = !busy)
                        }
                    }
                    if (a.bed != null || a.ambience != null) DuckingControls(ui, vm)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** The processed clip's shape, the playhead while previewing, and the placed sounds (tap one to remove it). */
@Composable
private fun Timeline(ui: RecordUi, onRemove: (Int) -> Unit) {
    val env = ui.envelope
    val totalMs = env?.let { it.rms.size * 1000L / it.fps }?.coerceAtLeast(1) ?: ui.trimmedMs.coerceAtLeast(1)
    val bars = remember(env) {
        val rms = env?.rms ?: emptyList()
        if (rms.isEmpty()) List(60) { 0.05f }
        else List(60) { i ->
            val from = i * rms.size / 60; val to = maxOf(from + 1, (i + 1) * rms.size / 60).coerceAtMost(rms.size)
            (rms.subList(from, to).maxOrNull() ?: 0) / 100f
        }
    }
    val playhead = ui.previewPositionMs?.let { it.toFloat() / totalMs }
    val introMs = app.voicespace.audio.dsp.VoiceProcessor.introMs(app.voicespace.audio.AudioMath.msToSamples(ui.trimmedMs), ui.audio)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rift.Nebula.copy(alpha = 0.7f))
            .border(1.dp, Rift.Line, RoundedCornerShape(18.dp)).padding(14.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val w = size.width / bars.size
            bars.forEachIndexed { i, v ->
                val h = size.height * (0.08f + 0.92f * v)
                val played = playhead != null && (i + 0.5f) / bars.size <= playhead
                drawRoundRect(
                    if (played) Rift.Cyan else Rift.Violet.copy(alpha = 0.55f),
                    Offset(i * w + w * 0.15f, (size.height - h) / 2), Size(w * 0.7f, h), CornerRadius(w * 0.35f),
                )
            }
            // The music level (ducking): pink line, top = full music.
            if (ui.duckCurve.isNotEmpty() && ui.audio.duck.on) {
                val c = ui.duckCurve
                val path = androidx.compose.ui.graphics.Path()
                c.forEachIndexed { i, g ->
                    val x = size.width * i / (c.size - 1).coerceAtLeast(1); val y = size.height * (1 - g) * 0.9f + 2f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Rift.Magenta, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
            }
            playhead?.let { drawLine(Rift.Starlight, Offset(size.width * it, 0f), Offset(size.width * it, size.height), 2f) }
        }
        if (ui.audio.sounds.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().height(34.dp).padding(top = 6.dp)) {
            ui.audio.sounds.forEachIndexed { i, placed ->
                val snd = Sound.from(placed.soundKey) ?: return@forEachIndexed
                val x = maxWidth * ((placed.atMs + introMs).toFloat() / totalMs).coerceIn(0f, 0.8f)
                Row(
                    Modifier.offset(x = x).clip(RoundedCornerShape(50)).background(Rift.Magenta.copy(alpha = 0.2f))
                        .border(1.dp, Rift.Magenta.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .clickable(onClickLabel = "Remove ${snd.label}") { onRemove(i) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(snd.label, fontSize = 12.sp)
                    Icon(Icons.Rounded.Close, null, Modifier.size(14.dp).padding(start = 2.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(Formatters.duration(ui.previewPositionMs ?: 0), style = MaterialTheme.typography.labelSmall, color = Rift.Muted)
            Text(Formatters.duration(totalMs), style = MaterialTheme.typography.labelSmall, color = Rift.Muted)
        }
    }
}

/** One mixer channel: name, source, a vertical fader with its level in dB, Mute and Solo. */
@Composable
private fun ChannelStrip(
    channel: Channel,
    source: String,
    level: Float,
    glow: Color,
    audio: app.voicespace.audio.dsp.AudioSettings,
    vm: RecordViewModel,
    modifier: Modifier,
    onLevel: (Float) -> Unit,
    enabled: Boolean = true,
) {
    val muted = channel in audio.mix.muted
    val solo = audio.mix.solo == channel
    val audible = enabled && audio.mix.audible(channel)
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Rift.Nebula.copy(alpha = 0.7f))
            .border(1.dp, if (solo) glow else Rift.Line, RoundedCornerShape(18.dp))
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(channel.label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(source, fontSize = 11.sp, color = Rift.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        VerticalFader(
            value = level, max = MAX_FADER, glow = if (audible) glow else Rift.Muted, enabled = enabled,
            label = "${channel.label} level", onChange = onLevel, modifier = Modifier.height(150.dp).width(56.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(dbLabel(if (enabled) level else 0f), fontFamily = Unbounded, fontSize = 12.sp, color = if (audible) Rift.Starlight else Rift.Muted)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MixButton("M", "Mute ${channel.label}", muted, Rift.Magenta) { vm.toggleMute(channel) }
            MixButton("S", "Solo ${channel.label}", solo, Rift.Cyan) { vm.toggleSolo(channel) }
        }
    }
}

private fun dbLabel(v: Float): String =
    if (v < 0.01f) "−∞ dB" else (20 * log10(v)).roundToInt().let { if (it > 0) "+$it dB" else if (it < 0) "−${-it} dB" else "0 dB" }

@Composable
private fun MixButton(text: String, description: String, on: Boolean, colour: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 36.dp, height = 32.dp).clip(RoundedCornerShape(10.dp))
            .background(if (on) colour.copy(alpha = 0.25f) else Color.Transparent)
            .border(1.dp, if (on) colour else Rift.Starlight.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description; stateDescription = if (on) "On" else "Off" },
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) colour else Rift.Starlight) }
}

/** A mixing-desk fader: drag the cap up or down, or tap a spot. Works with TalkBack's volume keys. */
@Composable
private fun VerticalFader(
    value: Float,
    max: Float,
    glow: Color,
    enabled: Boolean,
    label: String,
    onChange: (Float) -> Unit,
    modifier: Modifier,
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    var dragValue by remember { mutableFloatStateOf(value) }
    Canvas(
        modifier
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..max)
                if (enabled) setProgress { v -> change(v.coerceIn(0f, max)); true }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { pos -> change(((1 - pos.y / size.height) * max).coerceIn(0f, max)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(onDragStart = { dragValue = current }) { c, drag ->
                    c.consume()
                    dragValue = (dragValue - drag.y / size.height * max).coerceIn(0f, max)
                    change(dragValue)
                }
            },
    ) {
        val track = 4.dp.toPx()
        val cx = size.width / 2
        drawRoundRect(Rift.Starlight.copy(alpha = 0.15f), Offset(cx - track / 2, 0f), Size(track, size.height), CornerRadius(track))
        // Unity (0 dB) mark.
        val unityY = size.height * (1 - 1f / max)
        drawLine(Rift.Starlight.copy(alpha = 0.3f), Offset(cx - 14.dp.toPx(), unityY), Offset(cx - 8.dp.toPx(), unityY), 2f)
        val y = size.height * (1 - value / max)
        drawRoundRect(
            Brush.verticalGradient(listOf(glow, glow.copy(alpha = 0.4f)), startY = y, endY = size.height),
            Offset(cx - track / 2, y), Size(track, size.height - y), CornerRadius(track),
        )
        val capW = 30.dp.toPx(); val capH = 16.dp.toPx()
        val top = (y - capH / 2).coerceIn(0f, size.height - capH)
        drawRoundRect(glow.copy(alpha = 0.35f), Offset(cx - capW / 2 - 3, top - 3), Size(capW + 6, capH + 6), CornerRadius(8.dp.toPx()))
        drawRoundRect(Rift.Starlight, Offset(cx - capW / 2, top), Size(capW, capH), CornerRadius(5.dp.toPx()))
    }
}

@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rift.Nebula.copy(alpha = 0.7f))
            .border(1.dp, Rift.Line, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}

@Composable
private fun Toggle(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Rift.Muted) }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun EqSlider(name: String, value: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name)
            val v = value.roundToInt()
            Text(if (v > 0) "+$v dB" else if (v < 0) "−${-v} dB" else "0 dB", color = Rift.Muted)
        }
        Slider(
            value = value, onValueChange = { onChange(it.roundToInt().toFloat()) },
            valueRange = -EqSettings.RANGE..EqSettings.RANGE, enabled = enabled, colors = riftSlider(),
        )
    }
}

@Composable
private fun riftSlider() = SliderDefaults.colors(thumbColor = Rift.Starlight, activeTrackColor = Rift.Cyan, inactiveTrackColor = Rift.Starlight.copy(alpha = 0.2f))
