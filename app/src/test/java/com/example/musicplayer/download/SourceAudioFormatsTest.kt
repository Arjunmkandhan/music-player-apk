package com.example.musicplayer.download

// Context: Exercises real extractor metadata, exact audio choices and playlist coverage without network access.

import com.example.musicplayer.data.youtube.sourceAudioOptions
import com.example.musicplayer.data.youtube.sourceAudioKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod

class SourceAudioFormatsTest {
    private fun stream(
        format: MediaFormat?,
        rate: Int = 128,
        url: String = "https://example.test/music/$format/$rate",
        language: String? = null,
        method: DeliveryMethod = DeliveryMethod.PROGRESSIVE_HTTP,
    ) = AudioStream.Builder().setId("test").setContent(url, true).setMediaFormat(format)
        .setDeliveryMethod(method).setAverageBitrate(rate)
        .setAudioTrackName(language).setAudioTrackId(language).build()

    @Test fun flacOnlyAppearsWhenOfferedAndRetainsTheSourceUrl() {
        val m4a = stream(MediaFormat.M4A)
        val flac = stream(MediaFormat.FLAC, -1)
        assertEquals(listOf("m4a"), sourceAudioOptions(listOf(m4a)).map { it.extension })
        val choices = sourceAudioOptions(listOf(m4a, flac))
        assertEquals(2, choices.size)
        val lossless = choices.single { it.extension == "flac" }
        assertEquals("FLAC", lossless.label)
        assertEquals(flac.content, lossless.streamUrl)
        assertEquals(0, lossless.bitrateKbps)
    }

    @Test fun allExtractorAudioContainersAreRecognizedAndPublishable() {
        val audio = MediaFormat.values().filter { it.mimeType.startsWith("audio/") }
        val options = sourceAudioOptions(audio.map { stream(it) })
        assertEquals(audio.size, options.size)
        assertTrue(options.all { DownloadFilePublisher.supportsExtension(it.extension) })
        assertTrue(options.any { it.extension == "weba" && it.label.contains("Opus") })
        assertTrue(options.any { it.extension == "opus" })
    }

    @Test fun noFabricatedM4aOrPlaylistManifests() {
        assertTrue(sourceAudioOptions(listOf(
            stream(null), stream(MediaFormat.MPEG_4), stream(MediaFormat.FLAC, url = ""),
            stream(MediaFormat.M4A, method = DeliveryMethod.DASH),
            stream(MediaFormat.MP3, url = "file:///track.mp3"),
        )).isEmpty())
    }

    @Test fun bitrateAndLanguageVariantsSurviveAndDuplicateStreamsCollapse() {
        val main = stream(MediaFormat.M4A, language = "Original")
        val dubbed = stream(MediaFormat.M4A, url = "https://example.test/dub", language = "Dubbed")
        val options = sourceAudioOptions(listOf(main, main, dubbed, stream(MediaFormat.M4A, 64)))
        assertEquals(3, options.size)
        assertEquals(3, options.distinctBy { it.id }.size)
        assertTrue(options.any { it.label.contains("Dubbed") })
        val original = options.single { it.label.contains("Original") }
        val request = DownloadRetryRequest(null, original.id, original.kind, original.extension, "Song", original.label)
        assertNull(selectRetryOption(request, sourceAudioOptions(listOf(dubbed))))
    }

    @Test fun coverageCountsEachTrackOnceAndSelectionNeverSilentlyChangesFormat() {
        val first = sourceAudioOptions(listOf(stream(MediaFormat.FLAC), stream(MediaFormat.M4A, 64), stream(MediaFormat.M4A)))
        val second = sourceAudioOptions(listOf(stream(MediaFormat.M4A)))
        val counts = audioCoverage(listOf(audioKeys(first), audioKeys(second)))
        assertEquals(mapOf("flac" to 1, "m4a" to 2), counts)
        assertEquals("flac", selectBatchStream(first, "source:flac")?.sourceAudioKey)
        assertEquals(128, selectBatchStream(first, "source:m4a")?.bitrateKbps)
        assertNull(selectBatchStream(second, "source:flac"))
        assertEquals("m4a", selectBatchStream(second, "prefer:flac")?.extension)
        assertNull(selectBatchStream(second, "source:opus"))
    }

    @Test fun legacyOpusOnlyMigratesToAnUnambiguousMatchingWebmStream() {
        val web = sourceAudioOptions(listOf(stream(MediaFormat.WEBMA_OPUS))).single().copy(id = "weba-opus_251_en_0")
        val old = DownloadRetryRequest(null, "audio_251_2", web.kind, "opus", "Song", "OPUS 160 kbps")
        assertEquals(web, selectRetryOption(old, listOf(web)))
        assertNull(selectRetryOption(old, listOf(web, web.copy(id = "weba-opus_251_fr_1"))))
        assertNull(selectRetryOption(old, listOf(web.copy(id = "weba-opus_250_en_1"))))
        assertEquals(web, selectBatchStream(listOf(web), "opus"))
    }
}
