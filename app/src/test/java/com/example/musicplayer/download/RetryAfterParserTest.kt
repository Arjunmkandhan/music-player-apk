package com.example.musicplayer.download

// Context: Checks retry timing parsing.

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetryAfterParserTest {
    private val now = Instant.parse("2026-12-01T14:58:00Z").toEpochMilli()

    @Test
    fun parsesDeltaSeconds() {
        assertEquals(90_000L, RetryAfterParser.parseMillis("90", now))
    }

    @Test
    fun parsesRfc1123HttpDate() {
        assertEquals(
            120_000L,
            RetryAfterParser.parseMillis("Tue, 1 Dec 2026 15:00:00 GMT", now),
        )
    }

    @Test
    fun clampsExpiredAndExcessiveDelays() {
        assertEquals(
            1_000L,
            RetryAfterParser.parseMillis("Tue, 1 Dec 2026 14:57:00 GMT", now),
        )
        assertEquals(21_600_000L, RetryAfterParser.parseMillis("999999", now))
    }

    @Test
    fun ignoresInvalidHeaders() {
        assertNull(RetryAfterParser.parseMillis(null, now))
        assertNull(RetryAfterParser.parseMillis("not-a-date", now))
        assertNull(RetryAfterParser.parseMillis("", now))
    }
}
