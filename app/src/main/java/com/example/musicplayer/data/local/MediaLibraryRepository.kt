package com.example.musicplayer.data.local

// Context: Coordinates scanning, Room reconciliation and library queries.

import android.content.Context
import com.example.musicplayer.download.DynamicPlaylistIntegrityRepository
import com.example.musicplayer.data.local.dao.MediaDao
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.toModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Incremental Room reconciliation with partial-scan safety and bounded write batches. */
class MediaLibraryRepository(
    private val mediaDao: MediaDao,
    private val storageScanner: StorageScanner,
    private val scanStateRepository: LibraryScanStateRepository? = null,
    private val dynamicPlaylistIntegrityRepository: DynamicPlaylistIntegrityRepository? = null,
    private val recoverBrowseMove: suspend () -> Unit = {},
) {
    data class ScanSummary(
        val accessGranted: Boolean,
        val discoveredCount: Int,
        val updatedCount: Int,
        val removedCount: Int,
        val mode: LibraryScanMode,
        val alreadyRunning: Boolean = false,
    )

    private val refreshMutex = Mutex()

    /** First enabled startup scan is full; subsequent automatic startup scans are quick. */
    fun getStartupScanMode(): LibraryScanMode =
        startupScanMode(scanStateRepository?.hasCompletedFullScan() == true)

    val mediaItems: Flow<List<MediaItemModel>> = mediaDao.observeAll().map { rows -> rows.map(MediaItemEntity::toModel) }
    val folders: Flow<List<String>> = mediaDao.observeFolders()
    fun mediaInFolder(path: String): Flow<List<MediaItemModel>> = mediaDao.observeByFolder(path).map { it.map(MediaItemEntity::toModel) }
    fun search(query: String): Flow<List<MediaItemModel>> = mediaDao.search(query.trim()).map { it.map(MediaItemEntity::toModel) }

    suspend fun refreshLibrary(mode: LibraryScanMode = LibraryScanMode.FULL): ScanSummary {
        if (!refreshMutex.tryLock()) return ScanSummary(true, 0, 0, 0, mode, alreadyRunning = true)
        return try {
            withContext(Dispatchers.IO) {
                recoverBrowseMove()
                sharedStorageIndexLock.withLock {
                    val access = storageScanner.storageAccess()
                    if (!access.canScan) return@withLock ScanSummary(false, 0, 0, 0, mode)

                    // Remove each encountered path from this map. Remaining entries are the only
                    // candidates for stale reconciliation, avoiding a second set of all scanned paths.
                    val remainingExisting = mediaDao.getAll()
                        .associateBy(MediaItemEntity::filePath)
                        .toMutableMap()
                    val pending = ArrayList<MediaItemEntity>(DATABASE_BATCH_SIZE)
                    var discoveredCount = 0
                    var updatedCount = 0

                    for (candidate in storageScanner.discoverFiles(mode, access)) {
                        discoveredCount++
                        val path = candidate.file.absolutePath
                        val previous = remainingExisting.remove(path)
                        val changed = previous == null ||
                            previous.sizeBytes != candidate.sizeBytes ||
                            previous.dateAddedSec != candidate.dateAddedSec ||
                            previous.mediaType != candidate.mediaType ||
                            (candidate.mediaType == MediaType.VIDEO && !previous.videoMetadataAttempted)
                        if (changed) {
                            pending += storageScanner.readMetadata(candidate, previous?.id ?: 0)
                            updatedCount++
                        }
                        if (pending.size >= DATABASE_BATCH_SIZE) {
                            mediaDao.upsertAll(pending.toList())
                            pending.clear()
                        }
                    }
                    if (pending.isNotEmpty()) mediaDao.upsertAll(pending)

                    // A full scan that skipped any inaccessible directory is partial and must not prune.
                    val scanComplete = storageScanner.lastDiscoveryComplete && storageScanner.hasFullStorageAccess()
                    val stale = selectStaleMediaPaths(
                        remainingExisting.values.toList(), access, mode, scanComplete,
                    )
                    stale.chunked(DELETE_BATCH_SIZE).forEach { batch -> mediaDao.deleteByPaths(batch) }

                    // Persist only after a full scan has completed successfully. The state lives in a
                    // separate preferences file and is intentionally excluded from device backup.
                    if (mode == LibraryScanMode.FULL && scanComplete) {
                        scanStateRepository?.markFullScanCompleted()
                        // Read-only diagnostics run only after a complete full scan with granted access.
                        runCatching { dynamicPlaylistIntegrityRepository?.inspectAfterFullScan(access, mode) }
                    }

                    ScanSummary(true, discoveredCount, updatedCount, stale.size, mode)
                }
            }
        } finally {
            refreshMutex.unlock()
        }
    }

    suspend fun insertDownloadedMedia(file: File): MediaItemModel? = withContext(Dispatchers.IO) {
        if (!file.isFile || !file.canRead()) return@withContext null
        val type = when (file.extension.lowercase()) {
            in AUDIO_EXTENSIONS -> MediaType.AUDIO
            in VIDEO_EXTENSIONS -> MediaType.VIDEO
            else -> return@withContext null
        }
        val candidate = StorageScanner.DiscoveredFile(file, type, file.length(), file.lastModified() / 1_000L)
        val entity = storageScanner.readMetadata(candidate)
        val id = mediaDao.upsert(entity)
        entity.copy(id = if (entity.id == 0L) id else entity.id).toModel()
    }

    companion object {
        private const val DATABASE_BATCH_SIZE = 100
        private const val DELETE_BATCH_SIZE = 500
        fun create(context: Context): MediaLibraryRepository {
            val database = AppDatabase.getInstance(context)
            val scanner = StorageScanner(context.applicationContext)
            return MediaLibraryRepository(
                database.mediaDao(),
                scanner,
                LibraryScanStateRepository(context.applicationContext),
                DynamicPlaylistIntegrityRepository(database, scanner),
                recoverBrowseMove = { BrowseStorageRepository(context.applicationContext, database).recoverMove() },
            )
        }
        private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "wav", "ogg", "opus", "aac", "wma")
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
    }
}

/** Select stale rows only for a complete scan of media types the user can currently access. */
internal fun selectStaleMediaPaths(
    remainingExistingItems: List<MediaItemEntity>,
    access: StorageScanner.StorageAccess,
    mode: LibraryScanMode,
    scanComplete: Boolean = true,
): List<String> {
    if (mode == LibraryScanMode.QUICK || !scanComplete) return emptyList()
    return remainingExistingItems.asSequence()
        .filter { it.mediaType in access.accessibleTypes }
        .filter { isSafelyMissingMediaPath(it.filePath) }
        .map(MediaItemEntity::filePath)
        .toList()
}


/** Preserve indexed files that still exist but were not enumerated in a full scan. */
internal fun isSafelyMissingMediaPath(path: String): Boolean {
    val file = File(path)
    if (file.exists()) return false
    var ancestor = file.parentFile
    while (ancestor != null && !ancestor.exists()) ancestor = ancestor.parentFile
    return ancestor?.canRead() == true
}
