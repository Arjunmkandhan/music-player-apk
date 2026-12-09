package com.example.musicplayer.ui.dynamicplaylists

// Context: Compose interaction coverage for remote playlist screens.

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.download.BatchJobRepository
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DynamicPlaylistsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: AppDatabase
    private lateinit var viewModel: DynamicPlaylistViewModel

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        viewModel = DynamicPlaylistViewModel(
            context = context,
            database = database,
            jobsRepository = BatchJobRepository(context, database),
            parsers = emptyList(),
        )
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun emptyStateShowsRemotePlaylistImportDialog() {
        composeRule.setContent {
            MusicPlayerTheme(dynamicColor = false) {
                DynamicPlaylistsScreen(
                    viewModel = viewModel,
                    onBack = {},
                    onPlaylistClick = {},
                )
            }
        }

        composeRule.onNodeWithText("No remote playlists yet").assertExists()
        composeRule.onNodeWithContentDescription("Import remote playlist").performClick()
        composeRule.onNodeWithText("Import a remote playlist").assertExists()
        composeRule.onNodeWithText("Preview playlist").assertExists()
    }
}
