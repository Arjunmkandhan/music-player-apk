package com.example.musicplayer.player

// Context: Owns video-specific session commands, timed playback and audio effects.

import android.content.Context
import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Process
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal val VIDEO_ACTION = SessionCommand("com.example.musicplayer.VIDEO_ACTION", Bundle.EMPTY)
internal const val EXTRA_MEDIA_TYPE = "music_player_media_type"

internal enum class VideoAction { AUDIO_ONLY, SUBTITLE, LOOP, SLEEP, EQUALIZER, BOOST, READ_SETTINGS }

internal data class VideoSessionSettings(
    val loopStart: Long?,
    val loopEnd: Long?,
    val sleepDeadline: Long,
    val equalizerPreset: Int,
    val boostGain: Int,
    val audioEffectsReady: Boolean,
) {
    fun toBundle() = Bundle().apply {
        putLong("loopStart", loopStart ?: -1)
        putLong("loopEnd", loopEnd ?: -1)
        putLong("sleepDeadline", sleepDeadline)
        putInt("equalizerPreset", equalizerPreset)
        putInt("boostGain", boostGain)
        putBoolean("audioEffectsReady", audioEffectsReady)
    }

    companion object {
        fun fromBundle(bundle: Bundle) = VideoSessionSettings(
            loopStart = bundle.getLong("loopStart", -1).takeIf { it >= 0 },
            loopEnd = bundle.getLong("loopEnd", -1).takeIf { it >= 0 },
            sleepDeadline = bundle.getLong("sleepDeadline"),
            equalizerPreset = bundle.getInt("equalizerPreset"),
            boostGain = bundle.getInt("boostGain"),
            audioEffectsReady = bundle.getBoolean("audioEffectsReady"),
        )
    }
}

@OptIn(UnstableApi::class)
internal class VideoPlaybackFeatures(context: Context, private val player: ExoPlayer) :
    MediaSession.Callback, Player.Listener, AutoCloseable {
    private val state = VideoPlaybackStore(context)
    private val handler = Handler(player.applicationLooper)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var videoId: String? = null
    private var videoIndex = C.INDEX_UNSET
    private var loop: PlayerMessage? = null
    private var loopRange: LongRange? = null
    private var equalizer: Equalizer? = null
    private var boost: LoudnessEnhancer? = null
    private var equalizerPreset = 0
    private var boostGain = 0
    private var sleepDeadline = 0L
    private val sleep = Runnable {
        sleepDeadline = 0L
        player.pause()
    }
    private val savePosition = object : Runnable {
        override fun run() {
            rememberPosition()
            if (player.isPlaying && videoId != null) handler.postDelayed(this, 5000)
        }
    }

    init {
        player.addListener(this)
    }

    override fun onConnectAsync(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.ConnectionResult> {
        val result = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
        if (controller.uid == Process.myUid()) {
            result.setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(VIDEO_ACTION).build(),
            )
        }
        return Futures.immediateFuture(result.build())
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        val item = player.currentMediaItem
        val action = VideoAction.entries.firstOrNull { it.name == args.getString("action") }
        if (controller.uid != Process.myUid() || customCommand != VIDEO_ACTION || item == null ||
            item.mediaId != videoId || item.mediaId != args.getString("mediaId") || action == null
        ) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))

        if (action == VideoAction.READ_SETTINGS) {
            val settings = VideoSessionSettings(
                loopStart = loopRange?.first,
                loopEnd = loopRange?.last,
                sleepDeadline = sleepDeadline,
                equalizerPreset = equalizerPreset.takeIf { equalizer != null } ?: 0,
                boostGain = boostGain.takeIf { boost != null } ?: 0,
                audioEffectsReady = player.audioSessionId > 0,
            )
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, settings.toBundle()))
        }

        val applied = runCatching {
            when (action) {
                VideoAction.READ_SETTINGS -> false
                VideoAction.AUDIO_ONLY -> {
                    val audioOnly = args.getBoolean("enabled")
                    if (audioOnly && !player.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)) {
                        return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                    }
                    if (audioOnly && C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
                    }
                    val extras = Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY).apply {
                        putBoolean(PLAY_VIDEO_AS_AUDIO, audioOnly)
                    }
                    player.replaceMediaItem(player.currentMediaItemIndex,
                        item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build())
                    applyVideoTrack(audioOnly)
                    true
                }
                VideoAction.SUBTITLE -> setSubtitle(item, args.getString("uri"), args.getString("mimeType"))
                VideoAction.LOOP -> setLoop(item.mediaId, args.getLong("start", -1), args.getLong("end", -1))
                VideoAction.SLEEP -> {
                    handler.removeCallbacks(sleep)
                    val minutes = args.getInt("minutes").coerceIn(0, 120)
                    sleepDeadline = if (minutes > 0) SystemClock.uptimeMillis() + minutes * 60_000L else 0L
                    if (sleepDeadline > 0) handler.postAtTime(sleep, sleepDeadline)
                    true
                }
                VideoAction.EQUALIZER -> {
                    equalizerPreset = args.getInt("preset").coerceIn(0, 2)
                    setEqualizer(equalizerPreset).also { if (!it) equalizerPreset = 0 }
                }
                VideoAction.BOOST -> {
                    boostGain = args.getInt("gain").coerceIn(0, 600)
                    setBoost(boostGain).also { if (!it) boostGain = 0 }
                }
            }
        }.getOrDefault(false)
        if (!applied) when (action) {
            VideoAction.EQUALIZER -> { equalizerPreset = 0; releaseEqualizer() }
            VideoAction.BOOST -> { boostGain = 0; releaseBoost() }
            else -> Unit
        }
        return Futures.immediateFuture(SessionResult(if (applied) SessionResult.RESULT_SUCCESS else SessionError.ERROR_NOT_SUPPORTED))
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val nextVideo = mediaItem?.takeIf { it.mediaMetadata.extras?.getString(EXTRA_MEDIA_TYPE) == "VIDEO" }?.mediaId
        if (videoId != null && (videoId != nextVideo || videoIndex != player.currentMediaItemIndex)) {
            clearLoop()
            releaseEffects()
            player.setPlaybackSpeed(1f)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
        }
        videoId = nextVideo
        videoIndex = player.currentMediaItemIndex
        applyVideoTrack(mediaItem?.mediaMetadata?.extras?.getBoolean(PLAY_VIDEO_AS_AUDIO) == true)
        handler.removeCallbacks(savePosition)
        if (player.isPlaying && videoId != null) handler.postDelayed(savePosition, 5000)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(savePosition)
        if (videoId != null) {
            if (isPlaying) handler.postDelayed(savePosition, 5000) else rememberPosition()
        }
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        if (videoId == null) return
        if (equalizerPreset != 0 && !runCatching { setEqualizer(equalizerPreset) }.getOrDefault(false)) {
            releaseEqualizer()
        }
        if (boostGain != 0 && !runCatching { setBoost(boostGain) }.getOrDefault(false)) {
            releaseBoost()
        }
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        val item = oldPosition.mediaItem ?: return
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION &&
            item.mediaMetadata.extras?.getString(EXTRA_MEDIA_TYPE) == "VIDEO"
        ) scope.launch { state.clearPosition(item.mediaId) }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) rememberPosition()
    }

    private fun rememberPosition() {
        val id = videoId ?: return
        val position = player.currentPosition
        val duration = player.duration
        if (player.currentMediaItem?.mediaId == id && duration > 0 && position >= 1_000) {
            scope.launch { state.savePosition(id, position, duration) }
        }
    }

    private fun applyVideoTrack(audioOnly: Boolean) {
        val parameters = player.trackSelectionParameters
        if ((C.TRACK_TYPE_VIDEO in parameters.disabledTrackTypes) != audioOnly) {
            player.trackSelectionParameters = parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly).build()
        }
    }

    private fun setSubtitle(item: MediaItem, uriString: String?, mimeType: String?): Boolean {
        val uri = uriString?.let(Uri::parse) ?: return false
        if (uri.scheme !in setOf("content", "file") || mimeType == null) return false
        val configuration = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mimeType).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        player.replaceMediaItem(index, item.buildUpon().setSubtitleConfigurations(listOf(configuration)).build())
        if (kotlin.math.abs(player.currentPosition - position) > 250L) player.seekTo(index, position)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        return true
    }

    private fun setLoop(id: String, start: Long, end: Long): Boolean {
        if (start < 0 && end < 0) {
            clearLoop()
            return true
        }
        val range = videoLoopRange(start, end, player.duration) ?: return false
        clearLoop()
        val index = player.currentMediaItemIndex
        loop = player.createMessage { _, _ ->
            if (player.currentMediaItem?.mediaId == id && player.currentMediaItemIndex == index) player.seekTo(range.first)
        }.setLooper(player.applicationLooper).setPosition(index, range.last).setDeleteAfterDelivery(false).send()
        loopRange = range
        player.seekTo(range.first)
        return true
    }

    private fun clearLoop() {
        loop?.cancel()
        loop = null
        loopRange = null
    }

    private fun setEqualizer(preset: Int): Boolean {
        releaseEqualizer()
        if (preset == 0) return true
        val sessionId = player.audioSessionId
        if (sessionId <= 0) return false
        val effect = Equalizer(0, sessionId).also { equalizer = it }
        val limits = effect.bandLevelRange
        for (band in 0 until effect.numberOfBands) {
            val hz = effect.getCenterFreq(band.toShort()) / 1000
            val gain = when {
                preset == 1 && hz <= 250 -> 450
                preset == 2 && hz in 500..4000 -> 300
                else -> 0
            }
            effect.setBandLevel(band.toShort(), gain.coerceIn(limits[0].toInt(), limits[1].toInt()).toShort())
        }
        return effect.setEnabled(true) == AudioEffect.SUCCESS
    }

    private fun setBoost(gain: Int): Boolean {
        releaseBoost()
        if (gain == 0) return true
        val sessionId = player.audioSessionId
        if (sessionId <= 0) return false
        val effect = LoudnessEnhancer(sessionId).also { boost = it }
        effect.setTargetGain(gain.coerceIn(0, 600))
        return effect.setEnabled(true) == AudioEffect.SUCCESS
    }

    private fun releaseEqualizer() {
        runCatching { equalizer?.release() }
        equalizer = null
    }

    private fun releaseBoost() {
        runCatching { boost?.release() }
        boost = null
    }

    private fun releaseEffects() {
        releaseEqualizer()
        releaseBoost()
        equalizerPreset = 0
        boostGain = 0
    }

    override fun close() {
        handler.removeCallbacksAndMessages(null)
        clearLoop()
        releaseEffects()
        player.removeListener(this)
        scope.cancel()
    }
}
