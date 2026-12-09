package com.example.musicplayer.download

// Context: Checks and repairs remote playlist file/media associations.

import android.os.Environment
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.LibraryScanMode
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class DynamicPlaylistFolderAvailability { AVAILABLE, MISSING, UNKNOWN }
data class DynamicPlaylistIntegrityReport(
    val folderAvailability: DynamicPlaylistFolderAvailability,
    val mismatchedJobEntryMappings: Int,
    val completedItemsWithMissingFiles: Int,
    val invalidEntryMediaLinks: Int,
    val checkedAfterFullScan: Boolean,
)

/** Read-only integrity diagnostics. Missing or inaccessible storage never deletes Room metadata. */
class DynamicPlaylistIntegrityRepository(
    private val database: AppDatabase,
    private val storageScanner: StorageScanner,
    private val storageAccessOverride: StorageScanner.StorageAccess? = null,
) {
    private fun storageAccess() = storageAccessOverride ?: storageScanner.storageAccess()
    suspend fun inspectPlaylist(playlistId: Long): DynamicPlaylistIntegrityReport = withContext(Dispatchers.IO) {
        val playlist = database.dynamicPlaylistDao().getPlaylist(playlistId)
            ?: return@withContext DynamicPlaylistIntegrityReport(DynamicPlaylistFolderAvailability.UNKNOWN, 0, 0, 0, false)
        val access = storageAccess()
        val folderState = if (access.canScan && (storageAccessOverride != null || storageScanner.hasFullStorageAccess()))
            folderAvailability(File(playlist.directoryPath))
            else DynamicPlaylistFolderAvailability.UNKNOWN
        val entries = database.dynamicPlaylistDao().getEntriesIncludingArchived(playlistId)
        val invalidEntryLinks = entries.count { entry ->
            val id = entry.mediaId
            id != null && database.mediaDao().findById(id) == null
        }
        val invalidOutputLinks = database.batchJobDao().getAllJobs()
            .filter { it.dynamicPlaylistId == playlistId }
            .flatMap { database.batchJobDao().getJobItems(it.jobId) }
            .count { item ->
                val id = item.outputMediaId
                id != null && database.mediaDao().findById(id) == null
            }
        val invalidLinks = invalidEntryLinks + invalidOutputLinks
        val canInspectFiles = access.canScan &&
            (storageAccessOverride != null || storageScanner.hasFullStorageAccess())
        var missingOutputs = 0
        val jobs = database.batchJobDao().getAllJobs().filter { it.dynamicPlaylistId == playlistId }
        jobs.forEach { job ->
            database.batchJobDao().getJobItems(job.jobId).filter { it.status == BatchJobItemStatus.SUCCEEDED }.forEach { item ->
                val output = item.outputPath?.takeIf(String::isNotBlank)?.let(::File)
                if (output == null || (canInspectFiles && !output.exists() && nearestReadableAncestor(output) != null)) missingOutputs++
            }
        }
        return@withContext DynamicPlaylistIntegrityReport(
            folderAvailability = folderState,
            mismatchedJobEntryMappings = database.batchJobDao().countMismatchedJobEntryMappings(playlistId),
            completedItemsWithMissingFiles = missingOutputs,
            invalidEntryMediaLinks = invalidLinks,
            checkedAfterFullScan = false,
        )
    }

    /** Only a successful FULL scan with storage access can refresh the diagnostic snapshot. */
    suspend fun inspectAfterFullScan(
        access: StorageScanner.StorageAccess,
        mode: LibraryScanMode,
    ): List<Pair<Long, DynamicPlaylistIntegrityReport>>? = withContext(Dispatchers.IO) {
        if (mode != LibraryScanMode.FULL || !access.canScan ||
            (storageAccessOverride == null && !storageScanner.hasFullStorageAccess())
        ) return@withContext null
        return@withContext database.dynamicPlaylistDao().getAllPlaylists().map { playlist ->
            playlist.playlistId to inspectPlaylist(playlist.playlistId).copy(checkedAfterFullScan = true)
        }
    }

    /** Recreate only inside the app-owned DynamicPlaylists root; never relocate or delete media. */
    suspend fun recreatePlaylistFolder(playlistId: Long): Boolean = withContext(Dispatchers.IO) {
        val playlist = database.dynamicPlaylistDao().getPlaylist(playlistId) ?: return@withContext false
        if (!storageAccess().canScan || (storageAccessOverride == null && !storageScanner.hasFullStorageAccess())) return@withContext false
        return@withContext runCatching {
            val root = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "${MediaDownloadWorker.APP_SUBFOLDER}/DynamicPlaylists",
            ).canonicalFile
            val target = File(playlist.directoryPath).canonicalFile
            val prefix = root.path.trimEnd(File.separatorChar) + File.separator
            require(target.path.startsWith(prefix)) { "Playlist folder is outside the app-managed directory." }
            if (!root.exists()) require(root.mkdirs() || root.isDirectory) { "Could not access the app music folder." }
            require(root.isDirectory && root.canWrite()) { "The app music folder is not writable." }
            if (!target.exists()) require(target.mkdirs() || target.isDirectory) { "Could not recreate the playlist folder." }
            target.isDirectory && target.canRead() && target.canWrite()
        }.getOrDefault(false)
    }

    private fun folderAvailability(folder: File): DynamicPlaylistFolderAvailability {
        if (folder.exists()) {
            return if (folder.isDirectory && folder.canRead() && folder.canWrite())
                DynamicPlaylistFolderAvailability.AVAILABLE else DynamicPlaylistFolderAvailability.UNKNOWN
        }
        return if (nearestReadableAncestor(folder) != null)
            DynamicPlaylistFolderAvailability.MISSING else DynamicPlaylistFolderAvailability.UNKNOWN
    }

    private fun nearestReadableAncestor(file: File): File? {
        var current = file.parentFile
        while (current != null) {
            if (current.exists()) return current.takeIf { it.isDirectory && it.canRead() }
            current = current.parentFile
        }
        return null
    }
}