package com.example.musicplayer.data.local.entity

// Context: Indexed local media metadata and file identity.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Identifies whether a library entry is an audio track or a playable video. */
enum class MediaType {
    AUDIO,
    VIDEO,
}

/**
 * Persistent metadata for one local media file.
 *
 * The absolute [filePath] is unique because it is the scanner's stable identity for files that
 * are not guaranteed to have a MediaStore id (for example, content below a `.nomedia` folder).
 */
@Entity(
    tableName = "media_items",
    indices = [Index(value = ["file_path"], unique = true), Index(value = ["folder_path"])],
)
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "media_id")
    val id: Long = 0,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "folder_path")
    val folderPath: String,
    val title: String,
    val artist: String,
    val album: String,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "date_added_sec")
    val dateAddedSec: Long,
    @ColumnInfo(name = "media_type")
    val mediaType: MediaType,
    @ColumnInfo(name = "is_youtube_download")
    val isYouTubeDownload: Boolean = false,
    @ColumnInfo(name = "video_width_px")
    val videoWidthPx: Int? = null,
    @ColumnInfo(name = "video_height_px")
    val videoHeightPx: Int? = null,
    @ColumnInfo(name = "video_metadata_attempted", defaultValue = "0")
    val videoMetadataAttempted: Boolean = false,
)

/** Stable UI/domain representation shared by the library, player, and playlist features. */
data class MediaItemModel(
    val id: Long,
    val filePath: String,
    val folderPath: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val mediaType: MediaType,
    val isYouTubeDownload: Boolean = false,
    val videoWidthPx: Int? = null,
    val videoHeightPx: Int? = null,
)

fun MediaItemEntity.toModel() = MediaItemModel(
    id = id,
    filePath = filePath,
    folderPath = folderPath,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    sizeBytes = sizeBytes,
    dateAddedSec = dateAddedSec,
    mediaType = mediaType,
    isYouTubeDownload = isYouTubeDownload,
    videoWidthPx = videoWidthPx,
    videoHeightPx = videoHeightPx,
)
