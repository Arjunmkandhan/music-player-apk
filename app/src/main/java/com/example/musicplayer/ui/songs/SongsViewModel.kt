package com.example.musicplayer.ui.songs

// Context: Owns local audio projection, filtering, sorting and library actions.

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.local.LibraryScanMode
import com.example.musicplayer.data.local.MediaLibraryRepository
import com.example.musicplayer.data.local.dao.PlaylistDao
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistModel
import com.example.musicplayer.player.PlayerController
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SortOrder(val label: String) { TITLE("Title"), ARTIST("Artist"), ALBUM("Album"), DURATION("Duration"), DATE_ADDED("Recent"), SIZE("Size") }
enum class SongsTab(val label: String) { ALL_SONGS("All Tracks"), FOLDERS("Folders") }
data class FolderSummary(val path: String, val displayName: String, val trackCount: Int)
data class SongsUiState(
    val songs: List<MediaItemModel> = emptyList(),
    val folders: List<FolderSummary> = emptyList(),
    val folderSongs: List<MediaItemModel> = emptyList(),
    val selectedFolderPath: String? = null,
    val playlists: List<PlaylistModel> = emptyList(),
    val isScanning: Boolean = false,
    val searchQuery: String = "",
    val sortOrder: SortOrder = SortOrder.TITLE,
    val activeTab: SongsTab = SongsTab.ALL_SONGS,
    val statusMessage: String? = null,
)

class SongsViewModel(
    private val mediaRepository: MediaLibraryRepository,
    private val playlistDao: PlaylistDao,
    private val playerController: PlayerController,
) : ViewModel() {
    private val searchQuery = MutableStateFlow("")
    private val sortOrder = MutableStateFlow(SortOrder.TITLE)
    private val activeTab = MutableStateFlow(SongsTab.ALL_SONGS)
    private val selectedFolderPath = MutableStateFlow<String?>(null)
    private val isScanning = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    val scrollToTopRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    fun requestScrollToTop() { scrollToTopRequests.tryEmit(Unit) }

    @OptIn(FlowPreview::class)
    private val debouncedQuery = searchQuery.debounce(200L)
    private data class FilterParams(val raw: String, val query: String, val sort: SortOrder, val tab: SongsTab, val folder: String?, val scanning: Boolean, val message: String?)

    private val filters = combine(searchQuery, debouncedQuery, sortOrder, activeTab, selectedFolderPath) { raw, query, sort, tab, folder ->
        FilterParams(raw, query, sort, tab, folder, false, null)
    }.combine(isScanning) { params, scanning -> params.copy(scanning = scanning) }
        .combine(statusMessage) { params, message -> params.copy(message = message) }

    val uiState: StateFlow<SongsUiState> = combine(mediaRepository.mediaItems, playlistDao.observePlaylists(), filters) { allMedia, playlists, params ->
        val filtered = if (params.query.isBlank()) allMedia else allMedia.filter {
            it.title.contains(params.query.trim(), true) || it.artist.contains(params.query.trim(), true) || it.album.contains(params.query.trim(), true)
        }
        val sorted = sortItems(filtered, params.sort)
        val folders = filtered.groupBy { it.folderPath }.map { (path, items) ->
            FolderSummary(path, File(path).name.ifBlank { path.ifBlank { "Root" } }, items.size)
        }.sortedBy { it.displayName.lowercase() }
        val folderSongs = params.folder?.let { path -> sorted.filter { it.folderPath == path } }.orEmpty()
        SongsUiState(
            songs = sortItems(filterAudioItems(filtered), params.sort),
            folders = folders,
            folderSongs = folderSongs,
            selectedFolderPath = params.folder,
            playlists = playlists,
            isScanning = params.scanning,
            searchQuery = params.raw,
            sortOrder = params.sort,
            activeTab = params.tab,
            statusMessage = params.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), SongsUiState())

    fun onSearchQueryChange(query: String) { searchQuery.value = query }
    fun onSortOrderChange(order: SortOrder) { sortOrder.value = order }
    fun onTabChange(tab: SongsTab) { activeTab.value = tab }
    fun selectFolder(path: String) { selectedFolderPath.value = path }
    fun clearSelectedFolder() { selectedFolderPath.value = null }
    fun clearStatusMessage() { statusMessage.value = null }

    fun quickScanLibrary() = scanLibrary(LibraryScanMode.QUICK)
    fun fullScanLibrary() = scanLibrary(LibraryScanMode.FULL)
    fun startupScanLibrary() = scanLibrary(mediaRepository.getStartupScanMode())

    private fun scanLibrary(mode: LibraryScanMode) {
        if (isScanning.value) return
        isScanning.value = true
        viewModelScope.launch {
            try {
                val summary = mediaRepository.refreshLibrary(mode)
                statusMessage.value = when {
                    summary.alreadyRunning -> "A library scan is already in progress."
                    !summary.accessGranted -> "Storage permission is required to scan."
                    mode == LibraryScanMode.QUICK -> "Quick scan checked " + summary.discoveredCount + " media files"
                    else -> "Full scan checked " + summary.discoveredCount + " media files"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                statusMessage.value = error.message?.let { "Library scan failed: " + it } ?: "Library scan failed."
            } finally {
                isScanning.value = false
            }
        }
    }

    fun playSong(song: MediaItemModel, queue: List<MediaItemModel>) {
        playerController.playQueue(queue, queue.indexOfFirst { it.id == song.id }.coerceAtLeast(0))
    }
    fun playNext(song: MediaItemModel) { playerController.playNext(song); statusMessage.value = "Playing \"" + song.title + "\" next" }
    fun addToQueue(song: MediaItemModel) { playerController.addToQueue(song); statusMessage.value = "Added \"" + song.title + "\" to queue" }
    fun addTracksToPlaylist(playlistId: Long, playlistName: String, mediaIds: List<Long>) {
        viewModelScope.launch {
            val added = playlistDao.addTracksAtEnd(playlistId, mediaIds)
            statusMessage.value = if (added == 0) "All selected items were already in " + playlistName
                else "Added " + added + " item(s) to " + playlistName
        }
    }

    fun addToPlaylist(playlistId: Long, playlistName: String, mediaId: Long) {
        viewModelScope.launch {
            val inserted = playlistDao.addTrackAtEnd(playlistId, mediaId)
            statusMessage.value = if (inserted) "Added to " + playlistName else "Already in " + playlistName
        }
    }

    private fun sortItems(items: List<MediaItemModel>, order: SortOrder): List<MediaItemModel> = when (order) {
        SortOrder.TITLE -> items.sortedBy { it.title.lowercase() }
        SortOrder.ARTIST -> items.sortedBy { it.artist.lowercase() }
        SortOrder.ALBUM -> items.sortedBy { it.album.lowercase() }
        SortOrder.DURATION -> items.sortedByDescending { it.durationMs }
        SortOrder.DATE_ADDED -> items.sortedByDescending { it.dateAddedSec }
        SortOrder.SIZE -> items.sortedByDescending { it.sizeBytes }
    }

    companion object {
        fun factory(mediaRepository: MediaLibraryRepository, playlistDao: PlaylistDao, playerController: PlayerController): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SongsViewModel(mediaRepository, playlistDao, playerController) as T
            }
    }
}

internal fun filterAudioItems(items: List<MediaItemModel>): List<MediaItemModel> = items.filter { it.mediaType == MediaType.AUDIO }
