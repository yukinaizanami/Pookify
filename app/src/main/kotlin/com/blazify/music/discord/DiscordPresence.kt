package com.blazify.music.discord

import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

enum class ActivityType(val code: Int) {
    Playing(0),
    Streaming(1),
    Listening(2),
    Watching(3),
    Custom(4),
    Competing(5),
}

enum class PresenceStatus(val wire: String) {
    Online("online"),
    Idle("idle"),
    Dnd("dnd"),
    Invisible("invisible"),
}

data class ActivityPayload(
    val name: String = "",
    val type: Int,
    val details: String? = null,
    val state: String? = null,
    val url: String? = null,
    val largeImage: String? = null,
    val largeText: String? = null,
    val smallImage: String? = null,
    val smallText: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val detailsUrl: String? = null,
    val stateUrl: String? = null,
    val largeUrl: String? = null,
    val statusDisplayType: Int? = null,
    val buttons: List<Pair<String, String>> = emptyList(),
)

object DiscordPresence {

    fun buildActivity(
        name: String = "",
        type: ActivityType,
        details: String? = null,
        state: String? = null,
        url: String? = null,
        largeImage: String? = null,
        largeText: String? = null,
        smallImage: String? = null,
        smallText: String? = null,
        startMs: Long? = null,
        endMs: Long? = null,
        detailsUrl: String? = null,
        stateUrl: String? = null,
        largeUrl: String? = null,
        statusDisplayType: Int? = null,
        buttons: List<Pair<String, String>> = emptyList(),
    ): ActivityPayload = ActivityPayload(
        name = name,
        type = type.code,
        details = details,
        state = state,
        url = url,
        largeImage = largeImage,
        largeText = largeText,
        smallImage = smallImage,
        smallText = smallText,
        startMs = startMs,
        endMs = endMs,
        detailsUrl = detailsUrl,
        stateUrl = stateUrl,
        largeUrl = largeUrl,
        statusDisplayType = statusDisplayType,
        buttons = buttons,
    ).also {
        Timber.tag(TAG).d(
            "buildActivity: name=%s, type=%d, details=%s, state=%s, buttons=%d, hasLargeImage=%s, hasSmallImage=%s",
            name, type.code, details?.take(40), state?.take(40), buttons.size,
            largeImage != null, smallImage != null,
        )
    }

    fun buildPresenceUpdate(
        status: PresenceStatus,
        afk: Boolean = false,
        since: Long = 0,
        activities: List<ActivityPayload>,
    ): String {
        val d = JSONObject()
        d.put("since", since)
        d.put("activities", JSONArray().apply { activities.forEach { put(activityToJson(it)) } })
        d.put("status", status.wire)
        d.put("afk", afk)

        val root = JSONObject()
        root.put("op", 3)
        root.put("d", d)
        val json = root.toString()
        Timber.tag(TAG).v("buildPresenceUpdate: activities=%d, status=%s", activities.size, status.wire)
        return json
    }

    private fun activityToJson(activity: ActivityPayload): JSONObject {
        val obj = JSONObject()
        obj.put("name", activity.name)
        obj.put("type", activity.type)
        activity.details?.let { obj.put("details", it) }
        activity.detailsUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?.let { obj.put("details_url", it) }
        activity.state?.let { obj.put("state", it) }
        activity.stateUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?.let { obj.put("state_url", it) }
        activity.url?.let { obj.put("url", it) }
        activity.statusDisplayType?.let { obj.put("status_display_type", it) }

        if (activity.startMs != null || activity.endMs != null) {
            val timestamps = JSONObject()
            activity.startMs?.let { timestamps.put("start", it) }
            activity.endMs?.let { timestamps.put("end", it) }
            obj.put("timestamps", timestamps)
        }

        // Include assets block when image paths are available.
        // These should be resolved via POST /api/v9/applications/{id}/external-assets
        // to get mp:external/<hash> references that Discord's Gateway accepts.
        if (activity.largeImage != null || activity.smallImage != null) {
            val assets = JSONObject()
            activity.largeImage?.let { assets.put("large_image", it) }
            activity.largeText?.let { assets.put("large_text", it) }
            activity.largeUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                ?.let { assets.put("large_url", it) }
            activity.smallImage?.let { assets.put("small_image", it) }
            activity.smallText?.let { assets.put("small_text", it) }
            obj.put("assets", assets)
        }

        // In Gateway op 3 PRESENCE_UPDATE, buttons is string[] (labels max 32 chars).
        // URLs are sent in metadata.button_urls so buttons are clickable.
        val validButtons = activity.buttons.filter { (label, url) ->
            label.isNotBlank() && (url.startsWith("https://") || url.startsWith("http://"))
        }.take(2)
        if (validButtons.isNotEmpty()) {
            val arr = JSONArray()
            val urlArr = JSONArray()
            validButtons.forEach { (label, url) ->
                arr.put(label.trim().take(32))
                urlArr.put(url.trim())
            }
            obj.put("buttons", arr)
            val metadata = JSONObject()
            metadata.put("button_urls", urlArr)
            obj.put("metadata", metadata)
        }

        return obj
    }

    private const val TAG = "DiscordSvc"
}
