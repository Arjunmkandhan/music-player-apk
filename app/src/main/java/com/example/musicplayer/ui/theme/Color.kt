package com.example.musicplayer.ui.theme

// Context: Shared theme color definitions.

import androidx.compose.ui.graphics.Color

/**
 * Spotify-inspired semantic palette for Drop.
 *
 * Green is intentionally reserved for primary playback actions and active states.
 * Surface levels mirror the requested dark hierarchy so album artwork remains the
 * most colorful element on browsing screens.
 */

// Brand accents
val SpotifyGreen = Color(0xFF1DB954)
val SpotifyGreenBright = Color(0xFF1ED760)
val SpotifyGreenContainer = Color(0xFF123D27)

// Dark surfaces
val SpotifyBlack = Color(0xFF000000)
val SpotifyBackground = Color(0xFF121212)
val SpotifySurface = Color(0xFF181818)
val SpotifySurfaceElevated = Color(0xFF282828)
val SpotifyOutline = Color(0xFF535353)

// Dark typography
val SpotifyTextPrimary = Color(0xFFFFFFFF)
val SpotifyTextSecondary = Color(0xFFB3B3B3)

// Light theme stays a complete first-class theme, while retaining the brand accent.
val SpotifyLightBackground = Color(0xFFF7F7F7)
val SpotifyLightSurface = Color(0xFFFFFFFF)
val SpotifyLightSurfaceVariant = Color(0xFFECECEC)
val SpotifyLightTextPrimary = Color(0xFF191919)
val SpotifyLightTextSecondary = Color(0xFF5E5E5E)
val SpotifyLightOutline = Color(0xFFD0D0D0)

// Status colors are semantic and do not compete with the brand accent.
val SpotifyError = Color(0xFFCF6679)
