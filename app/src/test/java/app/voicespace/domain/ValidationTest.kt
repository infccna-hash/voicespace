package app.voicespace.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AgeGateTest {
    private val today = LocalDate.of(2026, 12, 7)

    @Test fun `exactly 13 today passes`() = assertTrue(AgeGate.isOldEnough(LocalDate.of(2013, 12, 7), today))
    @Test fun `13 tomorrow fails`() = assertFalse(AgeGate.isOldEnough(LocalDate.of(2013, 12, 8), today))
    @Test fun `adult passes`() = assertTrue(AgeGate.isOldEnough(LocalDate.of(1990, 1, 1), today))
    @Test fun `child fails`() = assertFalse(AgeGate.isOldEnough(LocalDate.of(2018, 6, 1), today))
    @Test fun `future date fails`() = assertFalse(AgeGate.isOldEnough(LocalDate.of(2027, 1, 1), today))

    // Matches Postgres: date '2025-02-28' - interval '13 years' = 2012-02-28, so a
    // 29 Feb 2012 birthday is still under 13 on 28 Feb 2025 and passes on 1 Mar 2025.
    @Test fun `leap day birthday agrees with SQL`() {
        val birth = LocalDate.of(2012, 2, 29)
        assertFalse(AgeGate.isOldEnough(birth, LocalDate.of(2025, 2, 28)))
        assertTrue(AgeGate.isOldEnough(birth, LocalDate.of(2025, 3, 1)))
    }
}

class HandleRulesTest {
    @Test fun normalizes() = assertEquals("dj_sam", HandleRules.normalize("  @DJ_Sam "))
    @Test fun valid() = assertNull(HandleRules.validate("sam_99"))
    @Test fun tooShort() = assertNotNull(HandleRules.validate("ab"))
    @Test fun tooLong() = assertNotNull(HandleRules.validate("a".repeat(21)))
    @Test fun maxLengthOk() = assertNull(HandleRules.validate("a".repeat(20)))
    @Test fun rejectsUppercaseAndSymbols() {
        assertNotNull(HandleRules.validate("Sam"))
        assertNotNull(HandleRules.validate("sam.smith"))
        assertNotNull(HandleRules.validate("sam smith"))
        assertNotNull(HandleRules.validate("sämi"))
    }
}

class CommunityRulesTest {
    @Test fun valid() {
        assertNull(CommunityRules.validateName("Rock & Roll"))
        assertNull(CommunityRules.validateName("Ask a Dev"))
        assertNull(CommunityRules.validateName("90's Kids"))
        assertNull(CommunityRules.validateName("self-care"))
    }
    @Test fun trimsBeforeChecking() = assertNull(CommunityRules.validateName("  Book Club  "))
    @Test fun invalid() {
        assertNotNull(CommunityRules.validateName("ab"))
        assertNotNull(CommunityRules.validateName("-dash first"))
        assertNotNull(CommunityRules.validateName("emoji 🎵"))
        assertNotNull(CommunityRules.validateName("a".repeat(41)))
    }
}

class FormattersTest {
    @Test fun counts() {
        assertEquals("0", Formatters.count(0))
        assertEquals("999", Formatters.count(999))
        assertEquals("1K", Formatters.count(1_000))
        assertEquals("1.2K", Formatters.count(1_234))
        assertEquals("10K", Formatters.count(10_000))
        assertEquals("999.9K", Formatters.count(999_900))
        assertEquals("1M", Formatters.count(999_950))
        assertEquals("2.5M", Formatters.count(2_500_000))
    }
}
