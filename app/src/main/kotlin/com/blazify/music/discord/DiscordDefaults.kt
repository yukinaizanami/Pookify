package com.blazify.music.discord

object DiscordDefaults {
    const val YOUTUBE_WATCH_URL = "https://music.youtube.com/watch?v="
    const val SPOTIFY_TRACK_URL = "https://open.spotify.com/track/"
    const val POOKIFY_GET_URL = "https://yukinaizanami.github.io/pookify"
    const val POOKIFY_PLAY_BASE_URL = "https://yukinaizanami.github.io/pookify/play.html"
    const val POOKIFY_GITHUB_URL = POOKIFY_GET_URL

    const val BUTTON1_LABEL = "Get Pookify"
    const val BUTTON1_URL_TEMPLATE = POOKIFY_GET_URL

    const val BUTTON2_LABEL = "Play on Pookify"
    const val BUTTON2_URL = "https://yukinaizanami.github.io/pookify/play.html?v={song.id}"

    data class PremadeButtonLink(
        val label: String,
        val url: String,
    )

    val PREMADE_BUTTON_LINKS = listOf(
        PremadeButtonLink("Get Pookify", POOKIFY_GET_URL),
        PremadeButtonLink("Play on Pookify", BUTTON2_URL),
        PremadeButtonLink("Apple Music", "{apple.url}"),
        PremadeButtonLink("YouTube Music", "{youtube.url}"),
        PremadeButtonLink("Spotify", "{spotify.url}"),
    )

    const val STATE_TEMPLATE = "{artist.name}"
    const val DETAILS_TEMPLATE = "{song.name}"

    const val ACTIVITY_TYPE = "2"
    const val ACTIVITY_NAME = ""

    const val USER_STATUS = "online"
    const val STATUS_IDLE = "idle"
    const val STATUS_DND = "dnd"

    const val ACTIVITY_TYPE_LISTENING = "2"
    const val ACTIVITY_TYPE_PLAYING = "0"
    const val ACTIVITY_TYPE_WATCHING = "3"
    const val ACTIVITY_TYPE_COMPETING = "5"

    const val UNKNOWN_ARTIST = "Unknown Artist"
    const val UNKNOWN_ALBUM = "Unknown Album"

    const val DISCORD_OAUTH_AUTHORIZE = "https://discord.com/oauth2/authorize"
    const val DISCORD_OAUTH_TOKEN = "https://discord.com/api/v10/oauth2/token"

    const val DISCORD_SCOPES = "openid sdk.social_layer_presence"
}
