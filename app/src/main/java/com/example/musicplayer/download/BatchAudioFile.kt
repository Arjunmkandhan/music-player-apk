package com.example.musicplayer.download

// Context: Checks that a remote download contains a local, non-encrypted audio sample.

import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.LruCache
import java.io.File
import java.io.IOException

internal object BatchAudioFile {
    private data class Stamp(val size: Long, val modified: Long)
    private val verified = LruCache<String, Stamp>(256)

    /** Called on an I/O dispatcher. Repeated playlist reads reuse probes for unchanged files. */
    fun hasAudio(file: File): Boolean {
        if (!isReadableNonEmptyMediaFile(file.path)) return false
        val stamp = Stamp(file.length(), file.lastModified())
        if (verified.get(file.path) == stamp) return true
        val extractor = MediaExtractor()
        return try {
            file.inputStream().use { extractor.setDataSource(it.fd) }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return false
            extractor.selectTrack(track)
            val readable = extractor.sampleTrackIndex == track &&
                (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) == 0
            if (readable) verified.put(file.path, stamp)
            readable
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        } finally {
            extractor.release()
        }
    }
}
