package com.example.musicplayer.ui.playlists

// Context: Shared name and track count row for local and remote playlists.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow

@Composable
internal fun PlaylistSummaryRow(
    name: String,
    trackCount: Int,
    onClick: () -> Unit,
    selected: Boolean? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val interaction = if (selected == null) Modifier.clickable(onClickLabel = "Open playlist", onClick = onClick)
    else Modifier.selectable(selected = selected, role = Role.Checkbox, onClick = onClick)
    ListItem(
        modifier = interaction,
        headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                if (trackCount == 1) "1 song" else "$trackCount songs",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = trailingContent,
    )
}
