package com.example.musicplayer.ui.youtube

// Context: Video playback surface for selected YouTube media.

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.example.musicplayer.data.youtube.OkHttpDownloader
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamBundle
import com.example.musicplayer.data.youtube.YouTubeStreamOption

/**
 * Ad-free Media3 [ExoPlayer] video surface for YouTube streams with instant resolution switching.
 *
 * Uses [MergingMediaSource] when playing high-resolution adaptive streams (>= 480p/720p/1080p/4K)
 * so video-only + M4A audio stay in sync, and properly pauses/releases hardware decoders on
 * lifecycle `ON_STOP` and composable disposal.
 */
@OptIn(UnstableApi::class)
@Composable
fun YouTubePlayerView(
    bundle: YouTubeStreamBundle,
    selectedStream: YouTubeStreamOption,
    onSelectStream: (YouTubeStreamOption) -> Unit,
    onDownloadClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val dataSourceFactory = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(OkHttpDownloader.DESKTOP_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build()
    }

    LaunchedEffect(selectedStream.id) {
        val resumePosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        val pairedAudio = selectedStream.pairedAudioUrl
        if (selectedStream.kind == StreamKind.VIDEO_ONLY && !pairedAudio.isNullOrBlank()) {
            val mediaSourceFactory = ProgressiveMediaSource.Factory(dataSourceFactory)
            val videoSource = mediaSourceFactory.createMediaSource(
                MediaItem.fromUri(Uri.parse(selectedStream.streamUrl)),
            )
            val audioSource = mediaSourceFactory.createMediaSource(
                MediaItem.fromUri(Uri.parse(pairedAudio)),
            )
            exoPlayer.setMediaSource(MergingMediaSource(videoSource, audioSource))
        } else {
            val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(selectedStream.streamUrl)))
            exoPlayer.setMediaSource(mediaSource)
        }
        exoPlayer.prepare()
        if (resumePosition > 0L) exoPlayer.seekTo(resumePosition)
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }

    val videoStreams = remember(bundle.streams) {
        bundle.streams.filter {
            it.kind == StreamKind.MUXED_VIDEO ||
                (it.kind == StreamKind.VIDEO_ONLY && !it.pairedAudioUrl.isNullOrBlank())
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .background(Color.Black),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bundle.video.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bundle.video.uploaderName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Button(
                    onClick = onDownloadClick,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Download")
                }

                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close player")
                }
            }

            if (videoStreams.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = videoStreams,
                        key = { it.id },
                    ) { option ->
                        FilterChip(
                            selected = option.id == selectedStream.id,
                            onClick = { onSelectStream(option) },
                            label = {
                                Text(option.resolution ?: option.label)
                            },
                        )
                    }
                }
            }
        }
    }
}
