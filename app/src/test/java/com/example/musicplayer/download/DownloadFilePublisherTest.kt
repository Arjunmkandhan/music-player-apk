package com.example.musicplayer.download

// Context: Checks file staging, safe publication and validation.

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFilePublisherTest {
    @Test
    fun publishesCompletedFileAndRemovesTemporaryName() {
        val directory = Files.createTempDirectory("download-publish-").toFile()
        try {
            val temp = DownloadFilePublisher.createTemporaryFile(directory, "work-123")
            temp.writeBytes(byteArrayOf(1, 2, 3))

            val published = DownloadFilePublisher.publish(temp, directory, "Track", "m4a")

            assertEquals("Track.m4a", published.name)
            assertTrue(published.isFile)
            assertEquals(3L, published.length())
            assertFalse(temp.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun choosesAnotherNameWithoutOverwritingExistingMedia() {
        val directory = Files.createTempDirectory("download-collision-").toFile()
        try {
            File(directory, "Track.mp4").writeBytes(byteArrayOf(9))
            val temp = DownloadFilePublisher.createTemporaryFile(directory, "work-456")
            temp.writeBytes(byteArrayOf(1, 2))

            val published = DownloadFilePublisher.publish(temp, directory, "Track", "mp4")

            assertEquals("Track_1.mp4", published.name)
            assertEquals(9, File(directory, "Track.mp4").readBytes().single().toInt())
            assertEquals(2, published.length())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun resolvesPlaylistFolderAsSafeChildAndSanitizesTrackNames() {
        val root = Files.createTempDirectory("playlist-root-").toFile()
        try {
            val target = DownloadFilePublisher.resolveTargetDirectory(
                root,
                "../../Favorite: Mix/../",
            )

            assertEquals(root.canonicalFile, target.canonicalFile.parentFile)
            assertTrue(target.isDirectory)
            val safeName = DownloadFilePublisher.sanitizeFileName("../../Artist/Track?.mp3")
            assertFalse(safeName.contains('/'))
            assertFalse(safeName.contains('\\'))
            assertFalse(safeName.endsWith('.'))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun deterministicIdentityMakesRetryReusePublishedFileAndSeparatesDifferentSources() {
        val directory = Files.createTempDirectory("download-identity-").toFile()
        try {
            val firstTemp = DownloadFilePublisher.createTemporaryFile(directory, "first")
            firstTemp.writeBytes(byteArrayOf(1, 2, 3))
            val first = DownloadFilePublisher.publish(
                firstTemp,
                directory,
                "Same Title",
                "m4a",
                identityKey = "spotify:track:source-a",
                requireSupportedExtension = true,
                expectedLength = 3L,
            )

            val retryTemp = DownloadFilePublisher.createTemporaryFile(directory, "retry")
            retryTemp.writeBytes(byteArrayOf(8, 8))
            val retry = DownloadFilePublisher.publish(
                retryTemp,
                directory,
                "Same Title",
                "m4a",
                identityKey = "spotify:track:source-a",
                requireSupportedExtension = true,
                expectedLength = 3L,
            )

            val otherTemp = DownloadFilePublisher.createTemporaryFile(directory, "other")
            otherTemp.writeBytes(byteArrayOf(4, 5))
            val otherSource = DownloadFilePublisher.publish(
                otherTemp,
                directory,
                "Same Title",
                "m4a",
                identityKey = "spotify:track:source-b",
                requireSupportedExtension = true,
            )

            assertEquals(first.canonicalFile, retry.canonicalFile)
            assertEquals(
                first,
                DownloadFilePublisher.findPublishedBatchFile(directory, "Same Title", "m4a", "spotify:track:source-a"),
            )
            assertEquals(listOf<Byte>(1, 2, 3), first.readBytes().toList())
            assertNotEquals(first.name, otherSource.name)
            assertTrue(retryTemp.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun retryKeepsLegacyOutputUntilAValidReplacementIsReady() {
        val directory = Files.createTempDirectory("download-repair-").toFile()
        try {
            val stage = DownloadFilePublisher.createTemporaryFile(directory, "spotify")
            stage.writeText("playlist manifest")
            val identity = "spotify:track:matched"
            val output = DownloadFilePublisher.publish(stage, directory, "Track #1", "m4a", identity)
            val hasAudio = { file: File -> file.readText() == "audio sample" }

            assertNull(DownloadFilePublisher.findPublishedBatchFile(directory, "Track #1", "m4a", identity, hasAudio))
            stage.writeText("another manifest")
            assertThrows(IOException::class.java) {
                DownloadFilePublisher.publish(stage, directory, "Track #1", "m4a", identity, validateMedia = hasAudio)
            }
            assertEquals("playlist manifest", output.readText())

            stage.writeText("audio sample")
            assertEquals(output, DownloadFilePublisher.publish(stage, directory, "Track #1", "m4a", identity, validateMedia = hasAudio))
            assertEquals("audio sample", output.readText())
            assertEquals(listOf(output), directory.listFiles()!!.toList())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = IOException::class)
    fun rejectsUnsupportedBatchExtensionInsteadOfMislabelingOutput() {
        val directory = Files.createTempDirectory("download-extension-").toFile()
        try {
            val temp = DownloadFilePublisher.createTemporaryFile(directory, "work")
            temp.writeBytes(byteArrayOf(1))
            DownloadFilePublisher.publish(
                temp,
                directory,
                "Track",
                "exe",
                identityKey = "source-id",
                requireSupportedExtension = true,
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = IOException::class)
    fun refusesToPublishPartialOutputWhenExpectedLengthIsKnown() {
        val directory = Files.createTempDirectory("download-partial-").toFile()
        try {
            val temp = DownloadFilePublisher.createTemporaryFile(directory, "work")
            temp.writeBytes(byteArrayOf(1, 2))
            DownloadFilePublisher.publish(
                temp,
                directory,
                "Track",
                "mp3",
                identityKey = "source-id",
                requireSupportedExtension = true,
                expectedLength = 3L,
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = IOException::class)
    fun refusesToPublishWhenPlaylistDirectoryWasDeleted() {
        val root = Files.createTempDirectory("download-deleted-").toFile()
        try {
            val directory = DownloadFilePublisher.resolveTargetDirectory(root, "Playlist")
            val temp = DownloadFilePublisher.createTemporaryFile(directory, "work")
            temp.writeBytes(byteArrayOf(1))
            directory.deleteRecursively()
            DownloadFilePublisher.publish(temp, directory, "Track", "mp3")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun removesOnlyOldTemporaryFiles() {
        val directory = Files.createTempDirectory("download-cleanup-").toFile()
        try {
            val oldTemp = File(directory, ".musicplayer-old.part").apply {
                writeText("old")
                setLastModified(1L)
            }
            val recentTemp = File(directory, ".musicplayer-recent.part").apply { writeText("recent") }
            val finalMedia = File(directory, "Track.mp3").apply { writeText("keep") }

            DownloadFilePublisher.cleanupAbandonedTemporaryFiles(directory, nowMillis = 10L * 24 * 60 * 60 * 1000)

            assertFalse(oldTemp.exists())
            assertTrue(recentTemp.exists())
            assertTrue(finalMedia.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = IOException::class)
    fun refusesToPublishAnEmptyFile() {
        val directory = Files.createTempDirectory("download-empty-").toFile()
        try {
            val temp = DownloadFilePublisher.createTemporaryFile(directory, "work-789")
            DownloadFilePublisher.publish(temp, directory, "Empty", "mp3")
        } finally {
            directory.deleteRecursively()
        }
    }
}
