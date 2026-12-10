package com.example.musicplayer.ui.video

// Context: Fullscreen video chrome, transport controls and timeline presentation.

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import java.util.Locale

@OptIn(UnstableApi::class)
internal enum class VideoFit(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("Crop to fill", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    WIDTH("Fit width", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH),
    HEIGHT("Fit height", AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT),
}

internal data class VideoViewState(
    val itemIndex: Int = -1,
    val position: Long = 0,
    val duration: Long = 0,
    val playing: Boolean = false,
    val readyToPlay: Boolean = false,
    val seekable: Boolean = false,
    val previous: Boolean = false,
    val next: Boolean = false,
    val speed: Float = 1f,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val tracks: Tracks = Tracks.EMPTY,
    val size: VideoSize = VideoSize.UNKNOWN,
    val error: String? = null,
)

internal fun Player.videoViewState() = VideoViewState(
    itemIndex = currentMediaItemIndex,
    position = currentPosition.coerceAtLeast(0),
    duration = duration.coerceAtLeast(0),
    playing = isPlaying,
    readyToPlay = playWhenReady && playbackState != Player.STATE_ENDED,
    seekable = isCurrentMediaItemSeekable && isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
    previous = hasPreviousMediaItem(),
    next = hasNextMediaItem(),
    speed = playbackParameters.speed,
    shuffle = shuffleModeEnabled,
    repeat = repeatMode,
    tracks = currentTracks,
    size = videoSize,
    error = playerError?.errorCodeName,
)

internal fun videoTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}

internal fun parseVideoTime(value: String): Long? {
    val parts = value.trim().split(':')
    if (parts.size > 3 || parts.any { it.isEmpty() || it.any { digit -> digit !in '0'..'9' } }) return null
    val numbers = parts.map { it.toLongOrNull() ?: return null }
    if (numbers.first() > 999_999 || numbers.drop(1).any { it >= 60 }) return null
    return numbers.fold(0L) { seconds, part -> seconds * 60 + part } * 1000
}

@Composable
internal fun VideoOverlay(
    title: String,
    state: VideoViewState,
    position: Long,
    fullscreen: Boolean,
    onBack: () -> Unit,
    onFullscreen: () -> Unit,
    onOptions: () -> Unit,
    onTracks: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
    onSkip: (Long) -> Unit,
    onScrub: (Long) -> Unit,
    onScrubFinished: () -> Unit,
) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.9f), Color.Transparent))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VideoIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", action = onBack)
            Text(title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            VideoIcon(
                if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                if (fullscreen) "Exit fullscreen" else "Fullscreen",
                action = onFullscreen,
            )
            VideoIcon(Icons.Rounded.MoreVert, "Video options", action = onOptions)
        }
        Column(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
                .padding(horizontal = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(videoTime(position), color = Color.White)
                Text(if (state.duration > 0) videoTime(state.duration) else "–:–", color = Color.White)
            }
            val range = state.duration.coerceAtLeast(1L).toFloat()
            Slider(
                value = position.toFloat().coerceIn(0f, range),
                valueRange = 0f..range,
                enabled = state.seekable && state.duration > 0,
                onValueChange = { onScrub(it.toLong()) },
                onValueChangeFinished = onScrubFinished,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                ),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                VideoIcon(Icons.Rounded.ClosedCaption, "Audio and subtitles", action = onTracks)
                VideoIcon(Icons.Rounded.SkipPrevious, "Previous video", state.previous, onPrevious)
                VideoIcon(Icons.Rounded.FastRewind, "Back 10 seconds", state.seekable) { onSkip(-10_000) }
                VideoIcon(
                    if (state.readyToPlay) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (state.readyToPlay) "Pause" else "Play",
                    action = onPlayPause,
                )
                VideoIcon(Icons.Rounded.FastForward, "Forward 10 seconds", state.seekable) { onSkip(10_000) }
                VideoIcon(Icons.Rounded.SkipNext, "Next video", state.next, onNext)
            }
        }
    }
}

@Composable
private fun VideoIcon(icon: ImageVector, label: String, enabled: Boolean = true, action: () -> Unit) {
    IconButton(onClick = action, enabled = enabled) {
        Icon(icon, contentDescription = label, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.38f))
    }
}
