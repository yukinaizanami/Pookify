package com.blazify.music.discord

import timber.log.Timber
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object DiscordTemplateRenderer {
    private const val TAG = "DiscordSvc"

    fun render(
        template: String,
        title: String,
        artist: String,
        album: String?,
        songId: String = "",
        spotifyId: String = "",
        spotifyName: String = "",
    ): String {
        val effectiveSpotifyName = spotifyName.ifBlank { title }
        val encodedQuery = URLEncoder.encode(
            "$artist $effectiveSpotifyName".trim().ifEmpty { effectiveSpotifyName },
            StandardCharsets.UTF_8.name(),
        )
        val effectiveSpotifyUrl =
            if (spotifyId.isNotBlank()) "${DiscordDefaults.SPOTIFY_TRACK_URL}$spotifyId"
            else "https://open.spotify.com/search/$encodedQuery"
        val result = template
            .replace("{song.name}", title)
            .replace("{song.id}", songId)
            .replace("{spotify.id}", spotifyId)
            .replace("{spotify.name}", effectiveSpotifyName)
            .replace("{spotify.url}", effectiveSpotifyUrl)
            .replace("{artist.name}", artist)
            .replace("{album.name}", album ?: DiscordDefaults.UNKNOWN_ALBUM)
        Timber.tag(TAG).v("render: template=%s -> result=%s", template, result)
        return result
    }

    val PLACEHOLDERS = listOf(
        "{song.name}",
        "{artist.name}",
        "{album.name}",
        "{song.id}",
        "{spotify.name}",
        "{spotify.id}",
        "{spotify.url}",
    )
}
