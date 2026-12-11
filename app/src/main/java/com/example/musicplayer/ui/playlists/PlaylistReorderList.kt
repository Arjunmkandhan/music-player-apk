package com.example.musicplayer.ui.playlists

// Context: Accessible move controls shared by local and remote custom-order editors.

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

internal data class PlaylistReorderTrack(val id: Long, val title: String)

@Composable
internal fun PlaylistReorderList(
    tracks: List<PlaylistReorderTrack>,
    enabled: Boolean,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            ListItem(
                leadingContent = { Text((index + 1).toString()) },
                headlineContent = { Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                trailingContent = {
                    Row {
                        IconButton(enabled = enabled && index > 0, onClick = { onMove(index, index - 1) }) {
                            Icon(Icons.Rounded.KeyboardArrowUp, "Move ${track.title} up")
                        }
                        IconButton(enabled = enabled && index < tracks.lastIndex, onClick = { onMove(index, index + 1) }) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Move ${track.title} down")
                        }
                    }
                },
            )
        }
    }
}

internal fun List<Long>.moveTrack(fromIndex: Int, toIndex: Int): List<Long> =
    toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
