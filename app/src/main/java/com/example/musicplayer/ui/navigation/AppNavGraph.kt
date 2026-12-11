package com.example.musicplayer.ui.navigation

// Context: Navigation routes and shared player surface wiring.

import com.example.musicplayer.ui.about.AboutScreen
import com.example.musicplayer.ui.settings.AppSettingsRepository
import com.example.musicplayer.ui.settings.SettingsScreen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.ui.components.FullPlayerSheet
import com.example.musicplayer.ui.components.MiniPlayerBar
import com.example.musicplayer.ui.browse.BrowseScreen
import com.example.musicplayer.ui.browse.BrowseViewModel
import com.example.musicplayer.ui.video.LocalVideoScreen
import com.example.musicplayer.ui.more.MoreScreen
import com.example.musicplayer.ui.history.HistoryScreen
import com.example.musicplayer.ui.history.HistoryViewModel
import com.example.musicplayer.ui.linkimport.LinkImportScreen
import com.example.musicplayer.ui.linkimport.LinkImportViewModel
import com.example.musicplayer.ui.dynamicplaylists.DynamicPlaylistViewModel
import com.example.musicplayer.ui.dynamicplaylists.DynamicPlaylistsScreen
import com.example.musicplayer.ui.dynamicplaylists.DynamicPlaylistDetailScreen
import com.example.musicplayer.ui.playlists.PlaylistDetailScreen
import com.example.musicplayer.ui.playlists.PlaylistViewModel
import com.example.musicplayer.ui.playlists.PlaylistsScreen
import com.example.musicplayer.ui.songs.SongsScreen
import com.example.musicplayer.ui.songs.SongsViewModel
import com.example.musicplayer.ui.youtube.YouTubeScreen
import com.example.musicplayer.ui.youtube.YouTubeViewModel
import com.example.musicplayer.ui.youtube.YouTubeDownloadsScreen
import com.example.musicplayer.ui.dynamicplaylists.RemotePlaylistDownloadsScreen
import com.example.musicplayer.ui.videos.VideosScreen
import com.example.musicplayer.ui.videos.VideosViewModel

private enum class TopTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    SONGS("songs", "Songs", Icons.Rounded.MusicNote),
    PLAYLISTS("playlists", "Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    BROWSE("browse", "Browse", Icons.Rounded.FolderOpen),
    VIDEOS("videos", "Videos", Icons.Rounded.VideoLibrary),
    MORE("more", "More", Icons.Rounded.MoreHoriz),
}

private const val ROUTE_PLAYLIST_DETAIL = "playlist_detail/{playlistId}"
private const val ROUTE_SETTINGS = "more/settings"
private const val ROUTE_HISTORY = "more/history"
private const val ROUTE_ABOUT = "more/about"
private const val ROUTE_LINK_IMPORT = "more/add-song"
private const val ROUTE_YOUTUBE = "more/youtube"
private const val ROUTE_DOWNLOADS = "more/downloads"
private const val ROUTE_REMOTE_DOWNLOADS = "more/remote-downloads"
private const val ROUTE_REMOTE_PLAYLISTS = "playlists/remote"
private const val ROUTE_LOCAL_VIDEO = "browse/video"
private const val ROUTE_REMOTE_PLAYLIST_DETAIL = "playlists/remote/{playlistId}"

/**
 * Root navigation host for Songs, Playlists, Browse, Videos, and More.
 * The persistent mini-player and full player remain outside destination content.
 */
@Composable
internal fun AppNavGraph(
    songsViewModel: SongsViewModel,
    browseViewModel: @Composable () -> BrowseViewModel,
    videosViewModel: VideosViewModel,
    playlistViewModel: PlaylistViewModel,
    youTubeViewModel: YouTubeViewModel,
    linkImportViewModel: LinkImportViewModel,
    dynamicPlaylistViewModel: DynamicPlaylistViewModel,
    historyViewModel: HistoryViewModel,
    playerController: PlayerController,
    settingsRepository: AppSettingsRepository,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val showVideo by playerController.showVideo.collectAsState()
    var showFullPlayer by remember { mutableStateOf(false) }
    val openLocalVideo: () -> Unit = {
        navController.navigate(ROUTE_LOCAL_VIDEO) { launchSingleTop = true }
    }

    val playbackMessages = remember { SnackbarHostState() }
    LaunchedEffect(playerController) {
        playerController.playbackErrors.collectLatest { playbackMessages.showSnackbar(it) }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(playbackMessages) },
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (currentDestination?.route != ROUTE_LOCAL_VIDEO) Column {
                MiniPlayerBar(
                    playerController = playerController,
                    onExpand = {
                        if (showVideo) openLocalVideo()
                        else showFullPlayer = true
                    },
                )
                NavigationBar(
                    containerColor = com.example.musicplayer.ui.theme.SpotifyBlack,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 0.dp,
                ) {
                    TopTab.entries.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { destination ->
                            destination.route == tab.route ||
                                (tab == TopTab.PLAYLISTS && destination.route in setOf(ROUTE_PLAYLIST_DETAIL, ROUTE_REMOTE_PLAYLISTS, ROUTE_REMOTE_PLAYLIST_DETAIL)) ||
                                (tab == TopTab.MORE && destination.route in setOf(ROUTE_SETTINGS, ROUTE_ABOUT, ROUTE_LINK_IMPORT, ROUTE_YOUTUBE, ROUTE_DOWNLOADS, ROUTE_REMOTE_DOWNLOADS, ROUTE_HISTORY))
                        } == true

                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                val alreadyOnDestination = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                                if (alreadyOnDestination) {
                                    when (tab) {
                                        TopTab.SONGS -> songsViewModel.requestScrollToTop()
                                        TopTab.VIDEOS -> videosViewModel.requestScrollToTop()
                                        else -> Unit
                                    }
                                }
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopTab.SONGS.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(TopTab.SONGS.route) {
                SongsScreen(
                    viewModel = songsViewModel,
                    playerController = playerController,
                )
            }

            composable(TopTab.VIDEOS.route) {
                VideosScreen(viewModel = videosViewModel, playerController = playerController, onVideo = openLocalVideo)
            }

            composable(TopTab.BROWSE.route) {
                BrowseScreen(
                    viewModel = browseViewModel(),
                    songs = songsViewModel,
                    onVideo = openLocalVideo,
                )
            }
            composable(ROUTE_LOCAL_VIDEO) {
                LocalVideoScreen(playerController, playlistViewModel, onBack = {
                    if (navController.currentDestination?.route == ROUTE_LOCAL_VIDEO) navController.popBackStack()
                })
            }

            composable(TopTab.PLAYLISTS.route) {
                PlaylistsScreen(
                    viewModel = playlistViewModel,
                    onPlaylistClick = { playlistId ->
                        navController.navigate("playlist_detail/$playlistId")
                    },
                    onRemotePlaylistsClick = { navController.navigate(ROUTE_REMOTE_PLAYLISTS) },
                )
            }

            composable(ROUTE_REMOTE_PLAYLISTS) {
                DynamicPlaylistsScreen(
                    viewModel = dynamicPlaylistViewModel,
                    onBack = { navController.popBackStack() },
                    onPlaylistClick = { playlistId -> navController.navigate("playlists/remote/$playlistId") },
                )
            }

            composable(
                route = ROUTE_REMOTE_PLAYLIST_DETAIL,
                arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
            ) { entry ->
                val playlistId = entry.arguments?.getLong("playlistId") ?: return@composable
                DynamicPlaylistDetailScreen(
                    playlistId = playlistId,
                    viewModel = dynamicPlaylistViewModel,
                    onBack = { navController.popBackStack() },
                    onPlayTracks = { tracks, startIndex ->
                        playerController.playQueue(tracks, startIndex, shuffle = false)
                        if (tracks.getOrNull(startIndex)?.mediaType == MediaType.VIDEO) openLocalVideo()
                    },
                )
            }

            composable(
                route = ROUTE_PLAYLIST_DETAIL,
                arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
            ) { entry ->
                val playlistId = entry.arguments?.getLong("playlistId") ?: return@composable
                PlaylistDetailScreen(
                    playlistId = playlistId,
                    viewModel = playlistViewModel,
                    onBack = { navController.popBackStack() },
                    onVideo = openLocalVideo,
                )
            }

            composable(ROUTE_YOUTUBE) {
                YouTubeScreen(viewModel = youTubeViewModel, onBack = { navController.popBackStack() })
            }
            composable(ROUTE_DOWNLOADS) {
                YouTubeDownloadsScreen(viewModel = youTubeViewModel, onBack = { navController.popBackStack() })
            }
            composable(ROUTE_REMOTE_DOWNLOADS) {
                RemotePlaylistDownloadsScreen(
                    viewModel = dynamicPlaylistViewModel,
                    onBack = { navController.popBackStack() },
                    onPlaylistClick = { playlistId -> navController.navigate("playlists/remote/$playlistId") },
                )
            }

            composable(TopTab.MORE.route) {
                MoreScreen(
                    onSettingsClick = { navController.navigate(ROUTE_SETTINGS) },
                    onAboutClick = { navController.navigate(ROUTE_ABOUT) },
                    onAddSongClick = { navController.navigate(ROUTE_LINK_IMPORT) },
                    onYouTubeClick = { navController.navigate(ROUTE_YOUTUBE) },
                    onDownloadsClick = { navController.navigate(ROUTE_DOWNLOADS) },
                    onRemoteDownloadsClick = { navController.navigate(ROUTE_REMOTE_DOWNLOADS) },
                    onHistoryClick = { navController.navigate(ROUTE_HISTORY) },
                )
            }

            composable(ROUTE_HISTORY) {
                HistoryScreen(viewModel = historyViewModel, onBack = { navController.popBackStack() })
            }

            composable(ROUTE_SETTINGS) {
                SettingsScreen(
                    settingsRepository = settingsRepository,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(ROUTE_ABOUT) {
                AboutScreen(onBack = { navController.popBackStack() })
            }

            composable(ROUTE_LINK_IMPORT) {
                LinkImportScreen(
                    viewModel = linkImportViewModel,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }

    if (showFullPlayer) {
        FullPlayerSheet(
            playerController = playerController,
            onDismiss = { showFullPlayer = false },
            onOpenVideo = {
                showFullPlayer = false
                openLocalVideo()
            },
        )
    }
}

@Composable
private fun DestinationPlaceholder(
    title: String,
    message: String,
    onBack: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) {
        if (onBack != null) {
            androidx.compose.material3.TextButton(onClick = onBack) {
                Text("Back")
            }
        }
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
