package com.example.musicplayer.data.local

// Context: Checks library reconciliation safety boundaries.

import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaType
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaLibraryRepositorySafetyTest {
    @Test fun partialFullScanNeverSelectsStaleRowsForDeletion() {
        val root = Files.createTempDirectory("music-scan-safety").toFile()
        try {
            val inaccessibleChild = File(root, "removed-folder/song.mp3")
            val row = MediaItemEntity(
                filePath = inaccessibleChild.absolutePath, folderPath = inaccessibleChild.parent.orEmpty(),
                title = "Track", artist = "Artist", album = "Album", durationMs = 1000,
                sizeBytes = 100, dateAddedSec = 1, mediaType = MediaType.AUDIO,
            )
            val access = StorageScanner.StorageAccess(audioAllowed = true, videoAllowed = true)
            assertEquals(emptyList<String>(), selectStaleMediaPaths(listOf(row), access, LibraryScanMode.FULL, scanComplete = false))
            assertEquals(listOf(inaccessibleChild.absolutePath), selectStaleMediaPaths(listOf(row), access, LibraryScanMode.FULL, scanComplete = true))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun quickScanNeverSelectsStaleRowsEvenWhenComplete() {
        val row = MediaItemEntity(
            filePath = "/not-present/song.mp3", folderPath = "/not-present", title = "Track",
            artist = "Artist", album = "Album", durationMs = 1000, sizeBytes = 100,
            dateAddedSec = 1, mediaType = MediaType.AUDIO,
        )
        val access = StorageScanner.StorageAccess(audioAllowed = true, videoAllowed = true)
        assertEquals(emptyList<String>(), selectStaleMediaPaths(listOf(row), access, LibraryScanMode.QUICK, scanComplete = true))
    }
}