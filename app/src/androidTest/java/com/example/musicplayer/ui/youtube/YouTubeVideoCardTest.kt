package com.example.musicplayer.ui.youtube

// Context: Verifies public video actions and opt-in account access without sending credentials.

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.musicplayer.data.youtube.YouTubeVideoItem
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class YouTubeVideoCardTest {
    @get:Rule val compose = createComposeRule()

    @Test fun signedOutAccountShowsBothChoicesWithoutStartingConsent() {
        val scope = MainScope()
        try {
            val account = YouTubeAccount(scope)
            compose.setContent {
                MusicPlayerTheme(dynamicColor = false) {
                    YouTubeAccountMenu(account)
                }
            }
            compose.onNodeWithText("Sign in").performClick()
            compose.onNodeWithText("Sign in with Google").assertExists()
            compose.onNodeWithText("Open account on YouTube").assertExists()
            compose.runOnIdle { assertEquals(AccountState(), account.state.value) }
        } finally {
            scope.cancel()
        }
    }

    @Test fun feed() = verifyCard(false)
    @Test fun upNext() = verifyCard(true)

    private fun verifyCard(compact: Boolean) {
        val video = YouTubeVideoItem("test", "url", "Example", "Creator", 15L, 10L, "")
        var watches = 0
        var downloads = 0
        compose.setContent {
            MusicPlayerTheme(dynamicColor = false) {
                YouTubeVideoCard(video, { watches++ }, { downloads++ }, compact)
            }
        }
        compose.onNodeWithContentDescription("Download formats for Example").performClick()
        compose.runOnIdle {
            assertEquals(1, downloads)
            assertEquals(0, watches)
        }
        compose.onNodeWithText("Example").performClick()
        compose.runOnIdle {
            assertEquals(1, watches)
            assertEquals(1, downloads)
        }
    }
}
