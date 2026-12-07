package app.voicespace.domain

import java.util.Locale

object Formatters {
    /** 999 → "999", 1200 → "1.2K", 10_000 → "10K", 2_500_000 → "2.5M". Always US digits. */
    fun count(n: Int): String {
        fun short(value: Double, suffix: String): String {
            val s = String.format(Locale.US, "%.1f", value)
            return (if (s.endsWith(".0")) s.dropLast(2) else s) + suffix
        }
        return when {
            n >= 999_950 -> short(n / 1_000_000.0, "M")
            n >= 1_000 -> short(n / 1_000.0, "K")
            else -> n.toString()
        }
    }

    /** 0 → "0:00", 75_400 → "1:15". */
    fun duration(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 500) / 1000
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    /** Short age of a post: "now", "5m", "3h", "2d", "4w", then the date. */
    fun ago(isoTimestamp: String, now: java.time.Instant = java.time.Instant.now()): String {
        val then = runCatching { java.time.OffsetDateTime.parse(isoTimestamp).toInstant() }.getOrNull() ?: return ""
        val secs = java.time.Duration.between(then, now).seconds.coerceAtLeast(0)
        return when {
            secs < 60 -> "now"
            secs < 3600 -> "${secs / 60}m"
            secs < 86_400 -> "${secs / 3600}h"
            secs < 7 * 86_400 -> "${secs / 86_400}d"
            secs < 5 * 7 * 86_400 -> "${secs / (7 * 86_400)}w"
            else -> then.atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
        }
    }
}
