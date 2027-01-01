package com.example.musicplayer.download

// Context: Stages and validates files before publishing completed downloads.

import com.example.musicplayer.data.local.AUDIO_EXTENSIONS
import com.example.musicplayer.data.local.VIDEO_EXTENSIONS
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Publishes completed downloads by renaming a same-directory temporary file.
 * The final name is chosen only after the transfer succeeds, avoiding visible partial media files.
 */
internal object DownloadFilePublisher {
    private val publishLock = Any()

    private val supportedExtensions = AUDIO_EXTENSIONS + VIDEO_EXTENSIONS

    fun supportsExtension(extension: String): Boolean =
        extension.trim().removePrefix(".").lowercase(Locale.ROOT) in supportedExtensions

    /**
     * Creates a dedicated child folder below [baseDirectory].
     *
     * [directoryName] is treated as one path component, never as a relative path. Canonical
     * containment is checked after sanitization so traversal and symlink escapes are rejected.
     */
    fun resolveTargetDirectory(baseDirectory: File, directoryName: String): File {
        if (!baseDirectory.exists() && !baseDirectory.mkdirs()) {
            throw IOException("Could not create base media directory")
        }
        if (!baseDirectory.isDirectory) throw IOException("Base media path is not a directory")

        val root = baseDirectory.canonicalFile
        val safeName = sanitizeFileName(directoryName, fallback = "Playlist")
        val target = File(root, safeName).canonicalFile
        if (target.parentFile != root) throw IOException("Playlist directory escapes its media root")
        if (target.exists() && !target.isDirectory) throw IOException("Playlist path is not a directory")
        if (!target.exists() && !target.mkdirs()) throw IOException("Could not create playlist directory")
        return target
    }

    /** Converts a user/provider title into a portable single filename component. */
    fun sanitizeFileName(raw: String, fallback: String = "download"): String {
        val sanitized = sanitizePathComponent(raw).take(MAX_FILENAME_LENGTH)
        if (sanitized.isNotBlank()) return sanitized
        return sanitizePathComponent(fallback).take(MAX_FILENAME_LENGTH).ifBlank { "download" }
    }

    private fun sanitizePathComponent(raw: String): String {
        val cleaned = buildString {
            raw.forEach { character ->
                val invalid = character in INVALID_FILENAME_CHARACTERS ||
                    character.code < 32 || character.code == 127
                append(if (invalid) '_' else character)
            }
        }.trim().trimEnd('.', ' ').replace(Regex("\\s+"), " ")
        val safe = if (cleaned == "." || cleaned == "..") "_" else cleaned
        return if (safe.substringBefore('.').uppercase(Locale.ROOT) in RESERVED_NAMES) "_$safe" else safe
    }

    fun createTemporaryFile(directory: File, workId: String): File {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create download directory")
        }
        if (!directory.isDirectory) throw IOException("Download target is not a directory")
        val safeWorkId = workId.filter(Char::isLetterOrDigit).take(24).ifBlank { "work" }
        return File.createTempFile(".musicplayer-$safeWorkId-", ".part", directory)
    }

    private val lastCleanup = LinkedHashMap<String, Long>()

    fun cleanupAbandonedTemporaryFiles(directory: File, nowMillis: Long = System.currentTimeMillis()) {
        val path = directory.absolutePath
        synchronized(lastCleanup) {
            val previous = lastCleanup[path]
            if (previous != null && nowMillis - previous in 0 until TimeUnit.HOURS.toMillis(1)) return
            lastCleanup[path] = nowMillis
            if (lastCleanup.size > 64) lastCleanup.remove(lastCleanup.keys.first())
        }
        val cutoff = nowMillis - TimeUnit.DAYS.toMillis(7)
        directory.listFiles { _, name -> name.startsWith(".musicplayer-") && name.endsWith(".part") }
            ?.forEach { if (it.lastModified() < cutoff) it.delete() }
    }

    /**
     * Atomically publishes a non-empty temporary file in [directory].
     *
     * Legacy callers retain the previous collision suffix and invalid-extension fallback. Batch
     * callers may provide [identityKey] for deterministic, retry-safe names and set
     * [requireSupportedExtension] to reject unknown containers rather than mislabeling the bytes.
     */
    fun publish(
        tempFile: File,
        directory: File,
        baseName: String,
        extension: String,
        identityKey: String? = null,
        requireSupportedExtension: Boolean = false,
        expectedLength: Long? = null,
        validateMedia: ((File) -> Boolean)? = null,
    ): File = synchronized(publishLock) {
        val targetDirectory = directory.canonicalFile
        if (!targetDirectory.isDirectory) {
            throw IOException("Download target directory is missing")
        }

        val safeExtension = normalizeExtension(extension, requireSupportedExtension)
        val safeBaseName = sanitizeFileName(baseName)
        var destination = if (identityKey == null) File(targetDirectory, "$safeBaseName.$safeExtension")
        else batchOutput(targetDirectory, safeBaseName, safeExtension, identityKey)

        // A previous attempt may have published the file and crashed before Room registration.
        // Reuse that exact non-empty output rather than creating a second copy on retry.
        if (identityKey != null) {
            validExistingOutput(destination, targetDirectory, expectedLength, validateMedia)?.let { return@synchronized it }
        }

        if (!tempFile.isFile || tempFile.length() <= 0L) {
            throw IOException("Downloaded media is empty or missing")
        }
        if (expectedLength != null && (expectedLength <= 0L || tempFile.length() != expectedLength)) {
            throw IOException("Downloaded media length does not match the expected complete output")
        }
        if (tempFile.canonicalFile.parentFile != targetDirectory) {
            throw IOException("Temporary media must be in the destination directory")
        }

        if (validateMedia != null && !validateMedia(tempFile)) {
            throw IOException("Downloaded file contains no readable audio. Retry the track.")
        }
        // On Android a same-directory rename atomically replaces a bad managed output.
        // Leave it in place until the replacement has passed validation.
        val repairManagedOutput = identityKey != null && validateMedia != null
        var suffix = 1
        while (!repairManagedOutput && destination.exists()) {
            destination = File(targetDirectory, "${safeBaseName}_$suffix.$safeExtension")
            suffix++
        }
        if (!tempFile.renameTo(destination)) {
            throw IOException("Could not atomically publish completed download")
        }
        destination
    }

    fun findPublishedBatchFile(
        directory: File, baseName: String, extension: String, identityKey: String,
        validateMedia: ((File) -> Boolean)? = null,
    ): File? {
        val target = directory.canonicalFile
        val output = batchOutput(target, sanitizeFileName(baseName), normalizeExtension(extension, true), identityKey)
        return validExistingOutput(output, target, null, validateMedia)
    }

    private fun batchOutput(directory: File, baseName: String, extension: String, identityKey: String): File {
        if (identityKey.isBlank()) throw IOException("Batch output identity must not be blank")
        val suffix = sha256(identityKey).take(12)
        return File(directory, "$baseName-$suffix.$extension")
    }

    private fun validExistingOutput(
        output: File, directory: File, expectedLength: Long?, validateMedia: ((File) -> Boolean)?,
    ): File? {
        if (!output.exists()) return null
        if (!output.isFile || !output.canRead() || output.canonicalFile.parentFile != directory) {
            throw IOException("Existing batch output is not a valid media file inside the playlist folder")
        }
        if (validateMedia != null && !validateMedia(output)) return null
        if (output.length() <= 0) throw IOException("Existing batch output is empty")
        if (expectedLength != null && output.length() != expectedLength) {
            throw IOException("Existing batch output length does not match the expected output")
        }
        return output
    }

    private fun normalizeExtension(extension: String, strict: Boolean): String {
        val raw = extension.trim().removePrefix(".")
        val normalized = raw.lowercase(Locale.ROOT)
        val valid = raw.matches(Regex("[A-Za-z0-9]{1,8}")) &&
            normalized in supportedExtensions
        if (strict) {
            if (!valid) throw IOException("Unsupported media extension")
            return normalized
        }
        // Preserve the legacy single-download extension sanitization and blank fallback.
        return extension.trimStart('.')
            .filter(Char::isLetterOrDigit)
            .take(8)
            .ifBlank { "mp4" }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private val RESERVED_NAMES = setOf("CON", "PRN", "AUX", "NUL") +
        (1..9).flatMap { listOf("COM$it", "LPT$it") }
    private val INVALID_FILENAME_CHARACTERS = setOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')
    private const val MAX_FILENAME_LENGTH = 80
}
