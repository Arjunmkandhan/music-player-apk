package com.example.musicplayer

// Context: Compose root: dependency wiring, permissions, navigation and controller lifecycle.

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.MediaLibraryRepository
import com.example.musicplayer.data.youtube.YouTubeRepository
import com.example.musicplayer.data.source.SpotifyTrackMetadataRepository
import com.example.musicplayer.download.DownloadRepository
import com.example.musicplayer.download.BatchJobRepository
import com.example.musicplayer.ui.dynamicplaylists.DynamicPlaylistViewModel
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.player.PlaybackControllerOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.musicplayer.data.local.LocalFolderSyncRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.example.musicplayer.data.local.entity.toModel
import com.example.musicplayer.ui.components.PermissionGate
import com.example.musicplayer.ui.navigation.AppNavGraph
import com.example.musicplayer.ui.browse.BrowseViewModel
import com.example.musicplayer.ui.playlists.PlaylistViewModel
import com.example.musicplayer.ui.songs.SongsViewModel
import com.example.musicplayer.ui.videos.VideosViewModel
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import com.example.musicplayer.ui.settings.AppSettingsRepository
import com.example.musicplayer.ui.settings.AppThemeMode
import com.example.musicplayer.ui.youtube.YouTubeViewModel
import com.example.musicplayer.ui.linkimport.LinkImportViewModel
import com.example.musicplayer.ui.history.HistoryViewModel

/**
 * Single-Activity Jetpack Compose host wiring Room repositories, Media3 [PlayerController],
 * WorkManager downloads, storage permissions, and [AppNavGraph].
 */
class MainActivity : ComponentActivity() {
    private lateinit var playerController: PlayerController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContext = applicationContext
        val database = AppDatabase.getInstance(appContext)
        val mediaRepository = MediaLibraryRepository.create(appContext)
        val localFolderSync = LocalFolderSyncRepository(appContext, database)
        val youTubeRepository = YouTubeRepository()
        val spotifyTrackMetadataRepository = SpotifyTrackMetadataRepository()
        val downloadRepository = DownloadRepository.create(appContext)
        playerController = ViewModelProvider(this)[PlaybackControllerOwner::class.java].controller
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                localFolderSync.watch { playlistId ->
                    val tracks = database.playlistDao().observeTracks(playlistId).first().map { it.toModel() }
                    playerController.reconcilePlaylistQueue(playlistId, tracks)
                }
            }
        }
        val settingsRepository = AppSettingsRepository(appContext)

        setContent {
            val themeMode by settingsRepository.themeMode.collectAsStateWithLifecycle()
            val defaultShuffle by settingsRepository.defaultShuffle.collectAsStateWithLifecycle()
            val defaultRepeatMode by settingsRepository.defaultRepeatMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }

            LaunchedEffect(defaultShuffle, defaultRepeatMode) {
                playerController.setPlaybackDefaults(
                    shuffleEnabled = defaultShuffle,
                    repeatMode = defaultRepeatMode.media3Mode,
                )
            }

            MusicPlayerTheme(darkTheme = darkTheme, dynamicColor = false) {
                val notificationLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { /* Notification permission is optional; media and downloads degrade gracefully. */ }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                val historyViewModel: HistoryViewModel = viewModel(
                    factory = HistoryViewModel.factory(database.playbackHistoryDao()),
                )

                LaunchedEffect(playerController, historyViewModel) {
                    playerController.playbackStarted.collect { item ->
                        withContext(Dispatchers.IO) {
                            historyViewModel.recordPlayback(item)
                        }
                    }
                }

                val songsViewModel: SongsViewModel = viewModel(
                    factory = SongsViewModel.factory(
                        mediaRepository = mediaRepository,
                        playlistDao = database.playlistDao(),
                        playerController = playerController,
                    ),
                )
                val videosViewModel: VideosViewModel = viewModel(
                    factory = VideosViewModel.factory(
                        context = applicationContext,
                        mediaRepository = mediaRepository,
                        playlistDao = database.playlistDao(),
                        playerController = playerController,
                    ),
                )
                val playlistViewModel: PlaylistViewModel = viewModel(
                    factory = PlaylistViewModel.factory(
                        playlistDao = database.playlistDao(),
                        playerController = playerController,
                    ),
                )
                val batchJobRepository = remember { BatchJobRepository(appContext, database) }
                val dynamicPlaylistViewModel: DynamicPlaylistViewModel = viewModel(
                    factory = DynamicPlaylistViewModel.factory(appContext, database, batchJobRepository),
                )
                val linkImportViewModel: LinkImportViewModel = viewModel(
                    factory = LinkImportViewModel.factory(
                        youTubeRepository = youTubeRepository,
                        downloadRepository = downloadRepository,
                        spotifyMetadataRepository = spotifyTrackMetadataRepository,
                    ),
                )
                val youTubeViewModel: YouTubeViewModel = viewModel(
                    factory = YouTubeViewModel.factory(
                        youTubeRepository = youTubeRepository,
                        downloadRepository = downloadRepository,
                        mediaLibraryRepository = mediaRepository,
                        playerController = playerController,
                    ),
                )

                PermissionGate(
                    onPermissionGranted = {
                        if (settingsRepository.scanOnStartup.value) songsViewModel.startupScanLibrary()
                    },
                ) {
                    AppNavGraph(
                        songsViewModel = songsViewModel,
                        browseViewModel = {
                            viewModel(
                                viewModelStoreOwner = this@MainActivity,
                                factory = BrowseViewModel.factory(appContext, database, mediaRepository, playerController),
                            )
                        },
                        videosViewModel = videosViewModel,
                        playlistViewModel = playlistViewModel,
                        youTubeViewModel = youTubeViewModel,
                        linkImportViewModel = linkImportViewModel,
                        dynamicPlaylistViewModel = dynamicPlaylistViewModel,
                        historyViewModel = historyViewModel,
                        playerController = playerController,
                        settingsRepository = settingsRepository,
                    )
                }
            }
        }
    }

}
