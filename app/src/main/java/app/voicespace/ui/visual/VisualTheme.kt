package app.voicespace.ui.visual

import androidx.compose.ui.graphics.Color

/** How a post looks while it plays. Keys must match the check constraint on posts.visual_style. */
enum class VisualStyle(val key: String, val label: String) {
    RIFT("rift", "Rift"),
    BARS("bars", "Bars"),
    CIRCLE_PULSE("circle_pulse", "Circle pulse"),
    ORB("orb", "Orb"),
    PARTICLES("particles", "Particles"),
    AURORA("aurora", "Aurora"),
    NEON_WAVE("neon_wave", "Neon wave"),
    OSCILLOSCOPE("oscilloscope", "Retro scope"),
    MINIMAL("minimal", "Minimal");

    companion object {
        fun from(key: String?): VisualStyle = entries.firstOrNull { it.key == key } ?: MINIMAL
    }
}

/**
 * Colour theme: a background gradient (top → bottom) and three foreground colours.
 * Keys must match the check constraint on posts.visual_palette (migration 07).
 */
enum class VisualPalette(
    val key: String,
    val label: String,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val primary: Color,
    val secondary: Color,
    val accent: Color,
) {
    DEFAULT("default", "Rift", Color(0xFF07060F), Color(0xFF1A1238), Color(0xFF8B6CFF), Color(0xFF4DEBFF), Color(0xFFFF4FD8)),
    SUNSET("sunset", "Sunset", Color(0xFF2B0F1E), Color(0xFF5C1F2E), Color(0xFFFF7A45), Color(0xFFFFC15E), Color(0xFFFF4D8D)),
    OCEAN("ocean", "Ocean", Color(0xFF041B2D), Color(0xFF07385A), Color(0xFF1FB6FF), Color(0xFF6EF2E1), Color(0xFF4D7CFF)),
    FOREST("forest", "Forest", Color(0xFF0A1F14), Color(0xFF123824), Color(0xFF4CD787), Color(0xFFC4F08A), Color(0xFF2EC4B6)),
    NEON("neon", "Neon", Color(0xFF07020F), Color(0xFF120624), Color(0xFF00F0FF), Color(0xFFFF00E5), Color(0xFFFAFF00)),
    MONO("mono", "Mono", Color(0xFF101010), Color(0xFF242424), Color(0xFFF2F2F2), Color(0xFF9E9E9E), Color(0xFFFFFFFF)),
    CANDY("candy", "Candy", Color(0xFF2A1033), Color(0xFF3D1A4F), Color(0xFFFF8AD8), Color(0xFF8AE1FF), Color(0xFFFFF27A)),
    EMBER("ember", "Ember", Color(0xFF1A0705), Color(0xFF3A0F08), Color(0xFFFF5A1F), Color(0xFFFFB238), Color(0xFFFF2E2E));

    companion object {
        fun from(key: String?): VisualPalette = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
