package com.example.musicplayer.ui.components

// Context: Shared persistent sort chip ordering and direction.

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Shared sort row with per-section saved order/direction and long-press reorder mode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SortChipBar(
    sectionKey: String,
    options: List<Pair<String, String>>,
    selectedKey: String,
    descending: Boolean,
    onSelect: (String) -> Unit,
    onToggleDirection: () -> Unit,
    modifier: Modifier = Modifier,
    onActivate: ((String) -> Boolean)? = null,
    directionEnabled: Boolean = true,
) {
    val context = LocalContext.current
    val prefs = remember(sectionKey) { context.getSharedPreferences("section_sort_preferences", android.content.Context.MODE_PRIVATE) }
    val defaultOrder = options.map { it.first }
    var order by remember(sectionKey, options) {
        mutableStateOf(
            prefs.getString("order:$sectionKey", null)
                ?.split("|")?.filter { key -> defaultOrder.contains(key) }
                ?.let { saved -> saved + defaultOrder.filterNot(saved::contains) }
                ?: defaultOrder,
        )
    }
    var reorderMode by remember(sectionKey) { mutableStateOf(false) }
    var dragAccumulated by remember { mutableFloatStateOf(0f) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sectionKey, options) {
        val saved = prefs.getString("selected:$sectionKey", null)
        if (saved != null && options.any { it.first == saved } && saved != selectedKey) onSelect(saved)
    }
    BackHandler(enabled = reorderMode) { reorderMode = false; draggingKey = null; dragAccumulated = 0f }
    val haptic = LocalHapticFeedback.current
    val rotation = if (reorderMode) {
        val wobble = rememberInfiniteTransition(label = "chip-wobble")
        val angle by wobble.animateFloat(
            initialValue = -1.4f,
            targetValue = 1.4f,
            animationSpec = infiniteRepeatable(tween(180, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
            label = "chip-rotation",
        )
        angle
    } else 0f

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        order.forEach { key ->
            val label = options.firstOrNull { it.first == key }?.second ?: key
            FilterChip(
                selected = selectedKey == key,
                onClick = {
                    if (!reorderMode) {
                        if (onActivate?.invoke(key) != true) {
                            if (selectedKey == key) {
                                if (directionEnabled) onToggleDirection()
                            } else {
                                prefs.edit().putString("selected:$sectionKey", key).apply()
                                onSelect(key)
                            }
                        }
                    }
                },
                label = { Text(if (selectedKey == key && directionEnabled) "$label ${if (descending) "↓" else "↑"}" else label) },
                modifier = Modifier
                    .graphicsLayer { rotationZ = if (reorderMode) rotation else 0f }
                    .pointerInput(key) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                reorderMode = true
                                draggingKey = key
                                dragAccumulated = 0f
                            },
                            onDragEnd = { draggingKey = null; dragAccumulated = 0f },
                            onDragCancel = { draggingKey = null; dragAccumulated = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                if (!reorderMode) return@detectDragGesturesAfterLongPress
                                dragAccumulated += amount.x
                                val step = 64.dp.toPx()
                                if (abs(dragAccumulated) >= step) {
                                    val from = order.indexOf(key)
                                    val to = (from + if (dragAccumulated > 0) 1 else -1).coerceIn(0, order.lastIndex)
                                    if (from != to) {
                                        order = order.toMutableList().also { it.add(to, it.removeAt(from)) }
                                        prefs.edit().putString("order:$sectionKey", order.joinToString("|")).apply()
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                    dragAccumulated = 0f
                                }
                            },
                        )
                    },
            )
        }
        if (reorderMode) {
            TextButton(onClick = { reorderMode = false; draggingKey = null }) { Text("Done") }
        }
    }
}
