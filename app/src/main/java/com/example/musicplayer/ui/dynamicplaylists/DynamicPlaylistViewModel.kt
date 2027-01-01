package com.example.musicplayer.ui.dynamicplaylists

// Context: Owns remote playlist screen state and user actions.

import com.example.musicplayer.data.local.entity.PlaylistArtworkItem
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobKind
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.toModel
import com.example.musicplayer.data.source.NewPipePlaylistPageSource
import com.example.musicplayer.data.source.NewPipePlaylistParser
import com.example.musicplayer.data.source.OkHttpShareLinkRedirectResolver
import com.example.musicplayer.data.source.PlaylistManifest
import com.example.musicplayer.data.source.MAX_REMOTE_PLAYLIST_TRACKS
import com.example.musicplayer.data.source.isImportable
import com.example.musicplayer.data.source.PlaylistParseResult
import com.example.musicplayer.data.source.PlaylistSourceParser
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.data.source.SourceUrlClassification
import com.example.musicplayer.data.source.SourceUrlClassifier
import com.example.musicplayer.data.source.playlistForImport
import com.example.musicplayer.data.youtube.YouTubeMatchSnapshotCodec
import com.example.musicplayer.download.BatchJobRepository
import com.example.musicplayer.download.PlaylistFormatCheck
import com.example.musicplayer.download.PlaylistFormats
import com.example.musicplayer.download.BatchAudioFile
import com.example.musicplayer.download.DynamicPlaylistArchiveRepository
import com.example.musicplayer.download.DynamicPlaylistArchiveStats
import com.example.musicplayer.download.DynamicPlaylistIntegrityRepository
import com.example.musicplayer.download.DynamicPlaylistIntegrityReport
import com.example.musicplayer.download.DynamicPlaylistSyncRepository
import com.example.musicplayer.download.DynamicPlaylistSyncPhase
import com.example.musicplayer.download.DynamicPlaylistSyncResult
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job

data class PlaylistImportOptions(
    val concurrency: Int = BatchJobRepository.DEFAULT_CONCURRENCY,
    val formatPreference: String = BatchJobRepository.DEFAULT_FORMAT_PREFERENCE,
    val orderedEnabled: Boolean = true,
    val dynamicSyncEnabled: Boolean = false,
)

data class PlaylistPreviewState(
    val url: String = "",
    val isLoading: Boolean = false,
    val manifest: PlaylistManifest? = null,
    val message: String? = null,
    val error: String? = null,
)

data class PlaylistJobDetailState(
    val playlist: DynamicPlaylistEntity? = null,
    val jobs: List<BatchJobEntity> = emptyList(),
    val entries: List<DynamicPlaylistEntryEntity> = emptyList(),
    val itemsNewestFirst: List<BatchJobItemEntity> = emptyList(),
)

class DynamicPlaylistViewModel(
    private val context: Context,
    private val database: AppDatabase,
    private val jobsRepository: BatchJobRepository,
    private val parsers: List<PlaylistSourceParser>,
) : ViewModel() {
    private var previewJob: Job? = null
    private var formatJob: Job? = null
    private val _formats = MutableStateFlow(PlaylistFormats())
    internal val formats = _formats.asStateFlow()
    private val syncRepository = DynamicPlaylistSyncRepository(database, jobsRepository, parsers)
    private val storageScanner = StorageScanner(context.applicationContext)
    private val archiveRepository = DynamicPlaylistArchiveRepository(database, storageScanner)
    private val integrityRepository = DynamicPlaylistIntegrityRepository(database, storageScanner)
    private val _archiveStats = MutableStateFlow<Map<Long, DynamicPlaylistArchiveStats>>(emptyMap())
    val archiveStats: StateFlow<Map<Long, DynamicPlaylistArchiveStats>> = _archiveStats.asStateFlow()
    private val _integrityReports = MutableStateFlow<Map<Long, DynamicPlaylistIntegrityReport>>(emptyMap())
    val integrityReports: StateFlow<Map<Long, DynamicPlaylistIntegrityReport>> = _integrityReports.asStateFlow()
    private val _syncingPlaylistIds = MutableStateFlow<Set<Long>>(emptySet())
    val syncingPlaylistIds: StateFlow<Set<Long>> = _syncingPlaylistIds.asStateFlow()
    private val _syncPhases = MutableStateFlow<Map<Long, DynamicPlaylistSyncPhase>>(emptyMap())
    val syncPhases: StateFlow<Map<Long, DynamicPlaylistSyncPhase>> = _syncPhases.asStateFlow()
    private val _preview = MutableStateFlow(PlaylistPreviewState())
    val preview: StateFlow<PlaylistPreviewState> = _preview.asStateFlow()

    private val _options = MutableStateFlow(PlaylistImportOptions())
    val options: StateFlow<PlaylistImportOptions> = _options.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val playlists: StateFlow<List<DynamicPlaylistEntity>> = database.dynamicPlaylistDao()
        .observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val playlistArtwork: StateFlow<Map<Long, List<PlaylistArtworkItem>>> = database.dynamicPlaylistDao()
        .observePlaylistArtwork().map { items -> items.groupBy { it.playlistId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

    val jobs: StateFlow<List<BatchJobEntity>> = jobsRepository.observeJobs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    internal fun cancelFormatCheck() {
        formatJob?.cancel()
        formatJob = null
        _formats.value = PlaylistFormats()
        if (_options.value.formatPreference != "mp4") {
            _options.value = _options.value.copy(formatPreference = BatchJobRepository.DEFAULT_FORMAT_PREFERENCE)
        }
    }

    internal fun checkAudioFormats() {
        val current = _preview.value
        val manifest = current.manifest ?: return
        if (_formats.value.checking || current.isLoading) return
        cancelFormatCheck()
        val total = manifest.tracks.size.coerceAtMost(MAX_REMOTE_PLAYLIST_TRACKS)
        _formats.value = PlaylistFormats(checking = true, total = total)
        formatJob = viewModelScope.launch {
            val result = PlaylistFormatCheck(context.applicationContext).inspect(manifest) { count ->
                _formats.value = _formats.value.copy(checked = count)
            }
            _formats.value = result
        }
    }

    fun onUrlChange(value: String) {
        cancelFormatCheck()
        previewJob?.cancel()
        previewJob = null
        _preview.value = PlaylistPreviewState(url = value)
    }

    fun updateOptions(options: PlaylistImportOptions) {
        _options.value = options
    }

    fun previewPlaylist() {
        val input = _preview.value.url.trim()
        if (input.isBlank() || _preview.value.isLoading) return
        cancelFormatCheck()
        previewJob = viewModelScope.launch {
            _preview.value = PlaylistPreviewState(url = input, isLoading = true)
            try {
                val classification = withContext(Dispatchers.IO) {
                    SourceUrlClassifier.classifyShareLink(input, OkHttpShareLinkRedirectResolver())
                }
                val source = classification.playlistForImport()
                if (source == null) {
                    val detail = when (classification) {
                        is SourceUrlClassification.Track -> "This is a track link, not a playlist. Use Add song from link for individual tracks."
                        is SourceUrlClassification.SystemList -> "YouTube Mix and radio lists cannot be imported as stable playlists."
                        is SourceUrlClassification.Malformed -> "The playlist URL is invalid."
                        is SourceUrlClassification.UnknownSource -> "Unsupported link host: ${classification.host ?: "unknown"}."
                        is SourceUrlClassification.Unsupported -> "This playlist type is not supported."
                        else -> "The link does not identify a supported public playlist."
                    }
                    _preview.value = PlaylistPreviewState(url = input, error = detail)
                    return@launch
                }
                val parser = parsers.firstOrNull { it.provider == source.provider }
                if (parser == null) {
                    _preview.value = PlaylistPreviewState(url = input, error = "No importer is available for this provider.")
                    return@launch
                }
                when (val result = withContext(Dispatchers.IO) { parser.parse(source) }) {
                    is PlaylistParseResult.Complete -> {
                        val overLimit = result.manifest.tracks.size > MAX_REMOTE_PLAYLIST_TRACKS
                        _preview.value = PlaylistPreviewState(
                            url = input,
                            manifest = result.manifest,
                            message = if (overLimit) "The first $MAX_REMOTE_PLAYLIST_TRACKS available tracks will be imported." else "Complete manifest verified. Review the tracks and settings before importing.",
                        )
                    }
                    is PlaylistParseResult.Incomplete -> _preview.value = PlaylistPreviewState(
                        url = input,
                        manifest = result.manifest,
                        message = if (result.manifest.isImportable) {
                            "Partial source response: ${result.manifest.tracks.size.coerceAtMost(MAX_REMOTE_PLAYLIST_TRACKS)} available tracks can be imported. Missing tracks will be skipped; partial responses never archive local tracks."
                        } else null,
                        error = if (result.manifest.isImportable) null else "The provider returned no usable tracks (${result.reason}).",
                    )
                    is PlaylistParseResult.Failure -> _preview.value = PlaylistPreviewState(
                        url = input,
                        error = result.error.message,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _preview.value = PlaylistPreviewState(
                    url = input,
                    error = error.message ?: "Could not read this playlist.",
                )
            }
        }
    }

    fun importPreview(onImported: (Long) -> Unit) {
        val manifest = _preview.value.manifest ?: return
        if (!manifest.isImportable || _formats.value.checking || _preview.value.isLoading) return
        val selected = _options.value
        viewModelScope.launch {
            _preview.value = _preview.value.copy(isLoading = true, error = null)
            try {
                val job = jobsRepository.createJob(
                    manifest = manifest,
                    kind = BatchJobKind.INITIAL_IMPORT,
                    concurrencyLimit = selected.concurrency,
                    formatPreference = selected.formatPreference,
                )
                database.dynamicPlaylistDao().getPlaylist(job.dynamicPlaylistId)?.let { playlist ->
                    database.dynamicPlaylistDao().updatePlaylist(
                        playlist.copy(
                            orderedEnabled = selected.orderedEnabled,
                            dynamicSyncEnabled = selected.dynamicSyncEnabled,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                cancelFormatCheck()
                _preview.value = PlaylistPreviewState()
                _message.value = "Import queued. You can follow each track's progress below."
                onImported(job.dynamicPlaylistId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _preview.value = _preview.value.copy(
                    isLoading = false,
                    error = error.message ?: "Could not create the playlist job.",
                )
            }
        }
    }

    fun deleteRemotePlaylists(playlistIds: Set<Long>) {
        if (playlistIds.isEmpty()) return
        viewModelScope.launch {
            try {
                val activeStatuses = setOf(
                    BatchJobStatus.QUEUED,
                    BatchJobStatus.RUNNING,
                    BatchJobStatus.PAUSED_RATE_LIMITED,
                )
                val relatedJobs = jobs.value.filter {
                    it.dynamicPlaylistId in playlistIds && it.status in activeStatuses
                }
                relatedJobs.forEach { jobsRepository.cancelJob(it.jobId) }
                playlistIds.forEach { database.dynamicPlaylistDao().deletePlaylist(it) }
                _message.value = "${playlistIds.size} remote playlist(s) deleted. Downloaded audio files were retained."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _message.value = error.message ?: "Could not delete the selected remote playlists."
            }
        }
    }

    fun observeItems(jobId: String): Flow<List<BatchJobItemEntity>> =
        jobsRepository.observeItems(jobId)

    internal fun observePlaylistSummaries() = database.dynamicPlaylistDao().observePlaylistSummaries()

    internal fun observeTransfers(jobId: String) = jobsRepository.observeTransfers(jobId)

    fun observeEntries(playlistId: Long): Flow<List<DynamicPlaylistEntryEntity>> =
        database.dynamicPlaylistDao().observeActiveEntries(playlistId)

    fun observeJobDetail(playlistId: Long): Flow<PlaylistJobDetailState> = combine(
        database.dynamicPlaylistDao().observePlaylist(playlistId),
        jobsRepository.observeJobs(),
        observeEntries(playlistId),
        jobsRepository.observePlaylistItems(playlistId),
    ) { playlist, allJobs, entries, items ->
        PlaylistJobDetailState(playlist, allJobs.filter { it.dynamicPlaylistId == playlistId }, entries, items)
    }

    fun observeMediaById(playlistId: Long) = database.dynamicPlaylistDao().observeActiveMedia(playlistId)
        .map { items -> items.playableById() }
        .flowOn(Dispatchers.IO)

    fun syncPlaylist(playlistId: Long) {
        if (playlistId in _syncingPlaylistIds.value) return
        viewModelScope.launch {
            _syncingPlaylistIds.value = _syncingPlaylistIds.value + playlistId
            try {
                when (val result = syncRepository.sync(playlistId) { phase ->
                    _syncPhases.value = _syncPhases.value + (playlistId to phase)
                }) {
                    is DynamicPlaylistSyncResult.Success -> {
                        val commit = result.commit
                        _message.value = buildString {
                            append("Sync complete: ${commit.addedOccurrences} added, ")
                            append("${commit.reactivatedOccurrences} restored, ")
                            append("${commit.archivedOccurrences} archived.")
                            if (commit.archivalSkipped) append(" The source response was partial, so missing tracks were not archived.")
                            if (commit.downloadJob != null && result.enqueueWarning == null) append(" New downloads queued.")
                            else if (commit.downloadJob != null) append(" The additions job is saved; WorkManager will recover it when pending jobs are reconciled.")
                            else append(" No downloads needed.")
                        }
                    }
                    is DynamicPlaylistSyncResult.Rejected -> _message.value = result.reason
                    is DynamicPlaylistSyncResult.Failed -> _message.value = result.reason
                }
            } finally {
                _syncingPlaylistIds.value = _syncingPlaylistIds.value - playlistId
                _syncPhases.value = _syncPhases.value - playlistId
                refreshMaintenance(playlistId)
            }
        }
    }

    fun refreshMaintenance(playlistId: Long) {
        viewModelScope.launch {
            runCatching { archiveRepository.preview(playlistId) }
                .onSuccess { _archiveStats.value = _archiveStats.value + (playlistId to it) }
            runCatching { integrityRepository.inspectPlaylist(playlistId) }
                .onSuccess { _integrityReports.value = _integrityReports.value + (playlistId to it) }
        }
    }

    /** Called only from the confirmation dialog's affirmative action. */
    fun purgeArchived(playlistId: Long) {
        viewModelScope.launch {
            runCatching { archiveRepository.purge(playlistId) }
                .onSuccess { result ->
                    _message.value = "Archive cleanup: ${result.removedOccurrences} entries removed, " +
                        "${result.deletedFiles} files deleted, ${result.detachedSharedFiles} shared files retained." +
                        if (result.failedFiles > 0) " ${result.failedFiles} items need retry." else ""
                    refreshMaintenance(playlistId)
                }
                .onFailure { _message.value = it.message ?: "Could not purge archived tracks." }
        }
    }

    fun recreatePlaylistFolder(playlistId: Long) {
        viewModelScope.launch {
            val restored = runCatching { integrityRepository.recreatePlaylistFolder(playlistId) }.getOrDefault(false)
            _message.value = if (restored) "Playlist folder is available again." else
                "Could not recreate the playlist folder. Check storage permission and the app music folder."
            refreshMaintenance(playlistId)
        }
    }

    fun setSourceOrder(playlistId: Long, enabled: Boolean) {
        viewModelScope.launch {
            try {
                database.dynamicPlaylistDao().updateOrderPreference(playlistId, enabled, System.currentTimeMillis())
                _message.value = "Playlist order updated."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _message.value = error.message ?: "Could not update playlist preference."
            }
        }
    }

    fun setDynamicSync(playlistId: Long, enabled: Boolean) {
        viewModelScope.launch {
            try {
                database.dynamicPlaylistDao().updateSyncPreference(playlistId, enabled, System.currentTimeMillis())
                _message.value = "Dynamic sync preference updated."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _message.value = error.message ?: "Could not update playlist preference."
            }
        }
    }

    /** Saves a complete custom order together with its default view. */
    suspend fun saveCustomOrder(playlistId: Long, orderedEntryIds: List<Long>): Boolean {
        val playlists = database.dynamicPlaylistDao()
        return database.withTransaction {
            if (!playlists.reorderCustomEntries(playlistId, orderedEntryIds)) return@withTransaction false
            playlists.updateOrderPreference(playlistId, false, System.currentTimeMillis())
            true
        }
    }

    /**
     * Builds playback from the exact displayed occurrence sequence. A missing local file is
     * skipped; repeated occurrences referencing the same media row remain repeated in the queue.
     */
    suspend fun loadPlaybackQueue(
        playlistId: Long,
        displayedEntries: List<DynamicPlaylistEntryEntity>,
        startEntryId: Long? = null,
    ): DynamicPlaylistPlaybackQueue = withContext(Dispatchers.IO) {
        val mediaById = database.dynamicPlaylistDao().getPlayableMedia(playlistId).playableById()
        buildDynamicPlaylistPlaybackQueue(displayedEntries, mediaById, startEntryId)
    }

    private fun List<MediaItemEntity>.playableById() = asSequence()
        .distinctBy { it.id }
        .filter { BatchAudioFile.hasAudio(File(it.filePath)) }
        .associate { it.id to it.toModel() }

    fun retryItem(jobId: String, entryId: Long) {
        viewModelScope.launch {
            runCatching { jobsRepository.retryItem(jobId, entryId) }
                .onSuccess { _message.value = "Retry queued." }
                .onFailure { _message.value = it.message ?: "Could not retry this track." }
        }
    }

    fun downloadMissingTracks(playlistId: Long, entryId: Long? = null, failedOnly: Boolean = false) {
        viewModelScope.launch {
            try {
                val count = jobsRepository.queueMissingDownloads(playlistId, entryId, failedOnly)
                _message.value = if (count == 0) "No missing tracks are ready to download." else "Queued $count track(s)."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _message.value = error.message ?: "Could not queue the downloads."
            }
        }
    }

    fun retryFailedItems(jobId: String) {
        viewModelScope.launch {
            runCatching { jobsRepository.retryFailedItems(jobId) }
                .onSuccess { count -> _message.value = "Retrying $count failed track(s)." }
                .onFailure { _message.value = it.message ?: "Could not retry failed tracks." }
        }
    }

    fun restartJob(jobId: String) {
        viewModelScope.launch {
            runCatching { jobsRepository.restartJob(jobId) }
                .onSuccess { _message.value = "Remaining tracks queued again." }
                .onFailure { _message.value = it.message ?: "Could not restart this job." }
        }
    }

    fun resumePausedJob(jobId: String) {
        viewModelScope.launch {
            runCatching { jobsRepository.resumePausedJob(jobId) }
                .onSuccess { _message.value = "Playlist job resumed." }
                .onFailure { _message.value = it.message ?: "Could not resume this job." }
        }
    }

    fun cancelJob(jobId: String) {
        viewModelScope.launch {
            runCatching { jobsRepository.cancelJob(jobId) }
                .onSuccess { _message.value = "Job cancelled." }
                .onFailure { _message.value = it.message ?: "Could not cancel this job." }
        }
    }

    fun selectCandidate(jobId: String, entryId: Long, candidateId: String) {
        viewModelScope.launch {
            runCatching { jobsRepository.selectCandidate(jobId, entryId, candidateId) }
                .onSuccess { _message.value = "YouTube match selected. Download queued." }
                .onFailure { _message.value = it.message ?: "Could not select this match." }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun decodeCandidates(entry: DynamicPlaylistEntryEntity) =
        entry.matchSnapshotJson?.let { runCatching { YouTubeMatchSnapshotCodec().decode(it) }.getOrNull() }

    companion object {
        fun factory(context: Context, database: AppDatabase, jobsRepository: BatchJobRepository): ViewModelProvider.Factory {
            val parsers = listOf(
                com.example.musicplayer.data.source.SpotifyEmbedPlaylistParser(),
                NewPipePlaylistParser(SourceProvider.YOUTUBE, NewPipePlaylistPageSource()),
                NewPipePlaylistParser(SourceProvider.YOUTUBE_MUSIC, NewPipePlaylistPageSource()),
            )
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DynamicPlaylistViewModel(context.applicationContext, database, jobsRepository, parsers) as T
            }
        }
    }
}
