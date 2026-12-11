package com.example.musicplayer.data.local

// Context: Validates shared-storage paths and stages file transfers before publishing.

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex

internal val sharedStorageIndexLock = Mutex()
internal const val BROWSE_STAGING_PREFIX = ".drop-browse-"

internal fun File.isStorageStagingFile(): Boolean = name.startsWith(BROWSE_STAGING_PREFIX) ||
    (name.startsWith(".musicplayer-") && extension == "part")

internal fun listStorageChildren(directory: File): List<File> {
    val children = directory.listFiles() ?: throw IOException("Android could not open this folder.")
    return children.filter { !it.isStorageStagingFile() && it.canRead() && !Files.isSymbolicLink(it.toPath()) }
}

internal fun File.isAtOrBelow(parent: File): Boolean = toPath().startsWith(parent.toPath())

internal fun File.relocatedFrom(source: File, target: File): File? {
    if (!isAtOrBelow(source)) return null
    val suffix = source.toPath().relativize(toPath()).toString()
    return if (suffix.isEmpty()) target else File(target, suffix)
}

internal fun childWithName(directory: File, name: String): File {
    val trimmed = name.trim()
    require(trimmed.isNotEmpty() && trimmed != "." && trimmed != ".." &&
        trimmed.none { it == '/' || it == '\\' || it.isISOControl() } &&
        !trimmed.startsWith(BROWSE_STAGING_PREFIX)
    ) { "Enter a valid name." }
    return File(directory, trimmed)
}

internal fun validateTransfer(source: File, target: File) {
    require(source != target) { "The destination already contains this item." }
    require(!source.isDirectory || !target.isAtOrBelow(source)) { "Choose a destination outside this folder." }
    require(!Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
        "${target.name} already exists in the destination."
    }
}

internal suspend fun stageStorageCopy(source: File, target: File): File {
    validateTransfer(source, target)
    val parent = target.parentFile ?: throw IOException("The destination folder is unavailable.")
    val stage = File(parent, "$BROWSE_STAGING_PREFIX${UUID.randomUUID()}.part")
    val context = currentCoroutineContext()
    suspend fun copy(from: File, to: File) {
        context.ensureActive()
        if (Files.isSymbolicLink(from.toPath())) throw IOException("Cannot copy a symbolic link.")
        if (from.isDirectory) {
            if (!to.mkdir()) throw IOException("Could not create a staging folder.")
            val children = from.listFiles() ?: throw IOException("Could not read ${from.name}.")
            for (child in children) {
                if (!child.isStorageStagingFile()) copy(child, File(to, child.name))
            }
        } else {
            val expected = from.length()
            from.inputStream().buffered().use { input ->
                to.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (to.length() != expected || from.length() != expected) throw IOException("The file changed during copying.")
        }
        to.setLastModified(from.lastModified())
    }
    try {
        copy(source, stage)
        return stage
    } catch (error: Exception) {
        deleteStorageTree(stage)
        throw error
    }
}

internal fun deleteStorageTree(file: File, checkActive: () -> Unit = {}): Boolean {
    checkActive()
    if (file.isDirectory && !Files.isSymbolicLink(file.toPath())) {
        val contents = file.listFiles() ?: return false
        var removed = true
        for (child in contents) if (!deleteStorageTree(child, checkActive)) removed = false
        if (!removed) return false
    }
    return file.delete() || !Files.exists(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
}
