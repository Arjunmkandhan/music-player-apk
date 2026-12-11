package com.example.musicplayer.data.local

// Context: Enumerates shared storage and reconciles Browse file edits with the library.

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.room.withTransaction
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.toModel
import com.example.musicplayer.download.MediaDownloadWorker
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class StorageRoot(val path: String, val label: String, val writable: Boolean)

internal data class BrowseEntry(
    val path: String,
    val name: String,
    val directory: Boolean,
    val mediaType: MediaType? = null,
    val size: Long = 0,
    val modifiedAt: Long = 0,
)

internal enum class FileOperation { COPY, MOVE, DELETE }
internal data class FileOperationResult(val completed: Int, val errors: List<String>)

internal class BrowseStorageRepository(
    private val context: Context,
    private val database: AppDatabase,
) {
    private val scanner = StorageScanner(context)
    private val media = database.mediaDao()
    private val recovery = context.getSharedPreferences("browse_move_recovery", Context.MODE_PRIVATE)

    fun canBrowseFiles(): Boolean = when {
        Build.VERSION.SDK_INT >= 30 -> Environment.isExternalStorageManager()
        Build.VERSION.SDK_INT <= 28 -> scanner.hasFullStorageAccess()
        else -> false
    }

    private fun canWriteFiles(): Boolean = when {
        Build.VERSION.SDK_INT >= 30 -> Environment.isExternalStorageManager()
        Build.VERSION.SDK_INT <= 28 -> context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        else -> false
    }

    suspend fun roots(): List<StorageRoot> = withContext(Dispatchers.IO) {
        recoverMove()
        loadRoots()
    }

    private fun loadRoots(): List<StorageRoot> {
        if (!canBrowseFiles()) return emptyList()
        val write = canWriteFiles()
        val primary = Environment.getExternalStorageDirectory().canonicalFile
        val volumes = if (Build.VERSION.SDK_INT >= 30) {
            context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
                val directory = volume.directory?.canonicalFile ?: return@mapNotNull null
                directory to if (volume.isPrimary) "Internal storage" else volume.getDescription(context)
            }
        } else emptyList()
        return (listOf(primary to "Internal storage") + volumes).distinctBy { it.first }
            .filter { it.first.isDirectory && it.first.canRead() }
            .map { (folder, label) -> StorageRoot(folder.path, label, write && folder.canWrite()) }
    }

    suspend fun entries(directory: String): List<BrowseEntry> = withContext(Dispatchers.IO) {
        val folder = checkedPath(directory)
        require(folder.isDirectory) { "This folder is no longer available." }
        val root = rootFor(folder)
        listStorageChildren(folder).asSequence().filter { !isRestricted(it, root) }.map { child ->
            val directoryEntry = child.isDirectory
            BrowseEntry(child.path, child.name, directoryEntry, if (directoryEntry) null else scanner.mediaTypeFor(child),
                if (directoryEntry) 0 else child.length(), child.lastModified())
        }.toList()
    }

    suspend fun resolveMedia(entry: BrowseEntry, indexed: Boolean): MediaItemModel? = withContext(Dispatchers.IO) {
        sharedStorageIndexLock.withLock {
            val file = if (indexed) File(entry.path) else checkedPath(entry.path)
            if (!file.isFile || !file.canRead() || file.length() == 0L) return@withLock null
            val type = scanner.mediaTypeFor(file) ?: return@withLock null
            val saved = media.findByPath(file.absolutePath)
            if (saved != null && saved.sizeBytes == file.length() && saved.dateAddedSec == file.lastModified() / 1_000) {
                return@withLock saved.toModel()
            }
            val scanned = scanner.readMetadata(
                StorageScanner.DiscoveredFile(file, type, file.length(), file.lastModified() / 1_000), saved?.id ?: 0,
            )
            scanned.copy(id = media.upsert(scanned)).toModel()
        }
    }

    suspend fun changedQueuePaths(affected: List<String>, queue: List<MediaItemModel>): Map<Long, MediaItemModel?> =
        withContext(Dispatchers.IO) {
            val roots = affected.map(::File)
            buildMap {
                for (item in queue.distinctBy { it.id }) {
                    val file = File(item.filePath)
                    if (roots.none { file.isAtOrBelow(it) }) continue
                    val updated = media.findById(item.id)?.toModel()
                    if (updated == null && !file.exists() || updated != null && updated.filePath != item.filePath) {
                        put(item.id, updated)
                    }
                }
            }
        }

    suspend fun createFolder(directory: String, name: String) = withContext(Dispatchers.IO) {
        val folder = checkedPath(directory, write = true)
        val child = childWithName(folder, name)
        if (!child.mkdir()) throw IOException("Could not create the folder. Check the name and storage access.")
    }

    suspend fun rename(path: String, name: String) = withContext(Dispatchers.IO) {
        val source = checkedPath(path, write = true)
        val destination = childWithName(source.parentFile ?: throw IOException("This item cannot be renamed."), name)
        if (source != destination) performMove(source, destination)
    }

    suspend fun apply(operation: FileOperation, paths: List<String>, directory: String?): FileOperationResult =
        withContext(Dispatchers.IO) {
            var completed = 0
            val errors = mutableListOf<String>()
            for (path in paths) {
                try {
                    val source = checkedPath(path, write = operation != FileOperation.COPY)
                    val target = directory?.let { File(checkedPath(it, write = true), source.name) }
                    when (operation) {
                        FileOperation.COPY -> copy(source, requireNotNull(target))
                        FileOperation.MOVE -> performMove(source, requireNotNull(target))
                        FileOperation.DELETE -> delete(source)
                    }
                    completed++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    errors += "${File(path).name}: ${error.message ?: "Operation failed."}"
                }
            }
            FileOperationResult(completed, errors)
        }

    private suspend fun copy(source: File, target: File) {
        checkedPath(source.path)
        checkManaged(source, structural = false)
        checkManaged(target, structural = false)
        val stage = stageStorageCopy(source, target)
        try {
            sharedStorageIndexLock.withLock {
                withContext(NonCancellable) {
                    database.withTransaction {
                        checkedPath(requireNotNull(target.parent), write = true)
                        checkManaged(target, structural = false)
                        Files.move(stage.toPath(), target.toPath())
                        indexCopiedMedia(target)
                    }
                }
            }
        } finally {
            deleteStorageTree(stage)
        }
    }

    private suspend fun performMove(source: File, target: File) = sharedStorageIndexLock.withLock {
        validateTransfer(source, target)
        require(source.exists()) { "This item is no longer available." }
        val parent = target.parentFile ?: throw IOException("Destination folder is unavailable.")
        val sameVolume = rootFor(source).path == rootFor(parent).path
        checkManaged(source, structural = source.isDirectory)
        val stage = if (sameVolume) null else stageStorageCopy(source, target)
        try {
            withContext(NonCancellable) {
                var published = false
                try {
                    database.withTransaction {
                        checkedPath(source.path, write = true)
                        checkedPath(parent.path, write = true)
                        checkManaged(source, structural = source.isDirectory)
                        checkManaged(target, structural = false)
                        if (!recovery.edit().putString("source", source.path).putString("target", target.path).commit()) {
                            throw IOException("Could not save recovery information for the move.")
                        }
                        Files.move((stage ?: source).toPath(), target.toPath())
                        published = true
                        relocateIndex(source, target)
                    }
                } catch (error: Exception) {
                    if (published && stage == null) {
                        if (runCatching { Files.move(target.toPath(), source.toPath()) }.isSuccess) recovery.edit().clear().commit()
                    } else {
                        if (published) deleteStorageTree(target)
                        recovery.edit().clear().commit()
                    }
                    throw error
                }
                if (stage != null && !deleteStorageTree(source)) {
                    recovery.edit().clear().commit()
                    throw IOException("Copied successfully. Some originals could not be removed.")
                }
                recovery.edit().clear().commit()
            }
        } finally {
            stage?.let { deleteStorageTree(it) }
        }
    }

    suspend fun recoverMove(): Unit = withContext(Dispatchers.IO) {
        sharedStorageIndexLock.withLock {
            val oldPath = recovery.getString("source", null) ?: return@withLock
            val newPath = recovery.getString("target", null) ?: return@withLock
            val source = runCatching { checkedPath(oldPath, requireExists = false) }.getOrNull() ?: return@withLock
            val target = runCatching { checkedPath(newPath, requireExists = false) }.getOrNull() ?: return@withLock
            if (!source.exists() && target.exists()) database.withTransaction { relocateIndex(source, target) }
            recovery.edit().clear().commit()
        }
    }

    private suspend fun indexCopiedMedia(target: File) {
        val files = if (target.isDirectory) target.walkTopDown().filter { it.isFile } else sequenceOf(target)
        for (file in files) {
            val type = scanner.mediaTypeFor(file) ?: continue
            val item = scanner.readMetadata(StorageScanner.DiscoveredFile(file, type, file.length(), file.lastModified() / 1_000))
            media.upsert(item)
        }
    }

    private suspend fun relocateIndex(source: File, target: File) {
        for (item in media.getAll()) {
            val updated = File(item.filePath).relocatedFrom(source, target) ?: continue
            val type = scanner.mediaTypeFor(updated)
            if (type == null) {
                media.deleteById(item.id)
            } else {
                media.update(item.copy(filePath = updated.path, folderPath = updated.parent.orEmpty(), mediaType = type))
                database.playbackHistoryDao().relocateMedia(item.id, updated.path)
            }
        }
        val jobs = database.batchJobDao()
        for (item in jobs.getAllJobItems()) {
            val updated = item.outputPath?.let { File(it).relocatedFrom(source, target) } ?: continue
            jobs.updateStoredOutputPath(item.itemId, updated.path)
        }
    }

    private suspend fun delete(source: File) = sharedStorageIndexLock.withLock {
        val caller = currentCoroutineContext()
        var cancelled: CancellationException? = null
        withContext(NonCancellable) {
            val removed = database.withTransaction {
                checkedPath(source.path, write = true)
                checkManaged(source, structural = source.isDirectory)
                val complete = try {
                    deleteStorageTree(source) { caller.ensureActive() }
                } catch (error: CancellationException) {
                    cancelled = error
                    false
                }
                for (item in media.getAll()) {
                    val file = File(item.filePath)
                    if (file.isAtOrBelow(source) && (complete || safelyAbsent(file, source))) media.deleteById(item.id)
                }
                complete
            }
            cancelled?.let { throw it }
            if (!removed) throw IOException("Some files could not be removed. The folder was refreshed.")
        }
    }

    private fun safelyAbsent(file: File, root: File): Boolean {
        var parent = file.parentFile
        while (parent != null && parent.isAtOrBelow(root) && !parent.exists()) parent = parent.parentFile
        return !file.exists() && parent?.canRead() == true
    }

    private fun rootFor(file: File): StorageRoot = loadRoots().filter { file.isAtOrBelow(File(it.path)) }
        .maxByOrNull { it.path.length } ?: throw IOException("This storage volume is unavailable.")

    private fun checkedPath(path: String, write: Boolean = false, requireExists: Boolean = true): File {
        val requested = File(path).absoluteFile
        val canonical = requested.canonicalFile
        val root = rootFor(canonical)
        require(requested == canonical && !isRestricted(canonical, root) &&
            generateSequence(canonical) { it.parentFile }.takeWhile { it.path != root.path }.none { it.isStorageStagingFile() }) {
            "Android restricts access to this item."
        }
        if (requireExists && !canonical.exists()) throw IOException("This item is no longer available.")
        if (write && (!root.writable || !canWriteFiles())) throw IOException("This storage volume is read-only or write access is unavailable.")
        return canonical
    }

    private suspend fun checkManaged(path: File, structural: Boolean) {
        val protectedFolders = listOf(Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_MOVIES).map { kind ->
            File(Environment.getExternalStoragePublicDirectory(kind), MediaDownloadWorker.APP_SUBFOLDER).canonicalFile
        }.filter { it.exists() }
        val playlists = database.dynamicPlaylistDao().getAllPlaylists()
        require(!structural || protectedFolders.none { it.isAtOrBelow(path) } &&
            playlists.none { File(it.directoryPath).isAtOrBelow(path) }) {
            "Keep the managed download folder in place. You can organize its files when downloads finish."
        }
        require(playlists.none {
            val folder = File(it.directoryPath)
            (path.isAtOrBelow(folder) || folder.isAtOrBelow(path)) && database.batchJobDao().findActiveJob(it.playlistId) != null
        }) { "Wait for the playlist download to finish before working with these files." }
    }

    private fun isRestricted(file: File, root: StorageRoot): Boolean {
        val relative = File(root.path).toPath().relativize(file.toPath()).toString().lowercase()
        return relative == "android/data" || relative.startsWith("android/data/") ||
            relative == "android/obb" || relative.startsWith("android/obb/")
    }
}
