package com.example.musicplayer.data.local

// Context: Reconciles folder-backed local playlists without deleting library media.

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistEntity
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class LocalFolderSyncRepository(
    context: Context,
    private val database: AppDatabase,
) {
    private val scanner = StorageScanner(context.applicationContext)
    private val playlists = database.playlistDao()
    private val media = database.mediaDao()

    suspend fun create(path: String, label: String): Long = withContext(Dispatchers.IO) {
        sharedStorageIndexLock.withLock {
            val folder = File(path).canonicalFile
            require(scanner.storageAccess().audioAllowed) { "Grant audio access to sync this folder." }
            require(folder.isDirectory && folder.canRead()) { "Cannot read this folder." }
            val songs = readFolder(folder) ?: throw IOException("Cannot read this folder.")
            val ids = index(songs)
            database.withTransaction {
                val id = playlists.createLocalSyncedPlaylist(folder.path, label.ifBlank { folder.name }.ifBlank { "Folder" })
                playlists.replaceLocalSyncedTracks(id, folder.path, ids)
                id
            }
        }
    }

    suspend fun refreshAll() = withContext(Dispatchers.IO) {
        if (!scanner.storageAccess().audioAllowed) return@withContext
        val saved = playlists.getLocalSyncedPlaylists()
        for (playlist in saved) {
            currentCoroutineContext().ensureActive()
            try {
                sharedStorageIndexLock.withLock { refresh(playlist) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("LocalFolderSync", "Could not refresh local playlist ${playlist.playlistId}", error)
            }
        }
    }

    private suspend fun refresh(playlist: PlaylistEntity) {
        val path = playlist.localSyncFolder ?: return
        val folder = File(path)
        if (folder.canonicalFile != folder) return
        val songs = readFolder(folder) ?: return
        val ids = index(songs)
        playlists.replaceLocalSyncedTracks(playlist.playlistId, path, ids)
    }

    /** Null means unavailable; preserve membership if storage cannot be read. */
    private fun readFolder(folder: File): List<File>? {
        if (!folder.isDirectory) {
            val parent = folder.parentFile ?: return null
            return if (scanner.hasFullStorageAccess() && parent.isDirectory && parent.canRead() &&
                parent.listFiles()?.none { it.name == folder.name } == true) emptyList() else null
        }
        val children = folder.listFiles() ?: return null
        return children.asSequence()
            .filter { !it.isStorageStagingFile() && !Files.isSymbolicLink(it.toPath()) }
            .filter { it.isFile && it.canRead() && it.length() > 0 && scanner.mediaTypeFor(it) == MediaType.AUDIO }
            .sortedWith(compareBy<File> { it.name.lowercase(java.util.Locale.ROOT) }.thenBy { it.name })
            .toList()
    }

    private suspend fun index(files: List<File>): List<Long> = files.map { file ->
        currentCoroutineContext().ensureActive()
        val existing = media.findByPath(file.absolutePath)
        val size = file.length()
        val modified = file.lastModified() / 1_000L
        if (existing != null && existing.mediaType == MediaType.AUDIO &&
            existing.sizeBytes == size && existing.dateAddedSec == modified) {
            existing.id
        } else {
            media.upsert(scanner.readMetadata(StorageScanner.DiscoveredFile(file, MediaType.AUDIO, size, modified), existing?.id ?: 0))
        }
    }
}
