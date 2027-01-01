/**
 * Blazify Project (C) 2026
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.ui.screens.wrapped

import com.blazify.innertube.models.AccountInfo
import com.blazify.music.db.entities.Album
import com.blazify.music.db.entities.Artist
import com.blazify.music.db.entities.SongWithStats

data class WrappedAutoStatus(
    val year: Int = WrappedConstants.year(),
    val phase: WrappedPhase = WrappedConstants.phase(),
    val songsListened: Int = 0,
    val targetSongs: Int = WrappedConstants.MIN_UNIQUE_SONGS,
    val uniqueArtistsCount: Int = 0,
    val totalMinutesSoFar: Long = 0L,
    val isGenerated: Boolean = false,
    val isFullWrapped: Boolean = false,
    val isSimulated: Boolean = false,
    val top3Fallback: List<SongWithStats> = emptyList(),
)

data class WrappedState(
    val year: Int = WrappedConstants.year(),
    val availableYears: List<Int> = listOf(WrappedConstants.year()),
    val accountInfo: AccountInfo? = null,
    val totalMinutes: Long = 0,
    val topSongs: List<SongWithStats> = emptyList(),
    val topArtists: List<Artist> = emptyList(),
    val top5Albums: List<Album> = emptyList(),
    val topAlbum: Album? = null,
    val uniqueSongCount: Int = 0,
    val uniqueArtistCount: Int = 0,
    val totalAlbums: Int = 0,
    val isDataReady: Boolean = false,
    val isLocked: Boolean = false,
    val soundStatus: String = "",
    val firstSongTitle: String = "",
    val trackMap: Map<WrappedScreenType, String?> = emptyMap(),
    val playlistCreationState: PlaylistCreationState = PlaylistCreationState.Idle
)
