package com.example.musicplayer.ui.videos

// Context: Checks video ordering and sort direction.

import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class VideosSortTest {
    private fun item(
        id: Long,
        title: String,
        dateAdded: Long,
        size: Long,
        duration: Long,
        width: Int? = null,
        height: Int? = null,
    ) = MediaItemModel(
        id = id,
        filePath = "/storage/emulated/0/Movies/$title.mp4",
        folderPath = "/storage/emulated/0/Movies",
        title = title,
        artist = "",
        album = "",
        durationMs = duration,
        sizeBytes = size,
        dateAddedSec = dateAdded,
        mediaType = MediaType.VIDEO,
        videoWidthPx = width,
        videoHeightPx = height,
    )

    private val videos = listOf(
        item(1, "Bravo", 300, 900, 120_000),
        item(2, "alpha", 100, 400, 60_000),
        item(3, "Charlie", 200, 700, 180_000),
    )

    @Test
    fun customSortUsesSavedOrderAndAppendsUnknownIdsAlphabetically() {
        val result = sortVideos(videos, VideoSortOrder.CUSTOM, VideoSortDirection.DESCENDING, listOf(3, 1))
        assertEquals(listOf(3L, 1L, 2L), result.map { it.id })
    }

    @Test
    fun recentSortSupportsBothDirections() {
        assertEquals(listOf(2L, 3L, 1L), sortVideos(videos, VideoSortOrder.RECENT, VideoSortDirection.ASCENDING).map { it.id })
        assertEquals(listOf(1L, 3L, 2L), sortVideos(videos, VideoSortOrder.RECENT, VideoSortDirection.DESCENDING).map { it.id })
    }

    @Test
    fun sizeSortSupportsBothDirections() {
        assertEquals(listOf(2L, 3L, 1L), sortVideos(videos, VideoSortOrder.SIZE, VideoSortDirection.ASCENDING).map { it.id })
        assertEquals(listOf(1L, 3L, 2L), sortVideos(videos, VideoSortOrder.SIZE, VideoSortDirection.DESCENDING).map { it.id })
    }

    @Test
    fun titleSortSupportsBothDirectionsWithoutCaseSensitivity() {
        assertEquals(listOf(2L, 1L, 3L), sortVideos(videos, VideoSortOrder.TITLE, VideoSortDirection.ASCENDING).map { it.id })
        assertEquals(listOf(3L, 1L, 2L), sortVideos(videos, VideoSortOrder.TITLE, VideoSortDirection.DESCENDING).map { it.id })
    }

    @Test
    fun resolutionSortUsesPixelAreaAndKeepsUnknownDimensionsLastInBothDirections() {
        val withResolution = listOf(
            item(4, "Unknown", 400, 300, 30_000),
            item(5, "Full HD", 500, 500, 30_000, width = 1920, height = 1080),
            item(6, "HD", 600, 400, 30_000, width = 1280, height = 720),
        )
        assertEquals(
            listOf(6L, 5L, 4L),
            sortVideos(withResolution, VideoSortOrder.RESOLUTION, VideoSortDirection.ASCENDING).map { it.id },
        )
        assertEquals(
            listOf(5L, 6L, 4L),
            sortVideos(withResolution, VideoSortOrder.RESOLUTION, VideoSortDirection.DESCENDING).map { it.id },
        )
    }

    @Test
    fun durationSortSupportsBothDirections() {
        assertEquals(listOf(2L, 1L, 3L), sortVideos(videos, VideoSortOrder.DURATION, VideoSortDirection.ASCENDING).map { it.id })
        assertEquals(listOf(3L, 1L, 2L), sortVideos(videos, VideoSortOrder.DURATION, VideoSortDirection.DESCENDING).map { it.id })
    }
}
