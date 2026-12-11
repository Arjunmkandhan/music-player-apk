package com.example.musicplayer.ui.components

// Context: Animated bounded playback progress drawing.

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** Animated active progress ends exactly at the playhead; the remaining track stays flat. */
@Composable
fun WavyProgressTrack(
    progress: Float,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color,
    inactiveColor: Color,
    strokeWidth: Dp = 3.dp,
) {
    val transition = rememberInfiniteTransition(label = "wavy-progress")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1_200, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "wave-phase",
    )
    val amplitude by animateFloatAsState(
        targetValue = if (isPlaying) 0.22f else 0f,
        animationSpec = tween(220),
        label = "wave-amplitude",
    )
    val fraction = progress.coerceIn(0f, 1f)
    Canvas(modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }) {
        val centerY = size.height / 2f
        val playheadX = size.width * fraction
        val stroke = strokeWidth.toPx()
        drawLine(inactiveColor, Offset(playheadX, centerY), Offset(size.width, centerY), stroke)
        if (playheadX > 0f) {
            val path = Path().apply {
                moveTo(0f, centerY)
                val samples = playheadX.toInt().coerceAtLeast(1)
                val wavelength = (size.width / 7f).coerceAtLeast(1f)
                for (sample in 0..samples) {
                    val x = playheadX * sample / samples
                    val wave = sin(x / wavelength * (2f * PI) + phase).toFloat()
                    lineTo(x, centerY + wave * size.height * amplitude)
                }
            }
            drawPath(path, activeColor, style = Stroke(width = stroke))
        }
        drawCircle(activeColor, radius = stroke * 1.45f, center = Offset(playheadX, centerY))
    }
}
