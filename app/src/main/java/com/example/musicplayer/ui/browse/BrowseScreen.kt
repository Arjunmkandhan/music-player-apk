package com.example.musicplayer.ui.browse

// Context: Shared-storage browsing, contextual file actions and selection UI.

import com.example.musicplayer.ui.components.SortChipBar
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.musicplayer.data.local.BrowseEntry
import com.example.musicplayer.data.local.FileOperation
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.isAtOrBelow
import com.example.musicplayer.ui.playlists.PlaylistPicker
import com.example.musicplayer.ui.songs.SongsViewModel
import java.io.File
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun BrowseScreen(
    viewModel: BrowseViewModel,
    songs: SongsViewModel,
    onVideo: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by songs.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refresh() }
    DisposableEffect(lifecycle, viewModel) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener) }
    }
    LaunchedEffect(library.statusMessage) {
        library.statusMessage?.let { snackbar.showSnackbar(it); songs.clearStatusMessage() }
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val sortPreferences = remember(context) { context.getSharedPreferences("section_sort_preferences", android.content.Context.MODE_PRIVATE) }
    var descending by rememberSaveable { mutableStateOf(sortPreferences.getBoolean("direction:browse", false)) }
    val orderedEntries = remember(state.entries, state.sort, descending) {
        val sort = when (state.sort) {
            BrowseSort.NAME -> compareBy<BrowseEntry> { it.name.lowercase() }
            BrowseSort.RECENT -> compareBy { it.modifiedAt }
            BrowseSort.SIZE -> compareBy { it.size }
            BrowseSort.TYPE -> compareBy { if (it.directory) "" else File(it.name).extension.lowercase() }
        }
        state.entries.sortedWith(compareByDescending<BrowseEntry> { it.directory }.then(if (descending) sort.reversed() else sort).thenBy { it.path })
    }
    val visible = remember(orderedEntries, state.query, state.transfer != null) {
        orderedEntries.filter { (state.transfer == null || it.directory) && it.name.contains(state.query.trim(), true) }
    }
    val selected = state.selection
    val selectedEntries = remember(state.entries, selected) { state.entries.filter { it.path in selected.orEmpty() } }
    val canSelect = state.transfer == null && state.directory != null
    var openActions by rememberSaveable { mutableStateOf<String?>(null) }
    var details by rememberSaveable { mutableStateOf<String?>(null) }
    var rename by rememberSaveable { mutableStateOf<String?>(null) }
    var createFolder by rememberSaveable { mutableStateOf(false) }
    var delete by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var menu by remember { mutableStateOf(false) }

    fun grantAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
            } catch (_: ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else if (Build.VERSION.SDK_INT <= 28) writePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    val canGoBack = selected != null || state.query.isNotBlank() || state.directory != null || state.transfer != null
    BackHandler(enabled = canGoBack || state.busy) { if (!state.busy) viewModel.back() }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(selected?.let { "${it.size} selected" } ?: if (state.transfer != null) "Choose destination" else "Browse") },
                navigationIcon = {
                    if (canGoBack) IconButton(onClick = viewModel::back, enabled = !state.busy) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, if (selected != null) "Exit selection" else "Back")
                    }
                },
                actions = {
                    if (state.busy) TextButton(onClick = viewModel::cancelOperation) { Text("Stop") }
                    else if (selected == null && canSelect) {
                        TextButton(onClick = viewModel::startSelection) { Text("Select") }
                    }
                    Box {
                        IconButton(enabled = !state.busy, onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Browse options") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (selected == null) {
                                DropdownMenuItem(text = { Text("Refresh folder") }, onClick = { menu = false; viewModel.refresh() })
                                DropdownMenuItem(text = { Text("Scan media library") }, enabled = !library.isScanning, onClick = {
                                    menu = false
                                    songs.fullScanLibrary()
                                })
                                DropdownMenuItem(text = { Text("New folder") }, enabled = state.canWrite,
                                    onClick = { menu = false; createFolder = true })
                                if (Build.VERSION.SDK_INT != 29 && (state.indexed || state.roots.none { it.writable })) {
                                    DropdownMenuItem(text = { Text("Grant file access") }, onClick = { menu = false; grantAccess() })
                                }
                            } else {
                                val paths = selectedEntries.map { it.path }
                                val canEdit = state.canWrite && paths.isNotEmpty()
                                DropdownMenuItem(text = { Text("Open folder") }, enabled = selectedEntries.size == 1 && selectedEntries.single().directory, onClick = { menu = false; viewModel.open(paths.single()) })
                                DropdownMenuItem(text = { Text("Local-sync playlist") }, enabled = selectedEntries.size == 1 && selectedEntries.single().directory, onClick = { menu = false; viewModel.syncFolder(selectedEntries.single()) })
                                DropdownMenuItem(text = { Text("Select all shown") }, onClick = {
                                    menu = false
                                    viewModel.selectVisible(visible.map { it.path })
                                })
                                DropdownMenuItem(text = { Text("Deselect all") }, enabled = selected.isNotEmpty(),
                                    onClick = { menu = false; viewModel.deselectAll() })
                                DropdownMenuItem(
                                    text = { Text("Add to playlist") },
                                    enabled = selectedEntries.any { !it.directory && it.mediaType != null },
                                    onClick = {
                                        menu = false
                                        viewModel.showPlaylistPicker(orderedEntries.filter { it.path in selected })
                                    },
                                )
                                DropdownMenuItem(text = { Text("Copy to…") }, enabled = paths.isNotEmpty() && !state.indexed && state.roots.any { it.writable },
                                    onClick = { menu = false; viewModel.prepareTransfer(FileOperation.COPY, paths) })
                                DropdownMenuItem(text = { Text("Move to…") }, enabled = canEdit,
                                    onClick = { menu = false; viewModel.prepareTransfer(FileOperation.MOVE, paths) })
                                DropdownMenuItem(text = { Text("Rename") }, enabled = canEdit && paths.size == 1,
                                    onClick = { menu = false; rename = paths.single() })
                                DropdownMenuItem(text = { Text("Share") }, enabled = paths.isNotEmpty() && selectedEntries.none { it.directory },
                                    onClick = { menu = false; viewModel.share(paths, context::startActivity) })
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("Delete") }, enabled = canEdit, onClick = { menu = false; delete = paths })
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (state.transfer != null) Row(
                Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(enabled = !state.busy, onClick = viewModel::cancelTransfer) { Text("Cancel") }
                Button(
                    enabled = state.canWrite && !state.busy && !state.loading && state.error == null,
                    onClick = viewModel::paste, modifier = Modifier.weight(1f),
                ) { Text(if (state.transfer?.operation == FileOperation.COPY) "Copy here" else "Move here") }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.indexed) {
                Text("Indexed media", Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall)
                if (Build.VERSION.SDK_INT != 29) TextButton(onClick = { grantAccess() }, enabled = !state.busy) {
                    Text("Grant access to browse all files")
                }
            }
            Breadcrumbs(state, canNavigate = selected == null && !state.busy, onOpen = viewModel::open)
            if (library.isScanning || state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(
                value = state.query, onValueChange = viewModel::query, label = { Text("Search this location") },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            SortChipBar(
                sectionKey = "browse",
                options = BrowseSort.entries.map { it.name to it.label },
                selectedKey = state.sort.name,
                descending = descending,
                onSelect = { key -> BrowseSort.entries.firstOrNull { it.name == key }?.let(viewModel::sort) },
                onToggleDirection = {
                    descending = !descending
                    sortPreferences.edit().putBoolean("direction:browse", descending).apply()
                },
            )
            PullToRefreshBox(isRefreshing = state.loading, onRefresh = viewModel::refresh, modifier = Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (visible.isEmpty() && !state.loading) item {
                        Text(
                            state.error ?: when {
                                state.query.isNotBlank() -> "No matching items."
                                state.indexed && state.directory == null -> "No indexed folders. Scan the media library to find files."
                                else -> "This folder is empty."
                            },
                            Modifier.padding(24.dp),
                            color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(visible, key = { it.path }) { entry ->
                        val click = {
                            when {
                                selected != null -> viewModel.toggleSelection(entry.path)
                                entry.directory -> viewModel.open(entry.path)
                                entry.mediaType != null -> viewModel.openMedia(entry, visible, audioOnly = false, onVideo = onVideo)
                                else -> details = entry.path
                            }
                        }
                        ListItem(
                            modifier = Modifier.combinedClickable(
                                enabled = !state.busy,
                                onClick = click,
                                onLongClickLabel = "Show file actions",
                                onLongClick = if (canSelect || (state.indexed && entry.directory)) ({
                                    if (selected == null && entry.directory) openActions = entry.path
                                    else if (selected != null || entry.mediaType != MediaType.VIDEO) viewModel.toggleSelection(entry.path)
                                    else openActions = entry.path
                                }) else null,
                            ),
                            headlineContent = { Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = when {
                                state.directory == null && state.indexed -> {{ Text(entry.path, maxLines = 1, overflow = TextOverflow.Ellipsis) }}
                                !entry.directory -> {{ Text(Formatter.formatFileSize(context, entry.size)) }}
                                else -> null
                            },
                            leadingContent = {
                                Icon(when {
                                    entry.directory -> Icons.Rounded.Folder
                                    entry.mediaType == MediaType.AUDIO -> Icons.Rounded.AudioFile
                                    entry.mediaType == MediaType.VIDEO -> Icons.Rounded.VideoFile
                                    else -> Icons.Rounded.Description
                                }, contentDescription = null)
                            },
                            trailingContent = {
                                if (selected != null) Checkbox(checked = entry.path in selected, onCheckedChange = null)
                                else if (canSelect) IconButton(enabled = !state.busy, onClick = { openActions = entry.path }) {
                                    Icon(Icons.Rounded.MoreVert, "Actions for ${entry.name}")
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    val actionEntry = state.entries.firstOrNull { it.path == openActions }
    if (actionEntry != null) {
        BrowseActions(entry = actionEntry, canEdit = state.canWrite, canCopy = !state.indexed && state.roots.any { it.writable },
            onClose = { openActions = null },
            onSelect = { viewModel.toggleSelection(actionEntry.path) },
            onDetails = { details = actionEntry.path },
            onRename = { rename = actionEntry.path },
            onCopy = { viewModel.prepareTransfer(FileOperation.COPY, listOf(actionEntry.path)) },
            onMove = { viewModel.prepareTransfer(FileOperation.MOVE, listOf(actionEntry.path)) },
            onDelete = { delete = listOf(actionEntry.path) },
            onShare = { viewModel.share(listOf(actionEntry.path), context::startActivity) },
            onPlayAsAudio = { viewModel.openMedia(actionEntry, visible, audioOnly = true, onVideo = {}) },
            onPlayNext = { viewModel.withMedia(actionEntry) { songs.playNext(it); "Playing next." } },
            onQueue = { viewModel.withMedia(actionEntry) { songs.addToQueue(it); "Added to queue." } },
            onPlaylist = { viewModel.showPlaylistPicker(listOf(actionEntry)) },
            onLocalSync = { viewModel.syncFolder(actionEntry) },
        )
    }

    if (createFolder) NameDialog("New folder", "", onClose = { createFolder = false }, onSave = viewModel::createFolder)
    state.entries.firstOrNull { it.path == rename }?.let { entry ->
        NameDialog(if (entry.directory) "Rename folder" else "Rename file", entry.name, onClose = { rename = null }) {
            viewModel.rename(entry.path, it)
        }
    }
    state.entries.firstOrNull { it.path == details }?.let { entry ->
        AlertDialog(onDismissRequest = { details = null }, title = { Text(entry.name) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(entry.path)
                if (!entry.directory) Text(Formatter.formatFileSize(context, entry.size))
                if (entry.modifiedAt > 0) Text("Modified ${DateFormat.getDateTimeInstance().format(Date(entry.modifiedAt))}")
            }
        }, confirmButton = { TextButton(onClick = { details = null }) { Text("Close") } })
    }
    delete?.let { paths ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("Permanently delete ${paths.size} item(s)?") },
            text = { Text("Selected folders include their contents. Deleted files are removed from the media library and playlists.") },
            confirmButton = { Button(onClick = { delete = null; viewModel.delete(paths) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } },
        )
    }
    state.playlistSelection?.let { selection ->
        PlaylistPicker(
            playlists = library.playlists,
            mediaCount = selection.entries.size,
            skippedCount = selection.skippedCount,
            saving = state.busy,
            error = selection.error,
            onAdd = viewModel::addSelectionToPlaylist,
            onCreate = viewModel::createPlaylistWithSelection,
            onDismiss = viewModel::closePlaylistPicker,
        )
    }
}

@Composable
private fun Breadcrumbs(state: BrowseState, canNavigate: Boolean, onOpen: (String?) -> Unit) {
    val path = state.directory ?: return
    val root = state.roots.firstOrNull { File(path).isAtOrBelow(File(it.path)) }
    val crumbs = remember(path, state.indexed, root) {
        if (root == null) listOf(path to File(path).name)
        else generateSequence(File(path)) { it.parentFile?.takeIf { parent -> parent.isAtOrBelow(File(root.path)) } }
            .toList().asReversed().map { it.path to if (it.path == root.path) root.label else it.name }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        item { TextButton(enabled = canNavigate, onClick = { onOpen(null) }) { Text("Storage") } }
        items(crumbs, key = { it.first }) { (folder, label) ->
            Text("›")
            TextButton(enabled = canNavigate && folder != path, onClick = { onOpen(folder) }) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
