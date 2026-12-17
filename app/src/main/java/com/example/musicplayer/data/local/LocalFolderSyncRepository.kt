package com.example.musicplayer.data.local

// Context: Reconciles folder-backed local playlists without deleting library media.

import android.content.Context
import android.os.FileObserver
import android.util.Log
import androidx.room.withTransaction
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistEntity
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeoutOrNull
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

    /** Watch while the activity is started; resume always reconciles changes made while closed. */
    @Suppress("DEPRECATION")
    suspend fun watch(onChanged: suspend (Long) -> Unit) {
        playlists.observeLocalSyncFolders().distinctUntilChanged().collectLatest { paths ->
            if (paths.isEmpty()) return@collectLatest
            val signal = Channel<Unit>(Channel.CONFLATED)
            val watchers = mutableMapOf<String, FileObserver>()
            val invalid = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            try {
                while (true) {
                    withContext(Dispatchers.IO) {
                        for (path in paths) {
                            if (invalid.remove(path) || !File(path).isDirectory) {
                                watchers.remove(path)?.stopWatching()
                            }
                            if (path !in watchers && File(path).isDirectory) {
                                val observer = object : FileObserver(path, FileObserver.CREATE or FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.MOVED_FROM or FileObserver.DELETE or FileObserver.DELETE_SELF or FileObserver.MOVE_SELF or FileObserver.ATTRIB) {
                                    override fun onEvent(event: Int, child: String?) {
                                        if ((event and (FileObserver.DELETE_SELF or FileObserver.MOVE_SELF)) != 0) invalid.add(path)
                                        signal.trySend(Unit)
                                    }
                                }
                                try {
                                    observer.startWatching()
                                    watchers[path] = observer
                                } catch (error: Exception) {
                                    Log.w("LocalFolderSync", "Could not watch folder; periodic reconciliation remains enabled", error)
                                }
                            }
                        }
                    }
                    refreshAll().forEach { onChanged(it) }
                    // File events normally wake immediately. Periodic fallback handles missed
                    // events, unavailable watchers, and folders recreated at the same path.
                    if (withTimeoutOrNull(5_000L) { signal.receive() } != null) delay(150L)
                }
            } finally {
                watchers.values.forEach { it.stopWatching() }
                signal.close()
            }
        }
    }

    suspend fun refreshAll(): List<Long> = withContext(Dispatchers.IO) {
        if (!scanner.storageAccess().audioAllowed) return@withContext emptyList()
        val changed = mutableListOf<Long>()
        val saved = playlists.getLocalSyncedPlaylists()
        for (playlist in saved) {
            currentCoroutineContext().ensureActive()
            try {
                if (sharedStorageIndexLock.withLock { refresh(playlist) }) changed += playlist.playlistId
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("LocalFolderSync", "Could not refresh local playlist ${playlist.playlistId}", error)
            }
        }
        changed
    }

    private suspend fun refresh(playlist: PlaylistEntity): Boolean {
        val path = playlist.localSyncFolder ?: return false
        val folder = File(path)
        if (folder.canonicalFile != folder) return false
        val songs = readFolder(folder) ?: return false
        val ids = index(songs)
        return playlists.replaceLocalSyncedTracks(playlist.playlistId, path, ids)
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
