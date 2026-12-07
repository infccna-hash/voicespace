package app.voicespace.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import app.voicespace.ui.theme.Rift
import kotlin.math.abs
import kotlin.random.Random

/**
 * The VoiceSpace mark: a flat line (our world) passes through a glowing portal and comes out as a
 * living sound wave. Drawn in a 200×200 design box, scaled to whatever size it's given.
 */
@Composable
fun RiftLogo(modifier: Modifier = Modifier, description: String? = "VoiceSpace logo") {
    val wave = remember { PathParser().parsePathString(LOGO_WAVE).toPath() }
    Canvas(modifier.then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val k = size.minDimension / 200f
        translate((size.width - 200f * k) / 2, (size.height - 200f * k) / 2) {
            scale(k, k, pivot = Offset.Zero) {
                drawCircle(
                    Brush.radialGradient(listOf(Rift.Violet.copy(alpha = 0.7f), Color.Transparent), Offset(100f, 100f), 70f),
                    70f, Offset(100f, 100f),
                )
                portalRings(Offset(100f, 100f), listOf(Triple(86f, 34f, 5f), Triple(64f, 24f, 3.5f), Triple(42f, 15f, 2.5f)))
                drawPath(wave, Rift.Starlight, style = Stroke(4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

private const val LOGO_WAVE =
    "M8 104 H56 C62 104 62 92 68 92 S74 118 80 118 S86 74 92 74 S98 132 104 132 S110 64 116 64 " +
        "S122 128 128 128 S134 84 140 84 S146 112 152 112 S158 98 164 98 H192"

/** Tilted, spectrum-coloured ellipses: (rx, ry, stroke) each, outermost first, fading inwards. */
fun DrawScope.portalRings(c: Offset, rings: List<Triple<Float, Float, Float>>, tilt: Float = -18f, alpha: Float = 1f) {
    rotate(tilt, pivot = c) {
        rings.forEachIndexed { i, (rx, ry, w) ->
            drawOval(
                brush = Brush.linearGradient(Rift.spectrum, Offset(c.x - rx, c.y - ry), Offset(c.x + rx, c.y + ry)),
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2, ry * 2),
                alpha = alpha * (1f - i * 0.25f).coerceAtLeast(0.3f),
                style = Stroke(w),
            )
        }
    }
}

/** The void every screen floats in: near-black with a soft nebula glow and a few faint stars. */
fun Modifier.riftBackground(glowAt: Offset = Offset(0.5f, 0.0f)): Modifier = this
    .background(Rift.Void)
    .drawBehind {
        val centre = Offset(size.width * glowAt.x, size.height * glowAt.y)
        drawRect(Brush.radialGradient(listOf(Rift.Nebula, Color.Transparent), centre, size.maxDimension * 0.75f))
        val rnd = Random(7)
        repeat(40) {
            drawCircle(
                Rift.Starlight.copy(alpha = 0.15f + rnd.nextFloat() * 0.35f),
                radius = 0.6f + rnd.nextFloat() * 1.4f,
                center = Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height),
            )
        }
    }

@Composable
fun RiftBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.fillMaxSize().riftBackground(), content = content)

// ── Community sigils ──────────────────────────────────────────────────────────────────────

/** Sigil colours: each pairs a ring colour with its inner glow. */
private val SigilHues = listOf(Rift.Cyan, Rift.Violet, Rift.Magenta, Color(0xFF7CFFB2), Color(0xFFFFB86B))

/** Symbols on a 24×24 grid, drawn as strokes. Picked by keywords in the community's name. */
private val SigilGlyphs: List<Pair<List<String>, String>> = listOf(
    listOf("night", "dream", "sleep") to "M15 4a8 8 0 1 0 5 13A7 7 0 0 1 15 4z",
    listOf("shower", "water", "rain") to "M12 4c3 4 5 7 5 9a5 5 0 0 1-10 0c0-2 2-5 5-9z",
    listOf("music", "song", "band", "indie music") to "M9 18V6l10-2v12M9 18a2 2 0 1 1-4 0a2 2 0 1 1 4 0M19 16a2 2 0 1 1-4 0a2 2 0 1 1 4 0",
    listOf("producer", "beat", "mix", "dj") to "M6 4v16M12 4v16M18 4v16M4 8h4M10 15h4M16 10h4",
    listOf("stand-up", "comedy", "joke", "podcast") to "M9 3h6v10a3 3 0 0 1-6 0zM12 16v5M8 21h8",
    listOf("tech", "dev", "code", "ai") to "M7 7h10v10H7zM10 3v4M14 3v4M10 17v4M14 17v4M3 10h4M3 14h4M17 10h4M17 14h4",
    listOf("gaming", "game") to "M6 9h12a3 3 0 0 1 3 3v2a3 3 0 0 1-5 2l-1-1H9l-1 1a3 3 0 0 1-5-2v-2a3 3 0 0 1 3-3zM8 11v3M6.5 12.5h3",
    listOf("book", "read", "writing", "poetry") to "M4 5a2 2 0 0 1 2-2h13v16H6a2 2 0 0 0-2 2zM4 21V5",
    listOf("film", "movie", "cinema", "tv") to "M4 9h16v11H4zM4 9l2-5h14l-2 5M9 4l-2 5M14 4l-2 5",
    listOf("space", "astro", "science") to "M12 7a5 5 0 1 0 0 10a5 5 0 1 0 0-10M3 15c3-1 15-6 18-9",
    listOf("mental", "health", "wellbeing", "support") to "M12 20s-7-4.5-7-10a4 4 0 0 1 7-2.5A4 4 0 0 1 19 10c0 5.5-7 10-7 10z",
    listOf("travel", "trip") to "M3 12l18-8-8 18-2-8z",
    listOf("language", "talk", "exchange") to "M4 5h10v7H8l-4 3zM10 15h6l4 3v-9h-3",
    listOf("league", "football", "soccer", "nfl", "sport") to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 8l3 2-1 4h-4l-1-4z",
    listOf("cook", "food", "recipe") to "M4 10h16v3a6 6 0 0 1-6 6h-4a6 6 0 0 1-6-6zM2 10h20M9 6c0-1 1-1 1-2M14 6c0-1 1-1 1-2",
    listOf("hustle", "business", "money", "startup") to "M4 18l6-6 4 4 6-8M15 8h5v5",
    listOf("london", "new york", "city", "paris") to "M3 21h18M5 21V9l4-3v15M9 21V4h6v17M15 21v-9h4v9",
)
/** For names no keyword matches: a few abstract symbols, picked by the name's hash. */
private val FallbackGlyphs = listOf(
    "M12 3l2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5z",
    "M12 4l8 8-8 8-8-8z",
    "M12 3a9 9 0 1 0 0 18M12 7a5 5 0 1 0 0 10",
    "M4 12h3l2-5 3 10 3-7 2 2h3",
)

private val glyphCache = HashMap<String, Path>()

private fun glyphFor(name: String): Path {
    val lower = name.lowercase()
    val d = SigilGlyphs.firstOrNull { (keys, _) -> keys.any { it in lower } }?.second
        ?: FallbackGlyphs[abs(lower.hashCode()) % FallbackGlyphs.size]
    return glyphCache.getOrPut(d) { PathParser().parsePathString(d).toPath() }
}

/**
 * A community's sigil: a dark orb with a portal ring in the community's own colour and a symbol
 * for its topic. Drawn, not downloaded, so it's sharp at any size and always matches the theme.
 */
@Composable
fun CommunitySigil(name: String, size: Dp, modifier: Modifier = Modifier) {
    val hue = SigilHues[abs(name.lowercase().hashCode()) % SigilHues.size]
    val glyph = remember(name) { glyphFor(name) }
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val c = Offset(s / 2, s / 2)
        drawCircle(Rift.Deep, s / 2, c)
        drawCircle(Rift.Starlight.copy(alpha = 0.08f), s / 2, c, style = Stroke(s / 84f))
        drawCircle(Brush.radialGradient(listOf(hue.copy(alpha = 0.32f), Color.Transparent), c, s * 0.42f), s * 0.42f, c)
        rotate(-18f, pivot = c) {
            drawOval(hue.copy(alpha = 0.9f), Offset(c.x - s * 0.405f, c.y - s * 0.155f), Size(s * 0.81f, s * 0.31f), style = Stroke(s * 0.03f))
        }
        val g = s * 0.43f / 24f
        translate(c.x - 12 * g, c.y - 12 * g) {
            scale(g, g, pivot = Offset.Zero) {
                drawPath(glyph, Rift.Starlight, style = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
