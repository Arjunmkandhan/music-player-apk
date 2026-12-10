package com.example.musicplayer.ui.video

// Context: Attaches the existing Media3 session to a lifecycle-aware local video surface.

import android.app.Activity
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.example.musicplayer.player.PlayerController

@OptIn(UnstableApi::class)
@Composable
internal fun LocalVideoScreen(controller: PlayerController, onBack: () -> Unit) {
    val session by controller.sessionPlayer.collectAsStateWithLifecycle()
    val current by controller.currentMediaItem.collectAsStateWithLifecycle()
    val showVideo by controller.showVideo.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    val window = (LocalContext.current as? Activity)?.window
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var openedVideo by rememberSaveable { mutableStateOf(false) }
    var error by remember(session) { mutableStateOf<String?>(null) }

    // A new route can arrive while the controller is still switching from an audio item.
    LaunchedEffect(showVideo, session, current?.id) {
        if (showVideo) {
            openedVideo = true
        } else if (openedVideo && session != null && current != null) {
            onBack()
        }
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(session) {
        val player = session
        val listener = object : Player.Listener {
            override fun onPlayerError(failure: PlaybackException) {
                error = "Could not play this video. ${failure.errorCodeName}"
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                error = null
            }
        }
        player?.addListener(listener)
        error = player?.playerError?.let { "Could not play this video. ${it.errorCodeName}" }
        onDispose { player?.removeListener(listener) }
    }

    DisposableEffect(window, fullscreen, foreground) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (fullscreen && foreground && bars != null) {
            val previousBehavior = bars.systemBarsBehavior
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                bars.show(WindowInsetsCompat.Type.systemBars())
                bars.systemBarsBehavior = previousBehavior
            }
        } else onDispose {}
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context -> PlayerView(context).apply { keepScreenOn = true; useController = true } },
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            onReset = null,
            onRelease = { it.player = null },
            update = { it.player = session.takeIf { foreground && showVideo } },
        )
        if (!showVideo && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        error?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp)) }
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).background(Color.Black.copy(alpha = 0.72f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text(current?.takeIf { showVideo }?.title ?: "Video", Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { fullscreen = !fullscreen }) {
                Icon(if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    if (fullscreen) "Exit fullscreen" else "Fullscreen", tint = Color.White)
            }
        }
    }
}
