package com.example.musicplayer.ui.youtube

// Context: Selects media format and quality before download or playback.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamBundle
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import com.example.musicplayer.ui.components.formatBytes

/** Show the direct source files and their available quality and language variants. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormatSelectionSheet(
    bundle: YouTubeStreamBundle,
    onSelectFormat: (YouTubeStreamOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val videoOptions = bundle.streams.filter { it.kind != StreamKind.AUDIO_ONLY }
    val audioOptions = bundle.streams.filter { it.kind == StreamKind.AUDIO_ONLY }

    var showAudio by rememberSaveable(bundle.video.url, audioOptions.isNotEmpty()) {
        mutableStateOf(audioOptions.isNotEmpty())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = bundle.video.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 88.dp, height = 52.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bundle.video.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bundle.video.uploaderName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (audioOptions.isNotEmpty() && videoOptions.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = showAudio, onClick = { showAudio = true },
                        label = { Text("Audio (${audioOptions.size})") },
                    )
                    FilterChip(
                        selected = !showAudio, onClick = { showAudio = false },
                        label = { Text("Video (${videoOptions.size})") },
                    )
                }
            }
            if (bundle.streams.isEmpty()) {
                Text("No direct audio or video files are available for this item.")
            } else {
                Text(
                    if (showAudio) "Original audio formats · Saved to Songs" else "Video with audio",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                key(showAudio) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(if (showAudio) audioOptions else videoOptions, key = { it.id }) { option ->
                            FormatOptionRow(option = option, onClick = { onSelectFormat(option) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatOptionRow(
    option: YouTubeStreamOption,
    onClick: () -> Unit,
) {
    val isAudio = option.kind == StreamKind.AUDIO_ONLY
    val badgeText = when {
        isAudio -> ".${option.extension}"
        !option.pairedAudioUrl.isNullOrBlank() -> "MP4 MUX"
        option.kind == StreamKind.MUXED_VIDEO -> "MUXED"
        else -> "VIDEO ONLY"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (isAudio) Icons.Rounded.AudioFile else Icons.Rounded.VideoFile,
                contentDescription = null,
                tint = if (isAudio) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (option.sizeBytes > 0) "${formatBytes(option.sizeBytes)} · $badgeText" else badgeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = "Download",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
