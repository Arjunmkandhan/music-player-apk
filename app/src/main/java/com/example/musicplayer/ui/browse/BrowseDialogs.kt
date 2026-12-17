package com.example.musicplayer.ui.browse

// Context: File actions and name-entry dialogs for Browse.

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.musicplayer.data.local.BrowseEntry
import com.example.musicplayer.data.local.entity.MediaType

@Composable
internal fun BrowseActions(
    entry: BrowseEntry,
    canEdit: Boolean,
    canCopy: Boolean,
    onClose: () -> Unit,
    onSelect: () -> Unit,
    onDetails: () -> Unit,
    onRename: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onPlayAsAudio: () -> Unit,
    onPlayNext: () -> Unit,
    onQueue: () -> Unit,
    onPlaylist: () -> Unit,
    onLocalSync: () -> Unit = {},
) {
    AlertDialog(onDismissRequest = onClose, title = { Text(entry.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (entry.mediaType == MediaType.VIDEO) FileAction("Play as audio", onClose, onPlayAsAudio)
            FileAction("Select", onClose, onSelect)
            FileAction("Details", onClose, onDetails)
            if (entry.directory) FileAction("Local-sync playlist", onClose, onLocalSync)
            if (entry.mediaType != null) {
                FileAction("Play next", onClose, onPlayNext)
                FileAction("Add to queue", onClose, onQueue)
                FileAction("Add to playlist", onClose, onPlaylist)
            }
            if (!entry.directory) FileAction("Share", onClose, onShare)
            if (canCopy) FileAction("Copy to…", onClose, onCopy)
            if (canEdit) {
                FileAction("Move to…", onClose, onMove)
                FileAction("Rename", onClose, onRename)
                FileAction("Delete", onClose, onDelete)
            }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
}

@Composable
private fun FileAction(label: String, close: () -> Unit, action: () -> Unit) {
    TextButton(onClick = { close(); action() }) { Text(label) }
}

@Composable
internal fun NameDialog(title: String, initial: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
        confirmButton = { Button(enabled = name.isNotBlank(), onClick = { onClose(); onSave(name) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
