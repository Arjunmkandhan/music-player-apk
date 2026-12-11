package com.example.musicplayer.ui.video

// Context: Coordinates one Media3 video surface, overlays and route lifecycle.

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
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
import com.example.musicplayer.player.VideoSessionSettings
import com.example.musicplayer.player.videoLoopRange
import com.example.musicplayer.ui.playlists.PlaylistPicker
import com.example.musicplayer.ui.playlists.PlaylistViewModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class Panel {
    SETTINGS, FIT, SPEED, JUMP, BOOKMARKS, CHAPTERS, SUBTITLE_FILES, SYNC, SLEEP, BRIGHTNESS, VOLUME, SOUND, DETAILS, TIPS, PLAYLIST,
}

private val equalizerOptions = listOf("Equalizer off", "Bass boost", "Voice clarity")
private val boostValues = listOf(0, 300, 600)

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
    var section by rememberSaveable { mutableStateOf<VideoSettingsSection?>(null) }
    var sessionSettings by remember(player, mediaId, state.itemIndex) { mutableStateOf<VideoSessionSettings?>(null) }
    var settingsRevision by remember { mutableStateOf(0) }
    var uptime by remember { mutableStateOf(SystemClock.uptimeMillis()) }
    var volume by remember(audio) { mutableStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    val maxVolume = remember(audio) { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var exportPath by rememberSaveable { mutableStateOf<String?>(null) }
    var interaction by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var scrubbing by remember(mediaId) { mutableStateOf<Long?>(null) }
    var dragOrigin by remember(mediaId) { mutableStateOf<Number?>(null) }
    var heldSpeed by remember(player, mediaId) { mutableStateOf<Float?>(null) }
    var pendingLoopStart by rememberSaveable(mediaId, state.itemIndex) { mutableStateOf<Long?>(null) }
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
    fun openSettings(page: VideoSettingsSection? = null) {
        section = page
        panel = Panel.SETTINGS
    }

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
                if (controller.currentMediaItem.value?.id == id) {
                    settingsRevision++
                    onSuccess()
                }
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
        if (panel != Panel.SUBTITLE_FILES) return@LaunchedEffect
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

    val settingsOpen = panel != null
    LaunchedEffect(settingsOpen, player, mediaId, state.itemIndex, state.tracks, foreground, pip, settingsRevision) {
        val id = mediaId ?: return@LaunchedEffect
        if (!settingsOpen || !foreground || pip || player == null) return@LaunchedEffect
        sessionSettings = controller.readVideoSettings(id)
        uptime = SystemClock.uptimeMillis()
    }

    val sleepDeadline = sessionSettings?.sleepDeadline ?: 0L
    val showingTimer = panel == Panel.SLEEP || (panel == Panel.SETTINGS && section == VideoSettingsSection.PLAYBACK)
    LaunchedEffect(sleepDeadline, showingTimer, foreground, pip) {
        if (!showingTimer || !foreground || pip || sleepDeadline == 0L) return@LaunchedEffect
        do {
            uptime = SystemClock.uptimeMillis()
            if (uptime >= sleepDeadline) break
            delay(1_000)
        } while (true)
    }

    LaunchedEffect(panel, section, foreground, pip) {
        if (!settingsOpen || section != VideoSettingsSection.AUDIO || !foreground || pip) return@LaunchedEffect
        do {
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (panel != Panel.VOLUME) break
            delay(1_000)
        } while (true)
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
                onOptions = { if (showVideo) openSettings() },
                onTracks = { if (showVideo) openSettings(VideoSettingsSection.SUBTITLES) },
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
        if (!pip && panel == null) message?.let {
            Text(it, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.78f)).padding(12.dp), color = Color.White)
        }
    }

    if (!pip) {
        val chapters = remember(state.tracks) { videoChapters(state.tracks) }
        val closePanel: () -> Unit = { if (!menuBusy) { panel = null; userAction() } }
        val backToSection: () -> Unit = { if (!menuBusy) panel = Panel.SETTINGS }
        val hasAudio = state.tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
        val secondsLeft = ((sleepDeadline - uptime).coerceAtLeast(0) + 999) / 1_000
        val sleepSummary = if (secondsLeft == 0L) "Off" else "${videoTime(secondsLeft * 1_000)} left"
        val brightnessSummary = if (brightness < 0f) "System" else "${(brightness * 100).roundToInt()}%"
        val volumeSummary = "${volume * 100 / maxVolume}%"
        val repeatSummary = when (state.repeat) {
            Player.REPEAT_MODE_ONE -> "One"
            Player.REPEAT_MODE_ALL -> "All"
            else -> "Off"
        }
        val subtitleSummary = when {
            !state.tracks.isTypeSelected(C.TRACK_TYPE_TEXT) -> "Off"
            subtitle != null -> subtitle.name
            else -> "Track enabled"
        }
        when (panel) {
            Panel.SETTINGS -> {
                val page = section
                val options = when (page) {
                    null -> {
                        val summaries = mapOf(
                            VideoSettingsSection.PLAYBACK to "${state.speed}× · Repeat $repeatSummary",
                            VideoSettingsSection.DISPLAY to fit.label,
                            VideoSettingsSection.AUDIO to if (hasAudio) "Volume $volumeSummary" else "No audio track",
                            VideoSettingsSection.SUBTITLES to subtitleSummary,
                        )
                        VideoSettingsSection.entries.map {
                            VideoOption(it.title, summaries[it], opensPage = true) { section = it }
                        }
                    }
                    VideoSettingsSection.PLAYBACK -> buildList {
                        val canSeek = state.seekable && state.duration > 0
                        val speedAvailable = player?.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) == true
                        val loopStart = sessionSettings?.loopStart ?: pendingLoopStart
                        val loopEnd = sessionSettings?.loopEnd
                        add(VideoOption("Playback speed", "${state.speed}×", enabled = speedAvailable, opensPage = true) {
                            panel = Panel.SPEED
                        })
                        add(VideoOption("Jump to time", if (canSeek) null else "Seeking unavailable",
                            enabled = canSeek, opensPage = true) { panel = Panel.JUMP })
                        if (canSeek && resumePosition > state.position + 1000 && resumePosition < state.duration) {
                            add(VideoOption("Resume at ${videoTime(resumePosition)}") { seek(resumePosition); closePanel() })
                        }
                        if (loopStart != null) {
                            val range = if (loopEnd == null) "A at ${videoTime(loopStart)}"
                            else "${videoTime(loopStart)}–${videoTime(loopEnd)}"
                            add(VideoOption("Clear A–B repeat", range) {
                                if (loopEnd == null) pendingLoopStart = null
                                else command(VideoAction.LOOP, Bundle.EMPTY) { pendingLoopStart = null }
                            })
                        }
                        if (loopEnd == null) {
                            add(VideoOption(if (loopStart == null) "Set loop start A" else "Set loop end B",
                                loopStart?.let { "A at ${videoTime(it)}" }, enabled = canSeek) {
                                val mark = player?.currentPosition ?: state.position
                                if (loopStart == null) {
                                    pendingLoopStart = mark
                                    closePanel()
                                } else {
                                    val range = videoLoopRange(loopStart, mark, state.duration)
                                    if (range == null) inform("Choose an end point after A.")
                                    else command(VideoAction.LOOP, Bundle().apply {
                                        putLong("start", range.first)
                                        putLong("end", range.last)
                                    }) { pendingLoopStart = null; closePanel() }
                                }
                            })
                        }
                        add(VideoOption("Repeat", repeatSummary,
                            enabled = player?.isCommandAvailable(Player.COMMAND_SET_REPEAT_MODE) == true) {
                            controller.cycleRepeatMode()
                        })
                        add(VideoOption("Shuffle", if (state.shuffle) "On" else "Off",
                            enabled = player?.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE) == true) {
                            controller.setShuffleEnabled(!state.shuffle)
                        })
                        add(VideoOption("Sleep timer", sleepSummary, enabled = sessionSettings != null, opensPage = true) {
                            panel = Panel.SLEEP
                        })
                        add(VideoOption("Bookmarks", enabled = canSeek, opensPage = true) { panel = Panel.BOOKMARKS })
                        add(VideoOption("Chapters", if (chapters.isEmpty()) "No chapter markers" else null,
                            enabled = canSeek && chapters.isNotEmpty(), opensPage = true) { panel = Panel.CHAPTERS })
                        add(VideoOption("Save to playlist", enabled = mediaId != null, opensPage = true) {
                            playlistError = null
                            panel = Panel.PLAYLIST
                        })
                    }
                    VideoSettingsSection.DISPLAY -> buildList {
                        val canLockOrientation = activity != null && !activity.isInMultiWindowMode
                        val canPip = activity?.supportsVideoPip() == true
                        val canCapture = (view?.videoSurfaceView as? SurfaceView)?.holder?.surface?.isValid == true
                        add(VideoOption("Screen fit", fit.label, opensPage = true) { panel = Panel.FIT })
                        add(VideoOption("Brightness", brightnessSummary, opensPage = true) { panel = Panel.BRIGHTNESS })
                        add(VideoOption("Lock controls") { locked = true; closePanel() })
                        add(VideoOption("Lock orientation", when {
                            !canLockOrientation -> "Unavailable in this window"
                            orientationLock -> "On"
                            else -> "Off"
                        }, enabled = canLockOrientation) { orientationLock = !orientationLock })
                        add(VideoOption("Picture-in-picture", if (canPip) null else "Unavailable on this device", enabled = canPip) {
                            closePanel()
                            if (activity?.enterVideoPip(view?.videoSurfaceView as? SurfaceView) != true) {
                                inform("Picture-in-picture is unavailable.")
                            }
                        })
                        add(VideoOption("Save frame", if (canCapture) null else "Waiting for a video frame",
                            enabled = canCapture && !menuBusy && exportPath == null) { closePanel(); capture() })
                        add(VideoOption("Video information", opensPage = true) { panel = Panel.DETAILS })
                        add(VideoOption("Gesture tips", opensPage = true) { panel = Panel.TIPS })
                    }
                    VideoSettingsSection.AUDIO -> buildList {
                        add(VideoOption("Volume", volumeSummary, opensPage = true) { panel = Panel.VOLUME })
                        val effectsReady = hasAudio && sessionSettings?.audioEffectsReady == true
                        val effectsSummary = if (!effectsReady) "Requires an active audio output" else {
                            val eq = equalizerOptions.getOrElse(sessionSettings?.equalizerPreset ?: 0) { equalizerOptions[0] }
                            val gain = sessionSettings?.boostGain ?: 0
                            if (gain == 0) eq else "$eq · +${gain / 100} dB"
                        }
                        add(VideoOption("Audio effects", effectsSummary, enabled = effectsReady, opensPage = true) { panel = Panel.SOUND })
                        add(VideoOption("Play as audio", if (hasAudio) null else "No supported audio track", enabled = hasAudio) {
                            command(VideoAction.AUDIO_ONLY, Bundle().apply { putBoolean("enabled", true) }) { closePanel() }
                        })
                        player?.let { addAll(it.videoTrackOptions(C.TRACK_TYPE_AUDIO)) }
                    }
                    VideoSettingsSection.SUBTITLES -> buildList {
                        add(VideoOption("Find or open subtitle file", opensPage = true) { panel = Panel.SUBTITLE_FILES })
                        val canOffset = subtitle?.mimeType == MimeTypes.APPLICATION_SUBRIP
                        add(VideoOption("Subtitle timing", if (canOffset) "$subtitleOffset ms" else "Requires an open SRT file",
                            enabled = canOffset && !menuBusy, opensPage = true) { panel = Panel.SYNC })
                        player?.let { addAll(it.videoTrackOptions(C.TRACK_TYPE_TEXT)) }
                    }
                }
                VideoOptions(
                    page?.title ?: "Video settings",
                    options,
                    onDismiss = closePanel,
                    onBack = if (page == null) null else { { section = null } },
                    status = message,
                )
            }
            Panel.FIT -> VideoOptions("Screen fit", VideoFit.entries.map { mode ->
                VideoOption(mode.label, selected = fit == mode) { fit = mode; backToSection() }
            }, closePanel, backToSection)
            Panel.SPEED -> VideoOptions("Playback speed", listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f).map { rate ->
                VideoOption("${rate}×", selected = state.speed == rate) {
                    if (player?.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) == true) player.setPlaybackSpeed(rate)
                    closePanel()
                }
            }, closePanel, backToSection)
            Panel.JUMP -> VideoJumpDialog(state.duration, onSeek = { seek(it); closePanel() }, onDismiss = backToSection)
            Panel.SUBTITLE_FILES -> VideoOptions("Subtitle files", buildList {
                add(VideoOption("Open a file") { openSubtitle.launch(arrayOf("*/*")) })
                add(VideoOption("Search on the web") {
                    val query = Uri.encode(File(current?.filePath.orEmpty()).nameWithoutExtension + " subtitles")
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$query"))
                    if (runCatching { context.startActivity(intent) }.isFailure) inform("No browser is available.")
                })
                subtitleChoices.forEach { choice -> add(VideoOption(choice.name) { if (!menuBusy) attachSubtitle(choice) }) }
            }, closePanel, backToSection, status = message)
            Panel.SYNC -> VideoOptions("Subtitle timing", listOf(-500L, -100L, 0L, 100L, 500L).map { delta ->
                VideoOption(if (delta == 0L) "Reset offset" else if (delta < 0) "Earlier by ${-delta} ms" else "Later by $delta ms") {
                    if (!menuBusy) subtitle?.let { attachSubtitle(it, if (delta == 0L) 0L else (subtitleOffset + delta).coerceIn(-60_000, 60_000)) }
                }
            }, closePanel, backToSection, status = message)
            Panel.SLEEP -> VideoOptions("Sleep timer", listOf(0, 15, 30, 45, 60, 90).map { minutes ->
                VideoOption(if (minutes == 0) "Cancel timer" else "$minutes minutes") {
                    command(VideoAction.SLEEP, Bundle().apply { putInt("minutes", minutes) }) {
                        inform(if (minutes == 0) "Sleep timer off" else "Pausing in $minutes minutes")
                        backToSection()
                    }
                }
            }, closePanel, backToSection, status = message)
            Panel.BRIGHTNESS -> VideoLevelDialog(
                title = "Brightness",
                label = brightnessSummary,
                value = brightness.takeIf { it >= 0f } ?: .5f,
                range = .02f..1f,
                onChange = { brightness = it },
                onBack = backToSection,
                onDismiss = closePanel,
                onReset = { brightness = -1f },
            )
            Panel.VOLUME -> VideoLevelDialog(
                title = "Volume",
                label = volumeSummary,
                value = volume.toFloat(),
                range = 0f..maxVolume.toFloat(),
                steps = maxVolume - 1,
                onChange = {
                    val level = it.roundToInt()
                    if (level != volume) {
                        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }
                        volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    }
                },
                onBack = backToSection,
                onDismiss = closePanel,
            )
            Panel.SOUND -> VideoOptions("Audio effects", buildList {
                equalizerOptions.forEachIndexed { preset, label ->
                    add(VideoOption(label, selected = sessionSettings?.equalizerPreset == preset) {
                        command(VideoAction.EQUALIZER, Bundle().apply { putInt("preset", preset) }) {}
                    })
                }
                boostValues.forEach { gain ->
                    val label = if (gain == 0) "Volume boost off" else "Volume boost +${gain / 100} dB"
                    add(VideoOption(label, selected = sessionSettings?.boostGain == gain) {
                        command(VideoAction.BOOST, Bundle().apply { putInt("gain", gain) }) {}
                    })
                }
            }, closePanel, backToSection, status = message)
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
            }, closePanel, backToSection)
            Panel.CHAPTERS -> VideoOptions("Chapters", chapters.map { (time, name) ->
                VideoOption(name, videoTime(time)) { seek(time); closePanel() }
            }, closePanel, backToSection)
            Panel.DETAILS -> VideoOptions("Video information", buildList {
                current?.let { item -> add(VideoOption(item.title, File(item.filePath).name)) }
                if (state.size.width > 0) add(VideoOption("Resolution", "${state.size.width} × ${state.size.height}"))
                if (state.duration > 0) add(VideoOption("Duration", videoTime(state.duration)))
                state.tracks.groups.flatMap { group -> (0 until group.length).map { group.getTrackFormat(it) } }
                    .mapNotNull { format -> format.sampleMimeType }.distinct().forEach { type -> add(VideoOption(type)) }
            }, closePanel, backToSection)
            Panel.TIPS -> VideoOptions("Gesture tips", listOf(
                VideoOption("Tap to show or hide controls"),
                VideoOption("Double-tap a side to seek 10 seconds"),
                VideoOption("Swipe sideways to seek"),
                VideoOption("Swipe up or down on the left for brightness"),
                VideoOption("Swipe up or down on the right for volume"),
                VideoOption("Pinch to switch between fit and crop"),
                VideoOption("Hold to speed up until you release"),
            ), closePanel, backToSection)
            Panel.PLAYLIST -> {
                val available by playlists.playlists.collectAsStateWithLifecycle()
                PlaylistPicker(available, 1, 0, menuBusy, playlistError,
                    onAdd = { saveToPlaylist(it.playlistId, null) },
                    onCreate = { saveToPlaylist(null, it) }, onDismiss = backToSection)
            }
            null -> Unit
        }
    }
}
