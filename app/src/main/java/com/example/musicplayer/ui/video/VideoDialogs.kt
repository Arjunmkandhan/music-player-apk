package com.example.musicplayer.ui.video

// Context: Video options, track selection and time-entry dialogs.

import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.ChapterFrame

internal data class VideoOption(val title: String, val detail: String? = null, val action: (() -> Unit)? = null)

@Composable
internal fun VideoOptions(title: String, options: List<VideoOption>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(options) { option ->
                    ListItem(
                        headlineContent = { Text(option.title) },
                        supportingContent = option.detail?.let { { Text(it) } },
                        modifier = option.action?.let { Modifier.clickable(onClick = it) } ?: Modifier,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
internal fun VideoJumpDialog(duration: Long, onSeek: (Long) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val parsed = parseVideoTime(text)?.takeIf { it <= duration }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to time") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(16) },
                label = { Text("Hours:minutes:seconds") },
                supportingText = { Text("Up to ${videoTime(duration)}") },
                singleLine = true,
                isError = text.isNotBlank() && parsed == null,
            )
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = { parsed?.let(onSeek) }) { Text("Jump") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(UnstableApi::class)
internal fun audioAndTextOptions(player: Player): List<VideoOption> = buildList {
    if (!player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return@buildList
    for (type in listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)) {
        val prefix = if (type == C.TRACK_TYPE_AUDIO) "Audio" else "Subtitle"
        val groups = player.currentTracks.groups.filter { it.type == type }
        if (groups.isEmpty()) continue
        add(VideoOption("$prefix off", if (type in player.trackSelectionParameters.disabledTrackTypes) "Selected" else null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(type).setTrackTypeDisabled(type, true).build()
        })
        var number = 0
        for (group in groups) {
            for (index in 0 until group.length) {
                if (!group.isTrackSupported(index)) continue
                number++
                val format = group.getTrackFormat(index)
                val label = format.label?.takeIf(String::isNotBlank) ?: format.language?.takeIf { it != "und" }
                add(VideoOption("$prefix $number" + (label?.let { " · $it" } ?: ""),
                    if (group.isTrackSelected(index)) "Selected" else null) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                        .build()
                })
            }
        }
    }
}

@OptIn(UnstableApi::class)
internal fun videoChapters(tracks: Tracks): List<Pair<Long, String>> {
    val chapters = mutableListOf<ChapterFrame>()
    for (group in tracks.groups) {
        for (index in 0 until group.length) {
            val metadata = group.getTrackFormat(index).metadata ?: continue
            for (entry in 0 until metadata.length()) (metadata.get(entry) as? ChapterFrame)?.let(chapters::add)
        }
    }
    return chapters.filter { it.startTimeMs >= 0 }.distinctBy { it.startTimeMs }.sortedBy { it.startTimeMs }
        .mapIndexed { index, chapter -> chapter.startTimeMs.toLong() to "Chapter ${index + 1}" }
}
