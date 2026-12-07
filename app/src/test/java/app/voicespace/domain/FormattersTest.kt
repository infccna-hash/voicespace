package app.voicespace.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class DurationAndAgeFormattersTest {
    private val now = Instant.parse("2026-12-07T12:00:00Z")

    @Test fun `duration rounds to whole seconds`() {
        assertEquals("0:00", Formatters.duration(0))
        assertEquals("0:01", Formatters.duration(600))
        assertEquals("1:15", Formatters.duration(75_400))
        assertEquals("2:00", Formatters.duration(120_000))
        assertEquals("0:00", Formatters.duration(-5))
    }

    @Test fun `ago uses short units`() {
        assertEquals("now", Formatters.ago("2026-12-07T11:59:30+00:00", now))
        assertEquals("5m", Formatters.ago("2026-12-07T11:55:00+00:00", now))
        assertEquals("3h", Formatters.ago("2026-12-07T08:59:59.123456+00:00", now))
        assertEquals("2d", Formatters.ago("2026-12-05T12:00:00+00:00", now))
        assertEquals("2w", Formatters.ago("2026-11-23T12:00:00+00:00", now))
        assertEquals("Jan 5, 2026", Formatters.ago("2026-01-05T12:00:00+00:00", now))
    }

    @Test fun `ago tolerates bad input and clock skew`() {
        assertEquals("", Formatters.ago("not a date", now))
        assertEquals("now", Formatters.ago("2026-12-07T12:05:00+00:00", now))
    }
}
