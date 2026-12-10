package com.example.musicplayer.data.local

// Context: Exercises directory visibility, transfer safety and interrupted file operations.

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageFileOperationsTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun listsEmptyAndDocumentOnlyFoldersAndHidesStaging() {
        val root = files.newFolder("root")
        val empty = File(root, "Empty").apply { mkdir() }
        File(root, "Documents").apply { mkdir(); File(this, "notes.pdf").writeText("fixture") }
        File(root, ".nomedia").createNewFile()
        File(root, ".drop-browse-unfinished.part").mkdir()
        File(root, ".musicplayer-inprogress.part").createNewFile()

        assertEquals(setOf("Empty", "Documents", ".nomedia"), listStorageChildren(root).map { it.name }.toSet())
        assertTrue(listStorageChildren(empty).isEmpty())
        assertEquals("notes.pdf", listStorageChildren(File(root, "Documents")).single().name)
    }

    @Test fun stagesCompleteFilesAndKeepsOriginalsUntilPublication() = runBlocking {
        val source = files.newFolder("source")
        File(source, "Empty").mkdir()
        val contents = ByteArray(96_000) { (it % 19).toByte() }
        File(source, "sound.wav").writeBytes(contents)
        val target = File(files.newFolder("destination"), "source")

        val staged = stageStorageCopy(source, target)
        assertFalse(target.exists())
        assertTrue(staged.isStorageStagingFile())
        assertArrayEquals(contents, File(staged, "sound.wav").readBytes())
        Files.move(staged.toPath(), target.toPath())
        assertTrue(File(target, "Empty").isDirectory)
        assertArrayEquals(contents, File(source, "sound.wav").readBytes())
        assertArrayEquals(contents, File(target, "sound.wav").readBytes())
    }

    @Test fun rejectsCollisionsAndMovingIntoADescendant() {
        val source = files.newFolder("source")
        val child = File(source, "child").apply { mkdir() }
        val destination = files.newFile("already-there")
        assertThrows(IllegalArgumentException::class.java) { validateTransfer(source, File(child, "source")) }
        assertThrows(IllegalArgumentException::class.java) { validateTransfer(source, destination) }
        assertTrue(source.isDirectory)
        assertTrue(destination.isFile)
    }

    @Test fun matchesActualPathSegmentsForLibraryRelocation() {
        val old = File("/storage/Music")
        val target = File("/storage/Organized")
        assertEquals(File(target, "Artist/song.mp3"), File(old, "Artist/song.mp3").relocatedFrom(old, target))
        assertEquals(target, old.relocatedFrom(old, target))
        assertNull(File("/storage/MusicBackup/song.mp3").relocatedFrom(old, target))
    }

    @Test fun checksUserFileNames() {
        val parent = files.newFolder("parent")
        listOf("", "..", "sub/path", "sub\\path", ".drop-browse-incomplete", "name\nmore").forEach {
            assertThrows(IllegalArgumentException::class.java) { childWithName(parent, it) }
        }
        assertEquals(File(parent, "notes.pdf"), childWithName(parent, " notes.pdf "))
    }

    @Test fun deletingAFolderDoesNotFollowLinkedDirectories() {
        val outside = files.newFolder("outside")
        val kept = File(outside, "kept.txt").apply { writeText("keep") }
        val selected = files.newFolder("selected")
        Files.createSymbolicLink(File(selected, "linked").toPath(), outside.toPath())
        assertTrue(deleteStorageTree(selected))
        assertTrue(kept.isFile)
    }

    @Test fun cancellationStopsDeletionBetweenFiles() {
        val selected = files.newFolder("selected")
        repeat(3) { File(selected, "file-$it").writeText("test") }
        var visits = 0
        assertThrows(CancellationException::class.java) {
            deleteStorageTree(selected) { if (++visits == 3) throw CancellationException() }
        }
        assertEquals(2, selected.listFiles()!!.size)
    }
}
