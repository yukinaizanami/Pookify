package com.blazify.music.discord

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.blazify.music.utils.SecureHttp
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong

data class DiscordUser(
    val id: String,
    val username: String,
    val name: String,
    val avatar: String?,
)

object DiscordRpcManager {
    private const val TAG = "DiscordSvc"

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var _ready: Boolean = false

    @Volatile
    private var _authorized: Boolean = false

    @Volatile
    private var accessToken: String? = null

    @Volatile
    private var authorizeInProgress: Boolean = false

    @Volatile
    private var refreshRetryCount: Int = 0

    @Volatile
    private var lastActivitySentAtMs: Long = 0L

    @Volatile
    private var lastActivity: ActivityPayload? = null

    @Volatile private var currentSongId: String? = null
    @Volatile private var currentIsPlaying: Boolean = false
    @Volatile private var lastLargeImageUrl: String? = null
    @Volatile private var lastSmallImageUrl: String? = null
    private val currentActivityId = AtomicLong(0L)
    @Volatile private var imageResolutionJob: Job? = null
    @Volatile private var eventCollectionJob: Job? = null
    @Volatile private var currentActivityHadImages: Boolean = false
    private val reconnectMutex = Mutex()

    private val _accessTokenFlow = MutableStateFlow<String?>(null)
    val accessTokenFlow: StateFlow<String?> = _accessTokenFlow

    private val _connectionStatus = MutableStateFlow(Status.Disconnected)
    val connectionStatus: StateFlow<Status> = _connectionStatus

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError

    private val _currentUser = MutableStateFlow<DiscordUser?>(null)
    val currentUser: StateFlow<DiscordUser?> = _currentUser

    private val _settingsChanged = MutableStateFlow(0)
    val settingsChanged: StateFlow<Int> = _settingsChanged

    fun notifySettingsChanged() {
        Timber.tag(TAG).d("notifySettingsChanged: incrementing (count=%d), invalidating dedup", _settingsChanged.value + 1)
        _settingsChanged.value++
        currentSongId = null
        currentIsPlaying = false
    }

    fun invalidateCurrentSong() {
        currentSongId = null
        currentIsPlaying = false
        lastActivitySentAtMs = 0L
    }

    fun prefetchImages(imageUrls: List<String>) {
        val currentToken = accessToken ?: return
        val uncached = imageUrls.filter { it.isNotBlank() && DiscordExternalAssets.getCached(it) == null }
        if (uncached.isEmpty()) return
        scope.launch {
            DiscordExternalAssets.resolveBatch(uncached, currentAppId(), authHeader(currentToken))
        }
    }

    enum class Status { Disconnected, Authorizing, Connected }

    fun getAccessToken(): String? = accessToken

    fun isInitialized(): Boolean = initialized

    fun isAuthorized(): Boolean = _authorized

    fun isReady(): Boolean = _ready

    fun isShowingSong(songId: String, isPlaying: Boolean): Boolean {
        if (currentSongId != songId || currentIsPlaying != isPlaying) {
            return false
        }
        if (lastActivity == null) {
            return false
        }
        // If the last activity had images to resolve but none were sent,
        // and no resolution is in progress, allow the caller to retry.
        if (currentActivityHadImages &&
            lastActivity?.largeImage == null && lastActivity?.smallImage == null &&
            (imageResolutionJob == null || imageResolutionJob?.isCompleted == true)
        ) {
            return false
        }
        return true
    }

    fun clearLastError() {
        _lastError.value = null
    }

    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun currentAppId(): String =
        DiscordTokenStore.getCustomAppId() ?: BuildConfigProvider.appId

    private fun currentClientIdLong(): Long =
        currentAppId().toLongOrNull() ?: com.blazify.music.BuildConfig.DISCORD_APP_ID

    fun getCustomAppId(): String = DiscordTokenStore.getCustomAppId().orEmpty()

    fun setCustomAppId(appId: String?) {
        DiscordTokenStore.setCustomAppId(appId)
        val wasConnectedOrAuthorized = _ready || _authorized || _connectionStatus.value != Status.Disconnected
        val token = accessToken
        runCatching { gateway.close(1000, "custom app id changed") }
        runCatching { gateway.closeHttp() }
        _ready = false
        _authorized = false
        _connectionStatus.value = Status.Disconnected
        currentSongId = null
        currentIsPlaying = false
        lastActivity = null
        gateway = createGateway(scope)
        if (initialized && scope.isActive) {
            startEventCollection()
            if (wasConnectedOrAuthorized && !token.isNullOrBlank()) {
                reconnectWithToken(token)
            }
        }
    }

    private val auth: DiscordAuth = DiscordAuth()

    private var gateway: DiscordGateway = createGateway(scope)

    private fun authHeader(token: String): String =
        if (DiscordTokenStore.isUserToken()) token else "Bearer $token"

    private fun createGateway(scope: CoroutineScope): DiscordGateway =
        DiscordGateway(
            appId = currentAppId(),
            tokenProvider = { authHeader(accessToken ?: "") },
            externalScope = scope,
        )

    private fun startEventCollection() {
        eventCollectionJob?.cancel()
        eventCollectionJob = scope.launch {
            gateway.events.collect { event -> handleGatewayEvent(event) }
        }
    }

    fun init(context: Context) {
        DiscordTokenStore.init(context.applicationContext)
        if (initialized && scope.isActive) {
            Timber.tag(TAG).i("init: already initialized and active, skipping")
            return
        }
        if (!scope.isActive) {
            Timber.tag(TAG).i("init: recreating scope after previous destroy")
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            gateway = createGateway(scope)
        }
        initialized = true
        _connectionStatus.value = Status.Disconnected
        startEventCollection()
        Timber.tag(TAG).i("init: token store initialized, scheduling auto-rehydrate")

        scope.launch {
            val saved = DiscordTokenStore.retrieveSuspend()
            if (!saved.isNullOrEmpty()) {
                Timber.tag(TAG).i("init: found persisted token, reconnecting")
                reconnectWithToken(saved)
            } else {
                Timber.tag(TAG).i("init: no persisted token, waiting for explicit authorize")
            }
        }
    }

    fun authorize(activity: Activity, onComplete: (Boolean) -> Unit) {
        if (authorizeInProgress) {
            Timber.tag(TAG).w("authorize: already in progress, ignoring double-tap")
            scope.launch(Dispatchers.Main) { onComplete(false) }
            return
        }
        authorizeInProgress = true

        fun completeWith(success: Boolean) {
            scope.launch(Dispatchers.Main) { onComplete(success) }
        }

        if (_ready && _authorized) {
            Timber.tag(TAG).d("authorize: short-circuit — already ready and authorized")
            authorizeInProgress = false
            scope.launch(Dispatchers.Main) { onComplete(true) }
            return
        }
        if (_authorized) {
            Timber.tag(TAG).d("authorize: short-circuit — authorized but not ready, reconnecting")
            authorizeInProgress = false
            reconnectWithToken(accessToken ?: "")
            scope.launch(Dispatchers.Main) { onComplete(true) }
            return
        }

        _connectionStatus.value = Status.Authorizing
        _lastError.value = null
        refreshRetryCount = 0
        refreshRetryCount = 0

        scope.launch {
            try {
                val clientId = currentClientIdLong()
                val result = auth.authorize(activity, clientId = clientId)
                DiscordTokenStore.storeFull(
                    result.accessToken,
                    result.refreshToken,
                    result.expiresInSec,
                    isUserToken = false,
                )
                accessToken = result.accessToken
                _accessTokenFlow.value = result.accessToken
                _authorized = true

                try {
                    reconnectMutex.withLock {
                        runCatching { gateway.close(4000, "re-authorizing") }
                        gateway.connect()
                        gateway.identify(authHeader(result.accessToken))
                    }
                    completeWith(true)
                } catch (e: Throwable) {
                    Timber.tag(TAG).e(e, "authorize: gateway connect/identify failed")
                    _lastError.value = "discord_error_loopback_timeout"
                    _connectionStatus.value = Status.Disconnected
                    _ready = false
                    _authorized = false
                    completeWith(false)
                }
            } catch (e: DiscordAuthException.UserCancelled) {
                Timber.tag(TAG).i("authorize: user cancelled")
                _lastError.value = "discord_error_loopback_timeout"
                _connectionStatus.value = Status.Disconnected
                completeWith(false)
            } catch (e: DiscordAuthException.StateMismatch) {
                Timber.tag(TAG).w(e, "authorize: state mismatch")
                _lastError.value = "discord_error_invalid_scope"
                _connectionStatus.value = Status.Disconnected
                completeWith(false)
            } catch (e: DiscordAuthException.OAuthError) {
                Timber.tag(TAG).w(e, "authorize: Discord OAuth error (%s)", e.error)
                _lastError.value = buildString {
                    append("Discord OAuth error (").append(e.error).append(")")
                    if (e.description.isNotBlank()) append(": ").append(e.description)
                }
                _connectionStatus.value = Status.Disconnected
                completeWith(false)
            } catch (e: DiscordAuthException.NetworkFailure) {
                Timber.tag(TAG).e(e, "authorize: network failure")
                _lastError.value = "discord_error_loopback_timeout"
                _connectionStatus.value = Status.Disconnected
                completeWith(false)
            } catch (e: DiscordAuthException.NoBrowser) {
                Timber.tag(TAG).w(e, "authorize: no browser available")
                _lastError.value = "discord_error_no_browser"
                _connectionStatus.value = Status.Disconnected
                completeWith(false)
            } catch (e: DiscordAuthException.InvalidGrant) {
                Timber.tag(TAG).w(e, "authorize: invalid grant")
                _lastError.value = "discord_error_token_refresh_failed"
                _connectionStatus.value = Status.Disconnected
                completeWith(false)
            } catch (e: Throwable) {
                Timber.tag(TAG).e(e, "authorize: unexpected failure")
                _lastError.value = "discord_error_loopback_timeout"
                _connectionStatus.value = Status.Disconnected
                completeWith(false)
            } finally {
                authorizeInProgress = false
            }
        }
    }

    fun loginWithToken(rawToken: String, onComplete: (Boolean) -> Unit) {
        val cleanToken = rawToken.trim().removeSurrounding("\"").removePrefix("Bearer ").trim()
        if (cleanToken.isEmpty()) {
            scope.launch(Dispatchers.Main) { onComplete(false) }
            return
        }
        _connectionStatus.value = Status.Authorizing
        _lastError.value = null
        refreshRetryCount = 0
        scope.launch {
            try {
                reconnectMutex.withLock {
                    DiscordTokenStore.storeUserToken(cleanToken)
                    accessToken = cleanToken
                    _accessTokenFlow.value = cleanToken
                    _authorized = true
                    runCatching { gateway.close(4000, "token login") }
                    gateway.connect()
                    gateway.identify(cleanToken)
                }
                scope.launch(Dispatchers.Main) { onComplete(true) }
            } catch (e: Throwable) {
                Timber.tag(TAG).e(e, "loginWithToken: failed")
                _lastError.value = "discord_error_token_refresh_failed"
                _connectionStatus.value = Status.Disconnected
                _ready = false
                _authorized = false
                scope.launch(Dispatchers.Main) { onComplete(false) }
            }
        }
    }

    fun cancelAuthorize() {
        Timber.tag(TAG).i("cancelAuthorize: cancelling active authorization")
        auth.cancel()
    }

    fun fetchCurrentUser(token: String): DiscordUser? {
        return try {
            val request = Request.Builder()
                .url("https://discord.com/api/v10/users/@me")
                .header("Authorization", authHeader(token))
                .header("Accept", "application/json")
                .build()

            val (responseCode, responseBody) = SecureHttp.client.newCall(request).execute().use {
                it.code to (it.body?.string() ?: "")
            }

            val userJson = if (responseCode in 200..299) {
                JSONObject(responseBody)
            } else {
                Timber.tag(TAG).w("fetchCurrentUser: /users/@me HTTP $responseCode, trying /oauth2/@me")
                val oauthRequest = Request.Builder()
                    .url("https://discord.com/api/v10/oauth2/@me")
                    .header("Authorization", authHeader(token))
                    .header("Accept", "application/json")
                    .build()
                val (oauthCode, oauthBody) = SecureHttp.client.newCall(oauthRequest).execute().use {
                    it.code to (it.body?.string() ?: "")
                }
                if (oauthCode !in 200..299) {
                    Timber.tag(TAG).w("fetchCurrentUser: /oauth2/@me HTTP $oauthCode body=$oauthBody")
                    return null
                }
                JSONObject(oauthBody).optJSONObject("user") ?: return null
            }

            val id = userJson.getString("id")
            val username = userJson.getString("username")
            val name = userJson.optString("global_name").takeIf { it.isNotEmpty() && it != "null" } ?: username
            val avatarHash = userJson.optString("avatar")
            val avatar = if (avatarHash.isNotEmpty() && avatarHash != "null") {
                "https://cdn.discordapp.com/avatars/$id/$avatarHash.png"
            } else null

            DiscordUser(id, username, name, avatar)
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "fetchCurrentUser: exception")
            null
        }
    }

    fun setActivity(
        activity: DiscordActivity,
        songId: String? = null,
        isPlaying: Boolean = true,
        status: PresenceStatus = PresenceStatus.Online,
    ) {
        if (!_ready) {
            Timber.tag(TAG).w("setActivity: skipping — not ready (name=%s)", activity.name)
            return
        }

        val stateChanged = songId != currentSongId || isPlaying != currentIsPlaying ||
            (activity.largeImage != null && activity.largeImage != lastLargeImageUrl) ||
            (activity.smallImage != null && activity.smallImage != lastSmallImageUrl)

        val now = System.currentTimeMillis()
        if (!stateChanged &&
            lastActivitySentAtMs > 0L && (now - lastActivitySentAtMs) < 2_000L
        ) {
            Timber.tag(TAG).v("setActivity: debounced (<2s since last, stateChanged=%s)", stateChanged)
            return
        }
        lastActivitySentAtMs = now

        val prevSongId = currentSongId
        currentSongId = songId
        currentIsPlaying = isPlaying
        lastLargeImageUrl = activity.largeImage
        lastSmallImageUrl = activity.smallImage
        currentActivityId.incrementAndGet()

        val buttons = buildList {
            if (!activity.button1Label.isNullOrEmpty() && !activity.button1Url.isNullOrEmpty()) {
                add(activity.button1Label to activity.button1Url)
            }
            if (!activity.button2Label.isNullOrEmpty() && !activity.button2Url.isNullOrEmpty()) {
                add(activity.button2Label to activity.button2Url)
            }
        }

        val largeImageUrl = activity.largeImage?.takeIf(::isResolvableImageUrl)
        val smallImageUrl = activity.smallImage?.takeIf(::isResolvableImageUrl)
        currentActivityHadImages = largeImageUrl != null || smallImageUrl != null
        val cachedLarge = DiscordExternalAssets.getCached(largeImageUrl)
        val cachedSmall = DiscordExternalAssets.getCached(smallImageUrl)
        val currentToken = accessToken
        val pendingUrls = buildList {
            if (largeImageUrl != null && cachedLarge == null) add(largeImageUrl)
            if (smallImageUrl != null && cachedSmall == null) add(smallImageUrl)
        }

        fun sendPayload(largeImg: String?, smallImg: String?) {
            val payload = DiscordPresence.buildActivity(
                name = activity.name.orEmpty(),
                type = activityTypeToEnum(activity.activityType),
                details = activity.details,
                state = activity.state,
                largeImage = largeImg,
                largeText = activity.largeText,
                smallImage = smallImg,
                smallText = activity.smallText,
                startMs = activity.startTimestamp.takeIf { it > 0L },
                endMs = activity.endTimestamp?.takeIf { it > 0L },
                detailsUrl = activity.detailsUrl,
                stateUrl = activity.stateUrl,
                largeUrl = activity.largeUrl,
                statusDisplayType = activity.statusDisplayType,
                buttons = buttons,
            )
            lastActivity = payload
            try {
                val presenceJson = DiscordPresence.buildPresenceUpdate(
                    status = status,
                    activities = listOf(payload),
                )
                Timber.tag(TAG).i(
                    "setActivity: sending (type=%d, details=%s, songId=%s, isPlaying=%s, hasImg=%s)",
                    activity.activityType, activity.details, songId, isPlaying, largeImg != null,
                )
                gateway.presenceUpdate(presenceJson)
            } catch (e: IllegalStateException) {
                Timber.tag(TAG).w(e, "setActivity: gateway not open")
            } catch (e: Throwable) {
                Timber.tag(TAG).e(e, "setActivity: send failed")
            }
        }

        imageResolutionJob?.cancel()

        // Fast path: all images already cached or no token -> send single complete packet immediately
        if (pendingUrls.isEmpty() || currentToken == null) {
            sendPayload(cachedLarge, cachedSmall)
            return
        }

        val activityIdAtLaunch = currentActivityId.get()
        val isNewSongOrCleared = lastActivity == null || songId != prevSongId

        imageResolutionJob = scope.launch {
            val tokenHeader = authHeader(currentToken)
            // On a fresh song, wait briefly (<=1.6s) for Discord external-assets batch resolution
            // so the very first Gateway packet carries the album cover (avoiding Discord's image redraw delay).
            val quickResolved = if (isNewSongOrCleared) {
                kotlinx.coroutines.withTimeoutOrNull(1_600L) {
                    DiscordExternalAssets.resolveBatch(pendingUrls, currentAppId(), tokenHeader)
                }
            } else null

            if (activityIdAtLaunch != currentActivityId.get() || !_ready) return@launch

            if (quickResolved != null) {
                val largeImg = cachedLarge ?: quickResolved[largeImageUrl]
                val smallImg = cachedSmall ?: quickResolved[smallImageUrl]
                sendPayload(largeImg, smallImg)
                return@launch
            }

            // Fallback if network took >1.6s: send status now, then patch images when resolveBatch finishes.
            sendPayload(cachedLarge, cachedSmall)
            val resolved = DiscordExternalAssets.resolveBatch(pendingUrls, currentAppId(), tokenHeader)
            if (resolved.isEmpty()) return@launch
            if (activityIdAtLaunch != currentActivityId.get() || !_ready) return@launch
            val largeImg = cachedLarge ?: resolved[largeImageUrl]
            val smallImg = cachedSmall ?: resolved[smallImageUrl]
            if (largeImg != cachedLarge || smallImg != cachedSmall) {
                sendPayload(largeImg, smallImg)
            }
        }
    }

    fun clear() {
        if (!_ready) {
            Timber.tag(TAG).w("clear: skipping — not ready")
            return
        }
        if (lastActivity == null && currentSongId == null) {
            Timber.tag(TAG).d("clear: already cleared, skipping")
            return
        }
        lastActivity = null
        currentSongId = null
        currentIsPlaying = false
        lastLargeImageUrl = null
        lastSmallImageUrl = null
        currentActivityHadImages = false
        currentActivityId.incrementAndGet()
        imageResolutionJob?.cancel()
        try {
            gateway.presenceUpdate(
                DiscordPresence.buildPresenceUpdate(
                    status = PresenceStatus.Online,
                    activities = emptyList(),
                ),
            )
        } catch (e: IllegalStateException) {
            Timber.tag(TAG).w(e, "clear: gateway not open")
        } catch (e: Throwable) {
            Timber.tag(TAG).e(e, "clear: send failed")
        }
    }

    fun reconnectWithToken(token: String) {
        if (!initialized) {
            Timber.tag(TAG).w("reconnectWithToken: not initialized, ignoring")
            return
        }

        scope.launch {
            reconnectMutex.withLock {
                if ((_ready && _authorized && accessToken == token) ||
                    _connectionStatus.value == Status.Authorizing
                ) {
                    Timber.tag(TAG).d("reconnectWithToken: already connected/connecting, skipping")
                    return@withLock
                }
                accessToken = token
                _accessTokenFlow.value = token
                DiscordTokenStore.storeAccessToken(token)
                _connectionStatus.value = Status.Authorizing
                try {
                    val isUser = DiscordTokenStore.isUserToken()
                    val refreshToken = if (isUser) null else DiscordTokenStore.getRefreshToken()
                    val expiresAt = DiscordTokenStore.getExpiresAt()
                    val nowSec = System.currentTimeMillis() / 1000L
                    if (!isUser && !refreshToken.isNullOrEmpty() &&
                        expiresAt > 0L &&
                        (expiresAt - nowSec) < 3600L
                    ) {
                        Timber.tag(TAG).i("reconnectWithToken: proactive token refresh")
                        val refreshed = try {
                            auth.refresh(refreshToken, clientId = currentClientIdLong())
                        } catch (e: DiscordAuthException.InvalidGrant) {
                            Timber.tag(TAG).w(e, "reconnectWithToken: refresh invalid_grant, logging out")
                            _lastError.value = "discord_error_token_refresh_failed"
                            logout()
                            return@withLock
                        } catch (e: Throwable) {
                            Timber.tag(TAG).w(e, "reconnectWithToken: refresh failed, continuing with old token")
                            null
                        }
                        if (refreshed != null) {
                            Timber.tag(TAG).i(
                                "reconnectWithToken: refresh succeeded (new token length=%d, expiresIn=%d)",
                                refreshed.accessToken.length,
                                refreshed.expiresInSec,
                            )
                            accessToken = refreshed.accessToken
                            _accessTokenFlow.value = refreshed.accessToken
                            DiscordTokenStore.storeFull(
                                refreshed.accessToken,
                                refreshed.refreshToken,
                                refreshed.expiresInSec,
                                isUserToken = false,
                            )
                        }
                    }

                    runCatching { gateway.close(4000, "reconnecting") }
                    gateway.connect()
                    gateway.identify(authHeader(accessToken ?: token))
                } catch (e: Throwable) {
                    Timber.tag(TAG).e(e, "reconnectWithToken: connect/identify failed")
                    _lastError.value = "discord_error_loopback_timeout"
                    _connectionStatus.value = Status.Disconnected
                }
            }
        }
    }

    private suspend fun refreshAndReconnect() {
        if (DiscordTokenStore.isUserToken() || refreshRetryCount >= 1) {
            Timber.tag(TAG).w("refreshAndReconnect: Gateway rejected authentication (4004)")
            logout(preserveError = true)
            _lastError.value =
                "Discord rejected Gateway login (4004). Enable Discord Social SDK (Getting Started) and Public Client for your App ID in the Discord Developer Portal, or use Token Login."
            return
        }
        refreshRetryCount++

        val refreshToken = DiscordTokenStore.getRefreshToken()
        if (refreshToken.isNullOrEmpty()) {
            Timber.tag(TAG).w("refreshAndReconnect: no refresh token available, logging out")
            logout(preserveError = true)
            _lastError.value = "discord_error_token_refresh_failed"
            return
        }

        val refreshed = try {
            auth.refresh(refreshToken, clientId = currentClientIdLong())
        } catch (e: DiscordAuthException.InvalidGrant) {
            Timber.tag(TAG).w(e, "refreshAndReconnect: refresh token rejected, logging out")
            logout(preserveError = true)
            _lastError.value = "discord_error_token_refresh_failed"
            return
        } catch (e: Throwable) {
            Timber.tag(TAG).e(e, "refreshAndReconnect: token refresh failed")
            _lastError.value = "discord_error_token_refresh_failed"
            return
        }

        Timber.tag(TAG).i(
            "refreshAndReconnect: refresh succeeded (token length=%d, expiresIn=%d), reconnecting",
            refreshed.accessToken.length,
            refreshed.expiresInSec,
        )
        DiscordTokenStore.storeFull(
            refreshed.accessToken,
            refreshed.refreshToken,
            refreshed.expiresInSec,
        )
        reconnectWithToken(refreshed.accessToken)
    }

    fun disconnect() {
        Timber.tag(TAG).i("disconnect: closing gateway, clearing ready/authorized")
        currentActivityId.incrementAndGet()
        imageResolutionJob?.cancel()
        imageResolutionJob = null
        runCatching { gateway.close(1000, "user disconnect") }
        _connectionStatus.value = Status.Disconnected
        _ready = false
        _authorized = false
        lastActivity = null
        currentSongId = null
        currentIsPlaying = false
        lastLargeImageUrl = null
        lastSmallImageUrl = null
        lastActivitySentAtMs = 0L
        currentActivityHadImages = false
    }

    fun destroy() {
        Timber.tag(TAG).i("destroy: cancelling scope and tearing down (initialized=%s)", initialized)
        currentActivityId.incrementAndGet()
        imageResolutionJob?.cancel()
        imageResolutionJob = null
        eventCollectionJob?.cancel()
        eventCollectionJob = null
        runCatching { gateway.close(1000, "destroy") }
        runCatching { gateway.closeHttp() }
        scope.cancel()
        _ready = false
        _authorized = false
        initialized = false
        _connectionStatus.value = Status.Disconnected
        lastActivity = null
        currentSongId = null
        currentIsPlaying = false
        lastLargeImageUrl = null
        lastSmallImageUrl = null
        lastActivitySentAtMs = 0L
        currentActivityHadImages = false
    }

    fun logout(preserveError: Boolean = false) {
        Timber.tag(TAG).i("logout: clearing tokens and disconnecting")
        disconnect()
        accessToken = null
        _accessTokenFlow.value = null
        _currentUser.value = null
        DiscordTokenStore.clear()
        DiscordSuperProperties.reset()
        if (!preserveError) {
            _lastError.value = null
        }
        lastActivity = null
        currentActivityHadImages = false
    }

    private suspend fun handleGatewayEvent(event: GatewayEvent) {
        when (event) {
            is GatewayEvent.Ready -> {
                Timber.tag(TAG).i("gateway: READY (sessionId prefix=%s)", event.sessionId.take(8))
                refreshRetryCount = 0
                _ready = true
                _authorized = true
                _connectionStatus.value = Status.Connected
                _lastError.value = null
                val token = accessToken ?: return
                scope.launch {
                    val user = fetchCurrentUser(token)
                    _currentUser.value = user
                    if (user != null) {
                        Timber.tag(TAG).i("gateway READY: fetched user %s", user.username)
                    }
                }
            }
            is GatewayEvent.Resumed -> {
                Timber.tag(TAG).i("gateway: RESUMED")
                refreshRetryCount = 0
                _ready = true
                _authorized = true
                _connectionStatus.value = Status.Connected
                _lastError.value = null
            }
            is GatewayEvent.Disconnected -> {
                Timber.tag(TAG).i("gateway: Disconnected (code=%d, remote=%s, reason=%s)",
                    event.code, event.remote, event.reason)
                _ready = false
                _authorized = false
                _connectionStatus.value = Status.Disconnected
                currentSongId = null
                currentIsPlaying = false
                imageResolutionJob?.cancel()
                imageResolutionJob = null
                if (event.code in setOf(4001, 4004) && event.reason.contains("max reconnect", ignoreCase = true)) {
                    _lastError.value = when (event.code) {
                        4004 -> "discord_error_token_refresh_failed"
                        4001 -> "discord_error_invalid_scope"
                        else -> _lastError.value
                    }
                }
            }
            is GatewayEvent.InvalidSession -> {
                Timber.tag(TAG).w("gateway: InvalidSession (resumable=%s), closing WS to trigger reconnect", event.resumable)
                imageResolutionJob?.cancel()
                imageResolutionJob = null
            }
            is GatewayEvent.RefreshToken -> {
                Timber.tag(TAG).w("gateway: RefreshToken requested, refreshing and reconnecting")
                scope.launch { refreshAndReconnect() }
            }
            is GatewayEvent.Hello -> Unit
            is GatewayEvent.HeartbeatAck -> Unit
            is GatewayEvent.TextDispatch -> {
                Timber.tag(TAG).v("gateway: TextDispatch op=%d t=%s", event.op, event.t)
            }
        }
    }

    private fun isResolvableImageUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.startsWith("https://") || url.startsWith("http://") || url.startsWith("mp:")
    }

    private fun activityTypeToEnum(code: Int): ActivityType = when (code) {
        0 -> ActivityType.Playing
        1 -> ActivityType.Streaming
        2 -> ActivityType.Listening
        3 -> ActivityType.Watching
        4 -> ActivityType.Custom
        5 -> ActivityType.Competing
        else -> ActivityType.Listening
    }
}

private object BuildConfigProvider {
    val appId: String = com.blazify.music.BuildConfig.DISCORD_APP_ID.toString()
}
