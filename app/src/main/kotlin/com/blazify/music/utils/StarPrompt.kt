/**
 * Blazify Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.utils

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.blazify.music.BuildConfig
import com.blazify.music.constants.StarPromptDoneKey
import com.blazify.music.constants.StarPromptFirstSeenKey
import com.blazify.music.constants.StarPromptShownKey
import com.blazify.music.constants.StarPromptVersionKey
import com.blazify.music.constants.StarPromptVersionSinceKey
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Asking for a GitHub rating (star) once on the very first install only.
 *
 * - Never asks on upgrades or subsequent launches once shown or stopped.
 * - Never shown while music is playing.
 */
object StarPrompt {
    const val REPO = "https://github.com/yukinaizanami/Pookify"

    /** Shown once on day 0 of first install, then permanently stopped. */
    val ASK_DAYS = listOf(0L)

    /** Test copies built with -PforceStarPrompt=true ask on every launch. */
    private val forced get() = BuildConfig.FORCE_STAR_PROMPT

    /** Whether an ask is due: [shown] asks so far, first opened at [since]. */
    fun isDue(now: Long, since: Long, shown: Int): Boolean {
        val days = ASK_DAYS.getOrNull(shown) ?: return false
        return now >= since + TimeUnit.DAYS.toMillis(days)
    }

    /** Records launch and returns true once on first install only. */
    suspend fun onOpened(context: Context, version: Int = BuildConfig.VERSION_CODE): Boolean {
        if (forced) return true
        val prefs = context.dataStore.data.first()
        if (prefs[StarPromptDoneKey] == true) return false

        val savedVersion = prefs[StarPromptVersionKey]
        if (savedVersion != null && savedVersion != version) {
            // Upgrading from an earlier install — never ask on updates.
            context.dataStore.edit { it[StarPromptDoneKey] = true }
            return false
        }

        val isFreshInstall = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            kotlin.math.abs(info.lastUpdateTime - info.firstInstallTime) < TimeUnit.MINUTES.toMillis(5)
        }.getOrDefault(true)

        val now = System.currentTimeMillis()
        if (savedVersion == null) {
            context.dataStore.edit {
                it[StarPromptVersionKey] = version
                it[StarPromptVersionSinceKey] = now
                it[StarPromptFirstSeenKey] = prefs[StarPromptFirstSeenKey] ?: now
                it[StarPromptShownKey] = 0
                if (!isFreshInstall) it[StarPromptDoneKey] = true
            }
        }
        if (!isFreshInstall) return false
        val since = prefs[StarPromptVersionSinceKey] ?: now
        val shown = prefs[StarPromptShownKey] ?: 0
        return isDue(now, since, shown)
    }

    /** Shown once on first install: permanently stops future asks. */
    suspend fun onShown(context: Context) {
        if (forced) return
        val shown = (context.dataStore.data.first()[StarPromptShownKey] ?: 0) + 1
        context.dataStore.edit {
            it[StarPromptShownKey] = shown
            it[StarPromptDoneKey] = true
        }
    }

    /** Starred, or already starred. Either way it never asks again. */
    suspend fun stop(context: Context) {
        if (forced) return
        context.dataStore.edit { it[StarPromptDoneKey] = true }
    }
}
