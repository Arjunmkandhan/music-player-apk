package com.example.musicplayer.ui.video

// Context: Android window, picture-in-picture, frame export and local subtitle inputs.

import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Rational
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.media3.common.MimeTypes
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal fun Context.videoActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.videoActivity()
    else -> null
}

internal fun ComponentActivity.supportsVideoPip(): Boolean =
    packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

internal fun ComponentActivity.enterVideoPip(surface: SurfaceView?): Boolean {
    if (!supportsVideoPip() || isInPictureInPictureMode) return false
    val parameters = PictureInPictureParams.Builder()
    if (surface != null && surface.width > 0 && surface.height > 0) {
        val ratio = surface.width.toFloat() / surface.height
        if (ratio in 0.42f..2.38f) parameters.setAspectRatio(Rational(surface.width, surface.height))
        val visible = Rect()
        if (surface.getGlobalVisibleRect(visible)) parameters.setSourceRectHint(visible)
    }
    return runCatching { enterPictureInPictureMode(parameters.build()) }.getOrDefault(false)
}

private suspend fun captureFrame(surface: SurfaceView): Bitmap? {
    val width = surface.width
    val height = surface.height
    if (width <= 0 || height <= 0 || !surface.holder.surface.isValid) return null
    val scale = minOf(1f, 1920f / maxOf(width, height))
    val bitmap = Bitmap.createBitmap((width * scale).roundToInt().coerceAtLeast(1),
        (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    return suspendCancellableCoroutine { result ->
        try {
            PixelCopy.request(surface, bitmap, { copied ->
                if (copied == PixelCopy.SUCCESS && result.isActive) {
                    result.resume(bitmap) { _, value, _ -> value.recycle() }
                } else {
                    bitmap.recycle()
                    if (result.isActive) result.resume(null)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
            result.resume(null)
        }
    }
}

internal suspend fun captureVideoFile(context: Context, surface: SurfaceView): File? {
    val bitmap = captureFrame(surface) ?: return null
    try {
        return withContext(Dispatchers.IO) {
            val file = File.createTempFile("video-frame-", ".png", context.cacheDir)
            try {
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                file
            } catch (failure: Exception) {
                file.delete()
                throw failure
            }
        }
    } finally {
        bitmap.recycle()
    }
}

internal suspend fun exportVideoFrame(context: Context, source: File, destination: Uri?) {
    withContext(Dispatchers.IO) {
        try {
            if (destination != null) {
                val output = context.contentResolver.openOutputStream(destination) ?: throw IOException("Could not open destination")
                output.use { target -> source.inputStream().use { it.copyTo(target) } }
            }
        } finally {
            source.delete()
        }
    }
}

internal data class VideoSubtitle(val uri: Uri, val name: String, val mimeType: String)

internal fun subtitleMime(name: String): String? = when (name.substringAfterLast('.').lowercase()) {
    "srt" -> MimeTypes.APPLICATION_SUBRIP
    "vtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "ttml", "dfxp" -> MimeTypes.APPLICATION_TTML
    else -> null
}

internal suspend fun findSubtitle(context: Context, uri: Uri): VideoSubtitle? = withContext(Dispatchers.IO) {
    val name = if (uri.scheme == "file") uri.lastPathSegment else {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } ?: return@withContext null
    val type = subtitleMime(name) ?: return@withContext null
    context.contentResolver.openInputStream(uri)?.use { VideoSubtitle(uri, name, type) }
}

internal suspend fun nearbySubtitles(videoPath: String): List<VideoSubtitle> = withContext(Dispatchers.IO) {
    val video = File(videoPath)
    val base = video.nameWithoutExtension
    val folder = video.parentFile ?: return@withContext emptyList()
    folder.listFiles().orEmpty().asSequence()
        .filter { it.isFile && it.canRead() && it.nameWithoutExtension.let { name ->
            name.equals(base, true) || name.startsWith("$base.", true)
        } }
        .mapNotNull { file -> subtitleMime(file.name)?.let { VideoSubtitle(Uri.fromFile(file), file.name, it) } }
        .sortedBy { it.name }
        .toList()
}

private val subtitleTimeLine = Regex("""(?m)^(\d{2,}):(\d{2}):(\d{2}),(\d{3})(\s*-->\s*)(\d{2,}):(\d{2}):(\d{2}),(\d{3})(?=\s|$)""")

internal fun shiftSubRip(text: String, offsetMs: Long): String = subtitleTimeLine.replace(text) { match ->
    fun groupTime(first: Int): Long {
        val groups = match.groupValues
        val hours = groups[first].toLongOrNull()?.coerceAtMost(9999) ?: 0
        return ((hours * 60 + groups[first + 1].toLong()) * 60 + groups[first + 2].toLong()) * 1000 +
            groups[first + 3].toLong()
    }
    fun stamp(ms: Long): String = String.format(
        java.util.Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000,
    )
    val start = (groupTime(1) + offsetMs).coerceAtLeast(0)
    val end = (groupTime(6) + offsetMs).coerceAtLeast(start + 1)
    stamp(start) + match.groupValues[5] + stamp(end)
}

internal suspend fun offsetSubRip(context: Context, subtitle: VideoSubtitle, milliseconds: Long): Uri =
    withContext(Dispatchers.IO) {
        require(subtitle.mimeType == MimeTypes.APPLICATION_SUBRIP)
        val input = context.contentResolver.openInputStream(subtitle.uri) ?: throw IOException("Subtitle unavailable")
        val contents = input.use {
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                if (output.size() + read > 2 * 1024 * 1024) throw IOException("Subtitle file exceeds 2 MB")
                output.write(buffer, 0, read)
            }
            output.toString("UTF-8")
        }
        val folder = File(context.cacheDir, "video-subtitle-offsets").apply { mkdirs() }
        folder.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }
            .forEach { it.delete() }
        val shifted = File.createTempFile("shift-", ".srt", folder)
        try {
            shifted.writeText(shiftSubRip(contents, milliseconds))
            Uri.fromFile(shifted)
        } catch (failure: Exception) {
            shifted.delete()
            throw failure
        }
    }
