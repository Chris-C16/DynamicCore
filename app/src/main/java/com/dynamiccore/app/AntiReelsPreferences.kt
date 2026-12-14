package com.dynamiccore.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

enum class AntiReelsAppTarget(val label: String, val packages: Set<String>) {
    INSTAGRAM("Instagram", setOf("com.instagram.android")),
    YOUTUBE("YouTube", setOf("com.google.android.youtube")),
    FACEBOOK("Facebook", setOf("com.facebook.katana", "com.facebook.lite")),
    TIKTOK("TikTok", setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"));

    companion object {
        fun fromPackage(packageName: String): AntiReelsAppTarget? =
            entries.firstOrNull { packageName in it.packages }
    }
}

data class AntiReelsState(
    val isServiceRunning: Boolean = false,
    val isBlockingEnabled: Boolean = true,
    val instagramEnabled: Boolean = true,
    val youtubeEnabled: Boolean = true,
    val facebookEnabled: Boolean = true,
    val tikTokEnabled: Boolean = true,
    val blockNavigationControls: Boolean = true,
    val showBlockNotice: Boolean = true,
    val blockedCount: Int = 0,
    val lastBlockedApp: String = "",
    val pauseUntilMillis: Long = 0L,
    val clockTickMillis: Long = 0L
) {
    val isPaused: Boolean
        get() = pauseUntilMillis > System.currentTimeMillis()

    fun remainingPauseMinutes(nowMillis: Long = System.currentTimeMillis()): Int =
        if (pauseUntilMillis <= nowMillis) 0
        else (((pauseUntilMillis - nowMillis) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)

    fun enabledTargetCount(): Int =
        listOf(instagramEnabled, youtubeEnabled, facebookEnabled, tikTokEnabled).count { it }
}

object AntiReelsPreferences {
    private const val PREFS_NAME = "anti_reels_preferences"
    private const val KEY_BLOCKING_ENABLED = "blocking_enabled"
    private const val KEY_INSTAGRAM = "instagram_enabled"
    private const val KEY_YOUTUBE = "youtube_enabled"
    private const val KEY_FACEBOOK = "facebook_enabled"
    private const val KEY_TIKTOK = "tiktok_enabled"
    private const val KEY_BLOCK_NAVIGATION = "block_navigation_controls"
    private const val KEY_SHOW_NOTICE = "show_block_notice"
    private const val KEY_BLOCKED_COUNT = "blocked_count"
    private const val KEY_LAST_BLOCKED_APP = "last_blocked_app"
    private const val KEY_COUNT_DATE = "blocked_count_date"
    private const val KEY_PAUSE_UNTIL = "pause_until_millis"

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var prefs: SharedPreferences? = null
    private var pauseTicker: Runnable? = null

    private val mutableState = MutableStateFlow(AntiReelsState())
    val state: StateFlow<AntiReelsState> = mutableState.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            val today = LocalDate.now().toString()
            val sameDay = sp.getString(KEY_COUNT_DATE, today) == today
            if (!sameDay) {
                sp.edit()
                    .putString(KEY_COUNT_DATE, today)
                    .putInt(KEY_BLOCKED_COUNT, 0)
                    .remove(KEY_LAST_BLOCKED_APP)
                    .apply()
            }
            val now = System.currentTimeMillis()
            val storedPauseUntil = sp.getLong(KEY_PAUSE_UNTIL, 0L)
            val validPauseUntil = if (storedPauseUntil > now) storedPauseUntil else {
                if (storedPauseUntil > 0L) sp.edit().putLong(KEY_PAUSE_UNTIL, 0L).apply()
                0L
            }
            mutableState.value = AntiReelsState(
                isServiceRunning = AntiReelsAccessibilityService.isServiceConnected.value,
                isBlockingEnabled = sp.getBoolean(KEY_BLOCKING_ENABLED, true),
                instagramEnabled = sp.getBoolean(KEY_INSTAGRAM, true),
                youtubeEnabled = sp.getBoolean(KEY_YOUTUBE, true),
                facebookEnabled = sp.getBoolean(KEY_FACEBOOK, true),
                tikTokEnabled = sp.getBoolean(KEY_TIKTOK, true),
                blockNavigationControls = sp.getBoolean(KEY_BLOCK_NAVIGATION, true),
                showBlockNotice = sp.getBoolean(KEY_SHOW_NOTICE, true),
                blockedCount = if (sameDay) sp.getInt(KEY_BLOCKED_COUNT, 0) else 0,
                lastBlockedApp = if (sameDay) sp.getString(KEY_LAST_BLOCKED_APP, "").orEmpty() else "",
                pauseUntilMillis = validPauseUntil,
                clockTickMillis = now
            )
            schedulePauseTickLocked()
        }
    }

    fun refreshServiceStatus(context: Context) {
        init(context)
        val serviceEnabled = AntiReelsAccessibilityService.isServiceConnected.value ||
            isAccessibilityServiceEnabled(context)
        val now = System.currentTimeMillis()
        synchronized(lock) {
            rolloverDateLocked()
            val pauseUntil = mutableState.value.pauseUntilMillis
            val activePauseUntil = if (pauseUntil > now) pauseUntil else {
                if (pauseUntil > 0L) {
                    prefs?.edit()?.putLong(KEY_PAUSE_UNTIL, 0L)?.apply()
                    pauseTicker?.let(mainHandler::removeCallbacks)
                    pauseTicker = null
                }
                0L
            }
            mutableState.value = mutableState.value.copy(
                isServiceRunning = serviceEnabled,
                pauseUntilMillis = activePauseUntil,
                clockTickMillis = now
            )
        }
    }

    fun setServiceConnected(connected: Boolean) {
        synchronized(lock) {
            mutableState.value = mutableState.value.copy(isServiceRunning = connected)
        }
    }

    fun setBlockingEnabled(context: Context, enabled: Boolean) =
        updateBoolean(context, KEY_BLOCKING_ENABLED, enabled) { copy(isBlockingEnabled = enabled) }

    fun setInstagramEnabled(context: Context, enabled: Boolean) =
        updateBoolean(context, KEY_INSTAGRAM, enabled) { copy(instagramEnabled = enabled) }

    fun setYouTubeEnabled(context: Context, enabled: Boolean) =
        updateBoolean(context, KEY_YOUTUBE, enabled) { copy(youtubeEnabled = enabled) }

    fun setFacebookEnabled(context: Context, enabled: Boolean) =
        updateBoolean(context, KEY_FACEBOOK, enabled) { copy(facebookEnabled = enabled) }

    fun setTikTokEnabled(context: Context, enabled: Boolean) =
        updateBoolean(context, KEY_TIKTOK, enabled) { copy(tikTokEnabled = enabled) }

    fun setBlockNavigationControls(context: Context, enabled: Boolean) =
        updateBoolean(context, KEY_BLOCK_NAVIGATION, enabled) { copy(blockNavigationControls = enabled) }

    fun setShowBlockNotice(context: Context, enabled: Boolean) =
        updateBoolean(context, KEY_SHOW_NOTICE, enabled) { copy(showBlockNotice = enabled) }

    fun pauseFor(context: Context, durationMillis: Long) {
        init(context)
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val until = now + durationMillis.coerceAtLeast(1_000L)
            prefs?.edit()?.putLong(KEY_PAUSE_UNTIL, until)?.apply()
            mutableState.value = mutableState.value.copy(
                pauseUntilMillis = until,
                clockTickMillis = now
            )
            schedulePauseTickLocked()
        }
    }

    fun resume(context: Context) {
        init(context)
        synchronized(lock) {
            pauseTicker?.let(mainHandler::removeCallbacks)
            pauseTicker = null
            prefs?.edit()?.putLong(KEY_PAUSE_UNTIL, 0L)?.apply()
            mutableState.value = mutableState.value.copy(
                pauseUntilMillis = 0L,
                clockTickMillis = System.currentTimeMillis()
            )
        }
    }

    fun cancelPauseTicker() {
        synchronized(lock) {
            pauseTicker?.let(mainHandler::removeCallbacks)
            pauseTicker = null
        }
    }

    fun clearExpiredPause(nowMillis: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val until = mutableState.value.pauseUntilMillis
            if (until > 0L && until <= nowMillis) {
                pauseTicker?.let(mainHandler::removeCallbacks)
                pauseTicker = null
                prefs?.edit()?.putLong(KEY_PAUSE_UNTIL, 0L)?.apply()
                mutableState.value = mutableState.value.copy(
                    pauseUntilMillis = 0L,
                    clockTickMillis = nowMillis
                )
            }
        }
    }

    fun recordBlockedApp(context: Context, packageName: String) {
        init(context)
        synchronized(lock) {
            rolloverDateLocked()
            val sp = prefs ?: return
        synchronized(lock) {
            pauseTicker?.let { mainHandler.removeCallbacks(it) }
            pauseTicker = null
        }
            val today = LocalDate.now().toString()
            val nextCount = mutableState.value.blockedCount + 1
            sp.edit()
                .putString(KEY_COUNT_DATE, today)
                .putInt(KEY_BLOCKED_COUNT, nextCount)
                .putString(KEY_LAST_BLOCKED_APP, packageName)
                .apply()
            mutableState.value = mutableState.value.copy(
                blockedCount = nextCount,
                lastBlockedApp = packageName
            )
        }
    }

    fun resetStatistics(context: Context) {
        init(context)
        synchronized(lock) {
            prefs?.edit()
                ?.putString(KEY_COUNT_DATE, LocalDate.now().toString())
                ?.putInt(KEY_BLOCKED_COUNT, 0)
                ?.remove(KEY_LAST_BLOCKED_APP)
                ?.apply()
            mutableState.value = mutableState.value.copy(
                blockedCount = 0,
                lastBlockedApp = ""
            )
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val componentName = ComponentName(context, AntiReelsAccessibilityService::class.java)
        val accessibilityManager = context.getSystemService(AccessibilityManager::class.java)
        val enabledServices = accessibilityManager
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .orEmpty()
        if (enabledServices.any { info ->
                val serviceInfo = info.resolveInfo?.serviceInfo
                serviceInfo?.packageName == context.packageName &&
                    serviceInfo.name == AntiReelsAccessibilityService::class.java.name
            }
        ) {
            return true
        }
        val enabledSetting = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabledSetting.split(':').any { entry ->
            val parsed = ComponentName.unflattenFromString(entry)
            parsed?.packageName == componentName.packageName &&
                parsed.className == componentName.className
        }
    }

    fun appLabel(packageName: String): String =
        AntiReelsAppTarget.fromPackage(packageName)?.label ?: packageName

    fun enabledAppLabels(state: AntiReelsState): List<String> = buildList {
        if (state.instagramEnabled) add(AntiReelsAppTarget.INSTAGRAM.label)
        if (state.youtubeEnabled) add(AntiReelsAppTarget.YOUTUBE.label)
        if (state.facebookEnabled) add(AntiReelsAppTarget.FACEBOOK.label)
        if (state.tikTokEnabled) add(AntiReelsAppTarget.TIKTOK.label)
    }

    private fun updateBoolean(
        context: Context,
        key: String,
        value: Boolean,
        transform: AntiReelsState.() -> AntiReelsState
    ) {
        init(context)
        synchronized(lock) {
            prefs?.edit()?.putBoolean(key, value)?.apply()
            mutableState.value = mutableState.value.transform()
        }
    }

    private fun rolloverDateLocked() {
        val sp = prefs ?: return
        val today = LocalDate.now().toString()
        if (sp.getString(KEY_COUNT_DATE, today) != today) {
            sp.edit()
                .putString(KEY_COUNT_DATE, today)
                .putInt(KEY_BLOCKED_COUNT, 0)
                .remove(KEY_LAST_BLOCKED_APP)
                .apply()
            mutableState.value = mutableState.value.copy(
                blockedCount = 0,
                lastBlockedApp = ""
            )
        }
    }

    private fun schedulePauseTickLocked() {
        pauseTicker?.let(mainHandler::removeCallbacks)
        pauseTicker = null
        val until = mutableState.value.pauseUntilMillis
        val now = System.currentTimeMillis()
        if (until <= now) {
            if (until > 0L) clearExpiredPause(now)
            return
        }
        val remaining = until - now
        val remainder = remaining % 60_000L
        val delayMs = minOf(remaining, if (remainder == 0L) 60_000L else remainder).coerceAtLeast(250L)
        pauseTicker = Runnable {
            synchronized(lock) {
                if (mutableState.value.pauseUntilMillis != until) return@synchronized
                val tick = System.currentTimeMillis()
                if (until <= tick) {
                    clearExpiredPause(tick)
                } else {
                    mutableState.value = mutableState.value.copy(clockTickMillis = tick)
                    schedulePauseTickLocked()
                }
            }
        }.also { mainHandler.postDelayed(it, delayMs) }
    }
}
