package com.example.musicplayer.download

// Context: Checks validity checks for downloaded files.

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFileValidationTest {
    @Test
    fun acceptsOnlyReadableNonEmptyFiles() {
        val file = File.createTempFile("dynamic-playlist", ".m4a")
        try {
            assertFalse(isReadableNonEmptyMediaFile(file.absolutePath))
            file.writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(isReadableNonEmptyMediaFile(file.absolutePath))
            val missing = File(file.parentFile, "missing-${System.nanoTime()}")
            assertFalse(isReadableNonEmptyMediaFile(missing.absolutePath))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsBlankAndNullPaths() {
        assertFalse(isReadableNonEmptyMediaFile(null))
        assertFalse(isReadableNonEmptyMediaFile(""))
        assertFalse(isReadableNonEmptyMediaFile("   "))
    }
}
