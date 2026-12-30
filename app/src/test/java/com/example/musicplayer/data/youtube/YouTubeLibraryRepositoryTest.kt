package com.example.musicplayer.data.youtube

// Context: Verify account-library resource identifiers and pagination without live credentials.

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class YouTubeLibraryRepositoryTest {
    @Test fun playlistItemsKeepOccurrenceIdSeparateFromVideoId() {
        val root = JsonParser.parseString("""{"nextPageToken":"next","items":[{"id":"occurrence","snippet":{"title":"Video","resourceId":{"videoId":"abcdefghijk"}}}]}""").asJsonObject
        val page = parseLibraryPage(LibrarySection.PLAYLIST_ITEMS, root)
        assertEquals("next", page.next)
        assertEquals("occurrence", page.entries.single().id)
        assertEquals("abcdefghijk", page.entries.single().videoId)
    }

    @Test fun subscriptionsKeepSubscriptionIdSeparateFromChannelId() {
        val root = JsonParser.parseString("""{"items":[{"id":"subscription","snippet":{"title":"Channel","resourceId":{"channelId":"UC1234567890123456789012"}}}]}""").asJsonObject
        val entry = parseLibraryPage(LibrarySection.SUBSCRIPTIONS, root).entries.single()
        assertEquals("subscription", entry.id)
        assertEquals("UC1234567890123456789012", entry.channelId)
        assertTrue(validChannelId(entry.channelId!!))
        assertFalse(validVideoId("not a valid id"))
    }

    @Test fun ownedPlaylistsKeepPrivacyAndOptionalLanguage() {
        val root = JsonParser.parseString("""{"items":[{"id":"PLid","snippet":{"title":"Private","description":"desc","defaultLanguage":"en"},"status":{"privacyStatus":"private"}}]}""").asJsonObject
        val entry = parseLibraryPage(LibrarySection.PLAYLISTS, root).entries.single()
        assertEquals("private", entry.privacy)
        assertEquals("en", entry.defaultLanguage)
        assertNull(entry.videoId)
    }
}
