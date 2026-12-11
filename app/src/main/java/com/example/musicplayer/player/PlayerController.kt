package com.example.musicplayer.player

// Context: Connects UI state and queue commands to Media3.

import android.content.ComponentName
import android.content.Context
import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.session.SessionResult
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Keeps the session controller used by activity-scoped screens across configuration changes. */
internal class PlaybackControllerOwner(application: Application) : AndroidViewModel(application) {
    val controller = PlayerController(application)

    override fun onCleared() {
        controller.close()
    }
}

/** Lifecycle-owned facade for PlaybackService, with safe pending-connection cleanup and queue restore. */
class PlayerController(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private var controller: MediaController? = null
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var closed = false
    private var queuedModels: List<MediaItemModel> = emptyList()
    private var defaultShuffleEnabled = false
    private var defaultRepeatMode = Player.REPEAT_MODE_OFF
    private var activePlaylistQueueId: Long? = null
    private var pendingQueueStart: ((MediaController) -> Unit)? = null

    private val _currentMediaItem = MutableStateFlow<MediaItemModel?>(null)
    val currentMediaItem: StateFlow<MediaItemModel?> = _currentMediaItem.asStateFlow()
    private val _playbackStarted = MutableSharedFlow<MediaItemModel>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Emits meaningful item transitions only, not progress polling updates. */
    val playbackStarted: SharedFlow<MediaItemModel> = _playbackStarted
    private val _playbackErrors = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    internal val playbackErrors: SharedFlow<String> = _playbackErrors
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()
    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()
    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()
    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()
    private val _activeQueue = MutableStateFlow<List<MediaItemModel>>(emptyList())
    val activeQueue: StateFlow<List<MediaItemModel>> = _activeQueue.asStateFlow()
    private val _sessionPlayer = MutableStateFlow<Player?>(null)
    internal val sessionPlayer: StateFlow<Player?> = _sessionPlayer.asStateFlow()
    private val _showVideo = MutableStateFlow(false)
    internal val showVideo: StateFlow<Boolean> = _showVideo.asStateFlow()

    init {
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                val connected = try {
                    future.get()
                } catch (_: CancellationException) {
                    return@addListener
                } catch (_: Exception) {
                    return@addListener
                }
                if (closed) {
                    connected.release()
                    return@addListener
                }
                controller = connected
                _sessionPlayer.value = connected
                connected.addListener(listener)
                val start = pendingQueueStart
                pendingQueueStart = null
                if (start != null) start(connected) else publishState()
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun playQueue(items: List<MediaItemModel>, startIndex: Int = 0, shuffle: Boolean? = null) {
        replaceQueue(items, startIndex, shuffle, audioOnly = false)
    }

    internal fun playVideoAsAudio(item: MediaItemModel) {
        replaceQueue(listOf(item), 0, shuffle = false, audioOnly = true)
    }

    /** Refreshes edited file paths in the current session without replacing unaffected items. */
    internal fun reconcileBrowsePaths(changes: Map<Long, MediaItemModel?>) {
        if (changes.isEmpty()) return
        val player = controller ?: return
        for (index in (player.mediaItemCount - 1) downTo 0) {
            val old = player.getMediaItemAt(index)
            val id = old.mediaId.toLongOrNull() ?: continue
            if (id !in changes) continue
            val replacement = changes[id]
            if (replacement == null) {
                player.removeMediaItem(index)
            } else {
                val oldPosition = player.currentPosition.takeIf { player.currentMediaItemIndex == index }
                val audioOnly = if (index == player.currentMediaItemIndex) {
                    C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes
                } else {
                    old.mediaMetadata.extras?.getBoolean(PLAY_VIDEO_AS_AUDIO) == true
                }
                player.replaceMediaItem(index, replacement.toPlayableMediaItem(audioOnly))
                if (oldPosition != null) player.seekTo(index, oldPosition)
            }
        }
        publishState()
    }

    private fun replaceQueue(items: List<MediaItemModel>, startIndex: Int, shuffle: Boolean?, audioOnly: Boolean) {
        if (items.isEmpty()) return
        activePlaylistQueueId = null
        val safeIndex = startIndex.coerceIn(0, items.lastIndex)
        queuedModels = items
        _activeQueue.value = items
        val start: (MediaController) -> Unit = { player ->
            player.shuffleModeEnabled = shuffle ?: defaultShuffleEnabled
            player.repeatMode = defaultRepeatMode
            player.setMediaItems(items.map { it.toPlayableMediaItem(audioOnly) }, safeIndex, 0L)
            player.prepare()
            player.play()
            publishState()
        }
        val connected = controller
        if (connected == null) pendingQueueStart = start else start(connected)
    }

    /** Starts a queue owned by a user-created playlist. */
    fun playPlaylistQueue(
        playlistId: Long,
        items: List<MediaItemModel>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
    ) {
        activePlaylistQueueId = playlistId
        if (items.isEmpty()) {
            clearQueue()
            return
        }
        playQueue(items, startIndex, shuffle)
        activePlaylistQueueId = playlistId
    }

    /**
     * Rebuilds only the queue associated with [playlistId].
     * Preserve the current item's identity and position when it remains in the playlist.
     * If it was removed, resume from the next surviving old item, then the nearest previous
     * item, or the first item of the new list. Playback, shuffle, and repeat state are retained.
     */
    fun reconcilePlaylistQueue(playlistId: Long, updatedItems: List<MediaItemModel>) {
        if (activePlaylistQueueId != playlistId) return
        val player = controller ?: return
        val oldQueue = queuedModels
        val oldIndex = player.currentMediaItemIndex
        val oldCurrentId = player.currentMediaItem?.mediaId?.toLongOrNull()
        val oldPosition = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.isPlaying
        val wasShuffle = player.shuffleModeEnabled
        val repeat = player.repeatMode

        if (updatedItems.isEmpty()) {
            clearQueue()
            return
        }

        val updatedIds = updatedItems.map { it.id }
        val targetId = choosePlaylistQueueTargetId(
            oldQueueIds = oldQueue.map { it.id },
            updatedQueueIds = updatedIds,
            currentId = oldCurrentId,
            nextIndex = player.nextMediaItemIndex,
            previousIndex = player.previousMediaItemIndex,
            currentIndex = oldIndex,
        ) ?: return
        val targetIndex = updatedItems.indexOfFirst { it.id == targetId }.coerceAtLeast(0)
        val resumePosition = if (oldCurrentId == targetId) oldPosition else 0L

        queuedModels = updatedItems
        _activeQueue.value = updatedItems
        player.shuffleModeEnabled = false
        player.setMediaItems(updatedItems.map { it.toPlayableMediaItem() }, targetIndex, resumePosition)
        player.repeatMode = repeat
        player.shuffleModeEnabled = wasShuffle
        player.prepare()
        if (wasPlaying) player.play() else player.pause()
        publishState()
        activePlaylistQueueId = playlistId
    }

    private fun clearQueue() {
        activePlaylistQueueId = null
        pendingQueueStart = null
        queuedModels = emptyList()
        _activeQueue.value = emptyList()
        controller?.clearMediaItems()
        _currentMediaItem.value = null
        _currentPositionMs.value = 0L
        _durationMs.value = 0L
        _isPlaying.value = false
        _showVideo.value = false
    }

    fun playNext(item: MediaItemModel) {
        // A manual queue insertion transfers ownership away from the saved playlist order.
        activePlaylistQueueId = null
        val player = controller
        if (player == null || queuedModels.isEmpty()) {
            playQueue(listOf(item), 0)
            return
        }
        val insertIndex = (player.currentMediaItemIndex + 1).coerceIn(0, queuedModels.size)
        queuedModels = queuedModels.toMutableList().apply { add(insertIndex, item) }
        _activeQueue.value = queuedModels
        player.addMediaItem(insertIndex, item.toPlayableMediaItem())
        publishState()
    }

    fun addToQueue(item: MediaItemModel) {
        // Keep user-added entries when their originating playlist is later edited.
        activePlaylistQueueId = null
        val player = controller
        if (player == null || queuedModels.isEmpty()) {
            playQueue(listOf(item), 0)
            return
        }
        queuedModels = queuedModels + item
        _activeQueue.value = queuedModels
        player.addMediaItem(item.toPlayableMediaItem())
        publishState()
    }

    fun seekToQueueItem(index: Int) {
        if (index !in queuedModels.indices) return
        controller?.apply {
            seekTo(index, 0L)
            prepare()
            play()
            publishState()
        }
    }

    internal suspend fun videoAction(action: VideoAction, mediaId: Long, options: Bundle = Bundle.EMPTY): Boolean =
        sendVideoAction(action, mediaId, options) != null

    internal suspend fun readVideoSettings(mediaId: Long): VideoSessionSettings? =
        sendVideoAction(VideoAction.READ_SETTINGS, mediaId, Bundle.EMPTY)?.let(VideoSessionSettings::fromBundle)

    private suspend fun sendVideoAction(action: VideoAction, mediaId: Long, options: Bundle): Bundle? {
        val connected = controller ?: return null
        if (!connected.isSessionCommandAvailable(VIDEO_ACTION)) return null
        val arguments = Bundle(options).apply {
            putString("action", action.name)
            putString("mediaId", mediaId.toString())
        }
        val result = connected.sendCustomCommand(VIDEO_ACTION, arguments)
        return suspendCancellableCoroutine { continuation ->
            result.addListener(
                {
                    val extras = runCatching { result.get() }.getOrNull()
                        ?.takeIf { it.resultCode == SessionResult.RESULT_SUCCESS }?.extras
                    continuation.resume(extras)
                },
                ContextCompat.getMainExecutor(appContext),
            )
        }
    }

    fun refreshPosition() {
        val player = controller ?: return
        _currentPositionMs.value = player.currentPosition.coerceAtLeast(0L)
        _durationMs.value = player.duration.takeIf { it > 0L } ?: 0L
    }

    fun play() { controller?.play().also { publishState() } }
    fun pause() { controller?.pause().also { publishState() } }
    fun seekTo(positionMs: Long) { controller?.seekTo(positionMs.coerceAtLeast(0L)); publishState() }
    fun skipToNext() { controller?.seekToNextMediaItem(); publishState() }
    fun skipToPrevious() { controller?.seekToPreviousMediaItem(); publishState() }

    fun setPlaybackDefaults(shuffleEnabled: Boolean, repeatMode: Int) {
        defaultShuffleEnabled = shuffleEnabled
        defaultRepeatMode = when (repeatMode) {
            Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE -> repeatMode
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setShuffleEnabled(enabled: Boolean) {
        controller?.shuffleModeEnabled = enabled
        publishState()
    }

    fun cycleRepeatMode() {
        val nextMode = when (controller?.repeatMode ?: _repeatMode.value) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller?.repeatMode = nextMode
        _repeatMode.value = nextMode
    }

    fun moveMediaItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in queuedModels.indices || toIndex !in queuedModels.indices || fromIndex == toIndex) return
        queuedModels = queuedModels.toMutableList().also { queue ->
            queue.add(toIndex, queue.removeAt(fromIndex))
        }
        _activeQueue.value = queuedModels
        controller?.moveMediaItem(fromIndex, toIndex)
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaItem?.let { item ->
                queuedModels.firstOrNull { it.id.toString() == item.mediaId }?.let(_playbackStarted::tryEmit)
            }
            publishState()
        }

        override fun onPlayerError(error: PlaybackException) {
            val title = controller?.currentMediaItem?.mediaMetadata?.title ?: "this track"
            val reason = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The file is missing."
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "Check the app’s storage permission."
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "This device cannot decode the format."
                else -> "Player error ${error.errorCode}."
            }
            _playbackErrors.tryEmit("Couldn’t play $title. $reason")
        }

        override fun onEvents(player: Player, events: Player.Events) = publishState()
    }

    private fun syncQueueFromController(player: MediaController) {
        val restored = (0 until player.mediaItemCount).mapNotNull { index ->
            player.getMediaItemAt(index).toMediaItemModel(
                if (index == player.currentMediaItemIndex) player.duration.coerceAtLeast(0L) else 0L,
            )
        }
        queuedModels = restored
        _activeQueue.value = restored
    }

    private fun publishState() {
        val player = controller ?: return
        syncQueueFromController(player)
        _isPlaying.value = player.isPlaying
        _currentPositionMs.value = player.currentPosition.coerceAtLeast(0L)
        _durationMs.value = player.duration.takeIf { it > 0L } ?: 0L
        _shuffleEnabled.value = player.shuffleModeEnabled
        _repeatMode.value = player.repeatMode
        _currentMediaItem.value = queuedModels.firstOrNull { it.id.toString() == player.currentMediaItem?.mediaId }
        // The session applies audio-only mode to the renderer. A controller's item extras may
        // still describe the previous mode after an in-place replacement of the same item.
        _showVideo.value = _currentMediaItem.value?.mediaType == MediaType.VIDEO &&
            C.TRACK_TYPE_VIDEO !in player.trackSelectionParameters.disabledTrackTypes
    }

    override fun close() {
        if (closed) return
        closed = true
        pendingQueueStart = null
        _sessionPlayer.value = null
        val connected = controller
        if (connected != null) {
            connected.removeListener(listener)
            connected.release()
            controller = null
        } else {
            controllerFuture?.let(MediaController::releaseFuture)
        }
        controllerFuture = null
    }

    private fun MediaItemModel.toPlayableMediaItem(audioOnly: Boolean = false): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_FOLDER_PATH, folderPath)
            putLong(EXTRA_DURATION_MS, durationMs)
            putLong(EXTRA_SIZE_BYTES, sizeBytes)
            putLong(EXTRA_DATE_ADDED_SEC, dateAddedSec)
            putString(EXTRA_MEDIA_TYPE, mediaType.name)
            putBoolean(EXTRA_IS_YOUTUBE_DOWNLOAD, isYouTubeDownload)
            if (audioOnly) putBoolean(PLAY_VIDEO_AS_AUDIO, true)
        }
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.fromFile(File(filePath)))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setExtras(extras)
                    .build(),
            )
            .build()
    }

    private fun MediaItem.toMediaItemModel(currentDurationMs: Long): MediaItemModel? {
        val id = mediaId.toLongOrNull() ?: return null
        val uri = localConfiguration?.uri ?: return null
        val path = uri.path ?: return null
        val file = File(path)
        val extras = mediaMetadata.extras
        val type = extras?.getString(EXTRA_MEDIA_TYPE)?.let {
            runCatching { MediaType.valueOf(it) }.getOrNull()
        } ?: when (file.extension.lowercase()) {
            in AUDIO_EXTENSIONS -> MediaType.AUDIO
            in VIDEO_EXTENSIONS -> MediaType.VIDEO
            else -> return null
        }
        return MediaItemModel(
            id = id,
            filePath = path,
            folderPath = extras?.getString(EXTRA_FOLDER_PATH) ?: file.parent.orEmpty(),
            title = mediaMetadata.title?.toString()?.takeIf(String::isNotBlank) ?: file.nameWithoutExtension,
            artist = mediaMetadata.artist?.toString().orEmpty(),
            album = mediaMetadata.albumTitle?.toString().orEmpty(),
            durationMs = extras?.getLong(EXTRA_DURATION_MS, currentDurationMs) ?: currentDurationMs,
            sizeBytes = extras?.getLong(EXTRA_SIZE_BYTES, 0L) ?: 0L,
            dateAddedSec = extras?.getLong(EXTRA_DATE_ADDED_SEC, 0L) ?: 0L,
            mediaType = type,
            isYouTubeDownload = extras?.getBoolean(EXTRA_IS_YOUTUBE_DOWNLOAD, false) ?: false,
        )
    }

    private companion object {
        const val EXTRA_FOLDER_PATH = "music_player_folder_path"
        const val EXTRA_DURATION_MS = "music_player_duration_ms"
        const val EXTRA_SIZE_BYTES = "music_player_size_bytes"
        const val EXTRA_DATE_ADDED_SEC = "music_player_date_added_sec"
        const val EXTRA_IS_YOUTUBE_DOWNLOAD = "music_player_is_youtube_download"
        val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "wav", "ogg", "opus", "aac", "wma")
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
    }
}
