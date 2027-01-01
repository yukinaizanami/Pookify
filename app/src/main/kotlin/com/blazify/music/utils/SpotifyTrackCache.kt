package com.blazify.music.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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
    private val normalizedIndex = ConcurrentHashMap<String, Entry>()
    private val spotifyLookupAttempted = ConcurrentHashMap.newKeySet<String>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistQueued = AtomicBoolean(false)
    private val mbMutex = Mutex()
    @Volatile
    private var lastMbRequestMs = 0L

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
                decoded.values.forEach(::indexNormalized)
            }
        }
    }

    private fun indexNormalized(entry: Entry) {
        val key = normalizeMetaKey(entry.artists, entry.spotifyName)
        if (key.isNotBlank() && entry.spotifyId.length == 22) {
            normalizedIndex[key] = entry
        }
    }

    internal fun normalizeMetaKey(artist: String, title: String): String {
        val cleaned = cleanTrackQuery(artist, title).lowercase()
            .replace(Regex("""[^a-z0-9\p{L}]+"""), " ")
            .trim()
        return cleaned
    }

    fun get(
        songId: String?,
        artist: String = "",
        title: String = "",
    ): Entry? {
        if (!songId.isNullOrBlank()) {
            memory[songId]?.let { return it }
        }
        if (title.isNotBlank()) {
            val key = normalizeMetaKey(artist, title)
            if (key.isNotBlank()) {
                normalizedIndex[key]?.let { return it }
            }
        }
        return null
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
        val updated = Entry(
            spotifyId = spotifyId.trim(),
            spotifyName = spotifyName.trim(),
            artists = artists.trim(),
            appleMusicUrl = existing?.appleMusicUrl.orEmpty(),
        )
        memory[songId] = updated
        indexNormalized(updated)
        schedulePersist()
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
            schedulePersist()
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
     * Multi-source public Spotify Track ID & metadata recognizer:
     * 1) Checks in-memory / persistent cache and normalized artist+title index
     * 2) Queries MusicBrainz recording URL relations (`open.spotify.com/track/<id>`)
     * 3) Falls back to Wikidata P2207 Spotify track ID property
     * 4) Also normalizes canonical title/artist via iTunes Search when unlinked
     */
    /** Paces MusicBrainz requests cleanly (~1 req/sec) across all export/metadata callers. */
    suspend fun throttleMusicBrainz() {
        mbMutex.withLock {
            val waitMs = 1_100L - (System.currentTimeMillis() - lastMbRequestMs)
            if (waitMs > 0) delay(waitMs)
            lastMbRequestMs = System.currentTimeMillis()
        }
    }

    suspend fun resolveSpotifyTrackId(
        songId: String,
        artist: String,
        title: String,
        retryIfMissed: Boolean = false,
    ): String? {
        if (songId.isBlank() || title.isBlank()) return null
        get(songId, artist, title)?.spotifyId?.takeIf { it.length == 22 }?.let { cachedId ->
            if (memory[songId] == null) {
                val meta = get(songId, artist, title)!!
                put(songId, cachedId, meta.spotifyName.ifBlank { title }, meta.artists.ifBlank { artist })
            }
            return cachedId
        }
        if (!retryIfMissed && !spotifyLookupAttempted.add(songId)) return null

        val cleanTitle = title.replace(JUNK_SUFFIX, "").trim().ifBlank { title }
        val cleanArtist = artist.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "").trim()

        // 1. MusicBrainz recording url-rels lookup (paced to ~1 req/s so batch exports avoid 503)
        throttleMusicBrainz()
        val mbId = runCatching {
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
            val encoded = URLEncoder.encode(luceneQuery, "UTF-8")
            val body =
                client
                    .get("https://musicbrainz.org/ws/2/recording?query=$encoded&inc=url-rels&fmt=json&limit=4") {
                        header("User-Agent", "Pookify/0.0.20 (https://github.com/yukinaizanami/Pookify)")
                        header("Accept", "application/json")
                    }.bodyAsText()
            TRACK_LINK.find(body)?.groupValues?.getOrNull(1)
        }.getOrNull()

        if (!mbId.isNullOrBlank()) {
            val officialName = fetchPublicTrackName(mbId).getOrNull() ?: cleanTitle
            put(songId = songId, spotifyId = mbId, spotifyName = officialName, artists = cleanArtist)
            return mbId
        }

        // 2. Wikidata P2207 lookup by track title (verified against artist in description/label)
        val wdId = runCatching {
            val searchEncoded = URLEncoder.encode(cleanTitle, "UTF-8")
            val searchBody = client.get(
                "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$searchEncoded&language=en&format=json&limit=6",
            ) {
                header("User-Agent", "Pookify/0.0.10 (https://github.com/yukinaizanami/Pookify)")
                header("Accept", "application/json")
            }.bodyAsText()
            val searchArr = json.parseToJsonElement(searchBody).jsonObject["search"]?.jsonArray ?: return@runCatching null
            val firstWordArtist = cleanArtist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim()?.lowercase().orEmpty()
            val candidateQids = searchArr.mapNotNull { elem ->
                val obj = elem.jsonObject
                val qid = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val desc = obj["description"]?.jsonPrimitive?.content?.lowercase().orEmpty()
                val label = obj["label"]?.jsonPrimitive?.content?.lowercase().orEmpty()
                val looksMusic = desc.contains("song") || desc.contains("single") || desc.contains("track") ||
                    (firstWordArtist.isNotBlank() && desc.contains(firstWordArtist))
                if (looksMusic && label.contains(cleanTitle.lowercase().take(12))) qid else null
            }
            if (candidateQids.isEmpty()) return@runCatching null
            val entsBody = client.get(
                "https://www.wikidata.org/w/api.php?action=wbgetentities&ids=${candidateQids.joinToString("|")}&props=claims&format=json",
            ) {
                header("User-Agent", "Pookify/0.0.10 (https://github.com/yukinaizanami/Pookify)")
                header("Accept", "application/json")
            }.bodyAsText()
            val entities = json.parseToJsonElement(entsBody).jsonObject["entities"]?.jsonObject ?: return@runCatching null
            for (qid in candidateQids) {
                val p2207 = entities[qid]?.jsonObject?.get("claims")?.jsonObject?.get("P2207")?.jsonArray ?: continue
                val rawId = p2207.firstOrNull()?.jsonObject?.get("mainsnak")?.jsonObject
                    ?.get("datavalue")?.jsonObject?.get("value")?.jsonPrimitive?.content
                if (rawId != null && BARE_ID.matches(rawId)) return@runCatching rawId
            }
            null
        }.getOrNull()

        if (!wdId.isNullOrBlank()) {
            val officialName = fetchPublicTrackName(wdId).getOrNull() ?: cleanTitle
            put(songId = songId, spotifyId = wdId, spotifyName = officialName, artists = cleanArtist)
            return wdId
        }

        // 3. Canonical metadata normalization via iTunes Search so clean search works reliably
        runCatching {
            val query = URLEncoder.encode("$cleanArtist $cleanTitle".trim(), "UTF-8")
            val body = client.get(
                "https://itunes.apple.com/search?term=$query&country=US&media=music&entity=song&limit=1",
            ) {
                header("Accept", "application/json")
            }.bodyAsText()
            val payload = json.decodeFromString<ITunesSearchResponse>(body)
            val hit = payload.results.firstOrNull()
            if (hit?.trackName != null && memory[songId]?.spotifyName.isNullOrBlank()) {
                val existing = memory[songId]
                memory[songId] = Entry(
                    spotifyId = existing?.spotifyId.orEmpty(),
                    spotifyName = hit.trackName.trim(),
                    artists = hit.artistName?.trim()?.ifBlank { cleanArtist } ?: cleanArtist,
                    appleMusicUrl = hit.trackViewUrl?.takeIf { it.startsWith("https://music.apple.com/") }
                        ?: existing?.appleMusicUrl.orEmpty(),
                )
                schedulePersist()
            }
        }
        return null
    }

    /**
     * Resolves any cached/public Spotify Track ID for [songId], opens it directly inside the
     * Spotify app (`spotify:track:<id>` / `spotify:search:<query>` with `https://open.spotify.com` fallback),
     * and invokes [onIdResolved] if a new Spotify ID was learned.
     */
    fun openOnSpotify(
        context: Context,
        songId: String,
        artist: String,
        title: String,
        scope: CoroutineScope,
        onIdResolved: (() -> Unit)? = null,
    ) {
        init(context)
        val cached = get(songId, artist, title)
        val knownId = cached?.spotifyId?.takeIf { it.length == 22 }
        if (knownId != null) {
            launchSpotifyTarget(context, trackId = knownId, artist = artist, title = cached.spotifyName.ifBlank { title })
            return
        }
        scope.launch {
            val resolvedId = withTimeoutOrNull(1_400L) {
                resolveSpotifyTrackId(songId, artist, title)
            }
            val meta = get(songId, artist, title)
            if (resolvedId != null) {
                onIdResolved?.invoke()
            }
            withContext(Dispatchers.Main) {
                launchSpotifyTarget(
                    context = context,
                    trackId = resolvedId,
                    artist = artist,
                    title = meta?.spotifyName?.ifBlank { title } ?: title,
                )
            }
        }
    }

    fun launchSpotifyTarget(
        context: Context,
        trackId: String?,
        artist: String,
        title: String,
    ) {
        val validId = trackId?.takeIf { it.length == 22 }
        val cleanQuery = cleanTrackQuery(artist, title)
        val schemeUri = if (validId != null) {
            Uri.parse("spotify:track:$validId")
        } else {
            Uri.parse("spotify:search:${Uri.encode(cleanQuery)}")
        }
        val appIntent = Intent(Intent.ACTION_VIEW, schemeUri).apply {
            setPackage("com.spotify.music")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(appIntent) }.isSuccess) return

        val webUrl = if (validId != null) {
            "https://open.spotify.com/track/$validId"
        } else {
            encodeSpotifySearchUrl(artist, title)
        }
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(webIntent) }
    }

    fun remove(songId: String) {
        val removed = memory.remove(songId)
        if (removed != null) {
            val key = normalizeMetaKey(removed.artists, removed.spotifyName)
            if (key.isNotBlank() && normalizedIndex[key]?.spotifyId == removed.spotifyId) {
                normalizedIndex.remove(key)
            }
            schedulePersist()
        }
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

    private fun schedulePersist() {
        val ctx = appContext ?: return
        if (!persistQueued.compareAndSet(false, true)) return
        ioScope.launch {
            delay(250L)
            persistQueued.set(false)
            runCatching {
                val snapshot = memory.toMap()
                val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_MAP, json.encodeToString(snapshot)).apply()
            }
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
        val trackName: String? = null,
        val artistName: String? = null,
    )
}
