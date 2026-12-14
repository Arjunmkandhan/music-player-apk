package com.example.musicplayer

// Context: Application startup and shared dependency initialization.

import android.app.Application
import android.util.Log
import com.example.musicplayer.download.BatchJobRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Process-wide Application entry point.
 * Repairs the Room-commit/WorkManager-enqueue crash window on startup.
 * Remote extractors initialize only when requested.
 */
class MusicPlayerApplication : Application() {
    private companion object {
        const val TAG = "MusicPlayerApplication"
    }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                BatchJobRepository(this@MusicPlayerApplication).enqueuePendingJobs()
            } catch (error: Exception) {
                Log.e(TAG, "Could not reconcile pending playlist batch jobs", error)
            }
        }
    }
}
