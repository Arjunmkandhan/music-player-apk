package com.example.musicplayer.download

// Context: Verifies archive and file-integrity behavior.

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.LibraryScanMode
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobKind
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.source.SourceProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DynamicPlaylistArchiveAndIntegrityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: AppDatabase
    private lateinit var root: File
    private lateinit var archive: DynamicPlaylistArchiveRepository
    private lateinit var scanner: StorageScanner

    @Before fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        root = File(context.cacheDir, "dynamic-archive-test").apply { mkdirs() }
        scanner = StorageScanner(context)
        archive = DynamicPlaylistArchiveRepository(database, scanner, StorageScanner.StorageAccess(true, true))
    }

    @After fun tearDown() { database.close(); root.deleteRecursively() }

    @Test fun sharedActivePlaylistReferencePreventsPhysicalDeletion() = runBlocking {
        val firstDirectory = File(root, "first").apply { mkdirs() }
        val secondDirectory = File(root, "second").apply { mkdirs() }
        val first = playlist("first", firstDirectory)
        val second = playlist("second", secondDirectory)
        val file = File(firstDirectory, "shared.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val mediaId = media(file)
        val archivedId = entry(first, mediaId, "archived", DynamicPlaylistEntryState.ARCHIVED)
        entry(second, mediaId, "active", DynamicPlaylistEntryState.ACTIVE)

        val stats = archive.preview(first)
        assertEquals(1, stats.archivedOccurrences)
        assertEquals(1, stats.sharedFiles)
        val result = archive.purge(first)

        assertEquals(1, result.removedOccurrences)
        assertEquals(1, result.detachedSharedFiles)
        assertTrue(file.exists())
        assertNull(database.dynamicPlaylistDao().getEntry(archivedId))
        assertNotNull(database.mediaDao().findById(mediaId))
    }

    @Test fun ordinaryPlaylistReferenceProtectsArchivedMediaFile() = runBlocking {
        val dynamicPlaylistId = playlist("ordinary-shared")
        val file = File(root, "ordinary-shared.mp3").apply { writeBytes(byteArrayOf(4, 5)) }
        val mediaId = media(file)
        val archivedEntry = entry(dynamicPlaylistId, mediaId, "archived-ordinary", DynamicPlaylistEntryState.ARCHIVED)
        val ordinaryPlaylistId = database.playlistDao().create(
            PlaylistEntity(name = "Keep this song", createdAt = System.currentTimeMillis()),
        )
        database.playlistDao().addTrackAtEnd(ordinaryPlaylistId, mediaId)

        val preview = archive.preview(dynamicPlaylistId)
        val result = archive.purge(dynamicPlaylistId)

        assertEquals(1, preview.sharedFiles)
        assertEquals(1, result.detachedSharedFiles)
        assertTrue(file.exists())
        assertNull(database.dynamicPlaylistDao().getEntry(archivedEntry))
        assertNotNull(database.mediaDao().findById(mediaId))
    }

    @Test fun deniedStorageAccessNeverDeletesAnArchivedFile() = runBlocking {
        val playlistId = playlist("permission-denied")
        val file = File(root, "permission-denied.mp3").apply { writeBytes(byteArrayOf(7, 8)) }
        val mediaId = media(file)
        val entryId = entry(playlistId, mediaId, "denied-entry", DynamicPlaylistEntryState.ARCHIVED)
        val deniedRepository = DynamicPlaylistArchiveRepository(
            database,
            scanner,
            StorageScanner.StorageAccess(false, false),
        )

        val result = deniedRepository.purge(playlistId)

        assertEquals(1, result.failedFiles)
        assertTrue(file.exists())
        assertNotNull(database.dynamicPlaylistDao().getEntry(entryId))
        assertNotNull(database.mediaDao().findById(mediaId))
    }

    @Test fun activeBatchJobKeepsArchivedOccurrenceAndFileUntilJobFinishes() = runBlocking {
        val playlistId = playlist("active-job")
        val file = File(root, "active-job.mp3").apply { writeBytes(byteArrayOf(9, 10)) }
        val mediaId = media(file)
        val entryId = entry(playlistId, mediaId, "active-job-entry", DynamicPlaylistEntryState.ARCHIVED)
        val now = System.currentTimeMillis()
        val job = BatchJobEntity(
            jobId = "active-archive-test",
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = BatchJobStatus.RUNNING,
            concurrencyLimit = 1,
            maxItemAttempts = 3,
            formatPreference = "audio_best",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val item = BatchJobItemEntity(
            jobId = job.jobId,
            entryId = entryId,
            status = BatchJobItemStatus.DOWNLOADING,
            attemptCount = 1,
            lastErrorCode = null,
            lastErrorMessage = null,
            nextRetryAt = null,
            selectedVideoId = null,
            selectedVideoCanonicalUrl = null,
            formatPreference = "audio_best",
            outputMediaId = null,
            outputPath = null,
        )
        assertTrue(database.batchJobDao().createJobWithItems(job, listOf(item)))

        val result = archive.purge(playlistId)

        assertEquals(1, result.failedFiles)
        assertTrue(file.exists())
        assertNotNull(database.dynamicPlaylistDao().getEntry(entryId))
    }

    @Test fun confirmedPurgeCleansMappingWhenFileIsAlreadyMissing() = runBlocking {
        val playlist = playlist("missing")
        val file = File(root, "already-gone.mp3")
        val mediaId = media(file)
        val entryId = entry(playlist, mediaId, "missing-entry", DynamicPlaylistEntryState.ARCHIVED)

        val result = archive.purge(playlist)

        assertEquals(1, result.removedOccurrences)
        assertEquals(0, result.failedFiles)
        assertNull(database.dynamicPlaylistDao().getEntry(entryId))
        assertNull(database.mediaDao().findById(mediaId))
    }

    @Test fun failedDeletePreservesArchiveMappingForRetry() = runBlocking {
        val playlist = playlist("retry")
        val directoryAsFile = File(root, "not-empty.mp3").apply { mkdirs() }
        File(directoryAsFile, "child").writeText("keep")
        val mediaId = media(directoryAsFile)
        val entryId = entry(playlist, mediaId, "retry-entry", DynamicPlaylistEntryState.ARCHIVED)

        val failed = archive.purge(playlist)
        assertEquals(1, failed.failedFiles)
        assertNotNull(database.dynamicPlaylistDao().getEntry(entryId))
        assertTrue(directoryAsFile.exists())

        directoryAsFile.deleteRecursively()
        val retried = archive.purge(playlist)
        assertEquals(1, retried.removedOccurrences)
        assertNull(database.dynamicPlaylistDao().getEntry(entryId))
        assertNull(database.mediaDao().findById(mediaId))
    }

    @Test fun inaccessibleOrQuickScanNeverTriggersFolderPruning() = runBlocking {
        val playlistId = playlist("integrity")
        val integrity = DynamicPlaylistIntegrityRepository(database, scanner, StorageScanner.StorageAccess(true, true))
        val denied = integrity.inspectAfterFullScan(StorageScanner.StorageAccess(false, false), LibraryScanMode.FULL)
        val quick = integrity.inspectAfterFullScan(StorageScanner.StorageAccess(true, true), LibraryScanMode.QUICK)
        assertNull(denied)
        assertNull(quick)
        val deniedInspector = DynamicPlaylistIntegrityRepository(
            database, scanner, StorageScanner.StorageAccess(false, false),
        )
        assertEquals(DynamicPlaylistFolderAvailability.UNKNOWN, deniedInspector.inspectPlaylist(playlistId).folderAvailability)
        assertNotNull(database.dynamicPlaylistDao().getPlaylist(playlistId))
    }

    @Test fun externallyDeletedFolderIsReportedWithoutDeletingPlaylistMetadata() = runBlocking {
        val missingFolder = File(root, "removed-folder")
        val playlistId = playlist("folder", missingFolder)
        val report = DynamicPlaylistIntegrityRepository(database, scanner, StorageScanner.StorageAccess(true, true)).inspectPlaylist(playlistId)
        assertEquals(DynamicPlaylistFolderAvailability.MISSING, report.folderAvailability)
        assertNotNull(database.dynamicPlaylistDao().getPlaylist(playlistId))
    }

    @Test fun partialPurgeRemovesSuccessfulFileAndRetainsFailedOccurrenceForRetry() = runBlocking {
        val playlistId = playlist("partial")
        val goodFile = File(root, "good.mp3").apply { writeBytes(byteArrayOf(1)) }
        val badDirectory = File(root, "bad.mp3").apply { mkdirs() }
        File(badDirectory, "child").writeText("keep")
        val goodMedia = media(goodFile)
        val badMedia = media(badDirectory)
        val goodEntry = entry(playlistId, goodMedia, "good", DynamicPlaylistEntryState.ARCHIVED)
        val badEntry = entry(playlistId, badMedia, "bad", DynamicPlaylistEntryState.ARCHIVED)

        val result = archive.purge(playlistId)

        assertEquals(1, result.deletedFiles)
        assertEquals(1, result.failedFiles)
        assertFalse(goodFile.exists())
        assertNull(database.dynamicPlaylistDao().getEntry(goodEntry))
        assertNotNull(database.dynamicPlaylistDao().getEntry(badEntry))
        assertTrue(badDirectory.exists())
    }

    @Test fun successfulFullScanCanReportMissingFolderButNeverDeletesMetadata() = runBlocking {
        val missingFolder = File(root, "full-scan-missing")
        val playlistId = playlist("full-scan", missingFolder)
        val report = DynamicPlaylistIntegrityRepository(database, scanner, StorageScanner.StorageAccess(true, true)).inspectAfterFullScan(
            StorageScanner.StorageAccess(true, true),
            LibraryScanMode.FULL,
        )
        assertEquals(DynamicPlaylistFolderAvailability.MISSING, report?.single()?.second?.folderAvailability)
        assertNotNull(database.dynamicPlaylistDao().getPlaylist(playlistId))
    }

    private suspend fun playlist(name: String, directory: File = root): Long {
        val now = System.currentTimeMillis()
        return database.dynamicPlaylistDao().insertPlaylist(DynamicPlaylistEntity(
            provider = SourceProvider.YOUTUBE, remotePlaylistId = "PL-$name",
            canonicalUrl = "https://www.youtube.com/playlist?list=PL-$name", displayName = name,
            directoryPath = directory.absolutePath, orderedEnabled = true, dynamicSyncEnabled = false,
            createdAt = now, updatedAt = now, lastSuccessfulSyncAt = null,
        ))
    }

    private suspend fun media(file: File): Long = database.mediaDao().upsert(MediaItemEntity(
        filePath = file.absolutePath, folderPath = file.parentFile!!.absolutePath, title = file.name,
        artist = "Artist", album = "Album", durationMs = 1000, sizeBytes = 3,
        dateAddedSec = System.currentTimeMillis() / 1000, mediaType = MediaType.AUDIO,
    ))

    private suspend fun entry(playlistId: Long, mediaId: Long, key: String, state: DynamicPlaylistEntryState): Long =
        database.dynamicPlaylistDao().insertEntry(DynamicPlaylistEntryEntity(
            playlistId = playlistId, occurrenceKey = key, providerTrackId = key, duplicateOrdinal = 0,
            sourcePosition = 0, customPosition = 0, title = key, creator = null, durationMs = 1000,
            canonicalTrackUrl = null, matchSnapshotJson = null, mediaId = mediaId, state = state,
            archivedAt = if (state == DynamicPlaylistEntryState.ARCHIVED) System.currentTimeMillis() else null,
            lastSeenInRemoteAt = System.currentTimeMillis(),
        ))
}