package com.example.musicplayer.data.local

// Context: Converts persisted Room values to and from domain types.

import androidx.room.TypeConverter
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobKind
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.source.SourceProvider

/** Room converters kept at the database boundary so domain models stay Kotlin-native. */
class Converters {
    @TypeConverter
    fun mediaTypeToString(value: MediaType): String = value.name

    @TypeConverter
    fun stringToMediaType(value: String): MediaType = MediaType.valueOf(value)

    @TypeConverter
    fun sourceProviderToString(value: SourceProvider): String = value.name

    @TypeConverter
    fun stringToSourceProvider(value: String): SourceProvider = SourceProvider.valueOf(value)

    @TypeConverter
    fun entryStateToString(value: DynamicPlaylistEntryState): String = value.name

    @TypeConverter
    fun stringToEntryState(value: String): DynamicPlaylistEntryState =
        DynamicPlaylistEntryState.valueOf(value)

    @TypeConverter
    fun batchJobKindToString(value: BatchJobKind): String = value.name

    @TypeConverter
    fun stringToBatchJobKind(value: String): BatchJobKind = BatchJobKind.valueOf(value)

    @TypeConverter
    fun batchJobStatusToString(value: BatchJobStatus): String = value.name

    @TypeConverter
    fun stringToBatchJobStatus(value: String): BatchJobStatus = BatchJobStatus.valueOf(value)

    @TypeConverter
    fun batchJobItemStatusToString(value: BatchJobItemStatus): String = value.name

    @TypeConverter
    fun stringToBatchJobItemStatus(value: String): BatchJobItemStatus =
        BatchJobItemStatus.valueOf(value)
}
