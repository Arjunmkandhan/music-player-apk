package com.example.musicplayer.ui.youtube

// Context: Pinned video, quality choices and the remaining videos from the current feed.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

@Composable
internal fun WatchScreen(state: YouTubeUiState, viewModel: YouTubeViewModel) {
    val bundle = state.activeBundle
    val stream = state.selectedPlayStream
    val video = bundle?.video ?: state.pendingVideo ?: return
    val more = remember(video, state.videos) {
        state.videos.filterNot { it.videoId == video.videoId || it.url == video.url }
    }
    val options = remember(bundle) { playbackOptions(bundle?.streams.orEmpty()) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideBySide = maxWidth >= 600.dp && maxWidth > maxHeight
        val width = if (sideBySide) maxWidth * 0.57f else maxWidth
        val height = if (sideBySide) maxHeight else minOf(width * (9f / 16f), maxHeight * 0.50f)
        val frame = Modifier.width(width).height(height)
        if (bundle != null && stream != null) {
            key(bundle.video.url) {
                YouTubePlayerView(bundle, stream, state, viewModel, frame)
            }
        } else {
            Box(frame.background(Color.Black), contentAlignment = Alignment.Center) {
                AsyncImage(video.thumbnailUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = 0.45f)
                if (state.isLoadingStreams) CircularProgressIndicator()
            }
        }
        val details = if (sideBySide) Modifier.padding(start = width) else Modifier.padding(top = height)
        key(video.url) {
            LazyColumn(
                modifier = details.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = viewModel::closePlayer) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to results")
                        }
                        Text(video.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(video.uploaderName, style = MaterialTheme.typography.titleSmall)
                            if (video.viewCount > 0) {
                                Text("${formatCompactCount(video.viewCount)} views", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Button(
                            enabled = !state.loadingFormats && !state.isLoadingStreams,
                            onClick = {
                                if (bundle == null) viewModel.openFormatSheet(video)
                                else viewModel.openFormatSheetFromPlayer()
                            },
                        ) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download")
                        }
                    }
                    YouTubeAccountMenu(viewModel.account, video.videoId)
                }
                if (state.playbackError != null && stream == null) {
                    item {
                        Text(state.playbackError, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { viewModel.openVideoPlayer(video) }) { Text("Try again") }
                    }
                }
                if (options.isNotEmpty()) {
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            item { Text("Quality", style = MaterialTheme.typography.labelLarge) }
                            items(options, key = { it.id }) { option ->
                                FilterChip(
                                    selected = stream?.id == option.id,
                                    onClick = { viewModel.selectPlaybackStream(option) },
                                    label = { Text(option.resolution ?: option.label) },
                                )
                            }
                        }
                    }
                }
                if (more.isNotEmpty()) {
                    item {
                        HorizontalDivider()
                        Text("Up next", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                    }
                    items(more, key = { it.url }) { next ->
                        YouTubeVideoCard(next, onWatch = { viewModel.openVideoPlayer(next) },
                            onDownload = { viewModel.openFormatSheet(next) }, compact = true)
                    }
                }
            }
        }
    }
}
