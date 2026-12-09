package com.example.musicplayer.data.local

// Context: Defines scan coverage and reconciliation eligibility.

import java.io.File

/** Candidate directories for everyday refresh. Full scan covers all other accessible folders. */
internal val QUICK_SCAN_RELATIVE_PATHS = listOf(
    "Music", "Podcasts", "Ringtones", "Alarms", "Notifications", "Audiobooks",
    "Recordings", "Sounds", "Download", "Movies", "DCIM",
    "WhatsApp/Media/WhatsApp Audio", "WhatsApp/Media/WhatsApp Voice Notes",
    "Telegram/Telegram Audio", "Telegram/Telegram Documents",
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio",
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes",
    "Android/media/org.telegram.messenger/Telegram/Telegram Audio",
    "Android/media/org.telegram.messenger/Telegram/Telegram Documents",
)

internal fun quickScanDirectories(root: File): List<File> =
    QUICK_SCAN_RELATIVE_PATHS.map { File(root, it) }
        .filter(File::isDirectory)
        .distinctBy { it.absolutePath }

/** Startup is complete-discovery once, then a bounded scan on later launches. */
internal fun startupScanMode(hasCompletedFullScan: Boolean): LibraryScanMode =
    if (hasCompletedFullScan) LibraryScanMode.QUICK else LibraryScanMode.FULL
