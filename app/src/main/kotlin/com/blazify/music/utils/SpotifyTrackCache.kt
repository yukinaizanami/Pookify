package com.blazify.music.utils

import android.content.Context
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight persistent cache mapping local/YouTube song IDs to official
 * Spotify track metadata (track ID + song name), populated when importing
 * Spotify playlists or when linking a song manually via Spotify URL/ID.
 *
 * Only stores public metadata (no audio downloads or DRM circumvention).
 */
object SpotifyTrackCache {
    @Serializable
    data class Entry(
        val spotifyId: String = "",
        val spotifyName: String = "",
        val artists: String = "",
        val appleMusicUrl: String = "",
    )

    private const val PREFS_NAME = "pookify_spotify_meta"
    private const val KEY_MAP = "track_map_json"
    private const val MAX_ENTRIES = 2000

    private val TRACK_LINK =
        Regex("""(?:open\.spotify\.com/(?:intl-[a-z-]+/)?track/|spotify:track:)([A-Za-z0-9]{22})""")
    private val BARE_ID = Regex("""^[A-Za-z0-9]{22}$""")

    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy { HttpClient(CIO) }
    private val memory = ConcurrentHashMap<String, Entry>()

    @Volatile
    private var initialized = false

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        if (initialized) return
        val ctx = context.applicationContext
        appContext = ctx
        initialized = true
        runCatching {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_MAP, null)
            if (!raw.isNullOrBlank()) {
                val decoded = json.decodeFromString<Map<String, Entry>>(raw)
                memory.putAll(decoded)
            }
        }
    }

    fun get(songId: String?): Entry? {
        if (songId.isNullOrBlank()) return null
        return memory[songId]
    }

    fun put(
        songId: String,
        spotifyId: String,
        spotifyName: String,
        artists: String = "",
    ) {
        if (songId.isBlank() || (spotifyId.isBlank() && spotifyName.isBlank())) return
        if (memory.size >= MAX_ENTRIES && !memory.containsKey(songId)) {
            memory.keys.firstOrNull()?.let { memory.remove(it) }
        }
        val existing = memory[songId]
        memory[songId] = Entry(
            spotifyId = spotifyId.trim(),
            spotifyName = spotifyName.trim(),
            artists = artists.trim(),
            appleMusicUrl = existing?.appleMusicUrl.orEmpty(),
        )
        persist()
    }

    /**
     * Resolves and caches a direct Apple Music track link (`https://music.apple.com/...`)
     * via the public iTunes Search API so Discord links redirect directly into Apple Music.
     */
    suspend fun resolveAppleMusicUrl(
        songId: String,
        artist: String,
        title: String,
    ): String? {
        if (songId.isBlank() || title.isBlank()) return null
        memory[songId]?.appleMusicUrl?.takeIf { it.isNotBlank() }?.let { return it }
        return runCatching {
            val query = URLEncoder.encode("$artist $title".trim(), "UTF-8")
            val body =
                client
                    .get("https://itunes.apple.com/search?term=$query&entity=song&limit=1") {
                        header("Accept", "application/json")
                    }.bodyAsText()
            val payload = json.decodeFromString<ITunesSearchResponse>(body)
            val url = payload.results.firstOrNull()?.trackViewUrl
                ?.takeIf { it.startsWith("https://music.apple.com/") }
                ?: return null
            val existing = memory[songId]
            memory[songId] = Entry(
                spotifyId = existing?.spotifyId.orEmpty(),
                spotifyName = existing?.spotifyName?.ifBlank { title } ?: title,
                artists = existing?.artists?.ifBlank { artist } ?: artist,
                appleMusicUrl = url,
            )
            persist()
            url
        }.getOrNull()
    }

    fun remove(songId: String) {
        if (memory.remove(songId) != null) persist()
    }

    fun parseTrackId(input: String): String? {
        val trimmed = input.trim()
        TRACK_LINK.find(trimmed)?.let { return it.groupValues[1] }
        if (BARE_ID.matches(trimmed)) return trimmed
        return null
    }

    /**
     * Resolves a Spotify track's official public title from Spotify's oEmbed endpoint
     * using only a valid track URL or 22-character Spotify track ID.
     */
    suspend fun fetchPublicTrackName(trackId: String): Result<String> =
        runCatching {
            val encoded = URLEncoder.encode("https://open.spotify.com/track/$trackId", "UTF-8")
            val body =
                client
                    .get("https://open.spotify.com/oembed?url=$encoded") {
                        header("Accept", "application/json")
                    }.bodyAsText()
            val payload = json.decodeFromString<OEmbedResponse>(body)
            payload.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("Spotify returned no song name for $trackId")
        }

    private fun persist() {
        val ctx = appContext ?: return
        runCatching {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_MAP, json.encodeToString(memory.toMap())).apply()
        }
    }

    @Serializable
    private data class OEmbedResponse(
        val title: String? = null,
    )

    @Serializable
    private data class ITunesSearchResponse(
        val results: List<ITunesTrack> = emptyList(),
    )

    @Serializable
    private data class ITunesTrack(
        val trackViewUrl: String? = null,
    )
}
