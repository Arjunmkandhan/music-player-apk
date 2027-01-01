package com.example.musicplayer.data.local

// Context: File suffixes shared by download publication, library discovery and player recovery.

// WebM has a dedicated audio-only suffix so rescans keep these files in Songs.
internal val AUDIO_EXTENSIONS = setOf(
    "mp3", "mp2", "flac", "m4a", "wav", "ogg", "opus", "aac", "wma", "weba", "aif", "aiff", "alac",
)
internal val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
