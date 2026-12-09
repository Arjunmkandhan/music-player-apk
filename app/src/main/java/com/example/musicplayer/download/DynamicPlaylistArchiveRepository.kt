package com.example.musicplayer.download

// Context: Handles archive and purge lifecycle for remote playlist content.

import androidx.room.withTransaction
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DynamicPlaylistArchiveStats(
    val archivedOccurrences: Int,
    val uniqueFiles: Int,
    val totalBytes: Long,
    val sharedFiles: Int,
    val missingFiles: Int,
    val storageAccessAvailable: Boolean,
)

data class DynamicPlaylistPurgeResult(
    val removedOccurrences: Int,
    val deletedFiles: Int,
    val detachedSharedFiles: Int,
    val failedFiles: Int,
)

/** Explicit cleanup; never deletes media outside the playlist directory or while another playlist references it. */
class DynamicPlaylistArchiveRepository(
    private val database: AppDatabase,
    private val storageScanner: StorageScanner,
    private val storageAccessOverride: StorageScanner.StorageAccess? = null,
) {
    private fun storageAccess() = storageAccessOverride ?: storageScanner.storageAccess()

    suspend fun preview(playlistId: Long): DynamicPlaylistArchiveStats = withContext(Dispatchers.IO) {
        val access = storageAccess()
        val entries = database.dynamicPlaylistDao().getArchivedEntries(playlistId)
        val media = entries.mapNotNull { it.mediaId }.distinct().mapNotNull { database.mediaDao().findById(it) }
        val fullAccess = access.canScan && (storageAccessOverride != null || storageScanner.hasFullStorageAccess())
        var shared = 0
        var missing = 0
        media.forEach { item ->
            if (item.mediaType !in access.accessibleTypes) return@forEach
            if (database.dynamicPlaylistDao().countOtherPlaylistMappings(item.id, playlistId) > 0 ||
                database.mediaDao().countOrdinaryPlaylistReferences(item.id) > 0
            ) shared++
            if (fullAccess) {
                val file = File(item.filePath)
                if (!file.exists() && nearestReadableAncestor(file) != null) missing++
            }
        }
        return@withContext DynamicPlaylistArchiveStats(
            archivedOccurrences = entries.size,
            uniqueFiles = media.size,
            totalBytes = media.sumOf { it.sizeBytes.coerceAtLeast(0L) },
            sharedFiles = shared,
            missingFiles = missing,
            storageAccessAvailable = fullAccess,
        )
    }

    /** Invoke only after explicit user confirmation. Each occurrence is isolated for retryable partial cleanup. */
    suspend fun purge(playlistId: Long): DynamicPlaylistPurgeResult = withContext(Dispatchers.IO) {
        val playlist = database.dynamicPlaylistDao().getPlaylist(playlistId)
            ?: return@withContext DynamicPlaylistPurgeResult(0, 0, 0, 0)
        val access = storageAccess()
        val archived = database.dynamicPlaylistDao().getArchivedEntries(playlistId)
        if (!access.canScan || (storageAccessOverride == null && !storageScanner.hasFullStorageAccess())) {
            return@withContext DynamicPlaylistPurgeResult(0, 0, 0, archived.size)
        }

        var removed = 0
        var deleted = 0
        var detached = 0
        var failed = 0
        for (entry in archived) {
            if (database.batchJobDao().isEntryInActiveJob(entry.entryId)) {
                failed++
                continue
            }
            val mediaId = entry.mediaId
            if (mediaId == null) {
                removed += removeArchivedMapping(playlistId, entry.entryId)
                continue
            }
            val media = database.mediaDao().findById(mediaId)
            if (media == null) {
                removed += removeArchivedMapping(playlistId, entry.entryId)
                continue
            }
            if (media.mediaType !in access.accessibleTypes) {
                failed++
                continue
            }

            val file = File(media.filePath)
            val ownedFile = isChildOf(file, File(playlist.directoryPath))
            if (!file.exists() && nearestReadableAncestor(file) == null) {
                failed++
                continue
            }
            val shared = database.dynamicPlaylistDao().countOtherActivePlaylistMappings(mediaId, playlistId) > 0 ||
                database.mediaDao().countOrdinaryPlaylistReferences(mediaId) > 0 ||
                database.batchJobDao().countOtherBatchOutputReferences(mediaId, entry.entryId) > 0
            if (shared || !ownedFile) {
                val count = removeArchivedMapping(playlistId, entry.entryId)
                removed += count
                if (count > 0) detached++
                continue
            }

            try {
                val fileWasPresent = file.exists()
                val outcome = database.withTransaction {
                    val current = database.dynamicPlaylistDao().getEntry(entry.entryId)
                    if (current?.state != DynamicPlaylistEntryState.ARCHIVED) {
                        0
                    } else if (database.batchJobDao().isEntryInActiveJob(entry.entryId)) {
                        4
                    } else {
                        val stillShared = database.dynamicPlaylistDao().countOtherOccurrenceMappings(mediaId, entry.entryId) > 0 ||
                            database.mediaDao().countOrdinaryPlaylistReferences(mediaId) > 0 ||
                            database.batchJobDao().countOtherBatchOutputReferences(mediaId, entry.entryId) > 0
                        if (stillShared) {
                            database.dynamicPlaylistDao().deleteArchivedEntry(playlistId, entry.entryId)
                            1
                        } else {
                            if (storageAccessOverride == null && !storageScanner.hasFullStorageAccess()) {
                                throw IllegalStateException("Full storage access was lost during archive cleanup.")
                            }
                            if (file.exists() && (file.parentFile?.canWrite() != true || !file.delete())) {
                                throw IllegalStateException("Could not delete the archived file. Check storage access and retry.")
                            }
                            val count = database.dynamicPlaylistDao().deleteArchivedEntry(playlistId, entry.entryId)
                            if (count > 0 && database.dynamicPlaylistDao().countAllOccurrenceMappings(mediaId) == 0 &&
                                database.mediaDao().countOrdinaryPlaylistReferences(mediaId) == 0 &&
                                database.batchJobDao().countBatchOutputReferences(mediaId) == 0
                            ) {
                                database.mediaDao().deleteById(mediaId)
                            }
                            if (count == 0) 0 else if (fileWasPresent) 2 else 3
                        }
                    }
                }
                when (outcome) {
                    1 -> { removed++; detached++ }
                    2 -> { removed++; deleted++ }
                    3 -> removed++ // The file was already missing; only its stale mapping was cleaned.
                    4 -> failed++
                }
            } catch (_: Exception) {
                // If the file delete succeeded but the Room commit failed, the retained mapping makes retry safe.
                failed++
            }
        }
        return@withContext DynamicPlaylistPurgeResult(removed, deleted, detached, failed)
    }

    private suspend fun removeArchivedMapping(playlistId: Long, entryId: Long): Int = database.withTransaction {
        val current = database.dynamicPlaylistDao().getEntry(entryId)
        if (current?.state == DynamicPlaylistEntryState.ARCHIVED &&
            !database.batchJobDao().isEntryInActiveJob(entryId)
        ) {
            database.dynamicPlaylistDao().deleteArchivedEntry(playlistId, entryId)
        } else {
            0
        }
    }

    private fun isChildOf(file: File, directory: File): Boolean = runCatching {
        val root = directory.canonicalFile.path.trimEnd(File.separatorChar) + File.separator
        file.canonicalFile.path.startsWith(root)
    }.getOrDefault(false)

    private fun nearestReadableAncestor(file: File): File? {
        var current = file.parentFile
        while (current != null) {
            if (current.exists()) return current.takeIf { it.isDirectory && it.canRead() }
            current = current.parentFile
        }
        return null
    }
}