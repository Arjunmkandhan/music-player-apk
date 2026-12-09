package com.example.musicplayer.download

// Context: Verifies persisted remote playlist preferences.

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.source.SourceProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DynamicPlaylistPreferencesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: AppDatabase

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDatabase() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun sourceOrderAndDynamicSyncPreferencesPersistIndependently() = runBlocking {
        val now = System.currentTimeMillis()
        val playlistId = database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.YOUTUBE,
                remotePlaylistId = "PL-preferences-test",
                canonicalUrl = "https://www.youtube.com/playlist?list=PL-preferences-test",
                displayName = "Preferences Test",
                directoryPath = context.cacheDir.absolutePath + "/preferences-test",
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )

        database.dynamicPlaylistDao().updatePlaylistPreferences(
            playlistId = playlistId,
            orderedEnabled = false,
            dynamicSyncEnabled = true,
            updatedAt = now + 1,
        )

        val saved = database.dynamicPlaylistDao().getPlaylist(playlistId)!!
        assertFalse(saved.orderedEnabled)
        assertTrue(saved.dynamicSyncEnabled)
        assertTrue(saved.updatedAt > now)
    }
}
