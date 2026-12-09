package com.example.musicplayer.data.local

// Context: Persists scan completion state across launches.

import android.content.Context

/** Stores scan completion separately from backed-up user settings. */
class LibraryScanStateRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun hasCompletedFullScan(): Boolean =
        preferences.getBoolean(KEY_FULL_SCAN_COMPLETED, false)

    fun markFullScanCompleted() {
        preferences.edit().putBoolean(KEY_FULL_SCAN_COMPLETED, true).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "library_scan_state"
        const val KEY_FULL_SCAN_COMPLETED = "full_scan_completed"
    }
}
