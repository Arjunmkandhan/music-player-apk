package com.example.musicplayer.player

// Context: Queue reconciliation policy for changed playlist ordering.

/**
 * Selects a stable successor when a playlist-owned queue is edited.
 * Media3's next/previous indices are consulted first so shuffle traversal is respected;
 * old timeline order is the fallback when those indices are unavailable or also removed.
 */
internal fun choosePlaylistQueueTargetId(
    oldQueueIds: List<Long>,
    updatedQueueIds: List<Long>,
    currentId: Long?,
    nextIndex: Int,
    previousIndex: Int,
    currentIndex: Int,
): Long? {
    if (updatedQueueIds.isEmpty()) return null
    val updated = updatedQueueIds.toSet()
    if (currentId != null && currentId in updated) return currentId

    val candidates = buildList {
        if (nextIndex in oldQueueIds.indices) add(oldQueueIds[nextIndex])
        for (index in currentIndex + 1 until oldQueueIds.size) add(oldQueueIds[index])
        if (previousIndex in oldQueueIds.indices) add(oldQueueIds[previousIndex])
        for (index in currentIndex - 1 downTo 0) add(oldQueueIds[index])
    }
    return candidates.firstOrNull { it in updated } ?: updatedQueueIds.first()
}
