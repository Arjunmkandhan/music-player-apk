package com.example.musicplayer.data.youtube

// Context: Opt-in device-local watch history and explicitly selected discovery topic.

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal val discoveryTopics = listOf("Music", "Live music", "Mixes", "Podcasts", "Gaming", "News",
    "Programming", "Artificial intelligence", "Technology")

internal data class LocalDiscoverySnapshot(
    val homeTopic: String = "",
    val historyEnabled: Boolean = false,
    val history: List<YouTubeVideoItem> = emptyList(),
)

/** Separate, device-only SQLite store; no Google credentials or private API data. */
internal class LocalDiscoveryStore(private val file: File) {
    private val mutex = Mutex()

    private suspend fun access(change: (SQLiteDatabase) -> Unit = {}): LocalDiscoverySnapshot =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                    db.execSQL("CREATE TABLE IF NOT EXISTS settings (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS watched (video_id TEXT PRIMARY KEY, title TEXT NOT NULL, uploader TEXT NOT NULL, duration INTEGER NOT NULL, watched_at INTEGER NOT NULL)")
                    db.beginTransaction()
                    try {
                        change(db)
                        val history = mutableListOf<YouTubeVideoItem>()
                        db.rawQuery("SELECT video_id, title, uploader, duration FROM watched ORDER BY watched_at DESC, video_id LIMIT 100", null).use { rows ->
                            while (rows.moveToNext()) {
                                val id = rows.getString(0)
                                history.add(YouTubeVideoItem(id, "https://www.youtube.com/watch?v=$id",
                                    rows.getString(1), rows.getString(2), rows.getLong(3), 0L, ""))
                            }
                        }
                        val result = LocalDiscoverySnapshot(setting(db, "home_topic").orEmpty(),
                            setting(db, "history_enabled") == "1", history)
                        db.setTransactionSuccessful()
                        result
                    } finally {
                        db.endTransaction()
                    }
                }
            }
        }

    suspend fun snapshot() = access()

    suspend fun setHomeTopic(topic: String): LocalDiscoverySnapshot {
        require(topic.isEmpty() || topic in discoveryTopics)
        return access { putSetting(it, "home_topic", topic) }
    }

    suspend fun setHistoryEnabled(enabled: Boolean) =
        access { putSetting(it, "history_enabled", if (enabled) "1" else "0") }

    suspend fun clearHistory() = access { it.delete("watched", null, null) }

    suspend fun record(video: YouTubeVideoItem) = access { db ->
        if (setting(db, "history_enabled") == "1" && video.videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) {
            val values = ContentValues().apply {
                put("video_id", video.videoId)
                put("title", video.title.take(500))
                put("uploader", video.uploaderName.take(250))
                put("duration", video.durationSec.coerceAtLeast(0L))
                put("watched_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("watched", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.execSQL("DELETE FROM watched WHERE video_id NOT IN (SELECT video_id FROM watched ORDER BY watched_at DESC, video_id LIMIT 100)")
        }
    }

    private fun setting(db: SQLiteDatabase, name: String): String? =
        db.rawQuery("SELECT value FROM settings WHERE name = ?", arrayOf(name)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private fun putSetting(db: SQLiteDatabase, name: String, value: String) {
        db.insertWithOnConflict("settings", null, ContentValues().apply {
            put("name", name)
            put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
