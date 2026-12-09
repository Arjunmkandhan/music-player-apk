package com.example.musicplayer.download

// Context: Combines compatible audio/video tracks using Android media APIs.

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Lossless MP4 remuxer built purely on Android's framework [MediaExtractor] and [MediaMuxer].
 *
 * Used for high-resolution adaptive YouTube downloads (720p, 1080p, 1440p, 2160p/4K) where
 * NewPipeExtractor returns separate video-only and audio-only streams. No video/audio
 * re-encoding is performed: encoded sample buffers and timestamps are copied directly into a
 * single `MPEG_4` container, keeping CPU usage low and preserving original quality.
 */
object NativeMediaMuxer {
    private const val SAMPLE_BUFFER_SIZE_BYTES = 1 * 1024 * 1024 // 1 MB handles 4K keyframes safely.

    /**
     * Combines the first video track from [videoFile] and first audio track from [audioFile]
     * into [outputFile].
     *
     * Must be called with MP4-compatible codecs (e.g., H.264/AVC or HEVC video + AAC/M4A audio)
     * because [MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4] rejects raw Opus/VP9 elementary tracks
     * on older Android builds.
     *
     * @return `true` if [outputFile] was written cleanly, `false` if extraction or muxing failed.
     */
    suspend fun mux(videoFile: File, audioFile: File, outputFile: File): Boolean =
        withContext(Dispatchers.IO) {
            val videoExtractor = MediaExtractor()
            val audioExtractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var muxerStarted = false
            var completed = false

            try {
                outputFile.parentFile?.mkdirs()
                if (outputFile.exists()) outputFile.delete()

                videoExtractor.setDataSource(videoFile.absolutePath)
                audioExtractor.setDataSource(audioFile.absolutePath)

                val videoTrackIndex = findTrackIndex(videoExtractor, "video/")
                val audioTrackIndex = findTrackIndex(audioExtractor, "audio/")
                if (videoTrackIndex < 0 || audioTrackIndex < 0) return@withContext false

                videoExtractor.selectTrack(videoTrackIndex)
                audioExtractor.selectTrack(audioTrackIndex)

                val videoFormat = videoExtractor.getTrackFormat(videoTrackIndex)
                val audioFormat = audioExtractor.getTrackFormat(audioTrackIndex)

                muxer = MediaMuxer(
                    outputFile.absolutePath,
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                )
                val muxedVideoTrack = muxer.addTrack(videoFormat)
                val muxedAudioTrack = muxer.addTrack(audioFormat)
                muxer.start()
                muxerStarted = true

                val bufferSize = maxOf(
                    SAMPLE_BUFFER_SIZE_BYTES,
                    videoFormat.safeMaxInputSize(),
                    audioFormat.safeMaxInputSize(),
                )
                val buffer = ByteBuffer.allocate(bufferSize)
                val bufferInfo = MediaCodec.BufferInfo()

                copyTrackSamples(videoExtractor, muxer, muxedVideoTrack, buffer, bufferInfo)
                copyTrackSamples(audioExtractor, muxer, muxedAudioTrack, buffer, bufferInfo)
                muxer.stop()
                muxerStarted = false
                completed = true
                true
            } catch (cancelled: CancellationException) {
                runCatching { outputFile.delete() }
                throw cancelled
            } catch (_: Exception) {
                runCatching { outputFile.delete() }
                false
            } finally {
                if (muxerStarted) {
                    runCatching { muxer?.stop() }
                }
                runCatching { muxer?.release() }
                runCatching { videoExtractor.release() }
                runCatching { audioExtractor.release() }
                if (!completed) runCatching { outputFile.delete() }
            }
        }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return index
        }
        return -1
    }

    private suspend fun copyTrackSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo,
    ) {
        while (true) {
            currentCoroutineContext().ensureActive()
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
            val sampleFlags = extractor.sampleFlags
            if (sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) {
                throw IllegalStateException("Encrypted samples cannot be remuxed into this output")
            }
            var muxerFlags = 0
            if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                muxerFlags = muxerFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
            }
            if (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) {
                muxerFlags = muxerFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
            }
            bufferInfo.flags = muxerFlags

            muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
            if (!extractor.advance()) break
        }
    }

    private fun MediaFormat.safeMaxInputSize(): Int =
        if (containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(0)
        } else {
            0
        }
}
