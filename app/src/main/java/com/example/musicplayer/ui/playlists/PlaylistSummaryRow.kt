package com.example.musicplayer.ui.playlists

// Context: Shared playlist list/grid row, real artwork preview and selection semantics.

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.PlaylistArtworkItem
import com.example.musicplayer.ui.components.LocalMediaArtwork

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlaylistSummaryRow(
    name: String,
    trackCount: Int,
    onClick: () -> Unit,
    selected: Boolean? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    artwork: List<PlaylistArtworkItem> = emptyList(),
    grid: Boolean = false,
    onLongPress: (() -> Unit)? = null,
) {
    val interaction = if (onLongPress != null) {
        Modifier.combinedClickable(
            onClickLabel = if (selected == null) "Open playlist" else "Toggle selection",
            onClick = onClick, onLongClickLabel = "Select playlist", onLongClick = onLongPress,
            role = if (selected == null) null else Role.Checkbox,
        ).semantics { if (selected != null) this.selected = selected }
    } else if (selected == null) Modifier.clickable(onClickLabel = "Open playlist", onClick = onClick)
    else Modifier.selectable(selected = selected, role = Role.Checkbox, onClick = onClick)
    val count = if (trackCount == 1) "1 song" else "$trackCount songs"
    if (grid) {
        Column(
            modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(12.dp))
                .background(if (selected == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                .then(interaction).padding(8.dp),
        ) {
            PlaylistArtworkMosaic(artwork, Modifier.fillMaxWidth().aspectRatio(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                trailingContent?.invoke()
            }
        }
    } else {
        ListItem(
            modifier = interaction,
            leadingContent = { PlaylistArtworkMosaic(artwork, Modifier.size(52.dp)) },
            headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(count, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = trailingContent,
        )
    }
}

@Composable
private fun PlaylistArtworkMosaic(artwork: List<PlaylistArtworkItem>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        when {
            artwork.isEmpty() -> Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(maxWidth * 0.42f))
            artwork.size == 1 -> {
                val item = artwork.first()
                LocalMediaArtwork(item.filePath, item.mediaType, maxWidth, cornerRadius = 0.dp)
            }
            else -> {
                val cell = (maxWidth - 2.dp) / 2
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(2) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            repeat(2) { column ->
                                val item = artwork.getOrNull(row * 2 + column)
                                if (item == null) Box(Modifier.size(cell).background(MaterialTheme.colorScheme.surface))
                                else LocalMediaArtwork(item.filePath, item.mediaType, cell, cornerRadius = 0.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
