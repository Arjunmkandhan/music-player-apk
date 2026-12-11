package com.example.musicplayer.ui.video

// Context: Video options, track selection and time-entry dialogs.

import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.runtime.key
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

internal enum class VideoSettingsSection(val title: String) {
    PLAYBACK("Playback"), DISPLAY("Display"), AUDIO("Audio"), SUBTITLES("Subtitles"),
}

internal data class VideoOption(
    val title: String,
    val detail: String? = null,
    val selected: Boolean? = null,
    val enabled: Boolean = true,
    val opensPage: Boolean = false,
    val action: (() -> Unit)? = null,
)

@Composable
internal fun VideoOptions(
    title: String,
    options: List<VideoOption>,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)? = null,
    status: String? = null,
) {
    AlertDialog(
        onDismissRequest = onBack ?: onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (status != null) {
                    Text(
                        status,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                key(title) {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(options) { option ->
                            val action = option.action
                            val interaction = when {
                                action == null -> Modifier
                                option.selected != null -> Modifier.selectable(
                                    selected = option.selected, enabled = option.enabled, role = Role.RadioButton, onClick = action,
                                )
                                else -> Modifier.clickable(enabled = option.enabled, role = Role.Button, onClick = action)
                            }
                            ListItem(
                                headlineContent = {
                                    val color = MaterialTheme.colorScheme.onSurface
                                    Text(option.title, color = if (option.enabled) color else color.copy(alpha = .38f))
                                },
                                supportingContent = option.detail?.let { { Text(it) } },
                                trailingContent = when {
                                    option.selected == true -> { { Icon(Icons.Rounded.Check, contentDescription = null) } }
                                    option.opensPage -> { { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) } }
                                    else -> null
                                },
                                modifier = interaction,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = if (onBack == null) null else {
            { TextButton(onClick = onBack) { Text("Back") } }
        },
    )
}

@Composable
internal fun VideoLevelDialog(
    title: String,
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onReset: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text(title) },
        text = {
            Column {
                Text(label)
                Slider(
                    value = value.coerceIn(range),
                    valueRange = range,
                    steps = steps,
                    onValueChange = onChange,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
                )
                onReset?.let { TextButton(onClick = it) { Text("Use system brightness") } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(onClick = onBack) { Text("Back") } },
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
internal fun Player.videoTrackOptions(type: Int): List<VideoOption> = buildList {
    val prefix = if (type == C.TRACK_TYPE_AUDIO) "Audio" else "Subtitle"
    if (!currentTracks.isTypeSupported(type)) {
        add(VideoOption("No supported ${prefix.lowercase()} tracks"))
        return@buildList
    }
    val enabled = isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
    add(VideoOption("$prefix off", selected = type in trackSelectionParameters.disabledTrackTypes, enabled = enabled) {
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .clearOverridesOfType(type).setTrackTypeDisabled(type, true).build()
    })
    var number = 0
    for (group in currentTracks.groups.filter { it.type == type }) {
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            number++
            val format = group.getTrackFormat(index)
            val label = format.label?.takeIf(String::isNotBlank) ?: format.language?.takeIf { it != "und" }
            add(VideoOption("$prefix $number" + (label?.let { " · $it" } ?: ""),
                selected = group.isTrackSelected(index), enabled = enabled) {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    .build()
            })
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
