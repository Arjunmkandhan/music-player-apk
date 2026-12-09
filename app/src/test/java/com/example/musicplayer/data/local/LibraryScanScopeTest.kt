package com.example.musicplayer.data.local

// Context: Checks quick/full scan coverage and reconciliation rules.

import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaType
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryScanScopeTest {
    @Test
    fun quickScanOnlyReturnsExistingCandidateDirectories() {
        val root = Files.createTempDirectory("library-scan-").toFile()
        try {
            File(root, "Music").mkdirs()
            File(root, "Download").mkdirs()
            File(root, "CustomFolder").mkdirs()
            assertEquals(
                setOf("Music", "Download"),
                quickScanDirectories(root).map { it.relativeTo(root).invariantSeparatorsPath }.toSet(),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun startupUsesFullScanUntilFirstFullScanCompletes() {
        assertEquals(LibraryScanMode.FULL, startupScanMode(hasCompletedFullScan = false))
        assertEquals(LibraryScanMode.QUICK, startupScanMode(hasCompletedFullScan = true))
    }

    @Test
    fun quickScanIncludesCommonAudioAndVideoLocations() {
        assertTrue(QUICK_SCAN_RELATIVE_PATHS.containsAll(listOf("Music", "Download", "Movies", "DCIM")))
        assertTrue(QUICK_SCAN_RELATIVE_PATHS.any { it.endsWith("WhatsApp Audio") })
    }

    @Test
    fun quickScanNeverDeletesRowsOutsideItsPartialScope() {
        val rows = listOf(audio("/Music/a.mp3"), audio("/Custom/b.mp3"))
        assertEquals(emptyList<String>(), selectStaleMediaPaths(rows, access(true, true), LibraryScanMode.QUICK))
    }

    @Test
    fun fullScanOnlyDeletesRowsForAccessibleMediaTypes() {
        val rows = listOf(audio("/Music/a.mp3"), video("/Movies/b.mp4"))
        assertEquals(listOf("/Music/a.mp3"), selectStaleMediaPaths(rows, access(true, false), LibraryScanMode.FULL))
    }

    @Test
    fun staleReconciliationPreservesFilesThatStillExist() {
        val directory = Files.createTempDirectory("scan-preserve-").toFile()
        try {
            val existing = File(directory, "still-here.mp3")
            existing.writeBytes(byteArrayOf(1))
            assertEquals(false, isSafelyMissingMediaPath(existing.absolutePath))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun fullScanDeletesStaleRowsForAllAccessibleTypes() {
        val rows = listOf(audio("/Music/a.mp3"), video("/Movies/b.mp4"))
        assertEquals(
            listOf("/Movies/b.mp4", "/Music/a.mp3"),
            selectStaleMediaPaths(rows, access(true, true), LibraryScanMode.FULL).sorted(),
        )
    }

    private fun access(audio: Boolean, video: Boolean) = StorageScanner.StorageAccess(audio, video)
    private fun audio(path: String) = item(path, MediaType.AUDIO)
    private fun video(path: String) = item(path, MediaType.VIDEO)
    private fun item(path: String, type: MediaType) = MediaItemEntity(
        filePath = path,
        folderPath = File(path).parent.orEmpty(),
        title = File(path).name,
        artist = "",
        album = "",
        durationMs = 1L,
        sizeBytes = 1L,
        dateAddedSec = 1L,
        mediaType = type,
    )
}
