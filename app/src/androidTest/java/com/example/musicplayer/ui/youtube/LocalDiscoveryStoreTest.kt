package com.example.musicplayer.ui.youtube

// Context: Device-level SQLite persistence, opt-in recording and deletion.

import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.data.youtube.LocalDiscoveryStore
import com.example.musicplayer.data.youtube.YouTubeVideoItem
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LocalDiscoveryStoreTest {
    @Test fun historyIsOptInAndPreferencesPersist() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val file = File(context.cacheDir, "discovery-test-${UUID.randomUUID()}.db")
            try {
                val store = LocalDiscoveryStore(file)
                val video = YouTubeVideoItem("abcdefghijk", "https://www.youtube.com/watch?v=abcdefghijk",
                    "Test video", "Test channel", 30L, 0L, "")
                assertFalse(store.snapshot().historyEnabled)
                assertTrue(store.record(video).history.isEmpty())
                store.setHomeTopic("Programming")
                store.setHistoryEnabled(true)
                assertEquals(1, store.record(video).history.size)
                assertEquals(1, store.record(video).history.size)
                val reopened = LocalDiscoveryStore(file)
                assertEquals("Programming", reopened.snapshot().homeTopic)
                assertEquals(video.videoId, reopened.snapshot().history.single().videoId)
                reopened.setHistoryEnabled(false)
                assertEquals(1, reopened.record(video.copy(videoId = "ABCDEFGHIJK")).history.size)
                assertTrue(reopened.clearHistory().history.isEmpty())
                assertFalse(reopened.snapshot().historyEnabled)
            } finally {
                file.delete()
            }
        }
    }
}
