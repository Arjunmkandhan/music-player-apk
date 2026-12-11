package com.example.musicplayer.player

// Context: Verifies video/audio mode changes on the real Media3 session and decoder.

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.MainActivity
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class VideoPlaybackSessionTest {
    @Test
    fun switchesBetweenVideoAndAudioInTheSameQueue() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val clip = File.createTempFile("video #1 at 100%25-", ".mp4", context.cacheDir)
        try {
            instrumentation.context.assets.open("video-session-fixture.mp4").use { input ->
                clip.outputStream().use { output -> input.copyTo(output) }
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                runBlocking {
                    val controller = withContext(Dispatchers.Main) { PlayerController(context) }
                    try {
                        val first = MediaItemModel(
                            id = 909001L,
                            filePath = clip.path,
                            folderPath = clip.parent.orEmpty(),
                            title = "Video session fixture",
                            artist = "",
                            album = "",
                            durationMs = 8000,
                            sizeBytes = clip.length(),
                            dateAddedSec = 0,
                            mediaType = MediaType.VIDEO,
                            isYouTubeDownload = false,
                        )
                        val next = first.copy(id = 909002L, title = "Second queue item")
                        val player = withTimeout(60_000) { controller.sessionPlayer.filterNotNull().first() }
                        withContext(Dispatchers.Main) {
                            controller.playQueue(listOf(first, next), shuffle = false)
                            player.pause()
                            withTimeout(60_000) {
                                while (player.playbackState != Player.STATE_READY ||
                                    player.playWhenReady || !player.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO) ||
                                    !player.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO)
                                ) delay(100)
                            }
                            player.seekTo(2_000)
                            withTimeout(30_000) {
                                while (player.currentPosition !in 1750..2250) delay(100)
                            }
                            val positionBeforeSettings = player.currentPosition
                            assertTrue(controller.showVideo.value)
                            assertTrue(controller.videoAction(VideoAction.SLEEP, first.id, Bundle().apply {
                                putInt("minutes", 15)
                            }))
                            val settings = requireNotNull(controller.readVideoSettings(first.id))
                            assertTrue(settings.sleepDeadline > android.os.SystemClock.uptimeMillis())
                            assertEquals(listOf(first.id, next.id), controller.activeQueue.value.map { it.id })
                            assertTrue(kotlin.math.abs(player.currentPosition - positionBeforeSettings) <= 250L)
                            assertTrue(controller.videoAction(VideoAction.SLEEP, first.id))
                            assertEquals(0L, controller.readVideoSettings(first.id)?.sleepDeadline)

                            assertTrue(controller.videoAction(VideoAction.AUDIO_ONLY, first.id, Bundle().apply {
                                putBoolean("enabled", true)
                            }))
                            val hidVideo = withTimeoutOrNull(60_000) { controller.showVideo.first { !it } }
                            assertTrue("Audio-only mode should hide the video surface", hidVideo == false)
                            assertTrue(controller.videoAction(VideoAction.AUDIO_ONLY, first.id))
                            val restoredVideo = withTimeoutOrNull(60_000) { controller.showVideo.first { it } }
                            assertTrue(
                                "Restoring video should show the video surface. Disabled tracks: " +
                                    player.trackSelectionParameters.disabledTrackTypes,
                                restoredVideo == true,
                            )
                            assertTrue(C.TRACK_TYPE_VIDEO !in player.trackSelectionParameters.disabledTrackTypes)

                            assertEquals(listOf(first.id, next.id), controller.activeQueue.value.map { it.id })
                            assertEquals(first.id, controller.currentMediaItem.value?.id)
                            assertTrue(kotlin.math.abs(player.currentPosition - positionBeforeSettings) <= 250L)
                            player.setPlaybackSpeed(1.5f)
                            player.seekToNextMediaItem()
                            val advanced = withTimeoutOrNull(60_000) {
                                while (player.currentMediaItem?.mediaId != next.id.toString() ||
                                    player.playbackParameters.speed != 1f
                                ) delay(100)
                                true
                            }
                            assertTrue(
                                "Next video and default speed expected. Item: ${player.currentMediaItem?.mediaId}, speed: ${player.playbackParameters.speed}",
                                advanced == true,
                            )
                            assertEquals(next.id, controller.currentMediaItem.value?.id)
                        }
                    } finally {
                        withContext(Dispatchers.Main) {
                            controller.sessionPlayer.value?.clearMediaItems()
                            controller.close()
                        }
                    }
                }
            }
        } finally {
            clip.delete()
        }
    }
}
