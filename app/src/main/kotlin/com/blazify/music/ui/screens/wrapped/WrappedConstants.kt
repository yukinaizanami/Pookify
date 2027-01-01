/**
 * Blazify Project (C) 2026
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.ui.screens.wrapped

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneId

enum class WrappedPhase {
    BUILDING,
    COOKING,
    READY,
    INSUFFICIENT_DATA,
}

/**
 * Dynamic forever Auto-Year Pookify Wrapped schedule (2027, 2028, 2029, ...):
 * - Tracking Window: Jan 1, Y 00:00:00 -> Nov 15, Y 23:59:59 (user's local timezone)
 * - Cooking Teaser:  Nov 16 -> Nov 30, Y
 * - Wrapped Season:  Dec 1 -> Dec 31, Y
 * - Archive Lock:    Jan 1, Y+1 (previous year becomes read-only archive, fresh year starts)
 */
object WrappedConstants {
    const val MIN_UNIQUE_SONGS = 30
    const val MIN_UNIQUE_ARTISTS = 5
    const val TOP_PLAYLIST_LIMIT = 50
    const val COUNTED_MIN_PLAY_MS = 30_000L

    fun localToday(): LocalDate = LocalDate.now(ZoneId.systemDefault())

    fun year(today: LocalDate = localToday()): Int = today.year

    fun phase(today: LocalDate = localToday()): WrappedPhase =
        when {
            today.monthValue < Month.NOVEMBER.value ||
                (today.month == Month.NOVEMBER && today.dayOfMonth <= 15) -> WrappedPhase.BUILDING
            today.month == Month.NOVEMBER -> WrappedPhase.COOKING
            else -> WrappedPhase.READY
        }

    fun isSeason(today: LocalDate = localToday()): Boolean = today.month == Month.DECEMBER

    fun isVideoSeason(today: LocalDate = localToday()): Boolean = today.month == Month.DECEMBER

    fun trackingStart(year: Int): LocalDateTime = LocalDateTime.of(year, 1, 1, 0, 0, 0)

    fun trackingEnd(year: Int): LocalDateTime = LocalDateTime.of(year, 11, 15, 23, 59, 59)

    fun generationDate(year: Int): LocalDateTime = LocalDateTime.of(year, 12, 1, 0, 0, 0)

    fun availableUntil(year: Int): LocalDateTime = LocalDateTime.of(year, 12, 31, 23, 59, 59)

    fun autoPlaylistName(year: Int): String = "Your Top Songs $year"

    fun playlistName(year: Int): String = autoPlaylistName(year)

    fun youtubePlaybackUrl(songId: String): String = "https://music.youtube.com/watch?v=$songId"

    fun start(year: Int): LocalDateTime = trackingStart(year)

    fun end(year: Int): LocalDateTime = availableUntil(year)
}
