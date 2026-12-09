package com.example.musicplayer.ui.more

// Context: Compose coverage of secondary navigation actions.

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MoreScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun addSongFromLinkEntryInvokesNavigationCallback() {
        var clicked = false
        composeRule.setContent {
            MusicPlayerTheme(dynamicColor = false) {
                MoreScreen(
                    onSettingsClick = {},
                    onAboutClick = {},
                    onAddSongClick = { clicked = true },
                    onYouTubeClick = {},
                    onDownloadsClick = {},
                    onRemoteDownloadsClick = {},
                    onHistoryClick = {},
                )
            }
        }

        composeRule.onNodeWithText("Add song from link").assertExists().performClick()
        composeRule.runOnIdle { assertTrue(clicked) }
    }
}
