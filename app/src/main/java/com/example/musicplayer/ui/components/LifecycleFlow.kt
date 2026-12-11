package com.example.musicplayer.ui.components

// Context: Collects screen flows while Android is in the STARTED lifecycle state.

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import kotlinx.coroutines.flow.Flow

@Composable
internal fun <T> Flow<T>.collectWhileStarted(initial: T): State<T> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return remember(this, lifecycle) { flowWithLifecycle(lifecycle) }.collectAsState(initial)
}
