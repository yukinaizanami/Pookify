package com.blazify.music.discord

import com.blazify.music.utils.SpotifyTrackCache
import timber.log.Timber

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
        pookifyUrl: String = "",
    ): String {
        val effectiveSpotifyName = spotifyName.ifBlank { title }
        val validSpotifyId = spotifyId.takeIf { it.length == 22 }.orEmpty()
        val effectiveSpotifyUrl =
            if (validSpotifyId.isNotEmpty()) "${DiscordDefaults.SPOTIFY_TRACK_URL}$validSpotifyId"
            else SpotifyTrackCache.encodeSpotifySearchUrl(artist, effectiveSpotifyName)
        val effectivePookifyUrl = pookifyUrl.ifBlank {
            if (songId.length == 11 && !songId.startsWith("LOCAL_")) {
                "${DiscordDefaults.POOKIFY_PLAY_BASE_URL}?v=$songId"
            } else {
                DiscordDefaults.POOKIFY_PLAY_BASE_URL
            }
        }
        val result = template
            // Support both https://open.spotify.com/track/{spotify.id} and {song.id} seamlessly
            .replace("https://open.spotify.com/track/{spotify.id}", effectiveSpotifyUrl)
            .replace("http://open.spotify.com/track/{spotify.id}", effectiveSpotifyUrl)
            .replace("https://open.spotify.com/track/{song.id}", effectiveSpotifyUrl)
            .replace("http://open.spotify.com/track/{song.id}", effectiveSpotifyUrl)
            .replace("{song.name}", title)
            .replace("{song.id}", songId)
            .replace("{pookify.url}", effectivePookifyUrl)
            .replace("{get.pookify}", DiscordDefaults.POOKIFY_GITHUB_URL)
            .replace("{pookify.get}", DiscordDefaults.POOKIFY_GITHUB_URL)
            .replace("{spotify.id}", validSpotifyId)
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
        "{pookify.url}",
        "{get.pookify}",
        "{spotify.name}",
        "{spotify.id}",
        "{spotify.url}",
    )
}
