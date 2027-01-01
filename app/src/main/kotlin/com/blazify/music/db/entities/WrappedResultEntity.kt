package com.blazify.music.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "wrapped_results")
data class WrappedResultEntity(
    @PrimaryKey val year: Int,
    val userId: String = "local",
    val totalMinutes: Long = 0L,
    val topSongs: String = "[]",
    val topArtists: String = "[]",
    val soundStatus: String = "Building",
    val firstSong: String = "",
    val uniqueSongCount: Int = 0,
    val uniqueArtistCount: Int = 0,
    val topSongName: String = "",
    val topArtistName: String = "",
    val topArtistThumb: String = "",
    val isFullWrapped: Boolean = false,
    val isLocked: Boolean = false,
    val generatedAt: Long = 0L,
)
