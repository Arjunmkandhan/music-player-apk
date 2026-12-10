package com.example.musicplayer.ui.video

// Context: Applies and restores screen brightness, orientation lock and system bars for video.

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
internal fun VideoWindowEffects(
    activity: ComponentActivity?,
    fullscreen: Boolean,
    orientationLock: Boolean,
    foreground: Boolean,
    pip: Boolean,
    brightness: Float,
) {
    val window = activity?.window
    val initialBrightness = remember(window) { window?.attributes?.screenBrightness ?: -1f }
    DisposableEffect(window, fullscreen, foreground, pip) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (fullscreen && foreground && !pip && bars != null) {
            val insets = ViewCompat.getRootWindowInsets(window.decorView)
            val statusVisible = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) != false
            val navVisible = insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) != false
            val behavior = bars.systemBarsBehavior
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                if (statusVisible) bars.show(WindowInsetsCompat.Type.statusBars())
                if (navVisible) bars.show(WindowInsetsCompat.Type.navigationBars())
                bars.systemBarsBehavior = behavior
            }
        } else onDispose {}
    }
    DisposableEffect(activity, orientationLock, pip) {
        if (activity != null && orientationLock && !pip && !activity.isInMultiWindowMode) {
            val previous = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            onDispose { activity.requestedOrientation = previous }
        } else onDispose {}
    }
    DisposableEffect(window) {
        onDispose {
            if (window != null) window.attributes = window.attributes.apply { screenBrightness = initialBrightness }
        }
    }
    SideEffect {
        val value = if (brightness >= 0f) brightness else initialBrightness
        if (window != null && window.attributes.screenBrightness != value) {
            window.attributes = window.attributes.apply { screenBrightness = value }
        }
    }

}
