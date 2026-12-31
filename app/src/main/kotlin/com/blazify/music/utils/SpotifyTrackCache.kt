package com.blazify.music.utils

import android.content.Context
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    private val JUNK_SUFFIX =
        Regex("""\s*(?:\[(?:[^\[\]]*(?:lyrics?|official|video|audio|hd|4k|hq|mv|x)[^\[\]]*)]|\((?:[^()]*(?:lyrics?|official|video|audio|visualizer|hd|4k|hq|mv)[^()]*)\))""", RegexOption.IGNORE_CASE)

    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient(CIO) {
            install(HttpTimeout) {
                requestTimeoutMillis = 6_000L
                connectTimeoutMillis = 4_000L
                socketTimeoutMillis = 6_000L
            }
            expectSuccess = false
        }
    }
    private val memory = ConcurrentHashMap<String, Entry>()
    private val spotifyLookupAttempted = ConcurrentHashMap.newKeySet<String>()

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

    fun cleanTrackQuery(artist: String, title: String): String {
        val cleanArtist = artist.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "").trim()
        val cleanTitle = title.replace(JUNK_SUFFIX, "").trim()
        return "$cleanArtist $cleanTitle".trim().ifEmpty { title.ifBlank { cleanArtist } }
    }

    /**
     * Spotify's web search path (`/search/<query>`) treats `+` as a literal character
     * instead of a space, so we must encode spaces as `%20`.
     */
    fun encodeSpotifySearchUrl(artist: String, title: String): String {
        val q = cleanTrackQuery(artist, title)
        val encodedPath = URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        return "https://open.spotify.com/search/$encodedPath"
    }

    /**
     * Best-effort public MusicBrainz recording lookup for an official Spotify track URL/ID
     * so `Listen on Spotify` can deep-link directly to `https://open.spotify.com/track/<id>`.
     */
    suspend fun resolveSpotifyTrackId(
        songId: String,
        artist: String,
        title: String,
    ): String? {
        if (songId.isBlank() || title.isBlank()) return null
        memory[songId]?.spotifyId?.takeIf { it.isNotBlank() }?.let { return it }
        if (!spotifyLookupAttempted.add(songId)) return null

        val cleanTitle = title.replace(JUNK_SUFFIX, "").trim().ifBlank { title }
        val cleanArtist = artist.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "").trim()
        val luceneQuery = buildString {
            append("recording:\"")
            append(cleanTitle.replace("\"", ""))
            append('"')
            if (cleanArtist.isNotBlank() && cleanArtist != "Unknown Artist") {
                append(" AND artist:\"")
                append(cleanArtist.replace("\"", ""))
                append('"')
            }
        }
        return runCatching {
            val encoded = URLEncoder.encode(luceneQuery, "UTF-8")
            val body =
                client
                    .get("https://musicbrainz.org/ws/2/recording?query=$encoded&inc=url-rels&fmt=json&limit=3") {
                        header("User-Agent", "Pookify/0.0.8 (https://github.com/yukinaizanami/Pookify)")
                        header("Accept", "application/json")
                    }.bodyAsText()
            val match = TRACK_LINK.find(body)?.groupValues?.getOrNull(1)
                ?: return@runCatching null
            put(
                songId = songId,
                spotifyId = match,
                spotifyName = cleanTitle,
                artists = cleanArtist,
            )
            match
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
