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
}
