package com.example.musicplayer.data.youtube

// Context: Verifies profile parsing without real Google accounts or network requests.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeAccountRepositoryTest {
    @Test fun channelWithCountsAndHandle() {
        val profile = parseChannel("""
            {"items":[{"snippet":{"title":"Example","customUrl":"@example",
              "thumbnails":{"medium":{"url":"https://example.org/profile"}}},
              "statistics":{"subscriberCount":"2500","videoCount":"42"}}]}
        """)
        assertEquals(ChannelProfile("Example", "@example", "https://example.org/profile", 2500, 42), profile)
    }

    @Test fun respectsHiddenSubscribersAndMissingFields() {
        val profile = parseChannel("""
            {"items":[{"snippet":{"title":"Example"},
              "statistics":{"subscriberCount":"98","hiddenSubscriberCount":true}}]}
        """)
        assertEquals(ChannelProfile("Example", null, null, null, null), profile)
    }

    @Test fun noChannelIsDifferentFromMalformedResponse() {
        assertNull(parseChannel("""{"items":[]}"""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun missingItemsIsNotAValidProfile() {
        parseChannel("""{"error":{}}""")
    }
}
