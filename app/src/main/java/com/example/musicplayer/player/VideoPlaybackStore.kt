package com.example.musicplayer.player

// Context: Persists video positions and bookmarks without changing the media database.

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val videoStorage = Dispatchers.IO.limitedParallelism(1)

internal class VideoPlaybackStore(context: Context) {
    private val preferences by lazy {
        context.applicationContext.getSharedPreferences("video_playback", Context.MODE_PRIVATE)
    }

    suspend fun position(id: String): Long = withContext(videoStorage) {
        preferences.getLong("resume_$id", 0L)
    }

    suspend fun savePosition(id: String, position: Long, duration: Long) = withContext(videoStorage) {
        val value = if (position < duration - 3000) position else 0L
        preferences.edit().putLong("resume_$id", value).apply()
    }

    suspend fun clearPosition(id: String) = withContext(videoStorage) {
        preferences.edit().remove("resume_$id").apply()
    }

    suspend fun bookmarks(id: String): List<Long> = withContext(videoStorage) {
        preferences.getString("marks_$id", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    }

    suspend fun saveBookmarks(id: String, positions: List<Long>) = withContext(videoStorage) {
        preferences.edit().putString("marks_$id", positions.distinct().sorted().joinToString(",")).apply()
    }

    suspend fun subtitleHistory(): List<String> = withContext(videoStorage) {
        preferences.getString("subtitles", "").orEmpty().lineSequence().filter(String::isNotBlank).toList()
    }

    suspend fun rememberSubtitle(uri: String) = withContext(videoStorage) {
        val older = preferences.getString("subtitles", "").orEmpty().lineSequence().filter { it.isNotBlank() && it != uri }
        preferences.edit().putString("subtitles", (sequenceOf(uri) + older).take(12).joinToString("\n")).apply()
    }
}

internal fun videoLoopRange(start: Long, end: Long, duration: Long): LongRange? {
    if (start < 0 || duration <= 1 || end <= start || end > duration) return null
    val stop = end.coerceAtMost(duration - 1)
    return if (stop - start >= 250) start..stop else null
}
