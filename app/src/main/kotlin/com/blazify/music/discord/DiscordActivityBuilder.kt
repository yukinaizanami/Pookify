package com.blazify.music.discord

import com.blazify.music.db.entities.Song
import com.blazify.music.utils.SpotifyTrackCache
import timber.log.Timber
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object DiscordActivityBuilder {
    private const val TAG = "DiscordSvc"

    fun build(
        song: Song,
        artistName: String,
        albumName: String?,
        artistThumbnail: String?,
        songTitle: String,
        startTimestamp: Long,
        endTimestamp: Long?,
        advancedMode: Boolean,
        activityType: Int = DiscordActivity.TYPE_LISTENING,
        activityName: String? = null,
        stateTemplate: String = DiscordDefaults.STATE_TEMPLATE,
        detailsTemplate: String = DiscordDefaults.DETAILS_TEMPLATE,
        btn1Enabled: Boolean = true,
        btn1Label: String = DiscordDefaults.BUTTON1_LABEL,
        btn1Url: String = DiscordDefaults.BUTTON1_URL_TEMPLATE,
        btn2Enabled: Boolean = true,
        btn2Label: String = DiscordDefaults.BUTTON2_LABEL,
        btn2Url: String = DiscordDefaults.BUTTON2_URL,
        spotifyId: String = "",
        spotifyName: String = "",
        useSpotifyMeta: Boolean = false,
        showSpotifyId: Boolean = false,
        listenPlatform: String = "pookify",
        appleMusicUrl: String = "",
        isPlaying: Boolean = true,
    ): DiscordActivity {
        val rawState: String
        val details: String?
        val renderedBtn1Label: String?
        val renderedBtn1Url: String?
        val renderedBtn2Label: String?
        val renderedBtn2Url: String?
        val displayTitle = if (useSpotifyMeta && spotifyName.isNotBlank()) spotifyName else songTitle
        val validSpotifyId = spotifyId.trim().takeIf { it.matches(SPOTIFY_ID_REGEX) }.orEmpty()
        val cleanQuery = SpotifyTrackCache.cleanTrackQuery(artistName, displayTitle)
        val encodedQuery = URLEncoder.encode(cleanQuery, StandardCharsets.UTF_8.name())
        val hasValidYtId = !song.song.isLocal && song.song.id.length == 11 &&
            !song.song.id.startsWith("LOCAL_")
        val pookifyPlayUrl = buildPookifyPlayUrl(
            videoId = if (hasValidYtId) song.song.id else null,
            query = cleanQuery,
            title = displayTitle.trim(),
            artist = artistName.trim(),
        )
        val ytUrl = if (hasValidYtId) {
            "${DiscordDefaults.YOUTUBE_WATCH_URL}${song.song.id}"
        } else {
            "https://music.youtube.com/search?q=$encodedQuery"
        }
        val spotifyUrl = if (validSpotifyId.isNotEmpty()) {
            "${DiscordDefaults.SPOTIFY_TRACK_URL}$validSpotifyId"
        } else {
            SpotifyTrackCache.encodeSpotifySearchUrl(artistName, displayTitle)
        }
        val encodedArtist = URLEncoder.encode(
            artistName.trim().ifEmpty { displayTitle },
            StandardCharsets.UTF_8.name(),
        )
        val appleMusicResolvedUrl = appleMusicUrl.takeIf { it.startsWith("https://") }
            ?: "https://music.apple.com/search?term=$encodedQuery"
        val artistTargetUrl = when {
            listenPlatform == "applemusic" -> "https://music.apple.com/search?term=$encodedArtist"
            listenPlatform == "spotify" || (listenPlatform != "pookify" && useSpotifyMeta && validSpotifyId.isNotEmpty()) ->
                SpotifyTrackCache.encodeSpotifySearchUrl(artistName.ifBlank { displayTitle }, "")
            else -> "https://music.youtube.com/search?q=$encodedArtist"
        }

        val isBothPlatforms = listenPlatform == "both"
        val effectivePlatform = when {
            listenPlatform == "applemusic" -> "applemusic"
            listenPlatform == "spotify" || (!isBothPlatforms && listenPlatform != "pookify" && useSpotifyMeta && validSpotifyId.isNotEmpty()) -> "spotify"
            listenPlatform == "ytmusic" || isBothPlatforms -> "ytmusic"
            else -> "pookify"
        }
        val fallbackBtn1Label = when (effectivePlatform) {
            "spotify" -> "Listen on Spotify"
            "applemusic" -> "Listen on Apple Music"
            "ytmusic" -> "Listen on YouTube Music"
            else -> DiscordDefaults.BUTTON1_LABEL
        }
        val fallbackBtn1Url = when (effectivePlatform) {
            "spotify" -> spotifyUrl
            "applemusic" -> appleMusicResolvedUrl
            "ytmusic" -> ytUrl
            else -> DiscordDefaults.POOKIFY_GET_URL
        }
        val fallbackBtn2Label = if (isBothPlatforms) "Listen on Spotify" else DiscordDefaults.BUTTON2_LABEL
        val fallbackBtn2Url = if (isBothPlatforms) spotifyUrl else pookifyPlayUrl

        if (advancedMode) {
            rawState = DiscordTemplateRenderer.render(
                stateTemplate.ifEmpty { DiscordDefaults.STATE_TEMPLATE },
                displayTitle, artistName, albumName, song.song.id, validSpotifyId, spotifyName, pookifyPlayUrl, ytUrl, appleMusicResolvedUrl
            )
            val baseDetails = DiscordTemplateRenderer.render(
                detailsTemplate.ifEmpty { DiscordDefaults.DETAILS_TEMPLATE },
                displayTitle, artistName, albumName, song.song.id, validSpotifyId, spotifyName, pookifyPlayUrl, ytUrl, appleMusicResolvedUrl
            )
            details = if (showSpotifyId && validSpotifyId.isNotEmpty() && !baseDetails.contains(validSpotifyId)) {
                "$baseDetails • $validSpotifyId"
            } else {
                baseDetails
            }
            renderedBtn1Label = if (btn1Enabled) {
                val usePlatformDefaultLabel = btn1Label.isBlank() ||
                    (btn1Label == DiscordDefaults.BUTTON1_LABEL && effectivePlatform != "pookify")
                if (usePlatformDefaultLabel) {
                    fallbackBtn1Label
                } else {
                    DiscordTemplateRenderer.render(
                        btn1Label,
                        displayTitle, artistName, albumName, song.song.id, validSpotifyId, spotifyName, pookifyPlayUrl, ytUrl, appleMusicResolvedUrl
                    )
                }
            } else null
            renderedBtn1Url = if (btn1Enabled) {
                val usePlatformDefaultUrl = btn1Url.isBlank() ||
                    (btn1Url == DiscordDefaults.BUTTON1_URL_TEMPLATE && effectivePlatform != "pookify") ||
                    (effectivePlatform == "pookify" && btn1Url == DiscordDefaults.BUTTON1_URL_TEMPLATE)
                if (usePlatformDefaultUrl) {
                    fallbackBtn1Url
                } else {
                    val raw = DiscordTemplateRenderer.render(
                        btn1Url,
                        displayTitle, artistName, albumName, song.song.id, validSpotifyId, spotifyName, pookifyPlayUrl, ytUrl, appleMusicResolvedUrl
                    )
                    sanitizeButtonUrl(raw, fallbackBtn1Url, spotifyUrl)
                }
            } else null
            renderedBtn2Label = if (btn2Enabled) {
                val usePlatformDefaultBtn2Label = btn2Label.isBlank() ||
                    (isBothPlatforms && btn2Label == DiscordDefaults.BUTTON2_LABEL)
                if (usePlatformDefaultBtn2Label) {
                    fallbackBtn2Label
                } else {
                    DiscordTemplateRenderer.render(
                        btn2Label,
                        displayTitle, artistName, albumName, song.song.id, validSpotifyId, spotifyName, pookifyPlayUrl, ytUrl, appleMusicResolvedUrl
                    )
                }
            } else null
            renderedBtn2Url = if (btn2Enabled) {
                val usePlatformDefaultBtn2Url = btn2Url.isBlank() ||
                    (btn2Url == DiscordDefaults.BUTTON2_URL)
                if (usePlatformDefaultBtn2Url) {
                    fallbackBtn2Url
                } else {
                    val raw = DiscordTemplateRenderer.render(
                        btn2Url,
                        displayTitle, artistName, albumName, song.song.id, validSpotifyId, spotifyName, pookifyPlayUrl, ytUrl, appleMusicResolvedUrl
                    ).ifBlank { fallbackBtn2Url }
                    sanitizeButtonUrl(raw, fallbackBtn2Url, spotifyUrl)
                }
            } else null
        } else {
            rawState = artistName
            details = if (showSpotifyId && validSpotifyId.isNotEmpty()) {
                "$displayTitle • $validSpotifyId"
            } else {
                displayTitle
            }
            renderedBtn1Label = fallbackBtn1Label
            renderedBtn1Url = fallbackBtn1Url
            renderedBtn2Label = fallbackBtn2Label
            renderedBtn2Url = fallbackBtn2Url
        }
        val state = if (!isPlaying) {
            if (rawState.isBlank()) "Paused" else "Paused • $rawState"
        } else {
            rawState
        }

        val renderedName = if (advancedMode && !activityName.isNullOrEmpty()) {
            DiscordTemplateRenderer.render(
                activityName,
                displayTitle, artistName, albumName, song.song.id, validSpotifyId, spotifyName, pookifyPlayUrl, ytUrl, appleMusicResolvedUrl
            )
        } else {
            activityName?.takeIf { it.isNotEmpty() } ?: "Pookify"
        }

        val primaryTargetUrl = if (effectivePlatform == "pookify" && !advancedMode) {
            pookifyPlayUrl
        } else {
            renderedBtn1Url ?: fallbackBtn1Url
        }
        val result = DiscordActivity(
            activityType = activityType,
            name = renderedName,
            state = state,
            details = details,
            startTimestamp = startTimestamp,
            endTimestamp = endTimestamp,
            largeImage = song.song.thumbnailUrl,
            largeText = albumName,
            smallImage = artistThumbnail,
            smallText = artistName,
            button1Label = renderedBtn1Label,
            button1Url = renderedBtn1Url,
            button2Label = renderedBtn2Label,
            button2Url = renderedBtn2Url,
            detailsUrl = primaryTargetUrl,
            stateUrl = artistTargetUrl,
            largeUrl = primaryTargetUrl,
            statusDisplayType = if (activityType == DiscordActivity.TYPE_LISTENING) 2 else null,
        )

        Timber.tag(TAG).d(
            "build: result — name=%s, type=%d, state=%s, details=%s, btn1=%s, btn2=%s",
            result.name, result.activityType, result.state, result.details,
            result.button1Label?.take(30), result.button2Label?.take(30),
        )

        return result
    }

    private val SPOTIFY_ID_REGEX = Regex("""^[A-Za-z0-9]{22}$""")

    private fun buildPookifyPlayUrl(
        videoId: String?,
        query: String,
        title: String,
        artist: String,
    ): String {
        val encTitle = URLEncoder.encode(title.take(100), StandardCharsets.UTF_8.name())
        val encArtist = URLEncoder.encode(artist.take(80), StandardCharsets.UTF_8.name())
        val url = if (videoId != null) {
            "${DiscordDefaults.POOKIFY_PLAY_BASE_URL}?v=$videoId&t=$encTitle&a=$encArtist"
        } else {
            val encQuery = URLEncoder.encode(query.take(100), StandardCharsets.UTF_8.name())
            "${DiscordDefaults.POOKIFY_PLAY_BASE_URL}?q=$encQuery&t=$encTitle&a=$encArtist"
        }
        return if (url.length <= 512) {
            url
        } else if (videoId != null) {
            "${DiscordDefaults.POOKIFY_PLAY_BASE_URL}?v=$videoId"
        } else {
            "${DiscordDefaults.POOKIFY_PLAY_BASE_URL}?q=${URLEncoder.encode(query.take(100), StandardCharsets.UTF_8.name())}"
        }
    }

    internal fun sanitizeButtonUrl(
        rawUrl: String,
        fallbackUrl: String,
        spotifyFallbackUrl: String,
    ): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return fallbackUrl
        if (trimmed.endsWith("/track/") || trimmed.endsWith("/watch?v=")) {
            return if (trimmed.contains("open.spotify.com")) spotifyFallbackUrl else fallbackUrl
        }
        if (trimmed.startsWith(DiscordDefaults.SPOTIFY_TRACK_URL)) {
            val idPart = trimmed.removePrefix(DiscordDefaults.SPOTIFY_TRACK_URL).substringBefore('?')
            if (idPart.length != 22) {
                return spotifyFallbackUrl
            }
        }
        return trimmed
    }
}
