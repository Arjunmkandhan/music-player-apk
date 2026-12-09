package com.example.musicplayer.download

// Context: Registers published media and occurrence links in Room.

import androidx.room.withTransaction
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.toModel
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Registers a completely published batch file and maps it to its exact remote occurrence.
 *
 * File publication happens before this repository is called. Media insertion, occurrence mapping,
 * and batch-item output recording then commit together, so a crash cannot leave only part of the
 * Room relationship graph updated. Repeating the call for the same file is safe.
 */
class BatchMediaRegistrationRepository(
    private val database: AppDatabase,
    private val storageScanner: StorageScanner,
) {
    suspend fun registerPublishedOutput(
        jobId: String,
        playlistId: Long,
        entryId: Long,
        file: File,
    ): MediaItemModel = withContext(Dispatchers.IO) {
        if (!file.isFile || !file.canRead() || file.length() <= 0L) {
            throw IOException("Published batch media is missing, unreadable, or empty")
        }
        val mediaType = storageScanner.mediaTypeFor(file)
            ?: throw IOException("Published file has an unsupported media extension")

        val canonicalFile = file.canonicalFile
        val discovered = StorageScanner.DiscoveredFile(
            file = canonicalFile,
            mediaType = mediaType,
            sizeBytes = canonicalFile.length(),
            dateAddedSec = canonicalFile.lastModified() / 1_000L,
        )
        val metadata = storageScanner.readMetadata(discovered)

        database.withTransaction {
            val playlist = database.dynamicPlaylistDao().getPlaylist(playlistId)
                ?: throw IllegalArgumentException("Dynamic playlist does not exist")
            val playlistDirectory = File(playlist.directoryPath).canonicalFile
            if (canonicalFile.parentFile != playlistDirectory) {
                throw IOException("Published media is outside its playlist directory")
            }

            val mediaId = database.mediaDao().upsert(metadata)
            val occurrenceUpdated = database.dynamicPlaylistDao()
                .attachMediaToEntry(playlistId, entryId, mediaId)
            if (occurrenceUpdated != 1) {
                throw IllegalArgumentException("Playlist occurrence does not belong to this playlist")
            }

            val itemUpdated = database.batchJobDao()
                .recordItemOutput(jobId, entryId, mediaId, canonicalFile.absolutePath)
            if (itemUpdated != 1) {
                throw IllegalArgumentException("Batch job item does not own this playlist occurrence")
            }
            metadata.copy(id = mediaId).toModel()
        }
    }
}
