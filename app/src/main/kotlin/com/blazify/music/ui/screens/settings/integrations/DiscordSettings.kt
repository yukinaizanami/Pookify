package com.blazify.music.ui.screens.settings.integrations

import android.app.Activity
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.media3.common.Player.STATE_READY
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.blazify.music.LocalPlayerAwareWindowInsets
import com.blazify.music.LocalPlayerConnection
import com.blazify.music.R
import com.blazify.music.constants.DiscordActivityNameKey
import com.blazify.music.constants.DiscordActivityTypeKey
import com.blazify.music.constants.DiscordAdvancedModeKey
import com.blazify.music.constants.DiscordAvatarKey
import com.blazify.music.constants.DiscordButton1EnabledKey
import com.blazify.music.constants.DiscordButton1LabelKey
import com.blazify.music.constants.DiscordButton1UrlKey
import com.blazify.music.constants.DiscordButton2EnabledKey
import com.blazify.music.constants.DiscordButton2LabelKey
import com.blazify.music.constants.DiscordButton2UrlKey
import com.blazify.music.constants.DiscordListenPlatformKey
import com.blazify.music.constants.DiscordDetailsTemplateKey
import com.blazify.music.constants.DiscordInfoDismissedKey
import com.blazify.music.constants.DiscordNameKey
import com.blazify.music.constants.DiscordStateTemplateKey
import com.blazify.music.constants.DiscordUserStatusKey
import com.blazify.music.constants.DiscordUseSpotifyMetaKey
import com.blazify.music.constants.DiscordShowSpotifyIdKey
import com.blazify.music.constants.DiscordShowWhenPausedKey
import com.blazify.music.constants.DiscordUsernameKey
import com.blazify.music.constants.EnableDiscordRPCKey
import com.blazify.music.utils.SpotifyTrackCache
import com.blazify.music.db.entities.Song
import com.blazify.music.discord.DiscordDefaults
import com.blazify.music.discord.DiscordRpcManager
import com.blazify.music.discord.DiscordTemplateRenderer
import com.blazify.music.ui.component.EnumDialog
import com.blazify.music.ui.component.DefaultDialog
import com.blazify.music.ui.component.IconButton
import com.blazify.music.ui.component.Material3SettingsGroup
import com.blazify.music.ui.component.Material3SettingsItem
import com.blazify.music.ui.utils.backToMain
import com.blazify.music.utils.dataStore
import com.blazify.music.utils.makeTimeString
import com.blazify.music.utils.safeDataStoreEdit
import com.blazify.music.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun DiscordSettings(
    navController: NavController,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val song by playerConnection.currentSong.collectAsStateWithLifecycle(null)
    val playbackState by playerConnection.playbackState.collectAsStateWithLifecycle()

    var position by rememberSaveable(playbackState) {
        mutableLongStateOf(playerConnection.player.currentPosition)
    }

    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    var discordUsername by rememberPreference(DiscordUsernameKey, "")
    var discordName by rememberPreference(DiscordNameKey, "")
    var discordAvatar by rememberPreference(DiscordAvatarKey, "")
    var infoDismissed by rememberPreference(DiscordInfoDismissedKey, false)

    val (discordRPC, onDiscordRPCChange) = rememberPreference(EnableDiscordRPCKey, true)
    val (advancedMode, onAdvancedModeChange) = rememberPreference(DiscordAdvancedModeKey, false)

    val (activityType, onActivityTypeChange) = rememberPreference(DiscordActivityTypeKey, DiscordDefaults.ACTIVITY_TYPE)
    val (activityName, onActivityNameChange) = rememberPreference(DiscordActivityNameKey, DiscordDefaults.ACTIVITY_NAME)
    val (stateTemplate, onStateTemplateChange) = rememberPreference(DiscordStateTemplateKey, DiscordDefaults.STATE_TEMPLATE)
    val (detailsTemplate, onDetailsTemplateChange) = rememberPreference(DiscordDetailsTemplateKey, DiscordDefaults.DETAILS_TEMPLATE)
    val (btn1Enabled, onBtn1EnabledChange) = rememberPreference(DiscordButton1EnabledKey, true)
    val (btn1Label, onBtn1LabelChange) = rememberPreference(DiscordButton1LabelKey, DiscordDefaults.BUTTON1_LABEL)
    val (btn1Url, onBtn1UrlChange) = rememberPreference(DiscordButton1UrlKey, DiscordDefaults.BUTTON1_URL_TEMPLATE)
    val (btn2Enabled, onBtn2EnabledChange) = rememberPreference(DiscordButton2EnabledKey, true)
    val (btn2Label, onBtn2LabelChange) = rememberPreference(DiscordButton2LabelKey, DiscordDefaults.BUTTON2_LABEL)
    val (btn2Url, onBtn2UrlChange) = rememberPreference(DiscordButton2UrlKey, DiscordDefaults.BUTTON2_URL)
    val (userStatus, onUserStatusChange) = rememberPreference(DiscordUserStatusKey, DiscordDefaults.USER_STATUS)
    val (useSpotifyMeta, onUseSpotifyMetaChange) = rememberPreference(DiscordUseSpotifyMetaKey, false)
    val (showSpotifyId, onShowSpotifyIdChange) = rememberPreference(DiscordShowSpotifyIdKey, false)
    val (showWhenPaused, onShowWhenPausedChange) = rememberPreference(DiscordShowWhenPausedKey, false)
    val (listenPlatform, onListenPlatformChange) = rememberPreference(DiscordListenPlatformKey, "pookify")
    var showSpotifyLinkDialog by remember { mutableStateOf(false) }
    var showListenPlatformDialog by remember { mutableStateOf(false) }
    var showCustomAppIdDialog by remember { mutableStateOf(false) }
    var customAppIdDisplay by remember { mutableStateOf(DiscordRpcManager.getCustomAppId()) }
    var showTokenLoginDialog by remember { mutableStateOf(false) }
    var manualTokenInput by remember { mutableStateOf("") }
    var spotifyMetaRevision by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { SpotifyTrackCache.init(context) }
    val currentSpotifyMeta = remember(song?.song?.id, spotifyMetaRevision) {
        val current = song
        SpotifyTrackCache.get(
            songId = current?.song?.id,
            artist = current?.artists?.joinToString { it.name }.orEmpty(),
            title = current?.song?.title.orEmpty(),
        )
    }

    var showActivityTypeDialog by remember { mutableStateOf(false) }
    var showActivityNameDialog by remember { mutableStateOf(false) }
    var showStateDialog by remember { mutableStateOf(false) }
    var showDetailsDialog by remember { mutableStateOf(false) }
    var showBtn1LabelDialog by remember { mutableStateOf(false) }
    var showBtn1UrlDialog by remember { mutableStateOf(false) }
    var showBtn2LabelDialog by remember { mutableStateOf(false) }
    var showBtn2UrlDialog by remember { mutableStateOf(false) }
    var showUserStatusDialog by remember { mutableStateOf(false) }

    val fetchedUser by DiscordRpcManager.currentUser.collectAsState()
    val accessToken by DiscordRpcManager.accessTokenFlow.collectAsState()
    val displayUser = fetchedUser
    val displayName = displayUser?.name?.ifEmpty { null } ?: discordName
    val displayUsername = displayUser?.username?.ifEmpty { null } ?: discordUsername
    val displayAvatar = displayUser?.avatar ?: discordAvatar
    val isLoggedIn = !accessToken.isNullOrEmpty()
    var isBusy by remember { mutableStateOf(false) }

    val connectionStatus by DiscordRpcManager.connectionStatus.collectAsState()

    val statusText = when {
        connectionStatus == DiscordRpcManager.Status.Connected -> stringResource(R.string.discord_status_connected)
        connectionStatus == DiscordRpcManager.Status.Authorizing -> stringResource(R.string.discord_status_authorizing)
        !DiscordRpcManager.isInitialized() -> stringResource(R.string.discord_status_not_initialized)
        DiscordRpcManager.isAuthorized() -> stringResource(R.string.discord_status_authorized)
        else -> ""
    }

    val lastErrorKey by DiscordRpcManager.lastError.collectAsState()
    val lastErrorText = lastErrorKey?.let { key ->
        val resId = when (key) {
            "discord_error_loopback_unbound" -> R.string.discord_error_loopback_unbound
            "discord_error_loopback_timeout" -> R.string.discord_error_loopback_timeout
            "discord_error_no_browser" -> R.string.discord_error_no_browser
            "discord_error_token_refresh_failed" -> R.string.discord_error_token_refresh_failed
            "discord_error_invalid_scope" -> R.string.discord_error_invalid_scope
            else -> null
        }
        if (resId != null) stringResource(resId) else key
    }

    LaunchedEffect(Unit) {
        if (!DiscordRpcManager.isInitialized()) {
            DiscordRpcManager.init(context)
        }
    }

    LaunchedEffect(fetchedUser) {
        if (fetchedUser != null) {
            discordUsername = fetchedUser!!.username
            discordName = fetchedUser!!.name
            discordAvatar = fetchedUser!!.avatar ?: ""
        }
    }

    LaunchedEffect(playbackState) {
        if (playbackState == STATE_READY) {
            while (isActive) {
                delay(100)
                position = playerConnection.player.currentPosition
            }
        }
    }

    val activityTypeLabel = when (activityType) {
        "0" -> stringResource(R.string.discord_activity_playing)
        "3" -> stringResource(R.string.discord_activity_watching)
        "5" -> stringResource(R.string.discord_activity_competing)
        else -> stringResource(R.string.discord_activity_listening)
    }

    val userStatusLabel = when (userStatus) {
        "idle" -> stringResource(R.string.discord_status_idle)
        "dnd" -> stringResource(R.string.discord_status_dnd)
        else -> stringResource(R.string.discord_status_online)
    }

    fun onPrefChanged() {
        DiscordRpcManager.notifySettingsChanged()
    }

    Column(
        modifier =
            Modifier
                .windowInsetsPadding(
                    LocalPlayerAwareWindowInsets.current.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                ).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
    ) {
        Spacer(
            Modifier.windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top),
            ),
        )

        AnimatedVisibility(visible = !infoDismissed) {
            Card(
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.warning),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.discord_information_warning),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            onClick = { infoDismissed = true },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(stringResource(R.string.dismiss))
                        }
                    }
                }
            }
        }

        if (statusText.isNotEmpty()) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        if (!lastErrorText.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.warning),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.discord_error_banner_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = lastErrorText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            onClick = { DiscordRpcManager.clearLastError() },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(stringResource(R.string.dismiss))
                        }
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(28.dp),
            colors =
                CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .padding(
                            start = 20.dp,
                            end = 20.dp,
                            top = 20.dp,
                            bottom = if (isLoggedIn) 20.dp else 8.dp,
                        ).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(56.dp)) {
                    if (isLoggedIn && displayAvatar.isNotEmpty()) {
                        AsyncImage(
                            model = displayAvatar,
                            contentDescription = null,
                            modifier =
                                Modifier
                                    .size(56.dp)
                                    .clip(CircleShape),
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.discord),
                            contentDescription = null,
                            modifier =
                                Modifier
                                    .size(36.dp)
                                    .align(Alignment.Center)
                                    .alpha(0.4f),
                        )
                    }
                }

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text =
                            if (isLoggedIn) {
                                displayName
                            } else {
                                stringResource(R.string.not_logged_in)
                            },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.alpha(if (isLoggedIn) 1f else 0.5f),
                    )
                    if (displayUsername.isNotEmpty()) {
                        Text(
                            text = "@$displayUsername",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!isLoggedIn) {
                        Text(
                            text = stringResource(R.string.discord_connect_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isLoggedIn) {
                    OutlinedButton(onClick = {
                        discordName = ""
                        discordUsername = ""
                        discordAvatar = ""
                        coroutineScope.launch(Dispatchers.IO) {
                            try {
                                DiscordRpcManager.logout()
                            } catch (e: Exception) {
                                Timber.e(e, "Discord logout failed")
                            }
                        }
                    }) {
                        Text(stringResource(R.string.action_logout))
                    }
                }
            }

            if (!isLoggedIn) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!isBusy) {
                            OutlinedButton(
                                onClick = {
                                    isBusy = true
                                    val activity = findActivity(context)
                                    if (activity == null) {
                                        isBusy = false
                                        Timber.w("DiscordSettings: cannot start authorize without Activity context")
                                    } else {
                                        DiscordRpcManager.authorize(activity) { success ->
                                            isBusy = false
                                            if (success) {
                                                coroutineScope.launch(Dispatchers.IO) {
                                                    val token = DiscordRpcManager.getAccessToken()
                                                    if (token != null) {
                                                        val user = DiscordRpcManager.fetchCurrentUser(token)
                                                        if (user != null) {
                                                            withContext(Dispatchers.Main) {
                                                                discordUsername = user.username
                                                                discordName = user.name
                                                                discordAvatar = user.avatar ?: ""
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    text = stringResource(R.string.action_login),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OutlinedButton(
                                onClick = { showTokenLoginDialog = true },
                            ) {
                                Text(
                                    text = "Token Login",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OutlinedButton(
                                onClick = { showCustomAppIdDialog = true },
                            ) {
                                Text(
                                    text = if (customAppIdDisplay.isBlank()) "App ID" else "Custom ID",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (showTokenLoginDialog) {
                DefaultDialog(
                    onDismiss = { showTokenLoginDialog = false },
                    title = { Text("Login with Discord Token") },
                    buttons = {
                        TextButton(onClick = { showTokenLoginDialog = false }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                        TextButton(
                            onClick = {
                                val entered = manualTokenInput
                                showTokenLoginDialog = false
                                isBusy = true
                                DiscordRpcManager.loginWithToken(entered) { success ->
                                    isBusy = false
                                    if (success) {
                                        manualTokenInput = ""
                                        coroutineScope.launch(Dispatchers.IO) {
                                            val token = DiscordRpcManager.getAccessToken()
                                            if (token != null) {
                                                val user = DiscordRpcManager.fetchCurrentUser(token)
                                                if (user != null) {
                                                    withContext(Dispatchers.Main) {
                                                        discordUsername = user.username
                                                        discordName = user.name
                                                        discordAvatar = user.avatar ?: ""
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            enabled = manualTokenInput.isNotBlank(),
                        ) {
                            Text(stringResource(R.string.action_login))
                        }
                    },
                ) {
                    OutlinedTextField(
                        value = manualTokenInput,
                        onValueChange = { manualTokenInput = it },
                        label = { Text("Discord Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (isBusy) {
                LinearProgressIndicator(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }

        Material3SettingsGroup(
            title = stringResource(R.string.options),
            items =
                listOf(
                    Material3SettingsItem(
                        title = { Text(stringResource(R.string.enable_discord_rpc)) },
                        trailingContent = {
                            Switch(
                                checked = discordRPC,
                                onCheckedChange = onDiscordRPCChange,
                                enabled = isLoggedIn,
                                thumbContent = {
                                    Icon(
                                        painter = painterResource(
                                            id = if (discordRPC) R.drawable.check else R.drawable.close
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize),
                                    )
                                }
                            )
                        },
                        enabled = isLoggedIn,
                        onClick = { if (isLoggedIn) onDiscordRPCChange(!discordRPC) },
                    ),
                    Material3SettingsItem(
                        title = { Text(stringResource(R.string.discord_advanced_mode)) },
                        description = { Text(stringResource(R.string.discord_advanced_mode_description)) },
                        trailingContent = {
                            Switch(
                                checked = advancedMode,
                                onCheckedChange = {
                                    onAdvancedModeChange(it)
                                    onPrefChanged()
                                },
                                enabled = isLoggedIn,
                                thumbContent = {
                                    Icon(
                                        painter = painterResource(
                                            id = if (advancedMode) R.drawable.check else R.drawable.close
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize),
                                    )
                                },
                            )
                        },
                        enabled = isLoggedIn,
                        onClick = {
                            if (isLoggedIn) {
                                onAdvancedModeChange(!advancedMode)
                                onPrefChanged()
                            }
                        },
                    ),
                    Material3SettingsItem(
                        title = { Text("Show status when paused") },
                        description = { Text("Keep showing Paused status on Discord when music is paused (off clears status)") },
                        trailingContent = {
                            Switch(
                                checked = showWhenPaused,
                                onCheckedChange = {
                                    onShowWhenPausedChange(it)
                                    if (!it) DiscordRpcManager.clear()
                                    onPrefChanged()
                                },
                                enabled = isLoggedIn,
                                thumbContent = {
                                    Icon(
                                        painter = painterResource(
                                            id = if (showWhenPaused) R.drawable.check else R.drawable.close
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize),
                                    )
                                },
                            )
                        },
                        enabled = isLoggedIn,
                        onClick = {
                            if (isLoggedIn) {
                                val next = !showWhenPaused
                                onShowWhenPausedChange(next)
                                if (!next) DiscordRpcManager.clear()
                                onPrefChanged()
                            }
                        },
                    ),
                    Material3SettingsItem(
                        title = { Text("Use Spotify Song Name & ID") },
                        description = { Text("Display cached/linked Spotify track name and link button in Discord RPC") },
                        trailingContent = {
                            Switch(
                                checked = useSpotifyMeta,
                                onCheckedChange = {
                                    onUseSpotifyMetaChange(it)
                                    onPrefChanged()
                                },
                                enabled = isLoggedIn,
                                thumbContent = {
                                    Icon(
                                        painter = painterResource(
                                            id = if (useSpotifyMeta) R.drawable.check else R.drawable.close
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize),
                                    )
                                },
                            )
                        },
                        enabled = isLoggedIn,
                        onClick = {
                            if (isLoggedIn) {
                                onUseSpotifyMetaChange(!useSpotifyMeta)
                                onPrefChanged()
                            }
                        },
                    ),
                    Material3SettingsItem(
                        title = { Text("Show Spotify Song ID") },
                        description = { Text("Append the Spotify track ID alongside the song name in Discord status") },
                        trailingContent = {
                            Switch(
                                checked = showSpotifyId,
                                onCheckedChange = {
                                    onShowSpotifyIdChange(it)
                                    onPrefChanged()
                                },
                                enabled = isLoggedIn,
                                thumbContent = {
                                    Icon(
                                        painter = painterResource(
                                            id = if (showSpotifyId) R.drawable.check else R.drawable.close
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize),
                                    )
                                },
                            )
                        },
                        enabled = isLoggedIn,
                        onClick = {
                            if (isLoggedIn) {
                                onShowSpotifyIdChange(!showSpotifyId)
                                onPrefChanged()
                            }
                        },
                    ),
                    Material3SettingsItem(
                        title = { Text("Listen Button Platform") },
                        description = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    when (listenPlatform) {
                                        "spotify" -> "Listen on Spotify"
                                        "both" -> "Both (YouTube Music + Spotify)"
                                        "applemusic" -> "Listen on Apple Music"
                                        "ytmusic" -> "Listen on YouTube Music"
                                        else -> "Default: Get Pookify + Play on Pookify"
                                    },
                                )
                                val options = listOf(
                                    "pookify" to "Get + Play Pookify",
                                    "spotify" to "Spotify",
                                    "ytmusic" to "YouTube Music",
                                    "both" to "YT + Spotify",
                                    "applemusic" to "Apple Music",
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    options.forEach { (id, label) ->
                                        val selected = listenPlatform == id
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                onListenPlatformChange(id)
                                                coroutineScope.launch(Dispatchers.IO) {
                                                    context.safeDataStoreEdit { prefs -> prefs[DiscordListenPlatformKey] = id }
                                                    withContext(Dispatchers.Main) { onPrefChanged() }
                                                }
                                            },
                                            label = { Text(label) },
                                            leadingIcon = if (selected) {
                                                {
                                                    Icon(
                                                        painter = painterResource(R.drawable.check),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                                                    )
                                                }
                                            } else null,
                                        )
                                    }
                                }
                            }
                        },
                        onClick = { showListenPlatformDialog = true },
                    ),
                    Material3SettingsItem(
                        title = { Text("Discord App ID (Pookify Branding)") },
                        description = {
                            Text(
                                if (customAppIdDisplay.isBlank()) {
                                    "Default: Pookify (1587907210414129346) — tap to use a different Discord App ID"
                                } else {
                                    "Custom App ID: $customAppIdDisplay"
                                },
                            )
                        },
                        onClick = { showCustomAppIdDialog = true },
                    ),
                    Material3SettingsItem(
                        title = { Text("Link Current Song to Spotify") },
                        description = {
                            Text(
                                currentSpotifyMeta?.let { "${it.spotifyName} (${it.spotifyId})" }
                                    ?: "Paste a Spotify track URL or 22-character ID for this song",
                            )
                        },
                        enabled = song != null,
                        onClick = { if (song != null) showSpotifyLinkDialog = true },
                    ),
                ),
        )

        AnimatedVisibility(
            visible = advancedMode && isLoggedIn,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Column {
                Spacer(Modifier.height(8.dp))

                Material3SettingsGroup(
                    title = stringResource(R.string.discord_presence),
                    items =
                        listOf(
                            Material3SettingsItem(
                                title = { Text(stringResource(R.string.discord_activity_type)) },
                                description = { Text(activityTypeLabel) },
                                onClick = { showActivityTypeDialog = true },
                            ),
                            Material3SettingsItem(
                                title = { Text(stringResource(R.string.discord_activity_name)) },
                                description = { Text(activityName.ifEmpty { "(default)" }) },
                                onClick = { showActivityNameDialog = true },
                            ),
                            Material3SettingsItem(
                                title = { Text(stringResource(R.string.discord_state)) },
                                description = { Text(stateTemplate) },
                                onClick = { showStateDialog = true },
                            ),
                            Material3SettingsItem(
                                title = { Text(stringResource(R.string.discord_details)) },
                                description = { Text(detailsTemplate) },
                                onClick = { showDetailsDialog = true },
                            ),
                        ),
                )

                Spacer(Modifier.height(8.dp))

                Material3SettingsGroup(
                    title = stringResource(R.string.discord_buttons),
                    items =
                        buildList {
                            add(
                                Material3SettingsItem(
                                    title = { Text(stringResource(R.string.discord_enable_button_1)) },
                                    trailingContent = {
                                        Switch(
                                            checked = btn1Enabled,
                                            onCheckedChange = {
                                                onBtn1EnabledChange(it)
                                                onPrefChanged()
                                            },
                                            thumbContent = {
                                                Icon(
                                                    painter = painterResource(
                                                        id = if (btn1Enabled) R.drawable.check else R.drawable.close
                                                    ),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(SwitchDefaults.IconSize),
                                                )
                                            },
                                        )
                                    },
                                    onClick = {
                                        onBtn1EnabledChange(!btn1Enabled)
                                        onPrefChanged()
                                    },
                                ),
                            )
                            if (btn1Enabled) {
                                add(
                                    Material3SettingsItem(
                                        title = { Text("${stringResource(R.string.discord_button_1)} — ${stringResource(R.string.discord_button_label)}") },
                                        description = { Text(btn1Label) },
                                        onClick = { showBtn1LabelDialog = true },
                                    ),
                                )
                                add(
                                    Material3SettingsItem(
                                        title = { Text("${stringResource(R.string.discord_button_1)} — ${stringResource(R.string.discord_button_url)}") },
                                        description = { Text(btn1Url) },
                                        onClick = { showBtn1UrlDialog = true },
                                    ),
                                )
                            }
                            add(
                                Material3SettingsItem(
                                    title = { Text(stringResource(R.string.discord_enable_button_2)) },
                                    trailingContent = {
                                        Switch(
                                            checked = btn2Enabled,
                                            onCheckedChange = {
                                                onBtn2EnabledChange(it)
                                                onPrefChanged()
                                            },
                                            thumbContent = {
                                                Icon(
                                                    painter = painterResource(
                                                        id = if (btn2Enabled) R.drawable.check else R.drawable.close
                                                    ),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(SwitchDefaults.IconSize),
                                                )
                                            },
                                        )
                                    },
                                    onClick = {
                                        onBtn2EnabledChange(!btn2Enabled)
                                        onPrefChanged()
                                    },
                                ),
                            )
                            if (btn2Enabled) {
                                add(
                                    Material3SettingsItem(
                                        title = { Text("${stringResource(R.string.discord_button_2)} — ${stringResource(R.string.discord_button_label)}") },
                                        description = { Text(btn2Label) },
                                        onClick = { showBtn2LabelDialog = true },
                                    ),
                                )
                                add(
                                    Material3SettingsItem(
                                        title = { Text("${stringResource(R.string.discord_button_2)} — ${stringResource(R.string.discord_button_url)}") },
                                        description = { Text(btn2Url) },
                                        onClick = { showBtn2UrlDialog = true },
                                    ),
                                )
                            }
                        },
                )

                Spacer(Modifier.height(8.dp))

                Material3SettingsGroup(
                    title = stringResource(R.string.discord_status),
                    items =
                        listOf(
                            Material3SettingsItem(
                                title = { Text(stringResource(R.string.discord_status)) },
                                description = { Text(userStatusLabel) },
                                onClick = { showUserStatusDialog = true },
                            ),
                        ),
                )

                Spacer(Modifier.height(12.dp))
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.discord_rpc_preview),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp, top = 8.dp),
        )

        RichPresence(
            song = song,
            currentPlaybackTimeMillis = position,
            advancedMode = advancedMode,
            activityType = activityType,
            stateTemplate = stateTemplate,
            detailsTemplate = detailsTemplate,
            btn1Label = btn1Label,
            btn1Url = btn1Url,
            btn1Enabled = btn1Enabled,
            btn2Label = btn2Label,
            btn2Url = btn2Url,
            btn2Enabled = btn2Enabled,
            spotifyId = currentSpotifyMeta?.spotifyId.orEmpty(),
            spotifyName = currentSpotifyMeta?.spotifyName.orEmpty(),
            appleMusicUrl = currentSpotifyMeta?.appleMusicUrl.orEmpty(),
            useSpotifyMeta = useSpotifyMeta,
            showSpotifyId = showSpotifyId,
            listenPlatform = listenPlatform,
        )

        Spacer(Modifier.height(24.dp))
    }

    if (showActivityTypeDialog) {
        EnumDialog(
            onDismiss = { showActivityTypeDialog = false },
            onSelect = { value ->
                onActivityTypeChange(value)
                showActivityTypeDialog = false
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { it[DiscordActivityTypeKey] = value }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            title = stringResource(R.string.discord_activity_type),
            current = activityType,
            values = listOf(DiscordDefaults.ACTIVITY_TYPE_LISTENING, DiscordDefaults.ACTIVITY_TYPE_PLAYING, DiscordDefaults.ACTIVITY_TYPE_WATCHING, DiscordDefaults.ACTIVITY_TYPE_COMPETING),
            valueText = { value ->
                when (value) {
                    "0" -> stringResource(R.string.discord_activity_playing)
                    "3" -> stringResource(R.string.discord_activity_watching)
                    "5" -> stringResource(R.string.discord_activity_competing)
                    else -> stringResource(R.string.discord_activity_listening)
                }
            },
        )
    }

    if (showActivityNameDialog) {
        TemplateFieldDialog(
            title = stringResource(R.string.discord_activity_name),
            value = activityName,
            onDone = {
                onActivityNameChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordActivityNameKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            onDismiss = { showActivityNameDialog = false },
        )
    }

    if (showStateDialog) {
        TemplateFieldDialog(
            title = stringResource(R.string.discord_state),
            value = stateTemplate,
            onDone = {
                onStateTemplateChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordStateTemplateKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            onDismiss = { showStateDialog = false },
        )
    }

    if (showDetailsDialog) {
        TemplateFieldDialog(
            title = stringResource(R.string.discord_details),
            value = detailsTemplate,
            onDone = {
                onDetailsTemplateChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordDetailsTemplateKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            onDismiss = { showDetailsDialog = false },
        )
    }

    if (showBtn1LabelDialog) {
        TemplateFieldDialog(
            title = "${stringResource(R.string.discord_button_1)} — ${stringResource(R.string.discord_button_label)}",
            value = btn1Label,
            onDone = {
                onBtn1LabelChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordButton1LabelKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            onDismiss = { showBtn1LabelDialog = false },
        )
    }

    if (showBtn1UrlDialog) {
        TemplateFieldDialog(
            title = "${stringResource(R.string.discord_button_1)} — ${stringResource(R.string.discord_button_url)}",
            value = btn1Url,
            showPremadeLinks = true,
            onDone = {
                onBtn1UrlChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordButton1UrlKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            onDismiss = { showBtn1UrlDialog = false },
        )
    }

    if (showBtn2LabelDialog) {
        TemplateFieldDialog(
            title = "${stringResource(R.string.discord_button_2)} — ${stringResource(R.string.discord_button_label)}",
            value = btn2Label,
            onDone = {
                onBtn2LabelChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordButton2LabelKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            onDismiss = { showBtn2LabelDialog = false },
        )
    }

    if (showBtn2UrlDialog) {
        TemplateFieldDialog(
            title = "${stringResource(R.string.discord_button_2)} — ${stringResource(R.string.discord_button_url)}",
            value = btn2Url,
            showPremadeLinks = true,
            onDone = {
                onBtn2UrlChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordButton2UrlKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            onDismiss = { showBtn2UrlDialog = false },
        )
    }

    if (showListenPlatformDialog) {
        EnumDialog(
            onDismiss = { showListenPlatformDialog = false },
            onSelect = {
                onListenPlatformChange(it)
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordListenPlatformKey] = it }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
                showListenPlatformDialog = false
            },
            title = "Listen Button Platform",
            current = listenPlatform,
            values = listOf("pookify", "ytmusic", "spotify", "both", "applemusic"),
            valueText = {
                when (it) {
                    "spotify" -> "Listen on Spotify"
                    "both" -> "Both (YouTube Music + Spotify)"
                    "applemusic" -> "Listen on Apple Music"
                    "ytmusic" -> "Listen on YouTube Music"
                    else -> "Default: Get Pookify + Play on Pookify"
                }
            },
        )
    }

    if (showCustomAppIdDialog) {
        var appIdInput by remember { mutableStateOf(customAppIdDisplay) }
        DefaultDialog(
            onDismiss = { showCustomAppIdDialog = false },
            title = { Text("Custom Discord App ID") },
            buttons = {
                if (customAppIdDisplay.isNotBlank()) {
                    TextButton(
                        onClick = {
                            DiscordRpcManager.setCustomAppId(null)
                            customAppIdDisplay = ""
                            showCustomAppIdDialog = false
                        },
                    ) {
                        Text("Reset")
                    }
                }
                TextButton(onClick = { showCustomAppIdDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
                TextButton(
                    onClick = {
                        val cleaned = appIdInput.trim()
                        DiscordRpcManager.setCustomAppId(cleaned)
                        customAppIdDisplay = DiscordRpcManager.getCustomAppId()
                        showCustomAppIdDialog = false
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "To show \"Pookify\" and your logo on Discord OAuth, create an app at discord.com/developers/applications, add redirect URI pookifydiscord://oauth2/callback, and paste its Application ID here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = appIdInput,
                    onValueChange = { appIdInput = it.filter(Char::isDigit) },
                    label = { Text("Application ID (numbers only)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showSpotifyLinkDialog && song != null) {
        val currentSong = song!!
        var spotifyInput by remember(currentSong.song.id, currentSpotifyMeta) {
            mutableStateOf(currentSpotifyMeta?.spotifyId.orEmpty())
        }
        var spotifyNameInput by remember(currentSong.song.id, currentSpotifyMeta) {
            mutableStateOf(currentSpotifyMeta?.spotifyName ?: currentSong.song.title)
        }
        var resolving by remember { mutableStateOf(false) }
        var linkError by remember { mutableStateOf<String?>(null) }

        DefaultDialog(
            onDismiss = { showSpotifyLinkDialog = false },
            title = { Text("Link Spotify Song ID & Name") },
            buttons = {
                if (currentSpotifyMeta != null) {
                    TextButton(
                        onClick = {
                            SpotifyTrackCache.remove(currentSong.song.id)
                            spotifyMetaRevision++
                            onPrefChanged()
                            showSpotifyLinkDialog = false
                        },
                    ) {
                        Text("Clear")
                    }
                }
                TextButton(onClick = { showSpotifyLinkDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
                TextButton(
                    enabled = !resolving,
                    onClick = {
                        val parsedId = SpotifyTrackCache.parseTrackId(spotifyInput)
                        if (parsedId == null) {
                            linkError = "Enter a valid Spotify track URL or 22-character ID"
                            return@TextButton
                        }
                        resolving = true
                        linkError = null
                        coroutineScope.launch(Dispatchers.IO) {
                            val resolvedName =
                                SpotifyTrackCache.fetchPublicTrackName(parsedId)
                                    .getOrElse { spotifyNameInput.trim().ifBlank { currentSong.song.title } }
                            SpotifyTrackCache.put(
                                songId = currentSong.song.id,
                                spotifyId = parsedId,
                                spotifyName = if (spotifyNameInput.isNotBlank() && spotifyNameInput != currentSong.song.title) {
                                    spotifyNameInput.trim()
                                } else {
                                    resolvedName
                                },
                                artists = currentSong.artists.joinToString { it.name },
                            )
                            withContext(Dispatchers.Main) {
                                resolving = false
                                spotifyMetaRevision++
                                onPrefChanged()
                                showSpotifyLinkDialog = false
                            }
                        }
                    },
                ) {
                    Text(if (resolving) "Resolving..." else "Save")
                }
            },
        ) {
            OutlinedTextField(
                value = spotifyInput,
                onValueChange = {
                    spotifyInput = it
                    linkError = null
                },
                label = { Text("Spotify Track URL or Song ID") },
                placeholder = { Text("https://open.spotify.com/track/...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = spotifyNameInput,
                onValueChange = { spotifyNameInput = it },
                label = { Text("Spotify Song Name (auto-fills if blank)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            linkError?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Tip: In Advanced Mode you can use {spotify.id}, {spotify.name}, and {spotify.url} in any field or button.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showUserStatusDialog) {
        EnumDialog(
            onDismiss = { showUserStatusDialog = false },
            onSelect = { value ->
                onUserStatusChange(value)
                showUserStatusDialog = false
                coroutineScope.launch(Dispatchers.IO) {
                    context.safeDataStoreEdit { prefs -> prefs[DiscordUserStatusKey] = value }
                    withContext(Dispatchers.Main) { onPrefChanged() }
                }
            },
            title = stringResource(R.string.discord_status),
            current = userStatus,
            values = listOf(DiscordDefaults.USER_STATUS, DiscordDefaults.STATUS_IDLE, DiscordDefaults.STATUS_DND),
            valueText = { value ->
                when (value) {
                    "idle" -> stringResource(R.string.discord_status_idle)
                    "dnd" -> stringResource(R.string.discord_status_dnd)
                    else -> stringResource(R.string.discord_status_online)
                }
            },
        )
    }

    TopAppBar(
        title = { Text(stringResource(R.string.discord_integration)) },
        navigationIcon = {
            IconButton(
                onClick = navController::navigateUp,
                onLongClick = navController::backToMain,
            ) {
                Icon(
                    painterResource(R.drawable.arrow_back),
                    contentDescription = null,
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TemplateFieldDialog(
    title: String,
    value: String,
    showPremadeLinks: Boolean = false,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(value) }

    DefaultDialog(
        onDismiss = onDismiss,
        title = { Text(text = title) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
            TextButton(onClick = {
                onDone(text)
                onDismiss()
            }) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(title) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone(text); onDismiss() }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (showPremadeLinks) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Premade Links",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DiscordDefaults.PREMADE_BUTTON_LINKS.forEach { preset ->
                    FilterChip(
                        selected = text.trim() == preset.url,
                        onClick = { text = preset.url },
                        label = { Text(preset.label, style = MaterialTheme.typography.bodySmall) },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.discord_placeholders),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DiscordTemplateRenderer.PLACEHOLDERS.forEach { placeholder ->
                SuggestionChip(
                    onClick = { text += placeholder },
                    label = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun RichPresence(
    song: Song?,
    currentPlaybackTimeMillis: Long = 0L,
    advancedMode: Boolean = false,
    activityType: String = DiscordDefaults.ACTIVITY_TYPE,
    stateTemplate: String = DiscordDefaults.STATE_TEMPLATE,
    detailsTemplate: String = DiscordDefaults.DETAILS_TEMPLATE,
    btn1Label: String = DiscordDefaults.BUTTON1_LABEL,
    btn1Url: String = DiscordDefaults.BUTTON1_URL_TEMPLATE,
    btn1Enabled: Boolean = true,
    btn2Label: String = DiscordDefaults.BUTTON2_LABEL,
    btn2Url: String = DiscordDefaults.BUTTON2_URL,
    btn2Enabled: Boolean = true,
    spotifyId: String = "",
    spotifyName: String = "",
    appleMusicUrl: String = "",
    useSpotifyMeta: Boolean = false,
    showSpotifyId: Boolean = false,
    listenPlatform: String = "pookify",
) {
    val context = LocalContext.current

    val rawTitle = song?.song?.title ?: "Song Title"
    val previewSongTitle = if (useSpotifyMeta && spotifyName.isNotBlank()) spotifyName else rawTitle
    val previewArtistName = song?.artists?.joinToString { it.name } ?: "Artist"
    val previewAlbumName = song?.album?.title
    val previewSongId = song?.song?.id ?: ""
    val cleanQuery = SpotifyTrackCache.cleanTrackQuery(previewArtistName, previewSongTitle)
    val encodedQuery = java.net.URLEncoder.encode(cleanQuery, "UTF-8")
    val spotifyFallback = if (spotifyId.isNotBlank()) "${DiscordDefaults.SPOTIFY_TRACK_URL}$spotifyId" else SpotifyTrackCache.encodeSpotifySearchUrl(previewArtistName, previewSongTitle)
    val isBothPlatforms = listenPlatform == "both"
    val previewPlatform = when {
        listenPlatform == "applemusic" -> "applemusic"
        listenPlatform == "spotify" || (!isBothPlatforms && listenPlatform != "pookify" && useSpotifyMeta && spotifyId.isNotBlank()) -> "spotify"
        listenPlatform == "ytmusic" || isBothPlatforms -> "ytmusic"
        else -> "pookify"
    }
    val previewDefaultLabel = when (previewPlatform) {
        "spotify" -> "Listen on Spotify"
        "applemusic" -> "Listen on Apple Music"
        "ytmusic" -> "Listen on YouTube Music"
        else -> DiscordDefaults.BUTTON1_LABEL
    }
    val encodedTitle = java.net.URLEncoder.encode(previewSongTitle.trim(), "UTF-8")
    val encodedArtist = java.net.URLEncoder.encode(previewArtistName.trim(), "UTF-8")
    val pookifyPreviewUrl = if (song?.song?.isLocal == false && previewSongId.length == 11) {
        "${DiscordDefaults.POOKIFY_PLAY_BASE_URL}?v=$previewSongId&t=$encodedTitle&a=$encodedArtist"
    } else {
        "${DiscordDefaults.POOKIFY_PLAY_BASE_URL}?q=$encodedQuery&t=$encodedTitle&a=$encodedArtist"
    }
    val previewYtUrl = if (song?.song?.isLocal == false && previewSongId.length == 11) "${DiscordDefaults.YOUTUBE_WATCH_URL}$previewSongId" else "https://music.youtube.com/search?q=$encodedQuery"
    val previewAppleUrl = appleMusicUrl.takeIf { it.startsWith("https://") } ?: "https://music.apple.com/search?term=$encodedQuery"
    val previewDefaultUrl = when (previewPlatform) {
        "spotify" -> spotifyFallback
        "applemusic" -> previewAppleUrl
        "ytmusic" -> previewYtUrl
        else -> DiscordDefaults.POOKIFY_GET_URL
    }
    val previewDefaultBtn2Label = if (isBothPlatforms) "Listen on Spotify" else DiscordDefaults.BUTTON2_LABEL
    val previewDefaultBtn2Url = if (isBothPlatforms) spotifyFallback else pookifyPreviewUrl

    val renderedState = if (advancedMode) {
        DiscordTemplateRenderer.render(stateTemplate.ifEmpty { DiscordDefaults.STATE_TEMPLATE }, previewSongTitle, previewArtistName, previewAlbumName, previewSongId, spotifyId, spotifyName, pookifyPreviewUrl, previewYtUrl, previewAppleUrl)
    } else {
        previewArtistName
    }
    val baseRenderedDetails = if (advancedMode) {
        DiscordTemplateRenderer.render(detailsTemplate.ifEmpty { DiscordDefaults.DETAILS_TEMPLATE }, previewSongTitle, previewArtistName, previewAlbumName, previewSongId, spotifyId, spotifyName, pookifyPreviewUrl, previewYtUrl, previewAppleUrl)
    } else {
        previewSongTitle
    }
    val renderedDetails = if (showSpotifyId && spotifyId.isNotBlank() && !baseRenderedDetails.contains(spotifyId)) {
        "$baseRenderedDetails • $spotifyId"
    } else {
        baseRenderedDetails
    }
    val renderedBtn1Label = if (advancedMode) {
        val usePlatformDefaultLabel = btn1Label.isBlank() ||
            (btn1Label == DiscordDefaults.BUTTON1_LABEL && previewPlatform != "pookify")
        if (usePlatformDefaultLabel) {
            previewDefaultLabel
        } else {
            DiscordTemplateRenderer.render(btn1Label, previewSongTitle, previewArtistName, previewAlbumName, previewSongId, spotifyId, spotifyName, pookifyPreviewUrl, previewYtUrl, previewAppleUrl)
        }
    } else {
        previewDefaultLabel
    }
    val renderedBtn2Label = if (advancedMode) {
        if (isBothPlatforms && (btn2Label.isBlank() || btn2Label == DiscordDefaults.BUTTON2_LABEL)) {
            "Listen on Spotify"
        } else {
            DiscordTemplateRenderer.render(btn2Label.ifEmpty { previewDefaultBtn2Label }, previewSongTitle, previewArtistName, previewAlbumName, previewSongId, spotifyId, spotifyName, pookifyPreviewUrl, previewYtUrl, previewAppleUrl)
        }
    } else {
        previewDefaultBtn2Label
    }
    val renderedBtn1Url = if (advancedMode) {
        val usePlatformDefaultUrl = btn1Url.isBlank() ||
            (btn1Url == DiscordDefaults.BUTTON1_URL_TEMPLATE && previewPlatform != "pookify") ||
            (previewPlatform == "pookify" && btn1Url == DiscordDefaults.BUTTON1_URL_TEMPLATE)
        if (usePlatformDefaultUrl) {
            previewDefaultUrl
        } else {
            val rendered = DiscordTemplateRenderer.render(btn1Url, previewSongTitle, previewArtistName, previewAlbumName, previewSongId, spotifyId, spotifyName, pookifyPreviewUrl, previewYtUrl, previewAppleUrl)
            com.blazify.music.discord.DiscordActivityBuilder.sanitizeButtonUrl(rendered, previewDefaultUrl, spotifyFallback)
        }
    } else {
        previewDefaultUrl
    }
    val renderedBtn2Url = if (advancedMode) {
        if (btn2Url.isBlank() || btn2Url == DiscordDefaults.BUTTON2_URL) {
            previewDefaultBtn2Url
        } else {
            val rendered = DiscordTemplateRenderer.render(btn2Url, previewSongTitle, previewArtistName, previewAlbumName, previewSongId, spotifyId, spotifyName, pookifyPreviewUrl, previewYtUrl, previewAppleUrl)
                .ifBlank { previewDefaultBtn2Url }
            com.blazify.music.discord.DiscordActivityBuilder.sanitizeButtonUrl(rendered, previewDefaultBtn2Url, spotifyFallback)
        }
    } else {
        previewDefaultBtn2Url
    }

    val activityPrefix = when (activityType) {
        "0" -> stringResource(R.string.discord_activity_playing)
        "3" -> stringResource(R.string.discord_activity_watching)
        "5" -> stringResource(R.string.discord_activity_competing)
        else -> stringResource(R.string.discord_activity_listening)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "$activityPrefix Pookify",
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Start,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .size(108.dp)
                        .clickable(enabled = song != null) { openInTargetApp(context, renderedBtn1Url, previewPlatform) },
                ) {
                    AsyncImage(
                        model = song?.song?.thumbnailUrl,
                        contentDescription = null,
                        modifier =
                            Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .align(Alignment.TopStart)
                                .run {
                                    if (song == null) {
                                        border(
                                            2.dp,
                                            MaterialTheme.colorScheme.onSurface,
                                            RoundedCornerShape(3.dp),
                                        )
                                    } else {
                                        this
                                    }
                                },
                    )

                    song?.artists?.firstOrNull()?.thumbnailUrl?.let {
                        Box(
                            modifier =
                                Modifier
                                    .border(
                                        2.dp,
                                        MaterialTheme.colorScheme.surfaceContainer,
                                        CircleShape,
                                    ).padding(2.dp)
                                    .align(Alignment.BottomEnd),
                        ) {
                            AsyncImage(
                                model = it,
                                contentDescription = null,
                                modifier =
                                    Modifier
                                        .size(32.dp)
                                        .clip(CircleShape),
                            )
                        }
                    }
                }

                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp),
                ) {
                    Text(
                        text = renderedDetails,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = song != null) {
                            openInTargetApp(context, renderedBtn1Url, previewPlatform)
                        },
                    )

                    Text(
                        text = renderedState,
                        color = MaterialTheme.colorScheme.secondary,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (song != null) {
                        SongProgressBar(
                            currentTimeMillis = currentPlaybackTimeMillis,
                            durationMillis = song.song.duration.times(1000L),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (btn1Enabled) {
                OutlinedButton(
                    enabled = song != null,
                    onClick = { openInTargetApp(context, renderedBtn1Url, previewPlatform) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(renderedBtn1Label)
                }
            }

            if (btn2Enabled) {
                OutlinedButton(
                    onClick = {
                        val btn2Platform = if (isBothPlatforms) "spotify" else null
                        openInTargetApp(context, renderedBtn2Url, btn2Platform)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(renderedBtn2Label)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SongProgressBar(
    currentTimeMillis: Long,
    durationMillis: Long,
) {
    val progress = if (durationMillis > 0) currentTimeMillis.toFloat() / durationMillis else 0f

    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(16.dp))

        LinearWavyProgressIndicator(
            progress = { progress },
            amplitude = { 1f },
            wavelength = 16.dp,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(6.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = makeTimeString(currentTimeMillis),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Start,
                fontSize = 12.sp,
            )
            Text(
                text = makeTimeString(durationMillis),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
                fontSize = 12.sp,
            )
        }
    }
}

private fun openInTargetApp(
    context: android.content.Context,
    url: String,
    platform: String?,
) {
    val uri = url.toUri()
    val pkg = when (platform) {
        "spotify" -> "com.spotify.music"
        "applemusic" -> "com.apple.android.music"
        "ytmusic" -> "com.google.android.apps.youtube.music"
        else -> null
    }
    if (pkg == "com.spotify.music") {
        val trackId = url.takeIf { it.startsWith("https://open.spotify.com/track/") }
            ?.removePrefix("https://open.spotify.com/track/")?.substringBefore('?')
        val queryTitle = if (url.startsWith("https://open.spotify.com/search/")) {
            android.net.Uri.decode(url.removePrefix("https://open.spotify.com/search/").substringBefore('?'))
        } else {
            ""
        }
        SpotifyTrackCache.launchSpotifyTarget(context, trackId = trackId, artist = "", title = queryTitle)
        return
    }
    if (pkg != null) {
        val targeted = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(targeted) }.isSuccess) return
    }
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun findActivity(context: android.content.Context): Activity? {
    var c: android.content.Context? = context
    while (c is android.content.ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
