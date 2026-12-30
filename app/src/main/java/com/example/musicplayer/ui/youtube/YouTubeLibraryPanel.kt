package com.example.musicplayer.ui.youtube

// Context: Paged official account library and explicit, user-confirmed account edits.

import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.data.youtube.LibraryEntry
import com.example.musicplayer.data.youtube.LibrarySection
import com.example.musicplayer.data.youtube.validChannelId
import com.example.musicplayer.data.youtube.validVideoId

private data class PlaylistEdit(val entry: LibraryEntry?)
private data class PendingConfirmation(val description: String, val action: () -> Unit)

private fun videoIdFrom(raw: String): String? {
    val value = raw.trim()
    if (validVideoId(value)) return value
    val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
    if (uri.scheme !in listOf("http", "https")) return null
    val host = uri.host?.lowercase()
    val candidate = when (host) {
        "youtu.be" -> uri.pathSegments.firstOrNull()
        "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" ->
            if (uri.pathSegments.firstOrNull() in listOf("shorts", "live", "embed")) uri.pathSegments.getOrNull(1)
            else uri.getQueryParameter("v")
        else -> null
    }
    return candidate?.takeIf(::validVideoId)
}

private fun channelIdFrom(raw: String): String? {
    val value = raw.trim()
    if (validChannelId(value)) return value
    val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
    if (uri.scheme !in listOf("http", "https") ||
        uri.host?.lowercase() !in listOf("youtube.com", "www.youtube.com", "m.youtube.com")) return null
    return uri.pathSegments.getOrNull(1)?.takeIf {
        uri.pathSegments.firstOrNull() == "channel" && validChannelId(it)
    }
}

@Composable
internal fun YouTubeLibraryPanel(
    account: YouTubeAccount,
    accountState: AccountState,
    currentVideoId: String?,
    openYouTube: (String) -> Unit,
) {
    val context = LocalContext.current
    val state by account.library.collectAsStateWithLifecycle()
    val busy = state.busy || accountState.busy
    var note by remember { mutableStateOf<String?>(null) }
    var input by remember(currentVideoId) { mutableStateOf(currentVideoId.orEmpty()) }
    val videoId = videoIdFrom(input)
    var editor by remember { mutableStateOf<PlaylistEdit?>(null) }
    var addTo by remember { mutableStateOf<LibraryEntry?>(null) }
    var subscribeDialog by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<PendingConfirmation?>(null) }

    fun needWrite(action: () -> Unit) {
        if (busy) return
        if (accountState.canEdit) {
            note = null
            action()
        } else {
            note = "Grant editing permission, then choose your action again. No change is sent until you confirm it."
            account.requestWrite(context)
        }
    }

    fun confirm(description: String, action: () -> Unit) {
        needWrite { confirmation = PendingConfirmation(description, action) }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider()
        Text("Your YouTube library", style = MaterialTheme.typography.titleMedium)
        Text("Official YouTube account data. Private items open on YouTube, never in Drop's downloader.",
            style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(LibrarySection.PLAYLISTS, LibrarySection.SUBSCRIPTIONS, LibrarySection.LIKED,
                LibrarySection.UPLOADS).forEach { section ->
                FilterChip(selected = state.section == section, enabled = !busy,
                    onClick = { account.openLibrary(section) }, label = { Text(section.label) })
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (!accountState.canEdit) {
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text("Read-only. Choosing an edit requests additional Google consent.",
                style = MaterialTheme.typography.bodySmall)
        } else {
            Text("Editing permission granted. Changes affect your actual YouTube account.",
                style = MaterialTheme.typography.bodySmall)
        }
        if (state.section != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.playlist?.title ?: state.section!!.label, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall)
                TextButton(enabled = !busy, onClick = account::refreshLibrary) { Text("Refresh") }
            }
            if (state.stale) Text("Refresh to see the updated library.", style = MaterialTheme.typography.bodySmall)
            if (state.section == LibrarySection.UPLOADS) {
                Text("Recent uploads from ten subscribed channels per page, ordered within that group. Not YouTube's personalized feed.",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (state.section == LibrarySection.PLAYLISTS) {
                OutlinedButton(enabled = !busy, onClick = { needWrite { editor = PlaylistEdit(null) } }) {
                    Text("Create playlist")
                }
            }
            if (state.section == LibrarySection.PLAYLIST_ITEMS) {
                Row {
                    TextButton(enabled = !busy, onClick = { account.openLibrary(LibrarySection.PLAYLISTS) }) {
                        Text("Back to playlists")
                    }
                    val playlist = state.playlist
                    if (playlist != null) TextButton(enabled = !busy && !state.stale,
                        onClick = { needWrite { addTo = playlist } }) { Text("Add video") }
                }
            }
            if (state.section == LibrarySection.SUBSCRIPTIONS) {
                OutlinedButton(enabled = !busy, onClick = { needWrite { subscribeDialog = true } }) {
                    Text("Subscribe by channel ID")
                }
            }
            if (!state.stale && !state.busy && state.page.entries.isEmpty() && state.error == null) Text("No items on this page.")
            if (!state.stale) state.page.entries.forEach { entry ->
                HorizontalDivider()
                Text(entry.title, style = MaterialTheme.typography.bodyMedium)
                if (entry.privacy.isNotBlank()) Text(entry.privacy, style = MaterialTheme.typography.labelSmall)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    when (state.section) {
                        LibrarySection.PLAYLISTS -> {
                            TextButton(enabled = !busy, onClick = { account.openLibrary(LibrarySection.PLAYLIST_ITEMS, entry) }) {
                                Text("View videos")
                            }
                            TextButton(enabled = !busy, onClick = { needWrite { editor = PlaylistEdit(entry) } }) { Text("Edit") }
                            TextButton(enabled = !busy, onClick = { needWrite { addTo = entry } }) { Text("Add video") }
                            TextButton(onClick = { openYouTube("https://www.youtube.com/playlist?list=${Uri.encode(entry.id)}") }) {
                                Text("Open on YouTube")
                            }
                        }
                        LibrarySection.SUBSCRIPTIONS -> {
                            val channel = entry.channelId
                            if (channel != null && validChannelId(channel)) TextButton(
                                onClick = { openYouTube("https://www.youtube.com/channel/$channel") },
                            ) { Text("Open channel") }
                            TextButton(enabled = !busy, onClick = {
                                confirm("Unsubscribe from ${entry.title}?") { account.unsubscribe(entry) }
                            }) { Text("Unsubscribe") }
                        }
                        else -> {
                            val id = entry.videoId
                            if (id != null && validVideoId(id)) {
                                TextButton(onClick = { openYouTube("https://www.youtube.com/watch?v=$id") }) {
                                    Text("Open on YouTube")
                                }
                                TextButton(enabled = !busy, onClick = { input = id; account.readRating(id) }) {
                                    Text("Select for rating")
                                }
                            }
                            if (state.section == LibrarySection.PLAYLIST_ITEMS) TextButton(enabled = !busy,
                                onClick = { confirm("Remove ${entry.title} from this playlist?") { account.removeVideo(entry) } },
                            ) { Text("Remove") }
                        }
                    }
                }
            }
            if (!state.stale) Row {
                TextButton(enabled = !busy && state.page.previous != null, onClick = {
                    val section = state.section ?: return@TextButton
                    account.openLibrary(section, state.playlist, state.page.previous)
                }) { Text("Previous page") }
                TextButton(enabled = !busy && state.page.next != null, onClick = {
                    val section = state.section ?: return@TextButton
                    account.openLibrary(section, state.playlist, state.page.next)
                }) { Text("Next page") }
            }
        }

        HorizontalDivider()
        Text("Video account actions", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = input, onValueChange = { input = it.take(512) }, enabled = !busy,
            label = { Text("YouTube video ID or link") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        if (videoId != null) {
            if (state.ratingVideoId == videoId && state.rating != null) {
                Text("Your rating: ${state.rating}", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(enabled = !busy, onClick = { account.readRating(videoId) }) { Text("Check rating") }
                listOf("like" to "Like", "dislike" to "Dislike", "none" to "Remove rating").forEach { (rating, label) ->
                    TextButton(enabled = !busy, onClick = {
                        confirm("$label video $videoId on your YouTube account?") { account.rate(videoId, rating) }
                    }) { Text(label) }
                }
            }
            TextButton(enabled = !busy, onClick = {
                confirm("Subscribe to the channel that uploaded this video?") { account.subscribeToVideo(videoId) }
            }) { Text("Subscribe to this video's channel") }
        }
    }

    editor?.let { editing ->
        PlaylistEditor(editing.entry, onDismiss = { editor = null }) { title, description, privacy ->
            editor = null
            if (editing.entry == null) account.createPlaylist(title, description, privacy)
            else account.editPlaylist(editing.entry, title, description, privacy)
        }
    }
    addTo?.let { playlist ->
        IdInputDialog("Add video to ${playlist.title}", "YouTube video ID or link", input, ::videoIdFrom,
            onDismiss = { addTo = null }, onConfirm = { id -> addTo = null; account.addVideo(playlist, id) })
    }
    if (subscribeDialog) {
        IdInputDialog("Subscribe to channel", "Channel ID or /channel/ URL", "", ::channelIdFrom,
            onDismiss = { subscribeDialog = false }, onConfirm = { id -> subscribeDialog = false; account.subscribe(id) })
    }
    confirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text("Confirm YouTube account action") },
            text = { Text(pending.description) },
            confirmButton = {
                TextButton(enabled = !busy && accountState.canEdit, onClick = {
                    confirmation = null
                    pending.action()
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlaylistEditor(entry: LibraryEntry?, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var title by remember(entry?.id) { mutableStateOf(entry?.title.orEmpty()) }
    var description by remember(entry?.id) { mutableStateOf(entry?.description.orEmpty()) }
    var privacy by remember(entry?.id) { mutableStateOf(entry?.privacy?.takeIf { it in listOf("private","unlisted","public") } ?: "private") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry == null) "Create YouTube playlist" else "Edit YouTube playlist") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(150) }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(description, { description = it.take(5000) }, label = { Text("Description") }, maxLines = 4)
                Text("Visibility")
                listOf("private", "unlisted", "public").forEach { value ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = privacy == value, onClick = { privacy = value })
                        Text(value)
                    }
                }
                Text("Saving changes the playlist on your YouTube account.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(title, description, privacy) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun IdInputDialog(
    title: String, label: String, initial: String, parse: (String) -> String?,
    onDismiss: () -> Unit, onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val id = parse(value)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value, { value = it.take(512) }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(enabled = id != null, onClick = { id?.let(onConfirm) }) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
