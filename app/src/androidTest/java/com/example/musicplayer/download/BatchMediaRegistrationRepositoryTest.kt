package com.example.musicplayer.download

// Context: Verifies media publication registration and occurrence links.

import com.example.musicplayer.writeRemoteAudioFixture
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.MainActivity
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.ui.dynamicplaylists.buildDynamicPlaylistPlaybackQueue
import com.example.musicplayer.data.local.entity.toModel
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobKind
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.source.SourceProvider
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatchMediaRegistrationRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: AppDatabase

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDatabase() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun publishedFileRegistrationIsAtomicAndIdempotent() = runBlocking {
        val directory = File(context.cacheDir, "batch-registration-${UUID.randomUUID()}").apply { mkdirs() }
        val file = File(directory, "Track #1 100%25.m4a")
        try {
            val playlistId = insertPlaylist("playlist-a", directory)
            val entryId = insertEntry(playlistId, "occurrence-a")
            val jobId = insertJob(playlistId, "job-a", entryId)
            val repository = BatchMediaRegistrationRepository(database, StorageScanner(context))

            file.writeText("#EXTM3U\n#EXT-X-VERSION:3")
            assertThrows(IOException::class.java) {
                runBlocking { repository.registerPublishedOutput(jobId, playlistId, entryId, file) }
            }
            assertEquals(null, database.dynamicPlaylistDao().getEntry(entryId)?.mediaId)
            assertEquals(null, database.batchJobDao().getJobItem(jobId, entryId)?.outputPath)

            file.writeRemoteAudioFixture()
            val first = repository.registerPublishedOutput(jobId, playlistId, entryId, file)
            val repeated = repository.registerPublishedOutput(jobId, playlistId, entryId, file)

            assertEquals(first.id, repeated.id)
            assertEquals(1, database.mediaDao().getAll().size)
            assertEquals(first.id, database.dynamicPlaylistDao().getEntriesIncludingArchived(playlistId).single().mediaId)
            val item = database.batchJobDao().getJobItem(jobId, entryId)!!
            assertEquals(first.id, item.outputMediaId)
            assertEquals(file.canonicalPath, item.outputPath)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun spotifyOccurrencePlaysRegisteredAudioFromItsExactLocalPath() = runBlocking {
        val directory = File(context.cacheDir, "Mix #1 ${UUID.randomUUID()}").apply { mkdirs() }
        val file = File(directory, "Track 100%25.m4a").apply { writeRemoteAudioFixture() }
        try {
            val playlistId = insertPlaylist("offline-match", directory)
            val entryId = insertEntry(playlistId, "matched-track")
            val jobId = insertJob(playlistId, "selected-job", entryId)
            val jobs = database.batchJobDao()
            val item = requireNotNull(jobs.getJobItem(jobId, entryId))
            jobs.setItemSelection(item.itemId, "fixture", "https://youtu.be/fixture", BatchJobItemStatus.DOWNLOADING)
            BatchMediaRegistrationRepository(database, StorageScanner(context))
                .registerPublishedOutput(jobId, playlistId, entryId, file)

            val playlists = database.dynamicPlaylistDao()
            val queue = buildDynamicPlaylistPlaybackQueue(
                playlists.getActiveEntries(playlistId),
                playlists.getPlayableMedia(playlistId).associate { it.id to it.toModel() },
                startEntryId = entryId,
            )
            ActivityScenario.launch(MainActivity::class.java).use {
                withContext(Dispatchers.Main) {
                    val controller = PlayerController(context)
                    try {
                        controller.playQueue(queue.tracks, queue.startIndex)
                        withTimeout(15_000) { controller.isPlaying.first { playing -> playing } }
                        assertEquals(file.canonicalPath, controller.currentMediaItem.value?.filePath)
                    } finally {
                        controller.sessionPlayer.value?.clearMediaItems()
                        controller.close()
                    }
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun failedBatchOwnershipRollsBackMediaAndOccurrenceMapping() = runBlocking {
        val firstDirectory = File(context.cacheDir, "batch-registration-a-${UUID.randomUUID()}").apply { mkdirs() }
        val secondDirectory = File(context.cacheDir, "batch-registration-b-${UUID.randomUUID()}").apply { mkdirs() }
        val file = File(firstDirectory, "Track #1 100%25.m4a").apply { writeRemoteAudioFixture() }
        try {
            val firstPlaylistId = insertPlaylist("playlist-first", firstDirectory)
            val firstEntryId = insertEntry(firstPlaylistId, "occurrence-first")
            insertJob(firstPlaylistId, "job-first", firstEntryId)

            val secondPlaylistId = insertPlaylist("playlist-second", secondDirectory)
            val secondEntryId = insertEntry(secondPlaylistId, "occurrence-second")
            val secondJobId = insertJob(secondPlaylistId, "job-second", secondEntryId)

            val repository = BatchMediaRegistrationRepository(database, StorageScanner(context))
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    repository.registerPublishedOutput(
                        secondJobId,
                        firstPlaylistId,
                        firstEntryId,
                        file,
                    )
                }
            }

            assertEquals(0, database.mediaDao().getAll().size)
            assertEquals(
                null,
                database.dynamicPlaylistDao().getEntriesIncludingArchived(firstPlaylistId).single().mediaId,
            )
            assertEquals(
                null,
                database.batchJobDao().getJobItem(secondJobId, secondEntryId)?.outputMediaId,
            )
        } finally {
            firstDirectory.deleteRecursively()
            secondDirectory.deleteRecursively()
        }
    }

    private suspend fun insertPlaylist(remoteId: String, directory: File): Long {
        val now = System.currentTimeMillis()
        return database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.SPOTIFY,
                remotePlaylistId = remoteId,
                canonicalUrl = "https://open.spotify.com/playlist/$remoteId",
                displayName = remoteId,
                directoryPath = directory.canonicalPath,
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
    }

    private suspend fun insertEntry(playlistId: Long, occurrenceKey: String): Long =
        database.dynamicPlaylistDao().insertEntry(
            DynamicPlaylistEntryEntity(
                playlistId = playlistId,
                occurrenceKey = occurrenceKey,
                providerTrackId = occurrenceKey,
                duplicateOrdinal = 0,
                sourcePosition = 0,
                customPosition = 0,
                title = "Track",
                creator = "Artist",
                durationMs = 1000L,
                canonicalTrackUrl = null,
                matchSnapshotJson = null,
                mediaId = null,
                state = DynamicPlaylistEntryState.ACTIVE,
                archivedAt = null,
                lastSeenInRemoteAt = System.currentTimeMillis(),
            ),
        )

    private suspend fun insertJob(playlistId: Long, jobId: String, entryId: Long): String {
        val now = System.currentTimeMillis()
        val job = BatchJobEntity(
            jobId = jobId,
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = BatchJobStatus.QUEUED,
            concurrencyLimit = 1,
            maxItemAttempts = 3,
            formatPreference = "AUDIO",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val item = BatchJobItemEntity(
            jobId = jobId,
            entryId = entryId,
            status = BatchJobItemStatus.PENDING,
            attemptCount = 0,
            lastErrorCode = null,
            lastErrorMessage = null,
            nextRetryAt = null,
            selectedVideoId = null,
            selectedVideoCanonicalUrl = null,
            formatPreference = null,
            outputMediaId = null,
            outputPath = null,
        )
        check(database.batchJobDao().createJobWithItems(job, listOf(item)))
        return jobId
    }
}
