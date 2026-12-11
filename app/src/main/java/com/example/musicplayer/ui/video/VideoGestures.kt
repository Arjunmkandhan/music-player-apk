package com.example.musicplayer.ui.video

// Context: Converts surface gestures into discrete, testable video controls.

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

internal enum class VideoDrag { SEEK, BRIGHTNESS, VOLUME }
internal enum class VideoTap { TOGGLE_CONTROLS, BACK, FORWARD }

internal fun videoDragFor(dx: Float, dy: Float, left: Boolean): VideoDrag =
    if (abs(dx) >= abs(dy)) VideoDrag.SEEK else if (left) VideoDrag.BRIGHTNESS else VideoDrag.VOLUME

@Composable
internal fun VideoGestureLayer(
    enabled: Boolean,
    onTap: (VideoTap) -> Unit,
    onHold: (Boolean) -> Unit,
    onDrag: (VideoDrag, Float, Boolean) -> Unit,
    onZoom: (Boolean) -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val drag by rememberUpdatedState(onDrag)
    val zoom by rememberUpdatedState(onZoom)
    if (!enabled) return
    Box(Modifier.fillMaxSize()
        .pointerInput(Unit) {
            detectTapGestures(
                onTap = { tap(VideoTap.TOGGLE_CONTROLS) },
                onDoubleTap = { tap(if (it.x < size.width / 2f) VideoTap.BACK else VideoTap.FORWARD) },
                onLongPress = { hold(true) },
                onPress = { try { tryAwaitRelease() } finally { hold(false) } },
            )
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var mode: VideoDrag? = null
                var scale = 1f
                var pinching = false
                var displacement = Offset.Zero
                var ended = false
                while (!ended) {
                    val event = awaitPointerEvent()
                    if (mode == null && event.changes.count { it.pressed } > 1) {
                        pinching = true
                        scale *= event.calculateZoom()
                        event.changes.forEach { it.consume() }
                    }
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    ended = finger?.pressed != true
                    if (!pinching && finger != null && !finger.isConsumed) {
                        displacement = finger.position - down.position
                        if (mode == null && displacement.getDistance() >= viewConfiguration.touchSlop) {
                            mode = videoDragFor(displacement.x, displacement.y, down.position.x < size.width / 2f)
                        }
                        mode?.let {
                            val fraction = when (it) {
                                VideoDrag.SEEK -> displacement.x / size.width.coerceAtLeast(1)
                                else -> -displacement.y / size.height.coerceAtLeast(1)
                            }
                            drag(it, fraction, ended)
                            finger.consume()
                        }
                    }
                }
                if (pinching && (scale < 0.85f || scale > 1.15f)) zoom(scale > 1f)
            }
        })
}
