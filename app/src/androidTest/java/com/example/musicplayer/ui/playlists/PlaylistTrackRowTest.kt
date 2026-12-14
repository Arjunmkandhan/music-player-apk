package com.example.musicplayer.ui.playlists

// Context: Regression coverage for long-press-only playlist track actions.

import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistTrackRowTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tapPlaysAndLongPressSelectsWithoutInlineRemoval() {
        var plays = 0
        var selections = 0
        composeRule.setContent {
            MusicPlayerTheme {
                PlaylistTrackRow(
                    track = MediaItemModel(
                        id = 1L, filePath = "/missing.mp3", folderPath = "/",
                        title = "Test track", artist = "Artist", album = "",
                        durationMs = 1000L, sizeBytes = 1L, dateAddedSec = 0L,
                        mediaType = MediaType.AUDIO,
                    ),
                    isDragging = false,
                    translationY = 0f,
                    isSelected = false,
                    selectionMode = false,
                    onToggleSelection = {},
                    onLongPressSelection = { selections++ },
                    onPlay = { plays++ },
                    dragModifier = null,
                )
            }
        }
        composeRule.onNodeWithContentDescription("Remove from playlist").assertDoesNotExist()
        composeRule.onNodeWithText("Test track").performClick()
        composeRule.runOnIdle { assertEquals(1, plays); assertEquals(0, selections) }
        composeRule.onNodeWithText("Test track").performTouchInput { longClick() }
        composeRule.runOnIdle { assertEquals(1, plays); assertEquals(1, selections) }
    }
}
