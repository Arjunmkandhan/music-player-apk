package com.example.musicplayer.data.local

// Context: Room schema and migrations; keep generated snapshots aligned.

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.musicplayer.data.local.dao.BatchJobDao
import com.example.musicplayer.data.local.dao.DynamicPlaylistDao
import com.example.musicplayer.data.local.dao.MediaDao
import com.example.musicplayer.data.local.dao.PlaylistDao
import com.example.musicplayer.data.local.dao.PlaybackHistoryDao
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.local.entity.LocalSyncOverrideEntity
import com.example.musicplayer.data.local.entity.PlaylistTrackCrossRef
import com.example.musicplayer.data.local.entity.PlaybackHistoryEntity

/** Single source of truth for the local library, custom playlists, and batch-job state. */
@Database(
    entities = [
        MediaItemEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        LocalSyncOverrideEntity::class,
        DynamicPlaylistEntity::class,
        DynamicPlaylistEntryEntity::class,
        BatchJobEntity::class,
        BatchJobItemEntity::class,
        PlaybackHistoryEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    abstract fun playlistDao(): PlaylistDao

    abstract fun dynamicPlaylistDao(): DynamicPlaylistDao

    abstract fun batchJobDao(): BatchJobDao

    abstract fun playbackHistoryDao(): PlaybackHistoryDao

    companion object {
        private const val DATABASE_NAME = "music_player.db"

        /**
         * Additive v1 -> v2 migration. Existing local media, user playlists and playlist tracks
         * remain untouched; remote occurrences and job history live in separate tables.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dynamic_playlists` (
                        `playlist_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `remote_playlist_id` TEXT NOT NULL,
                        `canonical_url` TEXT NOT NULL,
                        `display_name` TEXT NOT NULL,
                        `directory_path` TEXT NOT NULL,
                        `ordered_enabled` INTEGER NOT NULL,
                        `dynamic_sync_enabled` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        `last_successful_sync_at` INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_dynamic_playlists_provider_remote_playlist_id` " +
                        "ON `dynamic_playlists` (`provider`, `remote_playlist_id`)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_dynamic_playlists_directory_path` " +
                        "ON `dynamic_playlists` (`directory_path`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dynamic_playlist_entries` (
                        `entry_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `playlist_id` INTEGER NOT NULL,
                        `occurrence_key` TEXT NOT NULL,
                        `provider_track_id` TEXT,
                        `duplicate_ordinal` INTEGER NOT NULL,
                        `source_position` INTEGER NOT NULL,
                        `custom_position` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `creator` TEXT,
                        `duration_ms` INTEGER,
                        `canonical_track_url` TEXT,
                        `match_snapshot_json` TEXT,
                        `media_id` INTEGER,
                        `state` TEXT NOT NULL,
                        `archived_at` INTEGER,
                        `last_seen_in_remote_at` INTEGER NOT NULL,
                        FOREIGN KEY(`playlist_id`) REFERENCES `dynamic_playlists`(`playlist_id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`media_id`) REFERENCES `media_items`(`media_id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_dynamic_playlist_entries_playlist_id_occurrence_key` " +
                        "ON `dynamic_playlist_entries` (`playlist_id`, `occurrence_key`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_dynamic_playlist_entries_playlist_id_source_position` " +
                        "ON `dynamic_playlist_entries` (`playlist_id`, `source_position`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_dynamic_playlist_entries_playlist_id_custom_position` " +
                        "ON `dynamic_playlist_entries` (`playlist_id`, `custom_position`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_dynamic_playlist_entries_media_id` " +
                        "ON `dynamic_playlist_entries` (`media_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_dynamic_playlist_entries_state` " +
                        "ON `dynamic_playlist_entries` (`state`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `batch_jobs` (
                        `job_id` TEXT NOT NULL,
                        `dynamic_playlist_id` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `concurrency_limit` INTEGER NOT NULL,
                        `max_item_attempts` INTEGER NOT NULL,
                        `format_preference` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        `last_error` TEXT,
                        PRIMARY KEY(`job_id`),
                        FOREIGN KEY(`dynamic_playlist_id`) REFERENCES `dynamic_playlists`(`playlist_id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_jobs_dynamic_playlist_id` " +
                        "ON `batch_jobs` (`dynamic_playlist_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_jobs_status` " +
                        "ON `batch_jobs` (`status`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `batch_job_items` (
                        `item_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `job_id` TEXT NOT NULL,
                        `entry_id` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `attempt_count` INTEGER NOT NULL,
                        `last_error_code` TEXT,
                        `last_error_message` TEXT,
                        `next_retry_at` INTEGER,
                        `selected_video_id` TEXT,
                        `selected_video_canonical_url` TEXT,
                        `format_preference` TEXT,
                        `output_media_id` INTEGER,
                        `output_path` TEXT,
                        FOREIGN KEY(`job_id`) REFERENCES `batch_jobs`(`job_id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`entry_id`) REFERENCES `dynamic_playlist_entries`(`entry_id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`output_media_id`) REFERENCES `media_items`(`media_id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_batch_job_items_job_id_entry_id` " +
                        "ON `batch_job_items` (`job_id`, `entry_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_job_items_job_id` " +
                        "ON `batch_job_items` (`job_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_job_items_entry_id` " +
                        "ON `batch_job_items` (`entry_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_job_items_status` " +
                        "ON `batch_job_items` (`status`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_job_items_output_media_id` " +
                        "ON `batch_job_items` (`output_media_id`)",
                )
            }
        }

        /** Additive v2 -> v3 migration for durable playback history snapshots. */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_history` (
                        `history_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `media_id` INTEGER NOT NULL,
                        `file_path` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `media_type` TEXT NOT NULL,
                        `played_at` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_played_at` ON `playback_history` (`played_at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_media_id` ON `playback_history` (`media_id`)")
            }
        }

        /** Additive v3 -> v4 migration for local playlist modification time and video dimensions. */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `video_width_px` INTEGER")
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `video_height_px` INTEGER")
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `video_metadata_attempted` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `updated_at` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `playlists` SET `updated_at` = `created_at` WHERE `updated_at` = 0")
            }
        }

        /** Add optional folder ownership without changing existing playlists. */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `local_sync_folder` TEXT")
            }
        }

        /** Persist user exclusions and explicit additions independently of media row IDs. */
        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_sync_overrides` (" +
                        "`playlist_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, `excluded` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`playlist_id`, `file_path`), FOREIGN KEY(`playlist_id`) REFERENCES `playlists`(`playlist_id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        /** Returns one process-wide database instance without allowing main-thread queries. */
        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { instance = it }
            }
    }
}
