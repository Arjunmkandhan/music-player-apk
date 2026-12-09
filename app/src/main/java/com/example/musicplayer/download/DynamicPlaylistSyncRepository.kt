package com.example.musicplayer.download

// Context: Reconciles remote manifests with persisted playlist occurrences.

import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.source.PlaylistParseResult
import com.example.musicplayer.data.source.isImportable
import com.example.musicplayer.data.source.PlaylistSourceParser
import com.example.musicplayer.data.source.SourceUrlClassification
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class DynamicPlaylistSyncPhase {
    CHECKING_LOCAL_STATE,
    FETCHING_MANIFEST,
    VALIDATING_MANIFEST,
    RECONCILING,
    ENQUEUING_DOWNLOADS,
    SUCCEEDED,
    REJECTED,
    FAILED,
}

sealed interface DynamicPlaylistSyncResult {
    data class Success(
        val commit: DynamicPlaylistSyncCommit,
        val enqueueWarning: String? = null,
    ) : DynamicPlaylistSyncResult
    data class Rejected(val reason: String) : DynamicPlaylistSyncResult
    data class Failed(val reason: String) : DynamicPlaylistSyncResult
}

/**
 * Runs only on an explicit user action. There is deliberately no periodic or background polling.
 * Provider I/O happens before the Room transaction; the batch repository commits the complete
 * reconciliation and any additions job atomically, then enqueues the worker.
 */
class DynamicPlaylistSyncRepository(
    private val database: AppDatabase,
    private val jobsRepository: BatchJobRepository,
    parsers: List<PlaylistSourceParser>,
) {
    private val parsersByProvider = parsers.associateBy { it.provider }

    suspend fun sync(
        playlistId: Long,
        onPhaseChanged: (DynamicPlaylistSyncPhase) -> Unit = {},
    ): DynamicPlaylistSyncResult = withContext(Dispatchers.IO) {
        val mutex = locks.computeIfAbsent(playlistId) { Mutex() }
        mutex.withLock {
            try {
                onPhaseChanged(DynamicPlaylistSyncPhase.CHECKING_LOCAL_STATE)
                val playlist = database.dynamicPlaylistDao().getPlaylist(playlistId)
                    ?: return@withLock rejected(onPhaseChanged, "Remote playlist no longer exists.")
                if (!playlist.dynamicSyncEnabled) {
                    return@withLock rejected(onPhaseChanged, "Enable Dynamic Sync before syncing this playlist.")
                }
                val folder = File(playlist.directoryPath)
                if (!folder.isDirectory || !folder.canRead() || !folder.canWrite()) {
                    return@withLock rejected(
                        onPhaseChanged,
                        "The playlist folder is unavailable or not writable. No local playlist changes were made.",
                    )
                }
                val activeJob = database.batchJobDao().findActiveJob(playlistId)
                if (activeJob != null) {
                    return@withLock rejected(
                        onPhaseChanged,
                        "Wait for the current ${activeJob.status.name.lowercase().replace('_', ' ')} job to finish before syncing.",
                    )
                }
                val parser = parsersByProvider[playlist.provider]
                    ?: return@withLock rejected(onPhaseChanged, "No sync parser is available for this provider.")
                val source = SourceUrlClassification.Playlist(
                    provider = playlist.provider,
                    playlistId = playlist.remotePlaylistId,
                    canonicalUrl = playlist.canonicalUrl,
                )

                onPhaseChanged(DynamicPlaylistSyncPhase.FETCHING_MANIFEST)
                when (val parsed = parser.parse(source)) {
                    is PlaylistParseResult.Failure -> {
                        onPhaseChanged(DynamicPlaylistSyncPhase.FAILED)
                        DynamicPlaylistSyncResult.Failed("Sync was not applied: ${parsed.error.message}")
                    }
                    is PlaylistParseResult.Incomplete -> {
                        onPhaseChanged(DynamicPlaylistSyncPhase.VALIDATING_MANIFEST)
                        if (!parsed.manifest.isImportable) {
                            return@withLock rejected(onPhaseChanged, "The provider returned no usable tracks.")
                        }
                        onPhaseChanged(DynamicPlaylistSyncPhase.RECONCILING)
                        val commit = jobsRepository.reconcileSyncManifest(playlistId, parsed.manifest)
                        var enqueueWarning: String? = null
                        commit.downloadJob?.let { job ->
                            onPhaseChanged(DynamicPlaylistSyncPhase.ENQUEUING_DOWNLOADS)
                            try {
                                jobsRepository.enqueueCommittedJob(job.jobId)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                enqueueWarning = error.message ?: "The additions job is saved for WorkManager recovery."
                            }
                        }
                        onPhaseChanged(DynamicPlaylistSyncPhase.SUCCEEDED)
                        DynamicPlaylistSyncResult.Success(commit, enqueueWarning)
                    }
                    is PlaylistParseResult.Complete -> {
                        onPhaseChanged(DynamicPlaylistSyncPhase.VALIDATING_MANIFEST)
                        if (!parsed.manifest.isImportable) {
                            return@withLock rejected(onPhaseChanged, "The provider returned no usable tracks.")
                        }
                        onPhaseChanged(DynamicPlaylistSyncPhase.RECONCILING)
                        val commit = jobsRepository.reconcileSyncManifest(playlistId, parsed.manifest)
                        var enqueueWarning: String? = null
                        commit.downloadJob?.let { job ->
                            onPhaseChanged(DynamicPlaylistSyncPhase.ENQUEUING_DOWNLOADS)
                            try {
                                jobsRepository.enqueueCommittedJob(job.jobId)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                enqueueWarning = error.message ?: "The additions job is saved for WorkManager recovery."
                            }
                        }
                        onPhaseChanged(DynamicPlaylistSyncPhase.SUCCEEDED)
                        DynamicPlaylistSyncResult.Success(commit, enqueueWarning)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onPhaseChanged(DynamicPlaylistSyncPhase.FAILED)
                DynamicPlaylistSyncResult.Failed(
                    error.message ?: "Sync failed. Existing playlist data was left unchanged.",
                )
            }
        }
    }

    private fun rejected(
        onPhaseChanged: (DynamicPlaylistSyncPhase) -> Unit,
        reason: String,
    ): DynamicPlaylistSyncResult.Rejected {
        onPhaseChanged(DynamicPlaylistSyncPhase.REJECTED)
        return DynamicPlaylistSyncResult.Rejected(reason)
    }

    companion object {
        private val locks = ConcurrentHashMap<Long, Mutex>()
    }
}
