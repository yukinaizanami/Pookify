package com.blazify.music.discord

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

object DiscordExternalAssets {

    private const val TAG = "DiscordSvc"
    private const val EXTERNAL_ASSETS_API =
        "https://discord.com/api/v9/applications/%s/external-assets"

    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, String>()
    private const val CACHE_MAX_SIZE = 128

    private val client: HttpClient by lazy {
        HttpClient(io.ktor.client.engine.cio.CIO) {
            install(io.ktor.client.plugins.HttpTimeout) {
                requestTimeoutMillis = 10_000L
                connectTimeoutMillis = 5_000L
                socketTimeoutMillis = 10_000L
            }
            expectSuccess = false
        }
    }

    fun getCached(imageUrl: String?): String? {
        if (imageUrl.isNullOrBlank()) return null
        if (imageUrl.startsWith("mp:")) return imageUrl
        return cache[imageUrl]
    }

    suspend fun resolve(
        imageUrl: String,
        appId: String,
        token: String,
    ): String? {
        return resolveBatch(listOf(imageUrl), appId, token)[imageUrl]
    }

    suspend fun resolveBatch(
        imageUrls: List<String>,
        appId: String,
        token: String,
    ): Map<String, String> {
        val valid = imageUrls.filter {
            it.startsWith("https://") || it.startsWith("http://") || it.startsWith("mp:")
        }.distinct()
        if (valid.isEmpty()) return emptyMap()

        val result = LinkedHashMap<String, String>(valid.size)
        val missing = mutableListOf<String>()
        for (url in valid) {
            val cached = getCached(url)
            if (cached != null) {
                result[url] = cached
            } else {
                missing += url
            }
        }
        if (missing.isEmpty()) return result

        Timber.tag(TAG).d("resolveBatch: resolving %d uncached image(s)", missing.size)

        try {
            val response = client.post(EXTERNAL_ASSETS_API.format(appId)) {
                header("Authorization", token)
                header("User-Agent", DiscordSuperProperties.USER_AGENT)
                header("X-Super-Properties", DiscordSuperProperties.base64)
                header("Content-Type", "application/json")
                setBody(json.encodeToString(ExternalAssetRequest(missing)))
            }

            val body = response.bodyAsText()
            val statusCode = response.status.value

            if (statusCode in 200..299 && body.isNotBlank()) {
                val parsed = json.decodeFromString<List<ExternalAssetResponse>>(body)
                parsed.forEachIndexed { idx, item ->
                    val assetPath = item.externalAssetPath ?: return@forEachIndexed
                    val origUrl = item.url ?: missing.getOrNull(idx) ?: return@forEachIndexed
                    val mp = "mp:$assetPath"
                    cache[origUrl] = mp
                    result[origUrl] = mp
                }
                trimCache()
            } else {
                Timber.tag(TAG).w("external-assets: HTTP %d: %s", statusCode, body.take(200))
            }
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "external-assets: batch failed")
        }
        return result
    }

    private fun trimCache() {
        if (cache.size > CACHE_MAX_SIZE) {
            val toRemove = cache.size - CACHE_MAX_SIZE
            cache.keys.take(toRemove).forEach { cache.remove(it) }
        }
    }

    fun clearCache() {
        Timber.tag(TAG).d("clearCache: clearing %d entries", cache.size)
        cache.clear()
    }

    fun close() {
        runCatching { client.close() }
    }

    @kotlinx.serialization.Serializable
    private data class ExternalAssetRequest(
        val urls: List<String>,
    )

    @kotlinx.serialization.Serializable
    private data class ExternalAssetResponse(
        val url: String? = null,
        @kotlinx.serialization.SerialName("external_asset_path")
        val externalAssetPath: String? = null,
    )
}
