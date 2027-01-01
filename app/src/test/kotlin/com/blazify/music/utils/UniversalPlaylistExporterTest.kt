package com.blazify.music.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalPlaylistExporterTest {
    private val sampleTracks = listOf(
        ExportTrack(
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            durationSec = 243,
            youtubeId = "dX3k_QDnzHE",
            isrc = "FR9W11112345",
            spotifyUrl = "https://open.spotify.com/track/1eyzqe2QqGZUmfcPZtrIyt",
        ),
        ExportTrack(
            title = "Evernight",
            artist = "Yuki, \"Guest\"",
            album = "Bambi",
            durationSec = 195,
            youtubeId = "AbCdEfGhIjK",
        ),
    )

    @Test
    fun buildsYoutubeBatchPlaylistAndDirectTrackUrlsAcrossTargets() {
        val batches = UniversalPlaylistExporter.youtubeBatchPlaylistUrls(sampleTracks)
        assertEquals(listOf("https://www.youtube.com/watch_videos?video_ids=dX3k_QDnzHE,AbCdEfGhIjK"), batches)

        assertEquals(
            "https://open.spotify.com/track/1eyzqe2QqGZUmfcPZtrIyt",
            UniversalPlaylistExporter.trackUrl(sampleTracks[0], CrossShareTarget.SPOTIFY),
        )
        assertTrue(UniversalPlaylistExporter.trackUrl(sampleTracks[1], CrossShareTarget.APPLE_MUSIC).startsWith("https://music.apple.com/search?term="))
        assertTrue(UniversalPlaylistExporter.trackUrl(sampleTracks[1], CrossShareTarget.TIDAL).startsWith("https://listen.tidal.com/search?q="))
        assertTrue(UniversalPlaylistExporter.trackUrl(sampleTracks[1], CrossShareTarget.DEEZER).startsWith("https://www.deezer.com/search/"))
        assertTrue(UniversalPlaylistExporter.trackUrl(sampleTracks[1], CrossShareTarget.JIOSAAVN).startsWith("https://www.jiosaavn.com/search/song/"))
        assertTrue(UniversalPlaylistExporter.trackUrl(sampleTracks[1], CrossShareTarget.GAANA).startsWith("https://gaana.com/search/"))
    }

    @Test
    fun buildsUniversalCsvM3u8XspfAndRoundTripsCompressedShareHubUrl() {
        val csv = UniversalPlaylistExporter.buildCsv(sampleTracks, CrossShareTarget.SPOTIFY)
        assertTrue(csv.contains("Title,Artist,Album,Duration,ISRC,YouTube Video ID,Spotify URL"))
        assertTrue(csv.contains("\"Yuki, \"\"Guest\"\"\""))
        assertTrue(csv.contains("FR9W11112345"))

        val m3u8 = UniversalPlaylistExporter.buildM3u8("Night Drive", sampleTracks, CrossShareTarget.YOUTUBE_MUSIC)
        assertTrue(m3u8.startsWith("#EXTM3U"))
        assertTrue(m3u8.contains("#PLAYLIST:Night Drive"))
        assertTrue(m3u8.contains("https://music.youtube.com/watch?v=dX3k_QDnzHE"))

        val xspf = UniversalPlaylistExporter.buildXspf("Night & Drive", sampleTracks, CrossShareTarget.SPOTIFY)
        assertTrue(xspf.contains("<title>Night &amp; Drive</title>"))
        assertTrue(xspf.contains("<duration>243000</duration>"))

        val hubUrl = UniversalPlaylistExporter.buildUniversalShareUrl("Night Drive", sampleTracks)
        assertTrue(hubUrl.startsWith("${UniversalPlaylistExporter.SHARE_HUB_BASE}#d1."))
        val parsed = UniversalPlaylistExporter.parseUniversalShareUrl(hubUrl)
        assertNotNull(parsed)
        assertEquals("Night Drive", parsed!!.first)
        assertEquals(2, parsed.second.size)
        assertEquals("FR9W11112345", parsed.second[0].isrc)
        assertEquals("https://open.spotify.com/track/1eyzqe2QqGZUmfcPZtrIyt", parsed.second[0].spotifyUrl)

        val largePlaylist = (1..120).map { idx ->
            ExportTrack(
                title = "Long Track Title Number $idx",
                artist = "Artist $idx",
                album = "Album $idx",
                durationSec = 200,
                youtubeId = "dX3k_QDnzHE",
            )
        }
        val qrSafe = UniversalPlaylistExporter.buildQrShareUrl("Mega Playlist", largePlaylist)
        assertTrue(qrSafe.length <= 2150)
        assertNotNull(UniversalPlaylistExporter.parseUniversalShareUrl(qrSafe))
    }
}
