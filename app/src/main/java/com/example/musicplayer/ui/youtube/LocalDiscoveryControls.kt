package com.example.musicplayer.ui.youtube

// Context: User-selected home topic and opt-in device-only history controls.

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.data.youtube.YouTubeVideoItem
import com.example.musicplayer.data.youtube.discoveryTopics

@Composable
internal fun LocalDiscoveryControls(viewModel: YouTubeViewModel, onWatch: (YouTubeVideoItem) -> Unit) {
    val context = LocalContext.current
    val state by viewModel.localDiscovery.collectAsStateWithLifecycle()
    var settings by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { settings = true }) { Text("Personalize") }
        TextButton(onClick = { history = true }) { Text("Watch history") }
        if (state.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    }
    if (settings) {
        AlertDialog(
            onDismissRequest = { settings = false },
            title = { Text("Your Drop home") },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    item {
                        Text("Choose the topic loaded when you enter YouTube. This is your preference, not Google's recommendations.")
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                    items(listOf("") + discoveryTopics) { topic ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = state.snapshot.homeTopic == topic, enabled = !state.busy,
                                onClick = { viewModel.chooseHomeTopic(context, topic) })
                            TextButton(enabled = !state.busy, onClick = { viewModel.chooseHomeTopic(context, topic) }) {
                                Text(topic.ifBlank { "Trending (default)" })
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { settings = false }) { Text("Done") } },
        )
    }
    if (history) {
        AlertDialog(
            onDismissRequest = { history = false },
            title = { Text("Drop watch history") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    item {
                        Text("Optional, on this device only. Shared across Drop's local sessions, not synced to Google. Records up to 100 videos once playback starts.")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Record watch history", Modifier.weight(1f))
                            Switch(checked = state.snapshot.historyEnabled, enabled = !state.busy,
                                onCheckedChange = { viewModel.setWatchHistoryEnabled(context, it) })
                        }
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (state.snapshot.history.isEmpty()) Text("No videos recorded yet.")
                        TextButton(enabled = !state.busy && state.snapshot.history.isNotEmpty(),
                            onClick = { confirmClear = true }) { Text("Clear watch history") }
                    }
                    items(state.snapshot.history, key = { it.videoId }) { video ->
                        TextButton(onClick = { history = false; onWatch(video) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(video.title)
                                Text(video.uploaderName, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { history = false }) { Text("Done") } },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear local watch history?") },
            text = { Text("This removes recorded videos from Drop, not from your YouTube account.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; viewModel.clearLocalWatchHistory(context) }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
