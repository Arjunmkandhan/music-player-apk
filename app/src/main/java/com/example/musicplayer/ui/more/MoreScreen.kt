package com.example.musicplayer.ui.more

// Context: Entry hub for secondary app features.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Navigation hub for secondary app destinations. */
@Composable
fun MoreScreen(
    onSettingsClick: () -> Unit,
    onAboutClick: () -> Unit,
    onAddSongClick: () -> Unit,
    onYouTubeClick: () -> Unit,
    onDownloadsClick: () -> Unit,
    onRemoteDownloadsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "More",
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = "YouTube, downloads, tools and app preferences",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        MoreDestinationRow(
            icon = Icons.Rounded.History,
            title = "History",
            subtitle = "Songs and videos you recently played",
            onClick = onHistoryClick,
        )
        MoreDestinationRow(
            icon = Icons.Rounded.OndemandVideo,
            title = "YouTube",
            subtitle = "Search, browse and play YouTube videos",
            onClick = onYouTubeClick,
        )
        MoreDestinationRow(
            icon = Icons.Rounded.CloudDownload,
            title = "Downloads",
            subtitle = "Normal YouTube audio and video downloads",
            onClick = onDownloadsClick,
        )
        MoreDestinationRow(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            title = "Remote playlist downloads",
            subtitle = "Track progress for imported playlists",
            onClick = onRemoteDownloadsClick,
        )
        MoreDestinationRow(
            icon = Icons.Rounded.Link,
            title = "Add song from link",
            subtitle = "Import a track from YouTube or Spotify",
            onClick = onAddSongClick,
        )
        MoreDestinationRow(
            icon = Icons.Rounded.Settings,
            title = "Settings",
            subtitle = "Playback and app preferences",
            onClick = onSettingsClick,
        )
        MoreDestinationRow(
            icon = Icons.Rounded.Info,
            title = "About",
            subtitle = "App details and credits",
            onClick = onAboutClick,
        )
    }
}

@Composable
private fun MoreDestinationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.size(8.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
