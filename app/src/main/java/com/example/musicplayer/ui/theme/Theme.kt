package com.example.musicplayer.ui.theme

// Context: Material 3 theme selection and composition.

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = SpotifyGreen,
    onPrimary = Color.Black,
    primaryContainer = SpotifyGreenContainer,
    onPrimaryContainer = SpotifyGreenBright,
    secondary = SpotifyTextSecondary,
    onSecondary = SpotifyBlack,
    secondaryContainer = SpotifySurfaceElevated,
    onSecondaryContainer = SpotifyTextPrimary,
    tertiary = SpotifyGreenBright,
    background = SpotifyBackground,
    onBackground = SpotifyTextPrimary,
    surface = SpotifySurface,
    onSurface = SpotifyTextPrimary,
    surfaceVariant = SpotifySurfaceElevated,
    onSurfaceVariant = SpotifyTextSecondary,
    surfaceContainer = SpotifyBackground,
    surfaceContainerLow = SpotifyBlack,
    surfaceContainerHigh = SpotifySurfaceElevated,
    surfaceContainerHighest = SpotifySurfaceElevated,
    outline = SpotifyOutline,
    outlineVariant = SpotifySurfaceElevated,
    error = SpotifyError,
    onError = SpotifyBlack,
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF168A40),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4F5DF),
    onPrimaryContainer = Color(0xFF0B3A1B),
    secondary = SpotifyLightTextSecondary,
    onSecondary = Color.White,
    secondaryContainer = SpotifyLightSurfaceVariant,
    onSecondaryContainer = SpotifyLightTextPrimary,
    tertiary = SpotifyGreen,
    background = SpotifyLightBackground,
    onBackground = SpotifyLightTextPrimary,
    surface = SpotifyLightSurface,
    onSurface = SpotifyLightTextPrimary,
    surfaceVariant = SpotifyLightSurfaceVariant,
    onSurfaceVariant = SpotifyLightTextSecondary,
    outline = SpotifyLightOutline,
    outlineVariant = SpotifyLightSurfaceVariant,
    error = Color(0xFFB3261E),
    onError = Color.White,
)

/**
 * App-wide theme. Dark mode is the product default; both palettes are explicit so
 * previews and future appearance settings can opt into light mode safely.
 */
@Composable
fun MusicPlayerTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    // Keep dynamicColor in the signature for compatibility with existing call sites.
    // The app's visual identity must remain stable across OEM wallpaper palettes.
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
