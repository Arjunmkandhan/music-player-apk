package com.example.musicplayer.ui.dynamicplaylists

// Context: Compose interaction coverage for remote playlist screens.

import com.example.musicplayer.writeRemoteAudioFixture
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.download.BatchJobRepository
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
    private val fixtureFiles = mutableListOf<File>()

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
        fixtureFiles.forEach { it.delete() }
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

    @Test
    fun tracksOpenFirstAndPlaybackUsesTheSavedOccurrenceOrder() {
        val fixture = runBlocking {
            val playlistId = database.dynamicPlaylistDao().insertPlaylist(
                DynamicPlaylistEntity(
                    provider = SourceProvider.YOUTUBE,
                    remotePlaylistId = "PL-detail-fixture",
                    canonicalUrl = "https://www.youtube.com/playlist?list=PL-detail-fixture",
                    displayName = "Road trip",
                    directoryPath = context.cacheDir.absolutePath,
                    orderedEnabled = true,
                    dynamicSyncEnabled = false,
                    createdAt = 1L,
                    updatedAt = 1L,
                    lastSuccessfulSyncAt = null,
                ),
            )
            val firstMedia = insertFixtureMedia("First")
            val secondMedia = insertFixtureMedia("Second")
            val ids = listOf("Opening track", "Middle track", "Repeated track").mapIndexed { position, name ->
                database.dynamicPlaylistDao().insertEntry(
                    DynamicPlaylistEntryEntity(
                        playlistId = playlistId, occurrenceKey = "occurrence-$position", providerTrackId = null,
                        duplicateOrdinal = if (position == 2) 1 else 0, sourcePosition = position, customPosition = position,
                        title = name, creator = "Artist", durationMs = 62_000L, canonicalTrackUrl = null,
                        matchSnapshotJson = null, mediaId = if (position == 1) secondMedia else firstMedia,
                        state = DynamicPlaylistEntryState.ACTIVE, archivedAt = null, lastSeenInRemoteAt = 1L,
                    ),
                )
            }
            Triple(playlistId, ids, listOf(firstMedia, secondMedia))
        }
        val (playlistId, ids, media) = fixture
        val showingDetail = mutableStateOf(true)
        val playback = AtomicReference<Pair<List<Long>, Int>?>(null)
        composeRule.setContent {
            MusicPlayerTheme(dynamicColor = false) {
                if (showingDetail.value) {
                    DynamicPlaylistDetailScreen(
                        playlistId, viewModel, onBack = { showingDetail.value = false },
                        onPlayTracks = { tracks, index -> playback.set(tracks.map { it.id } to index) },
                    )
                } else TextButton(onClick = { showingDetail.value = true }) { Text("Reopen playlist") }
            }
        }

        waitForTrackMetadata()
        composeRule.onNodeWithText("Download status").assertDoesNotExist()
        composeRule.onNodeWithText("Repeated track").performClick()
        composeRule.waitUntil(5_000) { playback.get() != null }
        assertEquals(listOf(media[0], media[1], media[0]) to 2, playback.get())

        composeRule.onNodeWithContentDescription("Playlist options").performClick()
        composeRule.onNodeWithText("Sync now").assertIsNotEnabled()
        composeRule.onNodeWithText("Download missing tracks").assertExists()
        composeRule.onNodeWithText("Retry downloads").assertExists()
        composeRule.onNodeWithText("Playlist settings").assertExists()
        composeRule.onNodeWithText("Archive & storage").assertExists()
        composeRule.onNodeWithText("Download status").performClick()
        composeRule.onNodeWithText("No download jobs yet.").assertExists()
        composeRule.onNodeWithText("Close").performClick()

        composeRule.onNodeWithContentDescription("Playlist options").performClick()
        composeRule.onNodeWithText("Reorder tracks").performClick()
        composeRule.onNodeWithContentDescription("Move Repeated track up").performClick()
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitUntil(5_000) {
            runBlocking { database.dynamicPlaylistDao().getActiveEntryIdsInCustomOrder(playlistId) } ==
                listOf(ids[0], ids[2], ids[1])
        }
        waitForTrackMetadata()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Reopen playlist").performClick()
        waitForTrackMetadata()
        composeRule.onNodeWithContentDescription("Playlist options").performClick()
        composeRule.onNodeWithText("Play downloaded tracks").performClick()
        composeRule.waitUntil(5_000) { playback.get()?.second == 0 }
        assertEquals(listOf(media[0], media[0], media[1]) to 0, playback.get())
    }

    private fun waitForTrackMetadata() {
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("1:02").fetchSemanticsNodes().size == 3 }
    }

    private suspend fun insertFixtureMedia(title: String): Long {
        val file = File.createTempFile("remote-detail-", ".m4a", context.cacheDir)
        fixtureFiles += file
        file.writeRemoteAudioFixture()
        return database.mediaDao().upsert(
            MediaItemEntity(
                filePath = file.absolutePath, folderPath = context.cacheDir.absolutePath,
                title = title, artist = "Artist", album = "Album", durationMs = 62_000,
                sizeBytes = file.length(), dateAddedSec = 1, mediaType = MediaType.AUDIO,
            ),
        )
    }
}
