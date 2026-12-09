package com.example.musicplayer.ui.components

// Context: Reusable fast-scroll interaction and bounds calculations.

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyListState

internal fun fastScrollerTargetIndex(fraction: Float, totalItems: Int): Int? {
    if (totalItems <= 0) return null
    return (fraction.coerceIn(0f, 1f) * (totalItems - 1)).toInt().coerceIn(0, totalItems - 1)
}


/**
 * Small draggable index scrubber for long LazyColumn lists.
 * Uses item index rather than item keys so it remains bounded when the dataset changes.
 */
@Composable
fun FastScroller(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    minItemCount: Int = 18,
) {
    val totalItems = listState.layoutInfo.totalItemsCount
    if (totalItems < minItemCount) return

    val visible = listState.layoutInfo.visibleItemsInfo
    val firstVisible = listState.firstVisibleItemIndex
    val thumbFraction = (visible.size.toFloat() / totalItems.toFloat()).coerceIn(0.06f, 1f)
    val travelFraction = (1f - thumbFraction).coerceAtLeast(0.01f)
    val fraction = (firstVisible.toFloat() / (totalItems - 1).coerceAtLeast(1))
        .coerceIn(0f, 1f)
    var dragFraction by remember(totalItems) { mutableFloatStateOf(fraction) }
    val isDragging = remember(totalItems) { mutableStateOf(false) }
    // Resolve theme colours in the composable scope; Canvas drawing is not composable.
    val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val thumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)

    Box(
        modifier = modifier
            .width(28.dp)
            .fillMaxHeight()
            .pointerInput(totalItems) {
                detectDragGestures(
                    onDragStart = { offset ->
                        isDragging.value = true
                        val current = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                        dragFraction = (current / travelFraction).coerceIn(0f, 1f)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val current = (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        dragFraction = (current / travelFraction).coerceIn(0f, 1f)
                    },
                    onDragEnd = { isDragging.value = false },
                    onDragCancel = { isDragging.value = false },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxHeight().width(3.dp)) {
            drawLine(
                color = trackColor,
                start = Offset(size.width / 2f, 0f),
                end = Offset(size.width / 2f, size.height),
                strokeWidth = size.width,
            )
            val thumbHeight = size.height * thumbFraction
            val y = (size.height - thumbHeight) * (if (isDragging.value) dragFraction else fraction)
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(0f, y),
                size = androidx.compose.ui.geometry.Size(size.width, thumbHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width, size.width),
            )
        }
    }

    androidx.compose.runtime.LaunchedEffect(dragFraction, isDragging.value, totalItems) {
        if (isDragging.value) {
            val target = fastScrollerTargetIndex(dragFraction, totalItems) ?: return@LaunchedEffect
            listState.scrollToItem(target)
        } else {
            dragFraction = fraction
        }
    }
}
