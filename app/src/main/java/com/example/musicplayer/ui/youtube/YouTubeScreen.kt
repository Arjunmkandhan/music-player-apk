package com.example.musicplayer.ui.youtube

// Context: YouTube discovery, search, watch navigation and public download actions.

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import com.example.musicplayer.data.youtube.discoveryTopics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.musicplayer.data.youtube.YouTubeVideoItem
import com.example.musicplayer.ui.components.formatDurationMs

@Composable
fun YouTubeScreen(
    viewModel: YouTubeViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val grid = rememberLazyGridState()
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.loadLocalDiscovery(context)
        viewModel.account.restore(context)
    }
    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }
    BackHandler(enabled = state.isPlayerVisible) { viewModel.closePlayer() }
    Box(modifier.fillMaxSize()) {
        if (state.isPlayerVisible) {
            WatchScreen(state, viewModel)
        } else {
            Discovery(state, viewModel, grid, onBack) { video ->
                focus.clearFocus()
                viewModel.openVideoPlayer(video)
            }
        }
        if (state.loadingFormats) LinearProgressIndicator(Modifier.fillMaxWidth())
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }

    state.formatSheetBundle?.let { bundle ->
        FormatSelectionSheet(
            bundle = bundle,
            onSelectFormat = { option ->
                viewModel.startDownload(option, bundle.video.title, bundle.video.url)
            },
            onDismiss = viewModel::dismissFormatSheet,
        )
    }
}

private val topics = listOf("Trending") + discoveryTopics

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Discovery(
    state: YouTubeUiState,
    viewModel: YouTubeViewModel,
    grid: LazyGridState,
    onBack: () -> Unit,
    onWatch: (YouTubeVideoItem) -> Unit,
) {
    val focus = LocalFocusManager.current
    fun search(query: String) {
        focus.clearFocus()
        grid.requestScrollToItem(0)
        viewModel.showFeed(query.trim())
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
            }
            Icon(Icons.Rounded.SmartDisplay, null, Modifier.size(32.dp), tint = Color(0xFFFF303D))
            Text("YouTube", Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            YouTubeAccountMenu(viewModel.account)
        }
        LocalDiscoveryControls(viewModel, onWatch)
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = viewModel::onSearchQueryChange,
            placeholder = { Text("Search YouTube") },
            leadingIcon = {
                IconButton(onClick = { search(state.searchQuery) }) { Icon(Icons.Rounded.Search, "Search") }
            },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty() || state.submittedQuery.isNotEmpty()) {
                    IconButton(onClick = { search("") }) { Icon(Icons.Rounded.Clear, "Clear search") }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search(state.searchQuery) }),
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedBorderColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        )
        PullToRefreshBox(
            isRefreshing = state.isLoadingFeed, onRefresh = viewModel::refreshFeed,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(320.dp), state = grid, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems(topics) { label ->
                            val term = if (label == "Trending") "" else label
                            FilterChip(
                                selected = state.submittedQuery.equals(term, ignoreCase = true),
                                onClick = { search(term) }, label = { Text(label) },
                            )
                        }
                    }
                }
                if (!state.isLoadingFeed && (state.feedError != null || state.videos.isEmpty())) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(state.feedError ?: if (state.submittedQuery.isBlank()) "No trending videos available."
                                else "No results for “${state.submittedQuery}”. Try a different search.")
                            TextButton(onClick = viewModel::refreshFeed) { Text("Retry") }
                        }
                    }
                }
                items(state.videos, key = { it.url }) { video ->
                    YouTubeVideoCard(video, onWatch = { onWatch(video) }, onDownload = { viewModel.openFormatSheet(video) })
                }
            }
        }
    }
}

@Composable
internal fun YouTubeVideoCard(
    video: YouTubeVideoItem,
    onWatch: () -> Unit,
    onDownload: () -> Unit,
    compact: Boolean = false,
) {
    val action = Modifier.fillMaxWidth().clickable(onClickLabel = "Play video", onClick = onWatch)
    if (compact) {
        Row(action, verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(video, Modifier.fillMaxWidth(0.38f))
            VideoDetails(video, onDownload, Modifier.weight(1f).padding(start = 10.dp))
        }
    } else {
        Column(action) {
            Thumbnail(video, Modifier.fillMaxWidth())
            VideoDetails(video, onDownload, Modifier.padding(top = 8.dp, bottom = 6.dp))
        }
    }
}

@Composable
private fun Thumbnail(video: YouTubeVideoItem, modifier: Modifier) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        AsyncImage(video.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (video.durationSec > 0L) {
            Text(
                formatDurationMs(video.durationSec * 1000L),
                Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color.Black.copy(alpha = 0.8f),
                    RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall, color = Color.White,
            )
        }
    }
}

@Composable
private fun VideoDetails(video: YouTubeVideoItem, onDownload: () -> Unit, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(video.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val views = if (video.viewCount > 0) "  •  ${formatCompactCount(video.viewCount)} views" else ""
            Text(video.uploaderName + views, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onDownload) {
            Icon(Icons.Rounded.Download, "Download formats for ${video.title}")
        }
    }
}

internal fun formatCompactCount(count: Long): String = when {
    count >= 1_000_000_000L -> String.format(java.util.Locale.US, "%.1fB", count / 1_000_000_000.0)
    count >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 1_000L -> String.format(java.util.Locale.US, "%.1fK", count / 1_000.0)
    else -> count.toString()
}
