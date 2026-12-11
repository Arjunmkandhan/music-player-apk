package com.example.musicplayer.ui.linkimport

// Context: Public link input, preview and import interactions.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.musicplayer.data.youtube.YouTubeMatchCandidate
import com.example.musicplayer.ui.youtube.FormatSelectionSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkImportScreen(
    viewModel: LinkImportViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Add song from link") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Paste a public YouTube, YouTube Music, or Spotify track link.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.inputUrl,
                onValueChange = viewModel::onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Song link") },
                placeholder = { Text("https://…") },
                leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                singleLine = true,
                enabled = !state.isResolving && !state.isLoadingFormats,
            )
            Button(
                onClick = viewModel::resolveLink,
                enabled = state.inputUrl.isNotBlank() && !state.isResolving && !state.isLoadingFormats,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isResolving || state.isLoadingFormats) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.size(10.dp))
                }
                Text(
                    when {
                        state.isResolving -> "Finding song…"
                        state.isLoadingFormats -> "Loading formats…"
                        else -> "Find song"
                    },
                )
            }

            state.error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            state.message?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            }

            if (state.sourceTitle.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(state.sourceTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (state.sourceArtist.isNotBlank()) {
                        Text(state.sourceArtist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (state.candidates.isNotEmpty()) {
                Text("YouTube matches", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Choose the recording that matches your Spotify track. The top result is only a suggestion.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = true),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.candidates, key = { it.candidateId }) { candidate ->
                        CandidateRow(
                            candidate = candidate,
                            selected = candidate.candidateId == state.selectedCandidateId,
                            onClick = { viewModel.selectCandidate(candidate.candidateId) },
                        )
                    }
                }
                Button(
                    onClick = viewModel::loadSelectedCandidateFormats,
                    enabled = state.selectedCandidateId != null && !state.isLoadingFormats,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Choose download format")
                }
            } else {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Spotify track links are matched against public YouTube search results. You can review the matches before downloading.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    state.contextChoice?.let {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Video or playlist?") },
            text = { Text("This YouTube link includes both a video and a playlist. Which one should this link refer to?") },
            confirmButton = {
                TextButton(onClick = viewModel::chooseVideoFromContext) { Text("This video") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::choosePlaylistFromContext) { Text("Playlist") }
            },
        )
    }

    state.formatSheetBundle?.let { bundle ->
        FormatSelectionSheet(
            bundle = bundle,
            onSelectFormat = viewModel::startDownload,
            onDismiss = viewModel::dismissFormatSheet,
        )
    }
}

@Composable
private fun CandidateRow(
    candidate: YouTubeMatchCandidate,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = candidate.video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 104.dp, height = 60.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    candidate.video.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    candidate.video.uploaderName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Match ${(candidate.score * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (selected) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
            } else {
                RadioButton(selected = false, onClick = onClick)
            }
        }
    }
}
