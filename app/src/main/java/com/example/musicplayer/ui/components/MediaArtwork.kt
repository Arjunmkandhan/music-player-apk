package com.example.musicplayer.ui.components

// Context: Reusable media artwork loading and fallback rendering.

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.MediaType
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bounded in-memory LRU cache (max ~12 MB) for local embedded album art / video thumbnails.
 * Extracting on [Dispatchers.IO] once and caching keeps LazyColumn scrolling smooth and
 * prevents repeated MediaMetadataRetriever allocations.
 */
private object LocalArtworkCache {
    private const val MAX_CACHE_BYTES = 12 * 1024 * 1024
    private const val TARGET_SIZE_PX = 256

    private val cache = object : LruCache<String, ImageBitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }

    suspend fun loadOrNull(filePath: String, mediaType: MediaType): ImageBitmap? {
        cache.get(filePath)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(filePath)?.let { return@withContext it }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(filePath)
                val bitmap: Bitmap? = retriever.embeddedPicture?.let { bytes ->
                    decodeDownsampled(bytes, TARGET_SIZE_PX)
                } ?: if (mediaType == MediaType.VIDEO) {
                    extractVideoThumbnail(retriever)
                } else {
                    null
                }
                bitmap?.asImageBitmap()?.also { cache.put(filePath, it) }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    private fun extractVideoThumbnail(retriever: MediaMetadataRetriever): Bitmap? {
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                1_000_000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                TARGET_SIZE_PX,
                TARGET_SIZE_PX,
            )
        } else {
            retriever.getFrameAtTime(
                1_000_000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            )
        } ?: return null

        val scale = minOf(
            TARGET_SIZE_PX.toFloat() / frame.width,
            TARGET_SIZE_PX.toFloat() / frame.height,
            1f,
        )
        if (scale >= 1f) return frame

        val scaled = Bitmap.createScaledBitmap(
            frame,
            (frame.width * scale).toInt().coerceAtLeast(1),
            (frame.height * scale).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== frame) frame.recycle()
        return scaled
    }

    private fun decodeDownsampled(bytes: ByteArray, targetSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > targetSize * 2 &&
            bounds.outHeight / sample > targetSize * 2
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}

/**
 * Displays embedded album art (or video thumbnail) for a local media item, falling back to a
 * subtle dark-gradient badge when no artwork is embedded.
 */
@Composable
fun LocalMediaArtwork(
    filePath: String,
    mediaType: MediaType,
    size: Dp,
    cornerRadius: Dp = 10.dp,
    modifier: Modifier = Modifier,
) {
    val artwork by produceState<ImageBitmap?>(initialValue = null, filePath, mediaType) {
        value = LocalArtworkCache.loadOrNull(filePath, mediaType)
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = artwork
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = if (mediaType == MediaType.VIDEO) {
                    Icons.Rounded.Movie
                } else {
                    Icons.Rounded.MusicNote
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                modifier = Modifier.size(size * 0.45f),
            )
        }
    }
}

/**
 * Lightweight 3-bar active equalizer indicator that ONLY animates while [isPlaying] is true,
 * consuming zero animation frames when paused or off-screen.
 */
@Composable
fun EqualizerIndicator(
    isPlaying: Boolean,
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val bar1 by if (isPlaying) {
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
            label = "b1",
        )
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0.45f) }
    }
    val bar2 by if (isPlaying) {
        transition.animateFloat(
            initialValue = 0.9f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(340), RepeatMode.Reverse),
            label = "b2",
        )
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0.7f) }
    }
    val bar3 by if (isPlaying) {
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(480), RepeatMode.Reverse),
            label = "b3",
        )
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0.35f) }
    }

    Row(
        modifier = modifier.height(16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(bar1, bar2, bar3).forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(16.dp * fraction)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
        }
    }
}

/** Formats milliseconds into `m:ss` or `h:mm:ss` for media rows and seek labels. */
fun formatDurationMs(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSec = durationMs / 1_000L
    val hours = totalSec / 3_600L
    val minutes = (totalSec % 3_600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/** Formats raw byte sizes into human-readable `KB` / `MB` / `GB` strings. */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
