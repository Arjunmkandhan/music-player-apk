package com.example.musicplayer.ui.youtube

// Context: Media3 watch surface shared by inline and immersive YouTube playback.

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.example.musicplayer.data.youtube.OkHttpDownloader
import com.example.musicplayer.ui.video.videoActivity
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamBundle
import com.example.musicplayer.data.youtube.YouTubeStreamOption

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun YouTubePlayerView(
    bundle: YouTubeStreamBundle,
    stream: YouTubeStreamOption,
    state: YouTubeUiState,
    viewModel: YouTubeViewModel,
    modifier: Modifier,
) {
    val url = bundle.video.url
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val initial = remember(url) { viewModel.checkpoint?.forVideo(url) ?: PlaybackCheckpoint(url) }
    val player = remember(context, lifecycle, url) {
        ExoPlayer.Builder(context)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply { setPlaybackSpeed(initial.speed) }
    }
    var fullscreen by rememberSaveable(url) { mutableStateOf(false) }
    var failed by remember(player) { mutableStateOf(false) }
    var playing by remember(player) { mutableStateOf(false) }
    DisposableEffect(player, lifecycle) {
        var recorded = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) {
                    viewModel.onVideoPlaying()
                    if (!recorded) {
                        recorded = true
                        viewModel.recordLocalWatch(context, bundle.video)
                    }
                }
            }
            override fun onPlayerError(error: PlaybackException) { failed = true }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && context.videoActivity()?.isChangingConfigurations != true) {
                player.pause()
            }
        }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            if (viewModel.uiState.value.activeBundle?.video?.url == url) {
                viewModel.checkpoint = PlaybackCheckpoint(
                    url, player.currentPosition.coerceAtLeast(0), player.playWhenReady, player.playbackParameters.speed,
                )
            }
            player.release()
        }
    }
    LaunchedEffect(player, stream, state.revision) {
        val fresh = player.mediaItemCount == 0
        val position = if (fresh) initial.positionMs else player.currentPosition.coerceAtLeast(0)
        val play = if (fresh) initial.play else player.playWhenReady
        val factory = ProgressiveMediaSource.Factory(
            DefaultHttpDataSource.Factory().setUserAgent(OkHttpDownloader.DESKTOP_USER_AGENT)
                .setAllowCrossProtocolRedirects(true),
        )
        val video = factory.createMediaSource(MediaItem.fromUri(stream.streamUrl))
        val audio = stream.pairedAudioUrl
        val source = if (stream.kind == StreamKind.VIDEO_ONLY && !audio.isNullOrBlank()) {
            MergingMediaSource(video, factory.createMediaSource(MediaItem.fromUri(audio)))
        } else video
        failed = false
        player.setMediaSource(source, position)
        player.prepare()
        player.playWhenReady = play && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    val surface: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        setFullscreenButtonClickListener { fullscreen = it }
                    }
                },
                update = {
                    it.player = player
                    it.keepScreenOn = playing
                    it.setFullscreenButtonState(fullscreen)
                },
                onReset = null,
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
            if (state.isLoadingStreams) {
                CircularProgressIndicator()
            } else if (failed || state.playbackError != null) {
                Column(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(state.playbackError ?: "Playback stopped. Reload or try another quality.", color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp))
                    Row {
                        TextButton(onClick = { viewModel.openVideoPlayer(bundle.video) }) { Text("Reload") }
                        if (fullscreen) TextButton(onClick = { fullscreen = false }) { Text("Exit full screen") }
                    }
                }
            }
        }
    }
    Box(modifier.background(Color.Black)) {
        if (!fullscreen) surface()
    }
    if (fullscreen) {
        Dialog(
            onDismissRequest = { fullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            val view = LocalView.current
            DisposableEffect(view) {
                val window = (view.parent as? DialogWindowProvider)?.window
                window?.let {
                    WindowCompat.getInsetsController(it, view).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.systemBars())
                    }
                }
                onDispose { /* The dialog owns its window and insets. */ }
            }
            surface()
        }
    }
}
