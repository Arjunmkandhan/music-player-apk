package com.example.musicplayer.ui.dynamicplaylists

// Context: Compose interaction coverage for remote playlist screens.

import com.example.musicplayer.writeRemoteAudioFixture
import android.content.Context
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.download.BatchJobRepository
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.ui.playlists.PlaylistsScreen
import com.example.musicplayer.ui.playlists.PlaylistViewModel
import com.example.musicplayer.ui.playlists.PlaylistDetailScreen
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
                RemotePlaylistSection(
                    viewModel = viewModel,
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
    fun overviewSwitchesSectionsAndShowsLiveTrackCounts() {
        val (localId, remoteId) = runBlocking {
            val local = database.playlistDao().create(PlaylistEntity(name = "On this phone", createdAt = 1))
            val remote = database.dynamicPlaylistDao().insertPlaylist(
                DynamicPlaylistEntity(
                    provider = SourceProvider.SPOTIFY, remotePlaylistId = "remote-fixture",
                    canonicalUrl = "https://open.spotify.com/playlist/remote-fixture", displayName = "Imported mix",
                    directoryPath = context.cacheDir.absolutePath, orderedEnabled = true, dynamicSyncEnabled = false,
                    createdAt = 1, updatedAt = 1, lastSuccessfulSyncAt = null,
                ),
            )
            local to remote
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var controller: PlayerController
        lateinit var localViewModel: PlaylistViewModel
        instrumentation.runOnMainSync {
            controller = PlayerController(context)
            localViewModel = PlaylistViewModel(database.playlistDao(), controller)
        }
        try {
            var openedLocal: Long? = null
            var openedRemote: Long? = null
            composeRule.setContent {
                MusicPlayerTheme(dynamicColor = false) {
                    PlaylistsScreen(
                        localViewModel, viewModel,
                        onPlaylistClick = { openedLocal = it },
                        onRemotePlaylistClick = { openedRemote = it },
                        modifier = Modifier.widthIn(max = 400.dp),
                    )
                }
            }

            waitForLabel("On this phone")
            composeRule.onNodeWithText("0 songs").assertExists()
            composeRule.onNodeWithText("On this phone").performClick()
            composeRule.runOnIdle { assertEquals(localId, openedLocal) }

            composeRule.onNodeWithText("Remote").performClick()
            waitForLabel("Imported mix")
            composeRule.onNodeWithText("0 songs").assertExists()
            runBlocking {
                database.dynamicPlaylistDao().insertEntry(
                    DynamicPlaylistEntryEntity(
                        playlistId = remoteId, occurrenceKey = "remote-occurrence", providerTrackId = "track",
                        duplicateOrdinal = 0, sourcePosition = 0, customPosition = 0, title = "Remote song",
                        creator = null, durationMs = null, canonicalTrackUrl = null, matchSnapshotJson = null,
                        mediaId = null, state = DynamicPlaylistEntryState.ACTIVE, archivedAt = null,
                        lastSeenInRemoteAt = 1,
                    ),
                )
            }
            waitForLabel("1 song")
            composeRule.onNodeWithText("Imported mix").performClick()
            composeRule.runOnIdle { assertEquals(remoteId, openedRemote) }
        } finally {
            instrumentation.runOnMainSync { controller.close() }
        }
    }

    private fun waitForLabel(label: String) {
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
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

        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithText("Reorder tracks").assertExists()
        composeRule.onNodeWithContentDescription("Move Opening track up").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Move Opening track down").performClick()
        composeRule.onNodeWithContentDescription("Cancel reorder").performClick()
        assertEquals(ids, runBlocking { database.dynamicPlaylistDao().getActiveEntryIdsInCustomOrder(playlistId) })

        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithContentDescription("Move Repeated track down").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Move Repeated track up").performClick()
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitUntil(5_000) {
            runBlocking { database.dynamicPlaylistDao().getActiveEntryIdsInCustomOrder(playlistId) } ==
                listOf(ids[0], ids[2], ids[1])
        }
        assertEquals(ids, runBlocking { database.dynamicPlaylistDao().getActiveEntries(playlistId).map { it.entryId } })
        waitForTrackMetadata()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Reopen playlist").performClick()
        waitForTrackMetadata()
        composeRule.onNodeWithContentDescription("Playlist options").performClick()
        composeRule.onNodeWithText("Play downloaded tracks").performClick()
        composeRule.waitUntil(5_000) { playback.get()?.second == 0 }
        assertEquals(listOf(media[0], media[0], media[1]) to 0, playback.get())
    }

    @Test
    fun localCustomChipSavesMovesAndCancelKeepsTheStoredOrder() {
        val (playlistId, ids) = runBlocking {
            val id = database.playlistDao().create(PlaylistEntity(name = "Local mix", createdAt = 1))
            val tracks = listOf("Alpha", "Bravo", "Charlie").map { insertFixtureMedia(it) }
            database.playlistDao().addTracksAtEnd(id, tracks)
            id to tracks
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var controller: PlayerController
        lateinit var localViewModel: PlaylistViewModel
        instrumentation.runOnMainSync {
            controller = PlayerController(context)
            localViewModel = PlaylistViewModel(database.playlistDao(), controller)
        }
        try {
            composeRule.setContent {
                MusicPlayerTheme(dynamicColor = false) {
                    PlaylistDetailScreen(playlistId, localViewModel, onBack = {})
                }
            }
            waitForLabel("Custom")
            composeRule.onNodeWithText("Custom").performClick()
            composeRule.onNodeWithContentDescription("Move Alpha down").performClick()
            composeRule.onNodeWithContentDescription("Cancel reorder").performClick()
            assertEquals(ids, runBlocking { database.playlistDao().getTrackIds(playlistId) })

            composeRule.onNodeWithText("Custom").performClick()
            composeRule.onNodeWithContentDescription("Move Bravo up").performClick()
            composeRule.onNodeWithText("Save").performClick()
            composeRule.waitUntil(5_000) {
                runBlocking { database.playlistDao().getTrackIds(playlistId) } == listOf(ids[1], ids[0], ids[2])
            }
            waitForLabel("Custom")
        } finally {
            instrumentation.runOnMainSync { controller.close() }
        }
    }

    @Test
    fun localRemovalRequiresLongPressAndConfirmationAndPreservesMedia() {
        val (playlistId, ids) = runBlocking {
            val id = database.playlistDao().create(PlaylistEntity(name = "Removal mix", createdAt = 1))
            val tracks = listOf("Alpha", "Bravo").map { insertFixtureMedia(it) }
            database.playlistDao().addTracksAtEnd(id, tracks)
            id to tracks
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var controller: PlayerController
        lateinit var localViewModel: PlaylistViewModel
        instrumentation.runOnMainSync {
            controller = PlayerController(context)
            localViewModel = PlaylistViewModel(database.playlistDao(), controller)
        }
        try {
            composeRule.setContent {
                MusicPlayerTheme(dynamicColor = false) {
                    PlaylistDetailScreen(playlistId, localViewModel, onBack = {})
                }
            }
            waitForLabel("Alpha")
            composeRule.onNodeWithContentDescription("Remove from playlist").assertDoesNotExist()
            composeRule.onNodeWithText("Select").assertDoesNotExist()
            composeRule.onNodeWithText("Alpha").performTouchInput { longClick() }
            composeRule.onNodeWithText("Remove (1)").performClick()
            composeRule.onNodeWithText("Remove selected tracks?").assertExists()
            composeRule.onNodeWithText("Remove", substring = false).performClick()
            composeRule.waitUntil(5_000) {
                runBlocking { database.playlistDao().getTrackIds(playlistId) } == listOf(ids[1])
            }
            assertEquals(true, fixtureFiles.all { it.exists() })
        } finally {
            instrumentation.runOnMainSync { controller.close() }
        }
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
