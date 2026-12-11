package com.example.musicplayer.data.local

// Context: Discovers accessible local media and extracts file metadata.

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaType
import java.io.File
import java.io.IOException
import java.util.Locale

enum class LibraryScanMode { QUICK, FULL }

/** QUICK scans common media locations; FULL walks all accessible shared storage. */
class StorageScanner(private val context: Context) {
    @Volatile
    var lastDiscoveryComplete: Boolean = true
        private set

    data class DiscoveredFile(val file: File, val mediaType: MediaType, val sizeBytes: Long, val dateAddedSec: Long)
    data class StorageAccess(val audioAllowed: Boolean, val videoAllowed: Boolean) {
        val canScan: Boolean get() = audioAllowed || videoAllowed
        val accessibleTypes: Set<MediaType> get() = buildSet {
            if (audioAllowed) add(MediaType.AUDIO)
            if (videoAllowed) add(MediaType.VIDEO)
        }
    }

    fun hasFullStorageAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else context.hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun storageAccess(): StorageAccess {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
            return StorageAccess(true, true)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            StorageAccess(
                context.hasPermission(Manifest.permission.READ_MEDIA_AUDIO),
                context.hasPermission(Manifest.permission.READ_MEDIA_VIDEO),
            )
        } else {
            val allowed = context.hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
            StorageAccess(allowed, allowed)
        }
    }

    /** Lazy sequence; call and consume on Dispatchers.IO to keep peak scan memory bounded. */
    fun discoverFiles(mode: LibraryScanMode, access: StorageAccess): Sequence<DiscoveredFile> {
        if (!access.canScan) return emptySequence()
        val root = Environment.getExternalStorageDirectory()
        if (!root.exists() || !root.canRead()) throw IOException("Shared storage is not currently accessible")
        lastDiscoveryComplete = true
        val roots = if (mode == LibraryScanMode.QUICK) quickScanDirectories(root) else listOf(root)

        return roots.asSequence()
            .flatMap { directory ->
                directory.walkTopDown()
                    .onEnter { !shouldSkipDirectory(it) }
                    .onFail { _, _ -> lastDiscoveryComplete = false }
            }
            .filter { it.isFile && it.canRead() && !it.name.startsWith(BROWSE_STAGING_PREFIX) }
            .mapNotNull { file ->
                val type = mediaTypeFor(file) ?: return@mapNotNull null
                if ((type == MediaType.AUDIO && !access.audioAllowed) ||
                    (type == MediaType.VIDEO && !access.videoAllowed)
                ) return@mapNotNull null
                DiscoveredFile(file, type, file.length(), file.lastModified() / 1_000L)
            }
    }

    suspend fun readMetadata(discovered: DiscoveredFile, existingId: Long = 0): MediaItemEntity {
        val file = discovered.file
        val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(file.absolutePath)
            return MediaItemEntity(
                id = existingId,
                filePath = file.absolutePath,
                folderPath = file.parentFile?.absolutePath.orEmpty(),
                title = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf(String::isNotBlank) ?: fallbackTitle,
                artist = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf(String::isNotBlank) ?: UNKNOWN_ARTIST,
                album = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.takeIf(String::isNotBlank) ?: UNKNOWN_ALBUM,
                durationMs = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                sizeBytes = discovered.sizeBytes,
                dateAddedSec = discovered.dateAddedSec,
                mediaType = discovered.mediaType,
                isYouTubeDownload = file.absolutePath.contains(MUSIC_PLAYER_DIRECTORY),
                videoWidthPx = if (discovered.mediaType == MediaType.VIDEO) metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() else null,
                videoHeightPx = if (discovered.mediaType == MediaType.VIDEO) metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() else null,
                videoMetadataAttempted = discovered.mediaType == MediaType.VIDEO,
            )
        } catch (_: Exception) {
            return MediaItemEntity(
                id = existingId,
                filePath = file.absolutePath,
                folderPath = file.parentFile?.absolutePath.orEmpty(),
                title = fallbackTitle,
                artist = UNKNOWN_ARTIST,
                album = UNKNOWN_ALBUM,
                durationMs = 0L,
                sizeBytes = discovered.sizeBytes,
                dateAddedSec = discovered.dateAddedSec,
                mediaType = discovered.mediaType,
                isYouTubeDownload = file.absolutePath.contains(MUSIC_PLAYER_DIRECTORY),
                videoMetadataAttempted = discovered.mediaType == MediaType.VIDEO,
            )
        } finally {
            metadata.release()
        }
    }

    private fun shouldSkipDirectory(directory: File): Boolean {
        val path = directory.absolutePath.replace('\\', '/').lowercase(Locale.ROOT)
        return directory.name.startsWith(BROWSE_STAGING_PREFIX) || path.endsWith("/android/data") || path.endsWith("/android/obb") || path.endsWith("/.thumbnails")
    }

    internal fun mediaTypeFor(file: File): MediaType? = when (file.extension.lowercase(Locale.ROOT)) {
        in AUDIO_EXTENSIONS -> MediaType.AUDIO
        in VIDEO_EXTENSIONS -> MediaType.VIDEO
        else -> null
    }

    private fun Context.hasPermission(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val UNKNOWN_ARTIST = "Unknown artist"
        const val UNKNOWN_ALBUM = "Unknown album"
        const val MUSIC_PLAYER_DIRECTORY = "/MusicPlayer2/"
        val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "wav", "ogg", "opus", "aac", "wma")
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
    }
}
