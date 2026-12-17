package com.example.musicplayer.ui.browse

// Context: Owns Browse navigation, selection, file operations and local media actions.

import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.BrowseEntry
import com.example.musicplayer.data.local.BrowseStorageRepository
import com.example.musicplayer.data.local.FileOperation
import com.example.musicplayer.data.local.MediaLibraryRepository
import com.example.musicplayer.data.local.StorageRoot
import com.example.musicplayer.data.local.dao.PlaylistDao
import com.example.musicplayer.data.local.isAtOrBelow
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.local.entity.PlaylistModel
import com.example.musicplayer.player.PlayerController
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class BrowseSort(val label: String) { NAME("Name"), RECENT("Date modified"), SIZE("Size"), TYPE("Type") }

internal data class PendingTransfer(val operation: FileOperation, val paths: List<String>, val origin: String?)

internal data class BrowsePlaylistSelection(
    val entries: List<BrowseEntry>,
    val indexed: Boolean,
    val skippedCount: Int,
    val error: String? = null,
)

internal data class BrowseState(
    val roots: List<StorageRoot> = emptyList(),
    val directory: String? = null,
    val indexed: Boolean = false,
    val loading: Boolean = true,
    val entries: List<BrowseEntry> = emptyList(),
    val query: String = "",
    val sort: BrowseSort = BrowseSort.NAME,
    val selection: Set<String>? = null,
    val transfer: PendingTransfer? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val playlistSelection: BrowsePlaylistSelection? = null,
) {
    val canWrite: Boolean get() = directory?.let { path ->
        !indexed && roots.any { it.writable && File(path).isAtOrBelow(File(it.path)) }
    } == true
}

internal class BrowseViewModel private constructor(
    private val context: Context,
    private val storage: BrowseStorageRepository,
    private val library: MediaLibraryRepository,
    private val player: PlayerController,
    private val playlists: PlaylistDao,
) : ViewModel() {
    private val _state = MutableStateFlow(BrowseState())
    val state = _state.asStateFlow()
    private var indexedMedia = emptyList<MediaItemModel>()
    private var indexedError: String? = null
    private var indexedObservation: Job? = null
    private var listing: Job? = null
    private var operation: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.busy) return
        listing?.cancel()
        listing = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val roots = storage.roots()
                if (roots.isEmpty()) {
                    _state.update { it.copy(roots = emptyList(), indexed = true, directory = it.directory.takeIf { _ -> it.indexed },
                        selection = null, transfer = null) }
                    observeIndexedMedia()
                    updateIndexedListing()
                } else {
                    indexedObservation?.cancel()
                    val directory = _state.value.directory?.takeIf { selected ->
                        !_state.value.indexed && roots.any { File(selected).isAtOrBelow(File(it.path)) }
                    }
                    _state.update { it.copy(roots = roots, indexed = false, directory = directory) }
                    val entries = directory?.let { storage.entries(it) } ?: roots.map { BrowseEntry(it.path, it.label, true) }
                    _state.update { current -> current.copy(entries = entries, loading = false,
                        selection = current.selection?.intersect(entries.map { it.path }.toSet())) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update { it.copy(loading = false, entries = emptyList(), selection = null,
                    error = error.message ?: "Could not read this folder.") }
            }
        }
    }

    private fun observeIndexedMedia() {
        if (indexedObservation?.isActive == true) return
        indexedError = null
        indexedObservation = viewModelScope.launch {
            library.mediaItems.catch { error ->
                Log.e("BrowseViewModel", "Could not observe the media index", error)
                indexedMedia = emptyList()
                indexedError = "Could not read the media library. Pull down to retry."
                updateIndexedListing()
            }.collect { items ->
                indexedMedia = items
                updateIndexedListing()
            }
        }
    }

    private fun updateIndexedListing() {
        _state.update { current ->
            if (!current.indexed) return@update current
            val entries = if (current.directory == null) {
                indexedMedia.map { it.folderPath }.distinct().map { BrowseEntry(it, File(it).name.ifBlank { it }, true) }
            } else {
                indexedMedia.filter { it.folderPath == current.directory }.map {
                    BrowseEntry(it.filePath, it.title, false, it.mediaType, it.sizeBytes, it.dateAddedSec * 1_000)
                }
            }
            current.copy(entries = entries, loading = false, error = indexedError)
        }
    }

    fun open(directory: String?) {
        if (_state.value.busy) return
        _state.update { it.copy(directory = directory, query = "", selection = null, entries = emptyList()) }
        if (_state.value.indexed) updateIndexedListing() else refresh()
    }

    fun back() {
        val current = _state.value
        if (current.busy) return
        if (current.selection != null) {
            clearSelection()
        } else if (current.query.isNotBlank()) {
            query("")
        } else if (current.directory != null) {
            val path = current.directory
            val atRoot = current.indexed || current.roots.any { it.path == path }
            open(if (atRoot) null else File(path).parent)
        } else if (current.transfer != null) cancelTransfer()
    }

    fun query(text: String) = _state.update { it.copy(query = text) }
    fun sort(sort: BrowseSort) = _state.update { it.copy(sort = sort) }
    fun clearMessage() = _state.update { it.copy(message = null) }
    fun startSelection() = _state.update { it.copy(selection = emptySet()) }
    fun clearSelection() = _state.update { it.copy(selection = null) }
    fun toggleSelection(path: String) = _state.update {
        val selected = it.selection.orEmpty()
        it.copy(selection = if (path in selected) selected - path else selected + path)
    }

    fun selectVisible(paths: List<String>) = _state.update { it.copy(selection = it.selection.orEmpty() + paths) }
    fun deselectAll() = _state.update { it.copy(selection = emptySet()) }

    fun syncFolder(entry: BrowseEntry) = runOperation(refreshAfter = false) {
        require(entry.directory)
        val synchronizer = com.example.musicplayer.data.local.LocalFolderSyncRepository(context, AppDatabase.getInstance(context))
        synchronizer.create(entry.path, entry.name)
        clearSelection()
        "Local-sync playlist ready: ${entry.name}"
    }

    fun showPlaylistPicker(entries: List<BrowseEntry>) {
        if (_state.value.busy) return
        val media = entries.filter { !it.directory && it.mediaType != null }
        if (media.isEmpty()) return
        _state.update {
            it.copy(playlistSelection = BrowsePlaylistSelection(media, it.indexed, entries.size - media.size))
        }
    }

    fun closePlaylistPicker() {
        if (!_state.value.busy) _state.update { it.copy(playlistSelection = null) }
    }

    fun addSelectionToPlaylist(playlist: PlaylistModel) = savePlaylistSelection(playlist.name) { mediaIds ->
        playlists.addTracksAtEnd(playlist.playlistId, mediaIds)
    }

    fun createPlaylistWithSelection(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        savePlaylistSelection(trimmed) { mediaIds ->
            playlists.createWithTracks(PlaylistEntity(name = trimmed, createdAt = System.currentTimeMillis() / 1_000), mediaIds)
        }
    }

    private fun savePlaylistSelection(name: String, save: suspend (List<Long>) -> Int) {
        val selection = _state.value.playlistSelection ?: return
        runOperation(refreshAfter = false) {
            _state.update { it.copy(playlistSelection = selection.copy(error = null)) }
            try {
                val resolved = selection.entries.mapNotNull { entry -> resolvePlaylistEntry(entry, selection.indexed) }
                val ids = resolved.map { it.id }.distinct()
                if (ids.isEmpty()) {
                    _state.update { it.copy(playlistSelection = selection.copy(error = "The selected media is unavailable.")) }
                    return@runOperation null
                }
                val added = save(ids)
                _state.update { it.copy(playlistSelection = null, selection = null) }
                buildList {
                    val duplicates = resolved.size - added
                    if (added == 0) {
                        add("The available files were already in \"$name\".")
                    } else {
                        add("Added $added to \"$name\".")
                        if (duplicates > 0) add("$duplicates already included.")
                    }
                    val skipped = selection.entries.size - resolved.size + selection.skippedCount
                    if (skipped > 0) add("$skipped skipped.")
                }.joinToString(" ")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("BrowseViewModel", "Could not save playlist selection", error)
                _state.update {
                    it.copy(playlistSelection = selection.copy(error = "Could not save the playlist. Check the name and selected files, then retry."))
                }
                null
            }
        }
    }

    private suspend fun resolvePlaylistEntry(entry: BrowseEntry, indexed: Boolean): MediaItemModel? =
        try {
            storage.resolveMedia(entry, indexed)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    fun prepareTransfer(kind: FileOperation, paths: List<String>) {
        _state.update { it.copy(transfer = PendingTransfer(kind, paths, it.directory)) }
        open(null)
    }

    fun cancelTransfer() {
        val origin = _state.value.transfer?.origin
        _state.update { it.copy(transfer = null) }
        open(origin)
    }

    fun paste() {
        val current = _state.value
        val plan = current.transfer ?: return
        val destination = current.directory ?: return
        runOperation {
            val result = if (plan.operation == FileOperation.MOVE) {
                withRecentQueuePaths(plan.paths) { storage.apply(plan.operation, plan.paths, destination) }
            } else storage.apply(plan.operation, plan.paths, destination)
            _state.update { it.copy(transfer = null) }
            summarize(result.completed, result.errors)
        }
    }

    fun createFolder(name: String) {
        val directory = _state.value.directory ?: return
        runOperation { storage.createFolder(directory, name); "Folder created." }
    }

    fun rename(path: String, name: String) = runOperation {
        withRecentQueuePaths(listOf(path)) { storage.rename(path, name) }
        clearSelection()
        "Renamed."
    }

    fun delete(paths: List<String>) = runOperation {
        val result = withRecentQueuePaths(paths) { storage.apply(FileOperation.DELETE, paths, null) }
        clearSelection()
        summarize(result.completed, result.errors)
    }

    fun share(paths: List<String>, launch: (Intent) -> Unit) = runOperation {
        launch(buildBrowseShare(context, paths))
        null
    }

    fun cancelOperation() { operation?.cancel() }

    private fun runOperation(refreshAfter: Boolean = true, block: suspend () -> String?) {
        if (_state.value.busy) return
        if (refreshAfter) listing?.cancel()
        _state.update { it.copy(busy = true) }
        operation = viewModelScope.launch {
            try {
                val message = block()
                _state.update { it.copy(message = message) }
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(message = "Operation stopped. Completed changes were kept.") }
                throw cancelled
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "The operation could not finish.") }
            } finally {
                _state.update { it.copy(busy = false) }
                if (refreshAfter) refresh()
            }
        }
    }

    fun openMedia(entry: BrowseEntry, order: List<BrowseEntry>, audioOnly: Boolean, onVideo: () -> Unit) {
        withMedia(entry) { media ->
            if (audioOnly) {
                val hasAudio = withContext(Dispatchers.IO) {
                    val extractor = MediaExtractor()
                    try {
                        extractor.setDataSource(media.filePath)
                        (0 until extractor.trackCount).any { index ->
                            extractor.getTrackFormat(index).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                        }
                    } finally { extractor.release() }
                }
                if (!hasAudio) return@withMedia "This video has no playable audio track."
                player.playVideoAsAudio(media)
            } else {
                val known = library.mediaInFolder(media.folderPath).first().associateBy { it.filePath } + (entry.path to media)
                val queue = order.mapNotNull { known[it.path] }.filter { it.mediaType == media.mediaType }
                player.playQueue(queue.ifEmpty { listOf(media) }, queue.indexOfFirst { it.id == media.id }.coerceAtLeast(0))
                if (media.mediaType == MediaType.VIDEO) onVideo()
            }
            null
        }
    }

    fun withMedia(entry: BrowseEntry, block: suspend (MediaItemModel) -> String?) {
        val indexed = _state.value.indexed
        runOperation {
            val media = storage.resolveMedia(entry, indexed)
            if (media == null) "This file is unavailable or has an unsupported format." else block(media)
        }
    }

    private fun summarize(completed: Int, errors: List<String>): String =
        if (errors.isEmpty()) "$completed item(s) completed."
        else "$completed completed, ${errors.size} failed. ${errors.first()}"

    private suspend fun <T> withRecentQueuePaths(paths: List<String>, change: suspend () -> T): T {
        try {
            return change()
        } finally {
            withContext(NonCancellable) {
                player.reconcileBrowsePaths(storage.changedQueuePaths(paths, player.activeQueue.value))
            }
        }
    }

    companion object {
        fun factory(
            context: Context,
            database: AppDatabase,
            library: MediaLibraryRepository,
            player: PlayerController,
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                BrowseViewModel(context, BrowseStorageRepository(context, database), library, player, database.playlistDao()) as T
        }
    }
}
