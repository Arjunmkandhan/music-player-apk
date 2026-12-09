package com.example.musicplayer.download

// Context: Interprets provider retry timing.

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Parses both legal Retry-After forms: delta-seconds and an HTTP-date.
 * Delays are bounded so a malformed or hostile response cannot stall a job forever.
 */
internal object RetryAfterParser {
    private const val MIN_RETRY_MILLIS = 1_000L
    private const val MAX_RETRY_MILLIS = 6 * 60 * 60 * 1_000L

    fun parseMillis(header: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
        val value = header?.trim()?.takeIf(String::isNotEmpty) ?: return null

        val delayMillis = value.toLongOrNull()?.let { seconds ->
            seconds.coerceAtLeast(0L).coerceAtMost(MAX_RETRY_MILLIS / 1_000L) * 1_000L
        } ?: runCatching {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli() - nowMillis
        }.getOrNull() ?: return null

        return delayMillis.coerceIn(MIN_RETRY_MILLIS, MAX_RETRY_MILLIS)
    }
}
