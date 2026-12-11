package com.example.musicplayer.ui.video

// Context: Verifies settings navigation, availability and playhead preservation with a local video.

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.ui.playlists.PlaylistViewModel
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import java.io.File
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoSettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun option(label: String): SemanticsNodeInteraction {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(label))
        return compose.onNodeWithText(label)
    }

    @Test
    fun settingsStayReachableAndKeepTheCurrentQueueAndPosition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val file = File.createTempFile("settings-video", ".mp4", context.cacheDir)
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val item = MediaItemModel(
            id = 701L, filePath = file.path, folderPath = file.parent.orEmpty(), title = "Test clip",
            artist = "", album = "", durationMs = 8_000L, sizeBytes = file.length(), dateAddedSec = 0L,
            mediaType = MediaType.VIDEO, isYouTubeDownload = false,
        )
        var controllerToClose: PlayerController? = null
        lateinit var controller: PlayerController
        lateinit var playlists: PlaylistViewModel
        try {
            instrumentation.context.assets.open("video-session-fixture.mp4").use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            instrumentation.runOnMainSync {
                controller = PlayerController(context).also { controllerToClose = it }
                playlists = PlaylistViewModel(database.playlistDao(), controller)
            }
            compose.setContent {
                MusicPlayerTheme(dynamicColor = false) {
                    LocalVideoScreen(controller, playlists, onBack = {})
                }
            }
            val player = runBlocking { withTimeout(20_000) { controller.sessionPlayer.filterNotNull().first() } }
            compose.runOnIdle {
                val first = item.copy(sizeBytes = file.length())
                controller.playQueue(listOf(first, first.copy(id = 702L)), shuffle = false)
                player.pause()
            }
            compose.waitUntil(60_000) {
                controller.showVideo.value && compose.runOnUiThread {
                    player.playbackState == Player.STATE_READY && !player.playWhenReady
                }
            }
            compose.runOnUiThread { player.seekTo(2_000) }
            compose.waitUntil(30_000) {
                compose.runOnUiThread { player.currentPosition in 1750..2250 } &&
                    compose.onAllNodesWithContentDescription("Video settings").fetchSemanticsNodes().isNotEmpty()
            }
            val positionBeforeSettings = compose.runOnUiThread { player.currentPosition }

            compose.onNodeWithContentDescription("Video settings").performClick()
            option("Audio").performClick()
            option("Volume").assertExists()
            compose.onNodeWithText("Back").performClick()
            option("Subtitles").performClick()
            option("Subtitle timing").assertIsNotEnabled()
            compose.onNodeWithText("Back").performClick()
            option("Display").performClick()
            option("Screen fit").performClick()
            option("Fit").assertIsSelected()
            option("Crop to fill").performClick()
            compose.onNodeWithText("Back").performClick()
            option("Playback").performClick()
            option("Playback speed").performClick()
            option("1.5×").performClick()

            compose.runOnIdle {
                assertEquals(listOf(701L, 702L), controller.activeQueue.value.map { it.id })
                assertEquals(701L, controller.currentMediaItem.value?.id)
                assertTrue(kotlin.math.abs(player.currentPosition - positionBeforeSettings) <= 250L)
                assertEquals(1.5f, player.playbackParameters.speed)
            }
        } finally {
            controllerToClose?.let { opened ->
                instrumentation.runOnMainSync {
                    opened.sessionPlayer.value?.clearMediaItems()
                    opened.close()
                }
            }
            database.close()
            file.delete()
        }
    }
}
