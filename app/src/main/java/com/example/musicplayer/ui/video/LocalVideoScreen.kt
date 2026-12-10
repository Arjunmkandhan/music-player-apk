package com.example.musicplayer.ui.video

// Context: Coordinates one Media3 video surface, overlays and route lifecycle.

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.SurfaceView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.player.VideoAction
import com.example.musicplayer.player.VideoPlaybackStore
import com.example.musicplayer.player.videoLoopRange
import com.example.musicplayer.ui.playlists.PlaylistPicker
import com.example.musicplayer.ui.playlists.PlaylistViewModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Panel { OPTIONS, TRACKS, FIT, SPEED, JUMP, BOOKMARKS, CHAPTERS, SUBTITLES, SYNC, SLEEP, LEVELS, SOUND, DETAILS, TIPS, PLAYLIST }

@OptIn(UnstableApi::class)
@Composable
internal fun LocalVideoScreen(controller: PlayerController, playlists: PlaylistViewModel, onBack: () -> Unit) {
    val session by controller.sessionPlayer.collectAsStateWithLifecycle()
    val current by controller.currentMediaItem.collectAsStateWithLifecycle()
    val showVideo by controller.showVideo.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context.videoActivity()
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { VideoPlaybackStore(context.applicationContext) }
    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val mediaId = current?.id
    val player = session
    var state by remember(player) { mutableStateOf(player?.videoViewState() ?: VideoViewState()) }
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var pip by remember(activity) { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    var view by remember { mutableStateOf<PlayerView?>(null) }
    var openedVideo by rememberSaveable { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(true) }
    var orientationLock by rememberSaveable { mutableStateOf(false) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var brightness by rememberSaveable { mutableFloatStateOf(-1f) }
    var fit by rememberSaveable { mutableStateOf(VideoFit.FIT) }
    var controls by rememberSaveable { mutableStateOf(true) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var exportPath by rememberSaveable { mutableStateOf<String?>(null) }
    var interaction by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var scrubbing by remember(mediaId) { mutableStateOf<Long?>(null) }
    var dragOrigin by remember(mediaId) { mutableStateOf<Number?>(null) }
    var heldSpeed by remember(player, mediaId) { mutableStateOf<Float?>(null) }
    var loopStart by rememberSaveable(mediaId, state.itemIndex) { mutableStateOf<Long?>(null) }
    var loopEnd by rememberSaveable(mediaId, state.itemIndex) { mutableStateOf<Long?>(null) }
    var bookmarks by remember(mediaId) { mutableStateOf<List<Long>>(emptyList()) }
    var resumePosition by remember(mediaId) { mutableStateOf(0L) }
    var subtitleUri by rememberSaveable(mediaId) { mutableStateOf<String?>(null) }
    var subtitleName by rememberSaveable(mediaId) { mutableStateOf("") }
    var subtitleType by rememberSaveable(mediaId) { mutableStateOf("") }
    val subtitle = subtitleUri?.let { VideoSubtitle(Uri.parse(it), subtitleName, subtitleType) }
    var subtitleOffset by rememberSaveable(mediaId) { mutableStateOf(0L) }
    var subtitleChoices by remember(mediaId) { mutableStateOf<List<VideoSubtitle>>(emptyList()) }
    var menuBusy by remember { mutableStateOf(false) }
    var playlistError by remember { mutableStateOf<String?>(null) }

    fun userAction() { interaction++ }
    fun inform(text: String) { message = text; userAction() }

    fun seek(position: Long) {
        val active = player ?: return
        if (state.seekable && state.duration > 0) {
            active.seekTo(position.coerceIn(0L, state.duration))
            state = active.videoViewState()
            userAction()
        }
    }

    fun command(action: VideoAction, options: Bundle, onSuccess: () -> Unit) {
        val id = mediaId ?: return
        scope.launch {
            if (controller.videoAction(action, id, options)) {
                if (controller.currentMediaItem.value?.id == id) onSuccess()
            } else inform("This action is unavailable for the current video.")
        }
    }

    fun attachSubtitle(selected: VideoSubtitle, offset: Long = 0) {
        val id = mediaId ?: return
        if (menuBusy) return
        menuBusy = true
        scope.launch {
            try {
                val source = if (offset == 0L) selected.uri else offsetSubRip(context, selected, offset)
                val args = Bundle().apply {
                    putString("uri", source.toString())
                    putString("mimeType", selected.mimeType)
                }
                if (controller.videoAction(VideoAction.SUBTITLE, id, args) && controller.currentMediaItem.value?.id == id) {
                    subtitleUri = selected.uri.toString()
                    subtitleName = selected.name
                    subtitleType = selected.mimeType
                    subtitleOffset = offset
                    store.rememberSubtitle(selected.uri.toString())
                    inform(if (offset == 0L) "Loaded ${selected.name}" else "Subtitle offset ${offset} ms")
                } else if (controller.currentMediaItem.value?.id == id) inform("Could not load these subtitles.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                inform("Could not read these subtitles.")
            } finally {
                menuBusy = false
            }
        }
    }

    val openSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val selected = try {
                findSubtitle(context, uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (selected == null) inform("Choose a readable SRT, VTT, ASS, SSA or TTML file.")
            else attachSubtitle(selected)
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val source = exportPath?.let(::File)
        exportPath = null
        if (source != null) scope.launch {
            try {
                exportVideoFrame(context, source, uri)
                if (uri != null) inform("Frame saved")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                inform("Could not save the frame.")
            }
        }
    }

    fun capture() {
        val surface = view?.videoSurfaceView as? SurfaceView ?: return
        if (menuBusy || exportPath != null) return
        scope.launch {
            menuBusy = true
            try {
                val file = captureVideoFile(context, surface)
                if (file == null) inform("No video frame is available.")
                else {
                    exportPath = file.path
                    export.launch("video-frame.png")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                inform("Could not capture this video frame.")
            } finally {
                menuBusy = false
            }
        }
    }

    fun saveToPlaylist(playlistId: Long?, name: String?) {
        val id = mediaId ?: return
        if (menuBusy) return
        menuBusy = true
        playlistError = null
        scope.launch {
            try {
                val count = playlists.saveVideoToPlaylist(id, playlistId, name)
                panel = null
                inform(if (count == 0) "Already in the playlist" else "Added to playlist")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                playlistError = "Could not save the playlist. Check the name and try again."
            } finally {
                menuBusy = false
            }
        }
    }

    LaunchedEffect(showVideo, player, mediaId, pip) {
        if (showVideo) openedVideo = true
        else if (openedVideo && player != null && mediaId != null && !pip) onBack()
    }

    LaunchedEffect(mediaId, showVideo) {
        if (mediaId != null && showVideo) {
            bookmarks = store.bookmarks(mediaId.toString())
            resumePosition = store.position(mediaId.toString())
        }
    }

    LaunchedEffect(panel, mediaId) {
        if (panel != Panel.SUBTITLES) return@LaunchedEffect
        val path = current?.filePath ?: return@LaunchedEffect
        val history = store.subtitleHistory().mapNotNull { uri ->
            try {
                findSubtitle(context, Uri.parse(uri))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        subtitleChoices = (nearbySubtitles(path) + history).distinctBy { it.uri }
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { pip = it.isInPictureInPictureMode }
        activity?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity?.removeOnPictureInPictureModeChangedListener(listener) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { state = player.videoViewState() }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }

    DisposableEffect(player, mediaId, foreground) {
        onDispose {
            val speed = heldSpeed
            if (speed != null && player != null && mediaId != null &&
                player.currentMediaItem?.mediaId == mediaId.toString()
            ) player.setPlaybackSpeed(speed)
            heldSpeed = null
        }
    }

    LaunchedEffect(player, foreground, state.playing) {
        if (player == null || !foreground) return@LaunchedEffect
        while (state.playing) {
            state = state.copy(position = player.currentPosition.coerceAtLeast(0))
            delay(250)
        }
    }

    LaunchedEffect(controls, state.playing, panel, interaction, locked, pip) {
        if (state.playing && controls && panel == null && !locked && !pip) {
            delay(3500)
            controls = false
        }
    }
    LaunchedEffect(state.readyToPlay) { if (!state.readyToPlay) controls = true }
    LaunchedEffect(foreground, pip, locked, panel, showVideo) {
        if (!foreground || pip || locked || panel != null || !showVideo) {
            dragOrigin = null
            scrubbing = null
        }
    }
    LaunchedEffect(message, interaction) {
        if (message != null) { delay(2200); message = null }
    }

    VideoWindowEffects(activity, fullscreen, orientationLock, foreground, pip, brightness)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { PlayerView(it).apply { useController = false; keepScreenOn = true; view = this } },
            modifier = Modifier.fillMaxSize(),
            onReset = null,
            onRelease = { released -> released.player = null; if (view === released) view = null },
            update = { it.player = player.takeIf { (foreground || pip) && showVideo }; it.resizeMode = fit.resizeMode },
        )
        VideoGestureLayer(
            enabled = showVideo && !locked && !pip,
            onTap = { tap ->
                when (tap) {
                    VideoTap.TOGGLE_CONTROLS -> controls = !controls
                    VideoTap.BACK -> seek((player?.currentPosition ?: state.position) - 10_000)
                    VideoTap.FORWARD -> seek((player?.currentPosition ?: state.position) + 10_000)
                }
            },
            onHold = { start ->
                if (player != null && player.currentMediaItem?.mediaId == mediaId?.toString() &&
                    player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
                    if (start && player.isPlaying && heldSpeed == null) {
                        heldSpeed = player.playbackParameters.speed
                        player.setPlaybackSpeed(maxOf(2f, player.playbackParameters.speed))
                        inform("${player.playbackParameters.speed}×")
                    } else if (!start) {
                        heldSpeed?.let(player::setPlaybackSpeed)
                        heldSpeed = null
                    }
                }
            },
            onDrag = { mode, fraction, finished ->
                if (dragOrigin == null) dragOrigin = when (mode) {
                    VideoDrag.SEEK -> player?.currentPosition ?: state.position
                    VideoDrag.BRIGHTNESS -> brightness.takeIf { it >= 0f } ?: 0.5f
                    VideoDrag.VOLUME -> audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
                val initial = dragOrigin
                if (initial != null) when (mode) {
                    VideoDrag.SEEK -> if (state.seekable && state.duration > 0) {
                        val target = (initial.toLong() + (fraction * minOf(state.duration, 120_000)).toLong())
                            .coerceIn(0, state.duration)
                        if (finished) { scrubbing = null; seek(target) }
                        else { scrubbing = target; inform(videoTime(target)) }
                    }
                    VideoDrag.BRIGHTNESS -> {
                        brightness = (initial.toFloat() + fraction).coerceIn(0.02f, 1f)
                        inform("Brightness ${(brightness * 100).toInt()}%")
                    }
                    VideoDrag.VOLUME -> {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val level = (initial.toInt() + (fraction * max).toInt()).coerceIn(0, max)
                        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != level) {
                            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }
                        }
                        inform("Volume ${audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max}%")
                    }
                }
                if (finished) dragOrigin = null
            },
            onZoom = { zoom -> fit = if (zoom) VideoFit.ZOOM else VideoFit.FIT; inform(fit.label) },
        )
        if (!showVideo && !pip && state.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        state.error?.takeUnless { pip }?.let { error ->
            Column(Modifier.align(Alignment.Center).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Could not play this video. $error", color = Color.White)
                TextButton(onClick = { player?.prepare(); player?.play() }) { Text("Retry") }
            }
        }
        if (!pip && locked) {
            TextButton(onClick = { locked = false; controls = true; userAction() }, Modifier.align(Alignment.CenterEnd)) {
                Text("Unlock controls", color = Color.White)
            }
        } else if (!pip && (controls || !showVideo)) {
            VideoOverlay(
                title = current?.takeIf { showVideo }?.title ?: "Video",
                state = if (showVideo) state else VideoViewState(),
                position = if (showVideo) scrubbing ?: state.position else 0,
                fullscreen = fullscreen,
                onBack = onBack,
                onFullscreen = { fullscreen = !fullscreen; userAction() },
                onOptions = { if (showVideo) panel = Panel.OPTIONS },
                onTracks = { if (showVideo) panel = Panel.TRACKS },
                onPrevious = { if (state.previous) { controller.skipToPrevious(); userAction() } },
                onNext = { if (state.next) { controller.skipToNext(); userAction() } },
                onPlayPause = {
                    if (showVideo) {
                        if (state.readyToPlay) controller.pause() else {
                            if (player?.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                            controller.play()
                        }
                    }
                    userAction()
                },
                onSkip = { seek((player?.currentPosition ?: state.position) + it) },
                onScrub = { scrubbing = it; userAction() },
                onScrubFinished = { scrubbing?.let(::seek); scrubbing = null },
            )
        }
        if (!pip) message?.let {
            Text(it, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.78f)).padding(12.dp), color = Color.White)
        }
    }

    if (!pip) {
        val chapters = remember(state.tracks) { videoChapters(state.tracks) }
        val closePanel: () -> Unit = { if (!menuBusy) { panel = null; userAction() } }
        when (panel) {
            Panel.OPTIONS -> VideoOptions("Video options", buildList {
                add(VideoOption("Lock controls") { locked = true; closePanel() })
                if (activity != null && !activity.isInMultiWindowMode) {
                    add(VideoOption("Lock orientation", if (orientationLock) "On" else "Off") {
                        orientationLock = !orientationLock
                        closePanel()
                    })
                }
                add(VideoOption("Screen fit", fit.label) { panel = Panel.FIT })
                add(VideoOption("Brightness and volume") { panel = Panel.LEVELS })
                add(VideoOption("Playback speed", "${state.speed}×") { panel = Panel.SPEED })
                if (state.seekable && state.duration > 0) add(VideoOption("Jump to time") { panel = Panel.JUMP })
                if (resumePosition > state.position + 1000 && state.seekable && resumePosition < state.duration) {
                    add(VideoOption("Resume at ${videoTime(resumePosition)}") { seek(resumePosition); closePanel() })
                }
                if (state.seekable && state.duration > 0) {
                    if (loopEnd != null || loopStart != null) {
                        add(VideoOption("Clear A–B repeat") {
                            command(VideoAction.LOOP, Bundle.EMPTY) { loopStart = null; loopEnd = null; closePanel() }
                        })
                    }
                    if (loopEnd == null) {
                        add(VideoOption(if (loopStart == null) "Set loop start A" else "Set loop end B",
                            loopStart?.let { "A at ${videoTime(it)}" }) {
                            val mark = player?.currentPosition ?: state.position
                            val start = loopStart
                            if (start == null) { loopStart = mark; inform("A set at ${videoTime(mark)}"); closePanel() }
                            else {
                                val range = videoLoopRange(start, mark, state.duration)
                                if (range == null) inform("Choose an end point after A.")
                                else command(VideoAction.LOOP, Bundle().apply {
                                    putLong("start", range.first)
                                    putLong("end", range.last)
                                }) { loopEnd = range.last; inform("A–B repeat on"); closePanel() }
                            }
                        })
                    }
                }
                add(VideoOption("Repeat", when (state.repeat) {
                    Player.REPEAT_MODE_ONE -> "One"
                    Player.REPEAT_MODE_ALL -> "All"
                    else -> "Off"
                }) { controller.cycleRepeatMode() })
                add(VideoOption("Shuffle", if (state.shuffle) "On" else "Off") { controller.setShuffleEnabled(!state.shuffle) })
                add(VideoOption("Sleep timer") { panel = Panel.SLEEP })
                if (state.seekable) add(VideoOption("Bookmarks") { panel = Panel.BOOKMARKS })
                if (chapters.isNotEmpty()) add(VideoOption("Chapters") { panel = Panel.CHAPTERS })
                add(VideoOption("Video information") { panel = Panel.DETAILS })
                if (mediaId != null && showVideo) {
                    add(VideoOption("Save to playlist") { playlistError = null; panel = Panel.PLAYLIST })
                    if (state.tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)) {
                        add(VideoOption("Play as audio") {
                            command(VideoAction.AUDIO_ONLY, Bundle().apply { putBoolean("enabled", true) }) { closePanel() }
                        })
                        add(VideoOption("Audio effects") { panel = Panel.SOUND })
                    }
                    if (activity?.supportsVideoPip() == true) {
                        add(VideoOption("Picture-in-picture") {
                            closePanel()
                            if (!activity.enterVideoPip(view?.videoSurfaceView as? SurfaceView)) inform("Picture-in-picture is unavailable.")
                        })
                    }
                    if (view?.videoSurfaceView is SurfaceView) {
                        add(VideoOption("Save frame") { closePanel(); capture() })
                    }
                }
                add(VideoOption("Gesture tips") { panel = Panel.TIPS })
            }, closePanel)
            Panel.FIT -> VideoOptions("Screen fit", VideoFit.entries.map { mode ->
                VideoOption(mode.label, if (fit == mode) "Selected" else null) { fit = mode; closePanel() }
            }, closePanel)
            Panel.SPEED -> VideoOptions("Playback speed", listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f).map { rate ->
                VideoOption("${rate}×", if (state.speed == rate) "Selected" else null) {
                    if (player?.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) == true) player.setPlaybackSpeed(rate)
                    closePanel()
                }
            }, closePanel)
            Panel.JUMP -> VideoJumpDialog(state.duration, onSeek = { seek(it); closePanel() }, onDismiss = closePanel)
            Panel.TRACKS -> VideoOptions("Audio and subtitles", buildList {
                if (player != null) addAll(audioAndTextOptions(player))
                add(VideoOption("Find or open subtitle file") { panel = Panel.SUBTITLES })
                if (subtitle?.mimeType == MimeTypes.APPLICATION_SUBRIP) add(VideoOption("Subtitle timing", "${subtitleOffset} ms") { panel = Panel.SYNC })
            }, closePanel)
            Panel.SUBTITLES -> VideoOptions("Subtitle files", buildList {
                add(VideoOption("Open a file") { openSubtitle.launch(arrayOf("*/*")) })
                add(VideoOption("Search on the web") {
                    val query = Uri.encode(File(current?.filePath.orEmpty()).nameWithoutExtension + " subtitles")
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$query"))
                    if (runCatching { context.startActivity(intent) }.isFailure) inform("No browser is available.")
                })
                subtitleChoices.forEach { choice -> add(VideoOption(choice.name) { if (!menuBusy) attachSubtitle(choice) }) }
            }, closePanel)
            Panel.SYNC -> VideoOptions("Subtitle timing", listOf(-500L, -100L, 0L, 100L, 500L).map { delta ->
                VideoOption(if (delta == 0L) "Reset offset" else if (delta < 0) "Earlier by ${-delta} ms" else "Later by $delta ms") {
                    if (!menuBusy) subtitle?.let { attachSubtitle(it, if (delta == 0L) 0L else (subtitleOffset + delta).coerceIn(-60_000, 60_000)) }
                }
            }, closePanel)
            Panel.SLEEP -> VideoOptions("Sleep timer", listOf(0, 15, 30, 45, 60, 90).map { minutes ->
                VideoOption(if (minutes == 0) "Cancel timer" else "$minutes minutes") {
                    command(VideoAction.SLEEP, Bundle().apply { putInt("minutes", minutes) }) {
                        inform(if (minutes == 0) "Sleep timer off" else "Pausing in $minutes minutes")
                        closePanel()
                    }
                }
            }, closePanel)
            Panel.LEVELS -> VideoOptions("Brightness and volume", listOf(
                VideoOption("Brighter") { brightness = ((brightness.takeIf { it >= 0f } ?: .5f) + .1f).coerceAtMost(1f) },
                VideoOption("Dimmer") { brightness = ((brightness.takeIf { it >= 0f } ?: .5f) - .1f).coerceAtLeast(.02f) },
                VideoOption("Use system brightness") { brightness = -1f },
                VideoOption("Volume up") {
                    runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0) }
                },
                VideoOption("Volume down") {
                    runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0) }
                },
            ), closePanel)
            Panel.SOUND -> VideoOptions("Audio effects", listOf("Equalizer off", "Bass boost", "Voice clarity", "Volume boost off", "Volume boost +3 dB", "Volume boost +6 dB")
                .mapIndexed { index, label ->
                    VideoOption(label) {
                        val action = if (index < 3) VideoAction.EQUALIZER else VideoAction.BOOST
                        command(action, Bundle().apply {
                            if (index < 3) putInt("preset", index) else putInt("gain", (index - 3) * 300)
                        }) { inform(label); closePanel() }
                    }
                }, closePanel)
            Panel.BOOKMARKS -> VideoOptions("Bookmarks", buildList {
                if (mediaId != null) {
                    add(VideoOption("Bookmark ${videoTime(state.position)}") {
                        bookmarks = (bookmarks + state.position).distinct().sorted()
                        val saved = bookmarks
                        scope.launch { store.saveBookmarks(mediaId.toString(), saved) }
                    })
                    bookmarks.forEach { time ->
                        add(VideoOption(videoTime(time)) { seek(time); closePanel() })
                        add(VideoOption("Remove bookmark at ${videoTime(time)}") {
                            bookmarks = bookmarks - time
                            val saved = bookmarks
                            scope.launch { store.saveBookmarks(mediaId.toString(), saved) }
                        })
                    }
                }
            }, closePanel)
            Panel.CHAPTERS -> VideoOptions("Chapters", chapters.map { (time, name) ->
                VideoOption(name, videoTime(time)) { seek(time); closePanel() }
            }, closePanel)
            Panel.DETAILS -> VideoOptions("Video information", buildList {
                current?.let { item -> add(VideoOption(item.title, File(item.filePath).name)) }
                if (state.size.width > 0) add(VideoOption("Resolution", "${state.size.width} × ${state.size.height}"))
                if (state.duration > 0) add(VideoOption("Duration", videoTime(state.duration)))
                state.tracks.groups.flatMap { group -> (0 until group.length).map { group.getTrackFormat(it) } }
                    .mapNotNull { format -> format.sampleMimeType }.distinct().forEach { type -> add(VideoOption(type)) }
            }, closePanel)
            Panel.TIPS -> VideoOptions("Gesture tips", listOf(
                VideoOption("Tap to show or hide controls"),
                VideoOption("Double-tap a side to seek 10 seconds"),
                VideoOption("Swipe sideways to seek"),
                VideoOption("Swipe up or down on the left for brightness"),
                VideoOption("Swipe up or down on the right for volume"),
                VideoOption("Pinch to switch between fit and crop"),
                VideoOption("Hold to speed up until you release"),
            ), closePanel)
            Panel.PLAYLIST -> {
                val available by playlists.playlists.collectAsStateWithLifecycle()
                PlaylistPicker(available, 1, 0, menuBusy, playlistError,
                    onAdd = { saveToPlaylist(it.playlistId, null) },
                    onCreate = { saveToPlaylist(null, it) }, onDismiss = closePanel)
            }
            null -> Unit
        }
    }
}
