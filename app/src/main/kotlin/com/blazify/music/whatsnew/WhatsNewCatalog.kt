/**
 * Pookify Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.whatsnew

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.blazify.music.BuildConfig
import com.blazify.music.R
import com.blazify.music.utils.Updater

/** Which small animation a feature card plays above its words. */
enum class DemoId {
    SLEEP_TIMER,
    DOWNLOAD,
    RECOGNITION,
    SEARCH_OFFLINE,
    SPATIAL_SOUND,
    QUEUE_SWIPE,
    LYRICS,
    EQUALIZER,
    TRENDING,
    KEEPS_PLAYING,
    ACCOUNTS,
    PLAYER_DESIGNS,
    TOGETHER,
    LOCAL_MUSIC,
    LOOK_AND_FEEL,
    VIDEO_ART,
    CAST,

    /** Real Android Auto screens, For you and Playlists, side by side. */
    CAR_SCREENS,

    /** Make video on the lyrics, the editor with its words lighting up, and Poster picked. */
    LYRIC_VIDEO,

    /** The Home Wrapped card, then the most played song with its disc and the minutes counting. */
    WRAPPED,

    /** The year video picker, the wait screen, then the finished video with Share. */
    YEAR_VIDEO,

    /** App language: the list in each language's own name, and Home switching to it. */
    LANGUAGES,

    /** Report a problem: one tap on what's wrong, what is sent, then Copy. */
    REPORT,

    /** Import playlist: a link goes in, its app is found, then the flame fills as the songs arrive. */
    PLAYLIST_IMPORT,

    /** A finger taps the feature's own icon. Stands in until a feature has a demo of its own. */
    TAP_ICON,
}

/** What kind of news a card is: something new, something better, or something that works again. */
enum class FeatureKind {
    NEW,
    IMPROVED,
    FIXED,
}

/**
 * One feature as the What's new page shows it.
 *
 * [heading] is one string with the words to colour marked
 * `<annotation type="accent">…</annotation>`, so translations can move them.
 */
data class FeatureEntry(
    val id: String,
    @StringRes val heading: Int,
    @StringRes val description: Int,
    val demo: DemoId,
    @DrawableRes val icon: Int,
    val kind: FeatureKind = FeatureKind.NEW,
    /** Where a "Try it" button would go. Not shown yet. */
    val route: String? = null,
    /** False for a feature this build does not have, such as casting outside the gms build. */
    val available: () -> Boolean = { true },
)

data class WhatsNewRelease(
    val version: String,
    val entries: List<FeatureEntry>,
)

/**
 * Everything the What's new page can show. Next release: add one [WhatsNewRelease] at the
 * top of [releases] and its strings, nothing else.
 */
object WhatsNewCatalog {
    /** At most this many new-feature cards, however many versions were skipped. */
    const val MAX_NEW = 9

    /** How many of [coreFeatures] the page shows before "See all features". */
    const val HIGHLIGHT_COUNT = 5

    /** Newest first. The entries are a proposal for the owner to confirm. */
    val releases: List<WhatsNewRelease> =
        listOf(
            WhatsNewRelease(
                version = "0.0.26",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "discord_default_buttons_0_0_26",
                            heading = R.string.whats_new_discord_buttons_title,
                            description = R.string.whats_new_discord_buttons_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.discord,
                            kind = FeatureKind.IMPROVED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.24",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "pookify_together_server_and_invite_fix",
                            heading = R.string.whats_new_together_fix_title,
                            description = R.string.whats_new_together_fix_desc,
                            demo = DemoId.TOGETHER,
                            icon = R.drawable.group_add,
                            kind = FeatureKind.FIXED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.23",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "discord_rpc_overhaul_and_pink_updater",
                            heading = R.string.whats_new_discord_overhaul_title,
                            description = R.string.whats_new_discord_overhaul_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.discord,
                            kind = FeatureKind.IMPROVED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.22",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "discord_app_id_button_layout_fix",
                            heading = R.string.whats_new_discord_appid_fix_title,
                            description = R.string.whats_new_discord_appid_fix_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.discord,
                            kind = FeatureKind.FIXED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.21",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "home_yt_avatar_and_direct_export_btn",
                            heading = R.string.whats_new_home_avatar_export_title,
                            description = R.string.whats_new_home_avatar_export_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.share,
                            kind = FeatureKind.IMPROVED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.20",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "guided_export_and_custom_theme_opacity",
                            heading = R.string.whats_new_guided_export_theme_title,
                            description = R.string.whats_new_guided_export_theme_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.palette,
                            kind = FeatureKind.NEW,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.19",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "clean_home_and_cross_share_fix",
                            heading = R.string.whats_new_clean_home_export_title,
                            description = R.string.whats_new_clean_home_export_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.share,
                            kind = FeatureKind.IMPROVED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.18",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "universal_playlist_cross_share",
                            heading = R.string.whats_new_universal_export_title,
                            description = R.string.whats_new_universal_export_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.share,
                            kind = FeatureKind.NEW,
                        ),
                        FeatureEntry(
                            id = "auto_year_wrapped_forever",
                            heading = R.string.whats_new_auto_wrapped_title,
                            description = R.string.whats_new_auto_wrapped_desc,
                            demo = DemoId.WRAPPED,
                            icon = R.drawable.celebration,
                            kind = FeatureKind.NEW,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.17",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "high_audio_default",
                            heading = R.string.whats_new_high_audio_default_title,
                            description = R.string.whats_new_high_audio_default_desc,
                            demo = DemoId.EQUALIZER,
                            icon = R.drawable.graphic_eq,
                            kind = FeatureKind.IMPROVED,
                        ),
                        FeatureEntry(
                            id = "widget_smooth_fix",
                            heading = R.string.whats_new_widget_smooth_title,
                            description = R.string.whats_new_widget_smooth_desc,
                            demo = DemoId.KEEPS_PLAYING,
                            icon = R.drawable.queue_music,
                            kind = FeatureKind.FIXED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.16",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "poweramp_32band_eq",
                            heading = R.string.whats_new_poweramp_eq_title,
                            description = R.string.whats_new_poweramp_eq_desc,
                            demo = DemoId.EQUALIZER,
                            icon = R.drawable.equalizer,
                            kind = FeatureKind.NEW,
                        ),
                        FeatureEntry(
                            id = "fidelity_sp_score",
                            heading = R.string.whats_new_fidelity_sp_title,
                            description = R.string.whats_new_fidelity_sp_desc,
                            demo = DemoId.TAP_ICON,
                            icon = R.drawable.graphic_eq,
                            kind = FeatureKind.NEW,
                        ),
                        FeatureEntry(
                            id = "usb_dac_hires",
                            heading = R.string.whats_new_usb_dac_title,
                            description = R.string.whats_new_usb_dac_desc,
                            demo = DemoId.TAP_ICON,
                            icon = R.drawable.tune,
                            kind = FeatureKind.NEW,
                        ),
                        FeatureEntry(
                            id = "smart_recognition",
                            heading = R.string.whats_new_smart_recognition_title,
                            description = R.string.whats_new_smart_recognition_desc,
                            demo = DemoId.RECOGNITION,
                            icon = R.drawable.sound_wave,
                            kind = FeatureKind.IMPROVED,
                        ),
                        FeatureEntry(
                            id = "spotify_id_linking",
                            heading = R.string.whats_new_spotify_id_title,
                            description = R.string.whats_new_spotify_id_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.link,
                            kind = FeatureKind.NEW,
                        ),
                        FeatureEntry(
                            id = "discord_spotify_pause",
                            heading = R.string.whats_new_discord_spotify_title,
                            description = R.string.whats_new_discord_spotify_desc,
                            demo = DemoId.TAP_ICON,
                            icon = R.drawable.discord,
                            kind = FeatureKind.IMPROVED,
                        ),
                        FeatureEntry(
                            id = "manual_theme_lock",
                            heading = R.string.whats_new_manual_theme_title,
                            description = R.string.whats_new_manual_theme_desc,
                            demo = DemoId.LOOK_AND_FEEL,
                            icon = R.drawable.palette,
                            kind = FeatureKind.FIXED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.4",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "lyric_video",
                            heading = R.string.whats_new_lyric_video_title,
                            description = R.string.whats_new_lyric_video_desc,
                            demo = DemoId.LYRIC_VIDEO,
                            icon = R.drawable.lyric_movie,
                        ),
                        FeatureEntry(
                            id = "playlist_import",
                            heading = R.string.whats_new_import_title,
                            description = R.string.whats_new_import_desc,
                            demo = DemoId.PLAYLIST_IMPORT,
                            icon = R.drawable.playlist_add,
                        ),
                        FeatureEntry(
                            id = "wrapped",
                            heading = R.string.whats_new_wrapped_title,
                            description = R.string.whats_new_wrapped_desc,
                            demo = DemoId.WRAPPED,
                            icon = R.drawable.celebration,
                        ),
                        FeatureEntry(
                            id = "together_page",
                            heading = R.string.whats_new_together_page_title,
                            description = R.string.whats_new_together_page_desc,
                            demo = DemoId.TOGETHER,
                            icon = R.drawable.group,
                            kind = FeatureKind.IMPROVED,
                        ),
                        FeatureEntry(
                            id = "fewer_stops",
                            heading = R.string.whats_new_fewer_stops_title,
                            description = R.string.whats_new_fewer_stops_desc,
                            demo = DemoId.KEEPS_PLAYING,
                            icon = R.drawable.queue_music,
                            kind = FeatureKind.FIXED,
                        ),
                    ),
            ),
            WhatsNewRelease(
                version = "0.0.1",
                entries =
                    listOf(
                        FeatureEntry(
                            id = "spatial_sound",
                            heading = R.string.whats_new_spatial_sound_title,
                            description = R.string.whats_new_spatial_sound_desc,
                            demo = DemoId.SPATIAL_SOUND,
                            icon = R.drawable.music_note,
                        ),
                        FeatureEntry(
                            id = "offline_search",
                            heading = R.string.whats_new_offline_search_title,
                            description = R.string.whats_new_offline_search_desc,
                            demo = DemoId.SEARCH_OFFLINE,
                            icon = R.drawable.search,
                        ),
                        FeatureEntry(
                            id = "radio_player",
                            heading = R.string.whats_new_radio_player_title,
                            description = R.string.whats_new_radio_player_desc,
                            demo = DemoId.PLAYER_DESIGNS,
                            icon = R.drawable.radio,
                        ),
                        FeatureEntry(
                            id = "trending_country",
                            heading = R.string.whats_new_trending_title,
                            description = R.string.whats_new_trending_desc,
                            demo = DemoId.TRENDING,
                            icon = R.drawable.trending_up,
                            kind = FeatureKind.IMPROVED,
                        ),
                        FeatureEntry(
                            id = "keeps_playing",
                            heading = R.string.whats_new_keeps_playing_title,
                            description = R.string.whats_new_keeps_playing_desc,
                            demo = DemoId.KEEPS_PLAYING,
                            icon = R.drawable.queue_music,
                            kind = FeatureKind.FIXED,
                        ),
                    ),
            ),
        )

    /** Pookify's main features, the highlights first. */
    val coreFeatures: List<FeatureEntry> =
        listOf(
            FeatureEntry(
                id = "downloads",
                heading = R.string.whats_new_core_downloads_title,
                description = R.string.whats_new_core_downloads_desc,
                demo = DemoId.DOWNLOAD,
                icon = R.drawable.download,
            ),
            FeatureEntry(
                id = "lyrics",
                heading = R.string.whats_new_core_lyrics_title,
                description = R.string.whats_new_core_lyrics_desc,
                demo = DemoId.LYRICS,
                icon = R.drawable.lyrics,
            ),
            FeatureEntry(
                id = "player_designs",
                heading = R.string.whats_new_core_player_designs_title,
                description = R.string.whats_new_core_player_designs_desc,
                demo = DemoId.PLAYER_DESIGNS,
                icon = R.drawable.palette,
            ),
            FeatureEntry(
                id = "equalizer",
                heading = R.string.whats_new_core_equalizer_title,
                description = R.string.whats_new_core_equalizer_desc,
                demo = DemoId.EQUALIZER,
                icon = R.drawable.equalizer,
            ),
            FeatureEntry(
                id = "sleep_timer",
                heading = R.string.whats_new_core_sleep_timer_title,
                description = R.string.whats_new_core_sleep_timer_desc,
                demo = DemoId.SLEEP_TIMER,
                icon = R.drawable.bedtime,
            ),
            FeatureEntry(
                id = "together",
                heading = R.string.whats_new_core_together_title,
                description = R.string.whats_new_core_together_desc,
                demo = DemoId.TOGETHER,
                icon = R.drawable.group,
            ),
            FeatureEntry(
                id = "recognition",
                heading = R.string.whats_new_core_recognition_title,
                description = R.string.whats_new_core_recognition_desc,
                demo = DemoId.RECOGNITION,
                icon = R.drawable.sound_wave,
            ),
            FeatureEntry(
                id = "local_music",
                heading = R.string.whats_new_core_local_music_title,
                description = R.string.whats_new_core_local_music_desc,
                demo = DemoId.LOCAL_MUSIC,
                icon = R.drawable.folder,
            ),
            FeatureEntry(
                id = "look_and_feel",
                heading = R.string.whats_new_core_look_and_feel_title,
                description = R.string.whats_new_core_look_and_feel_desc,
                demo = DemoId.LOOK_AND_FEEL,
                icon = R.drawable.gradient,
            ),
            FeatureEntry(
                id = "video_art",
                heading = R.string.whats_new_core_video_art_title,
                description = R.string.whats_new_core_video_art_desc,
                demo = DemoId.VIDEO_ART,
                icon = R.drawable.slow_motion_video,
            ),
            FeatureEntry(
                id = "cast",
                heading = R.string.whats_new_core_cast_title,
                description = R.string.whats_new_core_cast_desc,
                demo = DemoId.CAST,
                icon = R.drawable.cast,
                available = { BuildConfig.CAST_AVAILABLE },
            ),
        )

    /** The core features this build has. */
    fun availableCore(features: List<FeatureEntry> = coreFeatures): List<FeatureEntry> = features.filter { it.available() }

    /**
     * Every release's cards, newest first and with no limit. Debug builds show these from
     * Settings, so the next release's cards can be checked before its version number exists.
     */
    fun previewEntries(releases: List<WhatsNewRelease> = this.releases): List<FeatureEntry> =
        releases
            .flatMap { it.entries }
            .filter { it.available() }
            .distinctBy { it.id }

    /**
     * The cards with these [ids], in that order. The popup keeps only the ids across a rotation
     * or a theme change, which recreate the activity, and finds its cards again here.
     */
    fun entriesFor(ids: List<String>): List<FeatureEntry> {
        val all = (releases.flatMap { it.entries } + coreFeatures).associateBy { it.id }
        return ids.mapNotNull { all[it] }
    }

    /** The cards for [releases], newest first, each feature once, at most [MAX_NEW]. */
    fun newEntries(releases: List<WhatsNewRelease>): List<FeatureEntry> =
        releases
            .flatMap { it.entries }
            .filter { it.available() }
            .distinctBy { it.id }
            .take(MAX_NEW)

    /**
     * What Settings › What's new shows: the newest release that is not newer than the running
     * app and has something for this build, whatever was seen before.
     */
    fun latestUpTo(
        version: String,
        releases: List<WhatsNewRelease> = this.releases,
    ): List<WhatsNewRelease> =
        listOfNotNull(
            releases.firstOrNull { release ->
                Updater.compareVersions(release.version, version) <= 0 && release.entries.any { it.available() }
            },
        )
}
