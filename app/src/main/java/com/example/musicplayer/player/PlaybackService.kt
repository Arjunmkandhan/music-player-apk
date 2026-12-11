package com.example.musicplayer.player

// Context: Media3 background session and player lifecycle.

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

internal const val PLAY_VIDEO_AS_AUDIO = "com.example.musicplayer.PLAY_VIDEO_AS_AUDIO"

/**
 * Owns one ExoPlayer and publishes it as a MediaSession for notification, lock-screen, headset,
 * Bluetooth, and system media controls. Media3 promotes the service while playback is active.
 */
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var videoFeatures: VideoPlaybackFeatures? = null

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        val features = VideoPlaybackFeatures(applicationContext, player)
        videoFeatures = features
        mediaSession = MediaSession.Builder(this, player).setCallback(features).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        videoFeatures?.close()
        videoFeatures = null
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
