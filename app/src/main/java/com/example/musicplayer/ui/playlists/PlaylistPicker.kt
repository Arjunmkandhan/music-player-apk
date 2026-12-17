package com.example.musicplayer.ui.playlists

// Context: Shared picker for saving media to a new or existing local playlist.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.PlaylistModel

@Composable
internal fun PlaylistPicker(
    playlists: List<PlaylistModel>,
    mediaCount: Int,
    skippedCount: Int,
    saving: Boolean,
    error: String?,
    onAdd: (PlaylistModel) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val trimmedName = name.trim()
    val editablePlaylists = playlists.filter { it.localSyncFolder == null }
    val duplicateName = trimmedName.isNotEmpty() && playlists.any { it.name == trimmedName }
    val dismiss: () -> Unit = {
        if (!saving) {
            if (creating) creating = false else onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (creating) "Create playlist" else "Add to playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (mediaCount == 1) "1 media file selected" else "$mediaCount media files selected")
                if (skippedCount > 0) {
                    Text("$skippedCount selected folders or other files will be skipped.")
                }
                if (creating) {
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        enabled = !saving,
                        isError = duplicateName,
                        supportingText = if (duplicateName) {
                            { Text("A playlist with this name already exists.") }
                        } else null,
                    )
                } else if (editablePlaylists.isEmpty()) {
                    Text("No playlists yet.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(editablePlaylists, key = { it.playlistId }) { playlist ->
                            ListItem(
                                modifier = Modifier.clickable(enabled = !saving) { onAdd(playlist) },
                                headlineContent = {
                                    Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = { Text("${playlist.trackCount} tracks") },
                            )
                        }
                    }
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (creating) {
                Button(
                    enabled = !saving && trimmedName.isNotEmpty() && !duplicateName,
                    onClick = { onCreate(trimmedName) },
                ) { Text("Create and add") }
            } else {
                Button(enabled = !saving, onClick = { creating = true }) { Text("New playlist") }
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = dismiss) { Text(if (creating) "Back" else "Cancel") }
        },
    )
}
