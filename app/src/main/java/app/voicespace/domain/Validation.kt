package app.voicespace.domain

import java.time.LocalDate

/** Mirrors the database rules so users see problems before a round-trip. */
object HandleRules {
    const val MIN = 3
    const val MAX = 20
    private val pattern = Regex("^[a-z0-9_]{$MIN,$MAX}$")

    fun normalize(input: String): String = input.trim().removePrefix("@").lowercase()

    /** Returns an error message, or null if the handle is valid. */
    fun validate(handle: String): String? = when {
        handle.length < MIN -> "At least $MIN characters."
        handle.length > MAX -> "At most $MAX characters."
        !pattern.matches(handle) -> "Use lowercase letters, numbers and underscores only."
        else -> null
    }
}

object CommunityRules {
    const val NAME_MIN = 3
    const val NAME_MAX = 40
    const val DESCRIPTION_MAX = 500
    private val pattern = Regex("^[A-Za-z0-9][A-Za-z0-9 _&'-]*$")

    fun validateName(name: String): String? {
        val n = name.trim()
        return when {
            n.length < NAME_MIN -> "At least $NAME_MIN characters."
            n.length > NAME_MAX -> "At most $NAME_MAX characters."
            !pattern.matches(n) -> "Letters, numbers, spaces and _ & ' - only. Start with a letter or number."
            else -> null
        }
    }
}

object ProfileRules {
    const val BIO_MAX = 160
}

/**
 * 13+ age gate. Uses the same arithmetic as the SQL check in confirm_age()
 * (birth_date <= today - 13 years) so the client and server always agree,
 * including for 29 February birthdays.
 */
object AgeGate {
    const val MIN_AGE = 13L

    fun isOldEnough(birthDate: LocalDate, today: LocalDate): Boolean =
        !birthDate.isAfter(today.minusYears(MIN_AGE))
}
