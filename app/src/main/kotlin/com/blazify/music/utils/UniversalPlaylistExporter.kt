package com.blazify.music.utils

import android.content.Context
import android.os.Environment
import com.blazify.innertube.models.SongItem
import com.blazify.music.db.entities.PlaylistSong
import com.blazify.music.db.entities.Song
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileWriter
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Target music platforms supported by Pookify Universal Playlist Cross-Share & Export.
 */
enum class CrossShareTarget(
    val id: String,
    val label: String,
    val subtitle: String,
    val supportsBatchPlaylistUrl: Boolean = false,
) {
    YOUTUBE_MUSIC(
        id = "youtube_music",
        label = "YouTube Music",
        subtitle = "Instant playable YouTube playlist link + track URLs",
        supportsBatchPlaylistUrl = true,
    ),
    SPOTIFY(
        id = "spotify",
        label = "Spotify",
        subtitle = "Direct track links + TuneMyMusic / Soundiiz CSV",
    ),
    APPLE_MUSIC(
        id = "apple_music",
        label = "Apple Music",
        subtitle = "Resolved Apple Music URLs + ISRC catalog CSV",
    ),
    TIDAL(
        id = "tidal",
        label = "Tidal",
        subtitle = "ISRC-matched CSV + Tidal search links",
    ),
    DEEZER(
        id = "deezer",
        label = "Deezer",
        subtitle = "Direct Deezer track links + ISRC CSV",
    ),
    JIOSAAVN(
        id = "jiosaavn",
        label = "JioSaavn",
        subtitle = "Resolved JioSaavn song URLs + tracklist",
    ),
    GAANA(
        id = "gaana",
        label = "Gaana",
        subtitle = "Gaana song links + universal CSV",
    ),
    AMAZON_MUSIC(
        id = "amazon_music",
        label = "Amazon Music",
        subtitle = "ISRC-enriched CSV + Amazon Music track links",
    ),
    SOUNDCLOUD(
        id = "soundcloud",
        label = "SoundCloud",
        subtitle = "SoundCloud track search links + tracklist",
    ),
    QOBUZ(
        id = "qobuz",
        label = "Qobuz",
        subtitle = "ISRC-matched CSV + Qobuz track search links",
    ),
}

enum class UniversalFileFormat(
    val id: String,
    val label: String,
    val extension: String,
    val mimeType: String,
    val subtitle: String,
) {
    CSV(
        id = "csv",
        label = "Universal CSV (Spotify / Soundiiz / TuneMyMusic)",
        extension = "csv",
        mimeType = "text/csv",
        subtitle = "Title, Artist, Album, Duration, ISRC & target URLs",
    ),
    M3U8(
        id = "m3u8",
        label = "M3U8 Playlist (VLC / Poweramp / Foobar)",
        extension = "m3u8",
        mimeType = "audio/x-mpegurl",
        subtitle = "UTF-8 extended playlist with durations & track URLs",
    ),
    XSPF(
        id = "xspf",
        label = "XSPF XML (Clementine / Strawberry / VLC)",
        extension = "xspf",
        mimeType = "application/xspf+xml",
        subtitle = "Open XML Shareable Playlist Format",
    ),
    TXT(
        id = "txt",
        label = "Plain Tracklist & Links (.txt)",
        extension = "txt",
        mimeType = "text/plain",
        subtitle = "Clean Artist - Title + direct links for sharing anywhere",
    ),
}

data class ExportTrack(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationSec: Int = 0,
    val youtubeId: String = "",
    val isrc: String = "",
    val spotifyUrl: String = "",
    val appleMusicUrl: String = "",
    val deezerUrl: String = "",
    val jiosaavnUrl: String = "",
)

object UniversalPlaylistExporter {
    const val SHARE_HUB_BASE = "https://yukinaizanami.github.io/pookify/share.html"
    private const val YT_WATCH_VIDEOS = "https://www.youtube.com/watch_videos?video_ids="
    private const val YT_BATCH_LIMIT = 50
    private val YT_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    @Serializable
    private data class CompactPayload(
        val n: String,
        val k: List<CompactTrack>,
    )

    @Serializable
    private data class CompactTrack(
        val t: String,
        val a: String = "",
        val al: String = "",
        val d: Int = 0,
        val id: String = "",
        @kotlinx.serialization.SerialName("is") val isrc: String = "",
        val sp: String = "",
        val am: String = "",
        val dz: String = "",
        val js: String = "",
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val client by lazy {
        HttpClient(CIO) {
            install(HttpTimeout) {
                requestTimeoutMillis = 7_000L
                connectTimeoutMillis = 4_000L
                socketTimeoutMillis = 7_000L
            }
            expectSuccess = false
        }
    }

    fun fromSongs(songs: List<Song>): List<ExportTrack> =
        songs.map { s ->
            ExportTrack(
                title = s.title,
                artist = s.artists.joinToString(", ") { it.name },
                album = s.album?.title ?: s.song.albumName.orEmpty(),
                durationSec = s.song.duration.coerceAtLeast(0),
                youtubeId = if (YT_ID_REGEX.matches(s.id)) s.id else "",
            )
        }

    fun fromPlaylistSongs(songs: List<PlaylistSong>): List<ExportTrack> =
        songs.map { ps ->
            val s = ps.song.song
            ExportTrack(
                title = s.title,
                artist = ps.song.artists.joinToString(", ") { it.name },
                album = ps.song.album?.title ?: s.albumName.orEmpty(),
                durationSec = s.duration.coerceAtLeast(0),
                youtubeId = if (YT_ID_REGEX.matches(s.id)) s.id else "",
            )
        }

    fun fromSongItems(items: List<SongItem>): List<ExportTrack> =
        items.map { item ->
            ExportTrack(
                title = item.title,
                artist = item.artists.joinToString(", ") { it.name },
                album = item.album?.name.orEmpty(),
                durationSec = (item.duration ?: 0).coerceAtLeast(0),
                youtubeId = if (YT_ID_REGEX.matches(item.id)) item.id else "",
            )
        }

    fun trackUrl(track: ExportTrack, target: CrossShareTarget): String {
        val q = urlEncode(cleanQuery(track))
        return when (target) {
            CrossShareTarget.YOUTUBE_MUSIC ->
                if (YT_ID_REGEX.matches(track.youtubeId)) {
                    "https://music.youtube.com/watch?v=${track.youtubeId}"
                } else {
                    "https://music.youtube.com/search?q=$q"
                }
            CrossShareTarget.SPOTIFY -> track.spotifyUrl.ifBlank { "https://open.spotify.com/search/$q" }
            CrossShareTarget.APPLE_MUSIC -> track.appleMusicUrl.ifBlank { "https://music.apple.com/search?term=$q" }
            CrossShareTarget.TIDAL -> "https://listen.tidal.com/search?q=$q"
            CrossShareTarget.DEEZER -> track.deezerUrl.ifBlank { "https://www.deezer.com/search/$q" }
            CrossShareTarget.JIOSAAVN -> track.jiosaavnUrl.ifBlank { "https://www.jiosaavn.com/search/song/$q" }
            CrossShareTarget.GAANA -> "https://gaana.com/search/$q"
            CrossShareTarget.AMAZON_MUSIC -> "https://music.amazon.com/search/$q"
            CrossShareTarget.SOUNDCLOUD -> "https://soundcloud.com/search/sounds?q=$q"
            CrossShareTarget.QOBUZ -> "https://play.qobuz.com/search?q=$q"
        }
    }

    /** Generates playable temporary YouTube playlists (up to 50 tracks per URL). */
    fun youtubeBatchPlaylistUrls(tracks: List<ExportTrack>): List<String> {
        val ids = tracks.map { it.youtubeId }.filter { YT_ID_REGEX.matches(it) }.distinct()
        if (ids.isEmpty()) return emptyList()
        return ids.chunked(YT_BATCH_LIMIT).map { chunk -> YT_WATCH_VIDEOS + chunk.joinToString(",") }
    }

    fun isDirectMatch(track: ExportTrack, target: CrossShareTarget): Boolean =
        when (target) {
            CrossShareTarget.YOUTUBE_MUSIC -> YT_ID_REGEX.matches(track.youtubeId)
            CrossShareTarget.SPOTIFY -> track.spotifyUrl.contains("/track/")
            CrossShareTarget.APPLE_MUSIC -> track.appleMusicUrl.contains("music.apple.com/") && !track.appleMusicUrl.contains("/search?")
            CrossShareTarget.DEEZER -> track.deezerUrl.contains("deezer.com/track/")
            CrossShareTarget.JIOSAAVN -> track.jiosaavnUrl.contains("jiosaavn.com/song/")
            else -> track.isrc.isNotBlank()
        }

    /**
     * Resolves direct target-service URLs and ISRCs concurrently using public APIs
     * (Spotify cache / MusicBrainz, iTunes Search API, Deezer API, JioSaavn API).
     */
    suspend fun resolveTracks(
        tracks: List<ExportTrack>,
        target: CrossShareTarget,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<ExportTrack> =
        withContext(Dispatchers.IO) {
            if (tracks.isEmpty()) return@withContext emptyList()
            if (target == CrossShareTarget.YOUTUBE_MUSIC ||
                target == CrossShareTarget.GAANA ||
                target == CrossShareTarget.SOUNDCLOUD
            ) {
                onProgress(tracks.size, tracks.size)
                return@withContext tracks
            }

            val sem = Semaphore(4)
            val completed = AtomicInteger(0)
            coroutineScope {
                tracks.map { track ->
                    async {
                        sem.withPermit {
                            resolveSingleTrack(track, target).also {
                                onProgress(completed.incrementAndGet(), tracks.size)
                            }
                        }
                    }
                }.awaitAll()
            }
        }

    private suspend fun resolveSingleTrack(track: ExportTrack, target: CrossShareTarget): ExportTrack {
        val query = cleanQuery(track)
        if (query.isBlank()) return track
        return when (target) {
            CrossShareTarget.SPOTIFY -> {
                val cached = SpotifyTrackCache.get(track.youtubeId.ifBlank { null }, track.artist, track.title)
                val resolvedId = cached?.spotifyId?.takeIf { it.length == 22 }
                    ?: runCatching {
                        SpotifyTrackCache.resolveSpotifyTrackId(
                            songId = track.youtubeId.ifBlank { query },
                            artist = track.artist,
                            title = track.title,
                            retryIfMissed = true,
                        )
                    }.getOrNull()
                val apple = cached?.appleMusicUrl?.takeIf { it.isNotBlank() } ?: track.appleMusicUrl
                val cleaned = resolvedId?.takeIf { it.length == 22 }?.let { "https://open.spotify.com/track/$it" }.orEmpty()
                track.copy(
                    spotifyUrl = cleaned.ifBlank { track.spotifyUrl },
                    appleMusicUrl = apple,
                )
            }
            CrossShareTarget.APPLE_MUSIC -> {
                val (url, isrc) = lookupAppleMusic(query)
                track.copy(
                    appleMusicUrl = url.ifBlank { track.appleMusicUrl },
                    isrc = track.isrc.ifBlank { isrc },
                )
            }
            CrossShareTarget.DEEZER,
            CrossShareTarget.TIDAL,
            CrossShareTarget.AMAZON_MUSIC,
            CrossShareTarget.QOBUZ -> {
                val (dzUrl, isrc) = lookupDeezer(query)
                val fallbackIsrc = if (isrc.isBlank()) lookupMusicBrainzIsrc(track.artist, track.title) else isrc
                val (amUrl, _) = if (track.appleMusicUrl.isBlank()) lookupAppleMusic(query) else ("" to "")
                track.copy(
                    deezerUrl = dzUrl.ifBlank { track.deezerUrl },
                    appleMusicUrl = track.appleMusicUrl.ifBlank { amUrl },
                    isrc = track.isrc.ifBlank { fallbackIsrc },
                )
            }
            CrossShareTarget.JIOSAAVN -> {
                val jsUrl = lookupJioSaavn(query, track.title)
                track.copy(jiosaavnUrl = jsUrl.ifBlank { track.jiosaavnUrl })
            }
            else -> track
        }
    }

    private suspend fun lookupMusicBrainzIsrc(artist: String, title: String): String =
        runCatching {
            val cleanTitle = title.replace("\"", "").trim()
            if (cleanTitle.isBlank()) return@runCatching ""
            val cleanArtist = artist.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "").replace("\"", "").trim()
            val lucene = buildString {
                append("recording:\"").append(cleanTitle).append('"')
                if (cleanArtist.isNotBlank() && !cleanArtist.equals("Unknown Artist", ignoreCase = true)) {
                    append(" AND artist:\"").append(cleanArtist).append('"')
                }
            }
            SpotifyTrackCache.throttleMusicBrainz()
            val body = client.get("https://musicbrainz.org/ws/2/recording?query=${urlEncode(lucene)}&fmt=json&limit=2") {
                header("User-Agent", "Pookify/0.0.20 (https://github.com/yukinaizanami/Pookify)")
                header("Accept", "application/json")
            }.bodyAsText()
            json.parseToJsonElement(body).jsonObject["recordings"]?.jsonArray
                ?.firstNotNullOfOrNull { rec ->
                    rec.jsonObject["isrcs"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                }.orEmpty()
        }.getOrDefault("")

    private suspend fun lookupAppleMusic(query: String): Pair<String, String> =
        runCatching {
            val encoded = urlEncode(query)
            val body = client.get("https://itunes.apple.com/search?term=$encoded&entity=song&limit=1") {
                header("Accept", "application/json")
            }.bodyAsText()
            val first = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return@runCatching "" to ""
            val url = first["trackViewUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val isrc = first["isrc"]?.jsonPrimitive?.contentOrNull.orEmpty()
            url to isrc
        }.getOrDefault("" to "")

    private suspend fun lookupDeezer(query: String): Pair<String, String> =
        runCatching {
            val encoded = urlEncode(query)
            val body = client.get("https://api.deezer.com/search?q=$encoded&limit=5") {
                header("Accept", "application/json")
            }.bodyAsText()
            val first = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray
                ?.firstNotNullOfOrNull { el ->
                    val obj = el.jsonObject
                    obj["link"]?.jsonPrimitive?.contentOrNull?.takeIf { it.contains("deezer.com/track/") }?.let { obj }
                }
                ?: return@runCatching "" to ""
            val link = first["link"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val id = first["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            var isrc = ""
            if (id.isNotBlank()) {
                isrc = runCatching {
                    val detail = client.get("https://api.deezer.com/track/$id") {
                        header("Accept", "application/json")
                    }.bodyAsText()
                    json.parseToJsonElement(detail).jsonObject["isrc"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }.getOrDefault("")
            }
            link to isrc
        }.getOrDefault("" to "")

    private suspend fun lookupJioSaavn(query: String, titleHint: String = ""): String =
        runCatching {
            val encoded = urlEncode(query)
            val url =
                "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&cc=in&includeMetaTags=1&n=5&p=1&q=$encoded"
            val body = client.get(url) {
                header("Accept", "application/json")
                header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            }.bodyAsText()
            val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray ?: return@runCatching ""
            val needle = titleHint.lowercase().trim()
            val preferred = results.firstOrNull { el ->
                val songName = el.jsonObject["song"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                val perma = el.jsonObject["perma_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                perma.contains("jiosaavn.com/song/") &&
                    !songName.contains("lofi") &&
                    !songName.contains("slowed") &&
                    (needle.isBlank() || songName.contains(needle.take(10)))
            } ?: results.firstOrNull()
            preferred?.jsonObject?.get("perma_url")?.jsonPrimitive?.contentOrNull.orEmpty()
        }.getOrDefault("")

    fun transferImporterUrl(target: CrossShareTarget): String? =
        when (target) {
            CrossShareTarget.YOUTUBE_MUSIC -> null
            CrossShareTarget.SPOTIFY -> "https://www.tunemymusic.com/transfer/file-to-spotify"
            CrossShareTarget.APPLE_MUSIC -> "https://www.tunemymusic.com/transfer/file-to-apple-music"
            CrossShareTarget.TIDAL -> "https://www.tunemymusic.com/transfer/file-to-tidal"
            CrossShareTarget.DEEZER -> "https://www.tunemymusic.com/transfer/file-to-deezer"
            CrossShareTarget.AMAZON_MUSIC -> "https://www.tunemymusic.com/transfer/file-to-amazon-music"
            CrossShareTarget.SOUNDCLOUD -> "https://www.tunemymusic.com/transfer/file-to-soundcloud"
            CrossShareTarget.QOBUZ -> "https://www.tunemymusic.com/transfer/file-to-qobuz"
            CrossShareTarget.JIOSAAVN -> "https://www.jiosaavn.com/"
            CrossShareTarget.GAANA -> "https://gaana.com/"
        }

    fun nativeAndroidPackage(target: CrossShareTarget): String? =
        when (target) {
            CrossShareTarget.YOUTUBE_MUSIC -> "com.google.android.apps.youtube.music"
            CrossShareTarget.SPOTIFY -> "com.spotify.music"
            CrossShareTarget.APPLE_MUSIC -> "com.apple.android.music"
            CrossShareTarget.TIDAL -> "com.aspiro.tidal"
            CrossShareTarget.DEEZER -> "deezer.android.app"
            CrossShareTarget.JIOSAAVN -> "com.jio.media.jiobeats"
            CrossShareTarget.GAANA -> "com.gaana"
            CrossShareTarget.AMAZON_MUSIC -> "com.amazon.mp3"
            CrossShareTarget.SOUNDCLOUD -> "com.soundcloud.android"
            CrossShareTarget.QOBUZ -> "com.qobuz.music"
        }

    fun buildQrShareUrl(
        playlistName: String,
        tracks: List<ExportTrack>,
        maxQrChars: Int = 2150,
    ): String {
        val full = buildUniversalShareUrl(playlistName, tracks)
        if (full.length <= maxQrChars || tracks.size <= 1) return full
        var hi = tracks.size.coerceAtMost(200)
        var lo = 1
        var best = buildUniversalShareUrl(playlistName, tracks.take(1))
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            val candidate = buildUniversalShareUrl(playlistName, tracks.take(mid))
            if (candidate.length <= maxQrChars) {
                best = candidate
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return best
    }

    fun buildUniversalShareUrl(
        playlistName: String,
        tracks: List<ExportTrack>,
        maxTracks: Int = 200,
    ): String {
        val compact = CompactPayload(
            n = playlistName.trim().ifBlank { "Pookify Playlist" }.take(90),
            k = tracks.take(maxTracks).map { t ->
                CompactTrack(
                    t = t.title.trim().take(120),
                    a = t.artist.trim().take(100),
                    al = t.album.trim().take(100),
                    d = t.durationSec.coerceAtLeast(0),
                    id = t.youtubeId,
                    isrc = t.isrc,
                    sp = t.spotifyUrl,
                    am = t.appleMusicUrl,
                    dz = t.deezerUrl,
                    js = t.jiosaavnUrl,
                )
            },
        )
        val raw = json.encodeToString(compact).toByteArray(Charsets.UTF_8)
        val deflated = deflate(raw)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(deflated)
        return "$SHARE_HUB_BASE#d1.$encoded"
    }

    fun parseUniversalShareUrl(url: String): Pair<String, List<ExportTrack>>? {
        val idx = url.indexOf("#d1.")
        if (idx < 0) return null
        val token = url.substring(idx + 4).trim().takeWhile { !it.isWhitespace() }
        if (token.isBlank()) return null
        return runCatching {
            val bytes = Base64.getUrlDecoder().decode(token)
            val inflated = inflate(bytes)
            val decoded = json.decodeFromString<CompactPayload>(String(inflated, Charsets.UTF_8))
            val outTracks = decoded.k.map { c ->
                ExportTrack(
                    title = c.t,
                    artist = c.a,
                    album = c.al,
                    durationSec = c.d,
                    youtubeId = c.id,
                    isrc = c.isrc,
                    spotifyUrl = c.sp,
                    appleMusicUrl = c.am,
                    deezerUrl = c.dz,
                    jiosaavnUrl = c.js,
                )
            }
            decoded.n to outTracks
        }.getOrNull()
    }

    fun buildCsv(tracks: List<ExportTrack>, target: CrossShareTarget): String =
        buildString {
            append("Title,Artist,Album,Duration,ISRC,YouTube Video ID,${target.label} URL\r\n")
            tracks.forEach { t ->
                append(
                    listOf(
                        t.title,
                        t.artist,
                        t.album,
                        if (t.durationSec > 0) t.durationSec.toString() else "",
                        t.isrc,
                        t.youtubeId,
                        trackUrl(t, target),
                    ).joinToString(",") { csvCell(it) },
                )
                append("\r\n")
            }
        }

    fun buildM3u8(playlistName: String, tracks: List<ExportTrack>, target: CrossShareTarget): String =
        buildString {
            append("#EXTM3U\n")
            append("#PLAYLIST:").append(oneLine(playlistName)).append('\n')
            tracks.forEach { t ->
                val display = listOf(t.artist, t.title).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { t.title }
                append("#EXTINF:").append(if (t.durationSec > 0) t.durationSec else -1).append(',').append(oneLine(display)).append('\n')
                append(trackUrl(t, target)).append('\n')
            }
        }

    fun buildXspf(playlistName: String, tracks: List<ExportTrack>, target: CrossShareTarget): String =
        buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<playlist version=\"1\" xmlns=\"http://xspf.org/ns/0/\">\n")
            append("  <title>").append(xmlEscape(playlistName)).append("</title>\n")
            append("  <trackList>\n")
            tracks.forEach { t ->
                append("    <track>\n")
                append("      <title>").append(xmlEscape(t.title)).append("</title>\n")
                if (t.artist.isNotBlank()) append("      <creator>").append(xmlEscape(t.artist)).append("</creator>\n")
                if (t.album.isNotBlank()) append("      <album>").append(xmlEscape(t.album)).append("</album>\n")
                if (t.durationSec > 0) append("      <duration>").append(t.durationSec * 1000L).append("</duration>\n")
                append("      <location>").append(xmlEscape(trackUrl(t, target))).append("</location>\n")
                append("    </track>\n")
            }
            append("  </trackList>\n")
            append("</playlist>\n")
        }

    fun buildPlainText(
        playlistName: String,
        tracks: List<ExportTrack>,
        target: CrossShareTarget,
        includeUniversalHub: Boolean = true,
    ): String =
        buildString {
            append(playlistName).append(" (").append(tracks.size).append(" tracks — ").append(target.label).append(")\n\n")
            if (target == CrossShareTarget.YOUTUBE_MUSIC) {
                youtubeBatchPlaylistUrls(tracks).forEachIndexed { idx, batchUrl ->
                    val label = if (idx == 0) "Open Playlist Queue:" else "Part ${idx + 1}:"
                    append(label).append(' ').append(batchUrl).append("\n")
                }
                append('\n')
            }
            tracks.forEachIndexed { i, t ->
                val name = listOf(t.title, t.artist).filter { it.isNotBlank() }.joinToString(" — ")
                append(i + 1).append(". ").append(name).append('\n')
                append("   ").append(trackUrl(t, target)).append('\n')
            }
            if (includeUniversalHub && tracks.isNotEmpty()) {
                append("\nUniversal Cross-Share Hub (open in any music app):\n")
                append(buildUniversalShareUrl(playlistName, tracks)).append('\n')
            }
        }

    fun exportToFile(
        context: Context,
        playlistName: String,
        tracks: List<ExportTrack>,
        format: UniversalFileFormat,
        target: CrossShareTarget = CrossShareTarget.SPOTIFY,
    ): Result<File> =
        runCatching {
            val content = when (format) {
                UniversalFileFormat.CSV -> buildCsv(tracks, target)
                UniversalFileFormat.M3U8 -> buildM3u8(playlistName, tracks, target)
                UniversalFileFormat.XSPF -> buildXspf(playlistName, tracks, target)
                UniversalFileFormat.TXT -> buildPlainText(playlistName, tracks, target)
            }
            val safeName = playlistName.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifBlank { "Playlist" }
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "PookifyExports")
            if (!dir.exists()) dir.mkdirs()
            var out = File(dir, "$safeName.${format.extension}")
            var counter = 1
            while (out.exists()) {
                out = File(dir, "${safeName}_$counter.${format.extension}")
                counter++
            }
            FileWriter(out, Charsets.UTF_8).use { it.write(content) }
            out
        }

    private fun cleanQuery(track: ExportTrack): String =
        listOf(track.artist, track.title)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .replace(Regex("""\s*(?:\[[^\]]*]|\([^)]*(?:official|lyrics?|audio|video|visualizer|hd|4k)[^)]*\))""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { track.youtubeId }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun oneLine(s: String): String = s.replace('\n', ' ').replace('\r', ' ')

    private fun csvCell(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"${s.replace("\"", "\"\"")}\""
        } else {
            s
        }

    private fun xmlEscape(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream(input.size)
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            if (count == 0) break
            out.write(buf, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun inflate(input: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(input)
        val out = ByteArrayOutputStream(input.size * 2)
        val buf = ByteArray(1024)
        while (!inflater.finished()) {
            val count = inflater.inflate(buf)
            if (count == 0) break
            out.write(buf, 0, count)
        }
        inflater.end()
        return out.toByteArray()
    }
}
