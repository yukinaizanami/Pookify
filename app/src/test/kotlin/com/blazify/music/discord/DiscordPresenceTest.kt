package com.blazify.music.discord

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class DiscordPresenceTest {

    @Test
    fun buildActivity_includesNameAndType() {
        val activity = DiscordPresence.buildActivity(
            name = "Blazify",
            type = ActivityType.Listening,
            details = "Song Title",
            state = "Artist",
        )
        assertEquals("Blazify", activity.name)
        assertEquals(ActivityType.Listening.code, activity.type)
        assertEquals("Song Title", activity.details)
        assertEquals("Artist", activity.state)
    }

    @Test
    fun buildPresenceUpdate_serializesAsOp3() {
        val activity = DiscordPresence.buildActivity(
            name = "Blazify",
            type = ActivityType.Listening,
            details = "Song",
            state = "Artist",
        )
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Online,
            activities = listOf(activity),
        )
        val root = JSONObject(json)
        assertEquals(3, root.getInt("op"))
        val d = root.getJSONObject("d")
        assertEquals("online", d.getString("status"))
        assertFalse(d.getBoolean("afk"))
        val activities = d.getJSONArray("activities")
        assertEquals(1, activities.length())
        val first = activities.getJSONObject(0)
        assertEquals("Blazify", first.getString("name"))
        assertEquals(ActivityType.Listening.code, first.getInt("type"))
    }

    @Test
    fun buildPresenceUpdate_emitsTimestampsWhenProvided() {
        val activity = DiscordPresence.buildActivity(
            name = "Blazify",
            type = ActivityType.Listening,
            startMs = 1000L,
            endMs = 2000L,
        )
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Online,
            activities = listOf(activity),
        )
        val first = JSONObject(json).getJSONObject("d").getJSONArray("activities").getJSONObject(0)
        val timestamps = first.getJSONObject("timestamps")
        assertEquals(1000L, timestamps.getLong("start"))
        assertEquals(2000L, timestamps.getLong("end"))
    }

    @Test
    fun buildPresenceUpdate_emitsAssetsWhenImagesPresent() {
        val activity = DiscordPresence.buildActivity(
            name = "Blazify",
            type = ActivityType.Listening,
            largeImage = "mp:external/abc/large",
            largeText = "Big",
            smallImage = "mp:external/abc/small",
            smallText = "Small",
        )
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Online,
            activities = listOf(activity),
        )
        val first = JSONObject(json).getJSONObject("d").getJSONArray("activities").getJSONObject(0)
        val assets = first.getJSONObject("assets")
        assertEquals("mp:external/abc/large", assets.getString("large_image"))
        assertEquals("Big", assets.getString("large_text"))
        assertEquals("mp:external/abc/small", assets.getString("small_image"))
        assertEquals("Small", assets.getString("small_text"))
    }

    @Test
    fun buildPresenceUpdate_omitsAssetsWhenImagesNull() {
        val activity = DiscordPresence.buildActivity(
            name = "Blazify",
            type = ActivityType.Listening,
        )
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Online,
            activities = listOf(activity),
        )
        val first = JSONObject(json).getJSONObject("d").getJSONArray("activities").getJSONObject(0)
        assertFalse("assets should be absent", first.has("assets"))
    }

    @Test
    fun buildPresenceUpdate_emitsButtonsAsStringArrayAndUrlsInMetadata() {
        val activity = DiscordPresence.buildActivity(
            name = "Blazify",
            type = ActivityType.Listening,
            buttons = listOf(
                "Listen" to "https://example.com/listen",
                "Open" to "https://example.com/open",
            ),
        )
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Online,
            activities = listOf(activity),
        )
        val first = JSONObject(json).getJSONObject("d").getJSONArray("activities").getJSONObject(0)
        val buttons = first.getJSONArray("buttons")
        assertEquals(2, buttons.length())
        assertEquals("Listen", buttons.getString(0))
        assertEquals("Open", buttons.getString(1))
        val urls = first.getJSONObject("metadata").getJSONArray("button_urls")
        assertEquals(2, urls.length())
        assertEquals("https://example.com/listen", urls.getString(0))
        assertEquals("https://example.com/open", urls.getString(1))
    }

    @Test
    fun buildPresenceUpdate_supportsEmptyActivities() {
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Invisible,
            activities = emptyList(),
        )
        val d = JSONObject(json).getJSONObject("d")
        assertEquals("invisible", d.getString("status"))
        assertEquals(0, d.getJSONArray("activities").length())
    }

    @Test
    fun buildPresenceUpdate_emitsUrlWhenProvided() {
        val activity = DiscordPresence.buildActivity(
            name = "Blazify",
            type = ActivityType.Streaming,
            url = "https://example.com/stream",
        )
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Online,
            activities = listOf(activity),
        )
        val first = JSONObject(json).getJSONObject("d").getJSONArray("activities").getJSONObject(0)
        assertEquals("https://example.com/stream", first.getString("url"))
    }

    @Test
    fun buildPresenceUpdate_emitsSpotifyLikeClickableUrlsAndStatusDisplayType() {
        val activity = DiscordPresence.buildActivity(
            name = "Pookify",
            type = ActivityType.Listening,
            details = "Let Her Go",
            state = "Passenger",
            largeImage = "mp:external/abc/large",
            detailsUrl = "https://open.spotify.com/track/0JmiBCpWc1IAc0et7Xm7FL",
            stateUrl = "https://open.spotify.com/search/Passenger",
            largeUrl = "https://open.spotify.com/track/0JmiBCpWc1IAc0et7Xm7FL",
            statusDisplayType = 2,
        )
        val json = DiscordPresence.buildPresenceUpdate(
            status = PresenceStatus.Online,
            activities = listOf(activity),
        )
        val first = JSONObject(json).getJSONObject("d").getJSONArray("activities").getJSONObject(0)
        assertEquals("https://open.spotify.com/track/0JmiBCpWc1IAc0et7Xm7FL", first.getString("details_url"))
        assertEquals("https://open.spotify.com/search/Passenger", first.getString("state_url"))
        assertEquals(2, first.getInt("status_display_type"))
        assertEquals(
            "https://open.spotify.com/track/0JmiBCpWc1IAc0et7Xm7FL",
            first.getJSONObject("assets").getString("large_url"),
        )
    }

    @Test
    fun spotifyButtonUrl_handlesMissingSpotifyIdAndWrongSongIdInAdvancedMode() {
        val song = com.blazify.music.db.entities.Song(
            song = com.blazify.music.db.entities.SongEntity(
                id = "dQw4w9WgXcQ",
                title = "Never Gonna Give You Up",
            ),
            artists = emptyList(),
        )
        val built = DiscordActivityBuilder.build(
            song = song,
            artistName = "Rick Astley",
            albumName = null,
            artistThumbnail = null,
            songTitle = "Never Gonna Give You Up",
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = true,
            btn1Url = "https://open.spotify.com/track/{song.id}",
            listenPlatform = "spotify",
        )
        assertEquals("Listen on Spotify", built.button1Label)
        assertTrue(built.button1Url!!.startsWith("https://open.spotify.com/search/"))

        val linked = DiscordActivityBuilder.build(
            song = song,
            artistName = "Rick Astley",
            albumName = null,
            artistThumbnail = null,
            songTitle = "Never Gonna Give You Up",
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = true,
            btn1Url = "{spotify.url}",
            spotifyId = "4PTG3Z6ehGkBFwjybzWkR8",
            spotifyName = "Never Gonna Give You Up",
            useSpotifyMeta = true,
            listenPlatform = "spotify",
        )
        assertEquals("Listen on Spotify", linked.button1Label)
        assertEquals("https://open.spotify.com/track/4PTG3Z6ehGkBFwjybzWkR8", linked.button1Url)

        val both = DiscordActivityBuilder.build(
            song = song,
            artistName = "Rick Astley",
            albumName = null,
            artistThumbnail = null,
            songTitle = "Never Gonna Give You Up (Official Video)",
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = false,
            listenPlatform = "both",
            isPlaying = false,
        )
        assertEquals("Listen on YouTube Music", both.button1Label)
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", both.button1Url)
        assertEquals("Listen on Spotify", both.button2Label)
        val btn2Url = both.button2Url.orEmpty()
        assertTrue(btn2Url.contains("%20"))
        assertFalse(btn2Url.contains("+"))
        assertFalse(btn2Url.contains("Official"))
        assertTrue(both.state.orEmpty().startsWith("Paused"))

        val withSpotifyId = DiscordActivityBuilder.build(
            song = song,
            artistName = "Rick Astley",
            albumName = null,
            artistThumbnail = null,
            songTitle = "Never Gonna Give You Up",
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = true,
            btn1Url = "https://open.spotify.com/track/{spotify.id}",
            btn2Url = "https://open.spotify.com/track/{song.id}",
            spotifyId = "4PTG3Z6ehGkBFwjybzWkR8",
            spotifyName = "Never Gonna Give You Up",
            listenPlatform = "spotify",
        )
        assertEquals("https://open.spotify.com/track/4PTG3Z6ehGkBFwjybzWkR8", withSpotifyId.button1Url)
        assertEquals("https://open.spotify.com/track/4PTG3Z6ehGkBFwjybzWkR8", withSpotifyId.button2Url)

        val pookifyBtn = DiscordActivityBuilder.build(
            song = song,
            artistName = "Rick Astley",
            albumName = null,
            artistThumbnail = null,
            songTitle = "Never Gonna Give You Up",
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = false,
            listenPlatform = "pookify",
        )
        assertEquals("Get Pookify", pookifyBtn.button1Label)
        assertEquals("https://yukinaizanami.github.io/pookify", pookifyBtn.button1Url)
        assertEquals("Play on Pookify", pookifyBtn.button2Label)
        assertTrue(pookifyBtn.button2Url!!.startsWith("https://yukinaizanami.github.io/pookify/play.html?v=dQw4w9WgXcQ"))
    }

    @Test
    fun templatePlaceholders_renderPookifyAndGetPookifyAndCapLongUrls() {
        val song = com.blazify.music.db.entities.Song(
            song = com.blazify.music.db.entities.SongEntity(
                id = "dQw4w9WgXcQ",
                title = "A".repeat(300),
            ),
            artists = emptyList(),
        )
        val built = DiscordActivityBuilder.build(
            song = song,
            artistName = "B".repeat(300),
            albumName = null,
            artistThumbnail = null,
            songTitle = "A".repeat(300),
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = true,
            btn1Label = "Play on Pookify",
            btn1Url = "{pookify.url}",
            btn2Label = "Get Pookify",
            btn2Url = "{get.pookify}",
            spotifyId = "bad_short_id",
            listenPlatform = "pookify",
        )
        assertTrue(built.button1Url!!.length <= 512)
        assertTrue(built.button1Url!!.startsWith("https://yukinaizanami.github.io/pookify/play.html?v=dQw4w9WgXcQ"))
        assertEquals("https://yukinaizanami.github.io/pookify", built.button2Url)

        val premadePlatformBuilt = DiscordActivityBuilder.build(
            song = song,
            artistName = "Rick Astley",
            albumName = null,
            artistThumbnail = null,
            songTitle = "Never Gonna Give You Up",
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = true,
            btn1Label = "Apple Music",
            btn1Url = "{apple.url}",
            btn2Label = "YouTube Music",
            btn2Url = "{youtube.url}",
            appleMusicUrl = "https://music.apple.com/us/album/never-gonna-give-you-up/1559523357?i=1559523359",
            listenPlatform = "pookify",
        )
        assertEquals(
            "https://music.apple.com/us/album/never-gonna-give-you-up/1559523357?i=1559523359",
            premadePlatformBuilt.button1Url,
        )
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", premadePlatformBuilt.button2Url)
        assertEquals(5, DiscordDefaults.PREMADE_BUTTON_LINKS.size)

        val spotifyBuilt = DiscordActivityBuilder.build(
            song = song,
            artistName = "Rick Astley",
            albumName = null,
            artistThumbnail = null,
            songTitle = "Never Gonna Give You Up",
            startTimestamp = 0L,
            endTimestamp = null,
            advancedMode = false,
            spotifyId = "bad_short_id",
            listenPlatform = "spotify",
        )
        assertTrue(spotifyBuilt.button1Url!!.startsWith("https://open.spotify.com/search/"))
        assertFalse(spotifyBuilt.button1Url!!.contains("bad_short_id"))
    }
}
