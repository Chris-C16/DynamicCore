package com.bitchord.island

import android.app.Notification
import android.app.PendingIntent
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.BroadcastReceiver.PendingResult
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.KeyEvent
import com.dynamiccore.core.DynamicCoreControlStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

open class BitChordListenerService : NotificationListenerService() {

    companion object {
        private const val LEGACY_FOREGROUND_SERVICE_NOTIFICATION_ID = 7912
        private const val MIN_TICK_DELAY_MS = 40L
        private const val PILL_POLL_INTERVAL_MS = 90L
        private const val MIN_LINE_INTERVAL_MS = 240L
        private const val PILL_REACTIVITY_LEAD_MS = 160L
        private const val BACKWARD_JITTER_GUARD_MS = 120L
        private const val FORWARD_JITTER_GUARD_MS = 120L
        private const val LINE_HYSTERESIS_MS = 1500L
        private const val HARD_REBIND_COOLDOWN_MS = 2500L
        private const val TRANSIENT_HIDE_DEBOUNCE_MS = 4500L
        private const val SKIP_GRACE_MS = 4500L
        private const val TRACK_SWITCH_GRACE_MS = 1500L
        private const val SKIP_NOTIFY_COALESCE_MS = 220L
        private const val SKIP_WING_BANNER_SUPPRESS_MS = 8_000L
        private const val SKIP_QUIET_FLUSH_MS = 420L
        private const val SKIP_BURST_MAX_HOLD_MS = 1800L
        private const val TRANSIENT_RECHECK_DELAY_MS = 450L
        private const val QUALITY_FLASH_DURATION_MS = 4_500L
        private const val CENTRAL_LISTENER_SERVICE = "com.dynamiccore.app.DynamicCoreNotificationListenerService"

        private val REGEX_CODEC_TAG = Regex("""\b(flac|alac|wav|mqa|dsd\d*|opus|aac|mp3)\b""", RegexOption.IGNORE_CASE)
        private val REGEX_BIT_DEPTH = Regex("""\b(\d{2})\s*-?\s*bit\b""", RegexOption.IGNORE_CASE)
        private val REGEX_SAMPLE_RATE = Regex("""\b(\d{2,3}(?:\.\d)?)\s*k?hz\b""", RegexOption.IGNORE_CASE)
        private val REGEX_SAMPLE_RATE_RAW_HZ = Regex("""\b(384000|352800|192000|176400|96000|88200|48000|44100)\s*hz\b""", RegexOption.IGNORE_CASE)
        private val BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.brave.browser",
            "com.opera.browser",
            "com.sec.android.app.sbrowser",
            "com.android.browser",
            "com.mi.globalbrowser",
            "com.kiwibrowser.browser",
            "com.duckduckgo.mobile.android"
        )
        private val REGEX_WEB_SOURCE = Regex(
            """(?i)(?:https?://|www\.|\b(?:[a-z0-9-]+\.)+(?:it|com|org|net)\b)"""
        )

        private data class NotificationMediaActions(
            val packageName: String,
            val playPauseIntent: PendingIntent? = null,
            val playIntent: PendingIntent? = null,
            val pauseIntent: PendingIntent? = null,
            val nextIntent: PendingIntent? = null,
            val previousIntent: PendingIntent? = null
        )

        private val cachedNotificationActions = ConcurrentHashMap<String, NotificationMediaActions>()

        @Volatile
        private var instance: BitChordListenerService? = null

        @Volatile
        private var lastHardRebindMs = 0L

        val isServiceConnected = MutableStateFlow(false)

        private val companionHandler = Handler(Looper.getMainLooper())

        fun isRunning(): Boolean = instance != null && isServiceConnected.value

        fun isNotificationAccessGranted(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            )
            return enabled?.contains(context.packageName) == true
        }

        fun areNotificationsEnabled(context: Context): Boolean {
            val nm = context.getSystemService(android.app.NotificationManager::class.java)
            val enabled = nm?.areNotificationsEnabled() ?: true
            return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                val granted = context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                enabled && granted
            } else {
                enabled
            }
        }

        fun forceHardRebind(context: Context) {
            val appCtx = context.applicationContext
            if (!isNotificationAccessGranted(appCtx)) return
            val now = SystemClock.elapsedRealtime()
            if (lastHardRebindMs != 0L && now - lastHardRebindMs < HARD_REBIND_COOLDOWN_MS) return
            lastHardRebindMs = now

            val component = ComponentName(appCtx.packageName, CENTRAL_LISTENER_SERVICE)
            val pm = appCtx.packageManager
            try {
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            } catch (_: Throwable) {
            }

            companionHandler.postDelayed({
                try {
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                } catch (_: Throwable) {
                }
                try {
                    requestRebind(component)
                } catch (_: Throwable) {
                }
            }, 180L)
        }

        fun onModuleDisabled(context: Context) {
            instance?.stopModuleWork()
            com.dynamiccore.core.HyperIslandNotificationRouter.shared.removeBase("lyrics")
            com.dynamiccore.core.HyperIslandCoordinator.shared.clearModuleContent("lyrics")
        }

        fun ensureConnected(context: Context, forceRepublish: Boolean = false) {
            val appCtx = context.applicationContext
            AppPreferences.init(appCtx)
            if (!DynamicCoreControlStore.isModuleEnabled(appCtx, "lyrics")) {
                instance?.hidePhoneNotificationOnly()
                return
            }
            if (!isNotificationAccessGranted(appCtx)) return

            val component = ComponentName(appCtx.packageName, CENTRAL_LISTENER_SERVICE)
            val pm = appCtx.packageManager
            try {
                if (pm.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            } catch (_: Throwable) {
            }

            val current = instance
            if (current != null && isServiceConnected.value) {
                val runOnMain = Runnable {
                    if (forceRepublish) {
                        current.forceRepublishPill()
                    } else {
                        current.refreshActiveSessions()
                    }
                }
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    runOnMain.run()
                } else {
                    companionHandler.post(runOnMain)
                }
            } else {
                runCatching {
                    requestRebind(component)
                }
                runCatching {
                    requestRebind(ComponentName(appCtx, BitChordListenerService::class.java))
                }
                companionHandler.postDelayed({
                    if (!isRunning()) {
                        forceHardRebind(appCtx)
                    }
                }, 450L)
            }
        }

        fun triggerPlayPreferred(context: Context) {
            dispatchPlayPause(context, pendingResult = null)
        }

        fun forceRepublishIfConnected(context: Context) {
            val current = instance
            if (current != null && isServiceConnected.value) {
                current.forceRepublishPill()
            } else {
                ensureConnected(context, forceRepublish = true)
            }
        }

        fun dispatchPlayPause(context: Context, pendingResult: PendingResult? = null) {
            AppPreferences.init(context)
            val current = instance
            if (current != null) {
                current.handlePlayPauseCommand(pendingResult)
                return
            }
            val wasPlaying = LyricsPlaybackStore.isPlaying.value
            val optimisticPosition = LyricsPlaybackStore.rawPositionMs()
            LyricsPlaybackStore.basePositionMs.value = optimisticPosition
            LyricsPlaybackStore.baseRealtimeMs.value = SystemClock.elapsedRealtime()
            LyricsPlaybackStore.isPlaying.value = !wasPlaying
            val firedNotif = fireCachedNotificationAction(
                context = context,
                preferredPkg = AppPreferences.getLaunchTargetPackage(context),
                actionLabel = if (wasPlaying) "pause/toggle" else "play/toggle"
            ) { actions ->
                if (wasPlaying) {
                    actions.pauseIntent ?: actions.playPauseIntent ?: actions.playIntent
                } else {
                    actions.playIntent ?: actions.playPauseIntent ?: actions.pauseIntent
                }
            }
            if (!firedNotif) {
                MediaActionReceiver.dispatchMediaKey(
                    context = context,
                    keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    source = "service_disconnected_play_pause"
                )
            }
            ensureConnected(context, forceRepublish = true)
            finishPendingSafe(pendingResult)
        }

        fun dispatchNext(context: Context, pendingResult: PendingResult? = null) {
            AppPreferences.init(context)
            val current = instance
            if (current != null) {
                current.handleNextCommand(pendingResult)
                return
            }
            val firedNotif = fireCachedNotificationAction(
                context = context,
                preferredPkg = AppPreferences.getLaunchTargetPackage(context),
                actionLabel = "next"
            ) { it.nextIntent }
            if (!firedNotif) {
                MediaActionReceiver.dispatchMediaKey(
                    context = context,
                    keyCode = KeyEvent.KEYCODE_MEDIA_NEXT,
                    source = "service_disconnected_next"
                )
            }
            ensureConnected(context, forceRepublish = false)
            finishPendingSafe(pendingResult)
        }

        fun dispatchPrevious(context: Context, pendingResult: PendingResult? = null) {
            AppPreferences.init(context)
            val current = instance
            if (current != null) {
                current.handlePreviousCommand(pendingResult)
                return
            }
            val firedNotif = fireCachedNotificationAction(
                context = context,
                preferredPkg = AppPreferences.getLaunchTargetPackage(context),
                actionLabel = "previous"
            ) { it.previousIntent }
            if (!firedNotif) {
                MediaActionReceiver.dispatchMediaKey(
                    context = context,
                    keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                    source = "service_disconnected_previous"
                )
            }
            ensureConnected(context, forceRepublish = false)
            finishPendingSafe(pendingResult)
        }

        fun dispatchSeekTo(context: Context, posMs: Long) {
            AppPreferences.init(context)
            val targetPos = posMs.coerceAtLeast(0L)
            val current = instance
            if (current != null) {
                current.handleSeekCommand(targetPos)
            } else {
                LyricsPlaybackStore.basePositionMs.value = targetPos
                LyricsPlaybackStore.baseRealtimeMs.value = SystemClock.elapsedRealtime()
                Log.d("MediaAction", "Seek ($targetPos ms) queued locally while service reconnects")
                ensureConnected(context, forceRepublish = false)
            }
        }

        private fun fireCachedNotificationAction(
            context: Context,
            preferredPkg: String?,
            actionLabel: String,
            selector: (NotificationMediaActions) -> PendingIntent?
        ): Boolean {
            val orderedPkgs = listOfNotNull(
                preferredPkg?.takeIf { it.isNotBlank() },
                LyricsPlaybackStore.activePlayerPackage.value.takeIf { it.isNotBlank() },
                AppPreferences.lastActiveMusicPackage.value.takeIf { it.isNotBlank() },
                AppPreferences.getLaunchTargetPackage(context)
            ).distinct()

            for (pkg in orderedPkgs) {
                val entry = cachedNotificationActions[pkg] ?: continue
                val pi = selector(entry) ?: continue
                return try {
                    pi.send()
                    Log.d("MediaAction", "Level 2 NotificationAction($pkg) executed $actionLabel")
                    true
                } catch (t: Throwable) {
                    Log.w("MediaAction", "Level 2 NotificationAction($pkg) $actionLabel failed: ${t.message}")
                    false
                }
            }
            for ((pkg, entry) in cachedNotificationActions) {
                if (pkg.contains("bitchord", ignoreCase = true) || pkg !in orderedPkgs) {
                    val pi = selector(entry) ?: continue
                    return try {
                        pi.send()
                        Log.d("MediaAction", "Level 2 NotificationAction($pkg) executed $actionLabel")
                        true
                    } catch (t: Throwable) {
                        Log.w("MediaAction", "Level 2 NotificationAction($pkg) $actionLabel failed: ${t.message}")
                        false
                    }
                }
            }
            return false
        }

        private fun finishPendingSafe(pendingResult: PendingResult?) {
            if (pendingResult != null) {
                try {
                    pendingResult.finish()
                } catch (_: Throwable) {
                }
            }
        }

        private fun isBrowserPackage(packageName: String): Boolean {
            return packageName in BROWSER_PACKAGES
        }

        fun onBitChordQualityDetected(context: Context, trackKey: String) {
            companionHandler.post {
                val inst = instance ?: return@post
                val activeKey = LyricsPlaybackStore.buildTrackQualityKey(inst.currentTitle, inst.currentArtist)
                if (activeKey == trackKey) {
                    val prevCodec = inst.currentCodecBadge
                    val prevSpec = inst.currentSpecBadge
                    inst.refreshSourceQuality(
                        metadata = inst.activeController?.metadata,
                        controllerExtras = inst.activeController?.extras,
                        playbackExtras = inst.activeController?.playbackState?.extras
                    )
                    val playing = inst.activeController?.playbackState?.state == PlaybackState.STATE_PLAYING
                    val specJustCaptured = !inst.notifier.hasRealAudioSpec(prevSpec) &&
                        inst.notifier.hasRealAudioSpec(inst.currentSpecBadge)
                    if (specJustCaptured && playing) {
                        val rawPos = LyricsPlaybackStore.rawPositionMs().coerceAtLeast(0L)
                        if (rawPos >= 4_500L) {
                            inst.qualityFlashTrackKey = trackKey
                            inst.qualityFlashUntilElapsedMs =
                                SystemClock.elapsedRealtime() + QUALITY_FLASH_DURATION_MS
                        }
                    }
                    if (inst.currentCodecBadge != prevCodec || inst.currentSpecBadge != prevSpec || specJustCaptured) {
                        inst.lastRenderKey = ""
                        inst.syncLyrics(isPlaying = playing, forceImmediate = true)
                        if (playing) {
                            inst.scheduleNextTick()
                        }
                    }
                }
            }
        }

        private fun launchOrResumePreferredApp(context: Context) {
            val pkg = AppPreferences.getLaunchTargetPackage(context) ?: return
            try {
                val now = SystemClock.uptimeMillis()
                val down = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
                }
                val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
                }
                context.sendBroadcast(down)
                context.sendBroadcast(up)
            } catch (_: Throwable) {
            }

            try {
                val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (launch != null) {
                    context.startActivity(launch)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private val scope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, t ->
                Log.e("BitChordListener", "Eccezione non gestita in BitChordListenerService", t)
            }
    )
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var notifier: HyperIslandNotifier
    private lateinit var wearBridge: WearLyricsBridge
    private lateinit var sessionManager: MediaSessionManager
    private lateinit var uiModeManager: UiModeManager
    private lateinit var powerManager: PowerManager

    private var activeController: MediaController? = null
    private var fetchJob: Job? = null
    private var paletteJob: Job? = null
    private var hasPostedPill = false
    private var isTicking = false
    private var isSessionsRegistered = false
    private var isScreenInteractive = true

    private var currentTrackKey = ""
    private var currentTitle: String
        get() = LyricsPlaybackStore.title.value
        set(value) {
            LyricsPlaybackStore.title.value = value
        }
    private var currentArtist: String
        get() = LyricsPlaybackStore.artist.value
        set(value) {
            LyricsPlaybackStore.artist.value = value
        }
    private var currentDurationMs: Long
        get() = LyricsPlaybackStore.durationMs.value
        set(value) {
            LyricsPlaybackStore.durationMs.value = value
        }
    private var currentCover: Bitmap? = null
    private var currentCoverSig = 0L
    private var currentPalette = CoverPalette()
    private var currentLines: List<LyricLine> = emptyList()
    private var currentPlayerPackage = ""
    private var currentNotificationCodec: String? = null
    private var currentNotificationRateKhz: String? = null
    private var currentNotificationBitDepth: String? = null
    private var currentCodecBadge = ""
    private var currentSpecBadge = ""
    private var qualityFlashTrackKey = ""
    private var qualityFlashUntilElapsedMs = 0L

    private fun isWebSource(packageName: String, metadata: MediaMetadata?): Boolean {
        if (isBrowserPackage(packageName)) return true
        if (metadata == null) return false
        return listOf(
            metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
            metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)
        ).any { !it.isNullOrBlank() && REGEX_WEB_SOURCE.containsMatchIn(it) }
    }

    private fun resetArtworkAndAudioQuality() {
        paletteJob?.cancel()
        currentCover = null
        currentCoverSig = 0L
        currentPalette = CoverPalette()
        currentCodecBadge = ""
        currentSpecBadge = ""
        LyricsPlaybackStore.resetTrackArtworkAndQuality()
    }

    private var lastLineIndex = -1
    private var lastRenderKey = ""
    private var lastWingRenderKey = ""
    private var lastAutoStateKey = ""
    private var lastNotifyRealtimeMs = 0L
    @Volatile
    private var lastTrackChangeElapsedMs: Long = 0L
    private var userSeekGraceUntilMs = 0L
    private var ignoredProgrammaticSyncMs: Long? = null
    private var pendingHideScheduled = false
    private var skipGraceUntilMs = 0L
    private var suppressWingBannerUntilMs = 0L
    private var skipBurstUntilMs = 0L
    private var skipBurstStartedMs = 0L
    private var deferredSkipPlaying = true
    private var deferredSkipForce = true
    private var hasDeferredSkipNotify = false
    private var coalescedNotifyPlaying = false
    private var coalescedNotifyForce = false
    private var hasCoalescedNotifyPending = false

    private val transientRecheckRunnable = Runnable {
        refreshActiveSessions()
    }

    private val delayedHideRunnable = Runnable {
        pendingHideScheduled = false
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "lyrics") || isCarModeActive()) {
            performClearAndHideMusicPill()
            return@Runnable
        }
        val now = SystemClock.elapsedRealtime()
        val musicActive = runCatching { audioManager?.isMusicActive == true }.getOrDefault(false)
        if (now < skipGraceUntilMs || musicActive) {
            scheduleDelayedHide(1500L)
            return@Runnable
        }
        val ctrl = activeController
        val pbState = ctrl?.playbackState?.state ?: PlaybackState.STATE_NONE
        if (ctrl == null || isTerminalStoppedState(pbState)) {
            performClearAndHideMusicPill()
        }
    }

    private fun isTerminalStoppedState(state: Int): Boolean {
        return state == PlaybackState.STATE_STOPPED ||
            state == PlaybackState.STATE_NONE ||
            state == PlaybackState.STATE_ERROR
    }

    private fun isTransientBufferingOrTransitionState(state: Int): Boolean {
        return state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_CONNECTING ||
            state == PlaybackState.STATE_FAST_FORWARDING ||
            state == PlaybackState.STATE_REWINDING ||
            state == PlaybackState.STATE_SKIPPING_TO_NEXT ||
            state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS ||
            state == PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM
    }

    private fun isEffectivelyPlaying(state: PlaybackState?): Boolean {
        val raw = state?.state ?: PlaybackState.STATE_NONE
        if (raw == PlaybackState.STATE_PLAYING) return true
        val now = SystemClock.elapsedRealtime()
        val inSkipGrace = now < skipGraceUntilMs
        if (isTransientBufferingOrTransitionState(raw)) {
            return LyricsPlaybackStore.isPlaying.value || hasPostedPill || inSkipGrace
        }
        if (inSkipGrace && !explicitlyPaused && (raw == PlaybackState.STATE_NONE || raw == PlaybackState.STATE_STOPPED)) {
            return true
        }
        if ((now - lastTrackChangeElapsedMs) < TRACK_SWITCH_GRACE_MS) {
            return true
        }
        return false
    }

    private fun cancelDelayedHide() {
        pendingHideScheduled = false
        handler.removeCallbacks(delayedHideRunnable)
    }

    private fun scheduleDelayedHide(delayMs: Long = TRANSIENT_HIDE_DEBOUNCE_MS) {
        handler.removeCallbacks(delayedHideRunnable)
        pendingHideScheduled = true
        handler.postDelayed(delayedHideRunnable, delayMs)
    }

    private fun performClearAndHideMusicPill() {
        com.dynamiccore.core.HyperIslandNotificationRouter.logIslandEvent("HIDE", "clearAndHide")
        stopTicker()
        resetArtworkAndAudioQuality()
        currentPlayerPackage = ""
        currentNotificationCodec = null
        currentNotificationRateKhz = null
        currentNotificationBitDepth = null
        currentCodecBadge = ""
        currentSpecBadge = ""
        qualityFlashTrackKey = ""
        qualityFlashUntilElapsedMs = 0L
        LyricsPlaybackStore.activePlayerPackage.value = ""
        LyricsPlaybackStore.audioCodecBadge.value = ""
        LyricsPlaybackStore.audioSpecBadge.value = ""
        LyricsPlaybackStore.isPlaying.value = false
        AutoLyricsBridge.clear()
        wearBridge.clearTrack()
        hidePhoneNotificationOnly()
    }

    private val carModeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isCarModeActive()) {
                hidePhoneNotificationOnly()
            }
            lastRenderKey = ""
            syncLyrics(
                isPlaying = activeController?.playbackState?.state == PlaybackState.STATE_PLAYING,
                forceImmediate = true
            )
            if (activeController?.playbackState?.state == PlaybackState.STATE_PLAYING) {
                scheduleNextTick()
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    refreshActiveSessions()
                    val playing = activeController?.playbackState?.state == PlaybackState.STATE_PLAYING
                    lastRenderKey = ""
                    syncLyrics(isPlaying = playing, forceImmediate = true)
                    if (playing) {
                        scheduleNextTick()
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    if (!isCarModeActive()) {
                        handler.removeCallbacks(tickRunnable)
                    }
                }
            }
        }
    }

    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private var lastLyricEventRealtimeMs: Long = 0L
    private var explicitlyPaused: Boolean = false
    private var trackAnchorPosMs: Long = 0L
    private var trackAnchorElapsedMs: Long = 0L
    private var currentOutputPillInfo: OutputPillInfo = OutputPillInfo("SPEAKER", OutputPillStyle.NEUTRAL)

    private var isAudioDeviceCallbackRegistered = false

    private val audioDeviceCallback = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out android.media.AudioDeviceInfo>?) {
            refreshActiveAudioOutput(republish = true)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out android.media.AudioDeviceInfo>?) {
            refreshActiveAudioOutput(republish = true)
        }
    }

    private fun refreshActiveAudioOutput(republish: Boolean) {
        val am = audioManager ?: return
        val resolved = resolveActiveAudioOutput(am)
        if (resolved != currentOutputPillInfo) {
            currentOutputPillInfo = resolved
            lastRenderKey = ""
        }
        if (republish && currentTitle.isNotBlank()) {
            syncLyrics(isPlaying = LyricsPlaybackStore.isPlaying.value, forceImmediate = true)
        }
    }

    private fun resolveActiveAudioOutput(audioManager: AudioManager): OutputPillInfo {
        val devices: List<AudioDeviceInfo> = if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                audioManager.getAudioDevicesForAttributes(attrs)
            }.getOrElse { emptyList() }
        } else {
            emptyList()
        }.ifEmpty {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }

        fun priorityOf(type: Int): Int = when (type) {
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> 4
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> 3
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 2
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 1
            else -> 0
        }

        val active = devices.maxByOrNull { priorityOf(it.type) }
            ?: return OutputPillInfo("SPEAKER", OutputPillStyle.NEUTRAL)

        val rawName = active.productName?.toString()?.trim().orEmpty()
        val cleaned = rawName
            .replace(Regex("(?i)\\bbluetooth\\b"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .let { if (it.length > 12) it.replace(Regex("(?i)^corsair\\s+"), "").trim() else it }
            .uppercase(Locale.US)
            .take(12)
            .trim()
        val cleanName = if (cleaned.isBlank() || cleaned.equals(Build.MODEL, ignoreCase = true)) "" else cleaned

        return when (active.type) {
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> {
                val encodings = active.encodings
                val isHiRes = encodings.any {
                    it == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                        it == AudioFormat.ENCODING_PCM_32BIT ||
                        it == AudioFormat.ENCODING_PCM_FLOAT
                }
                if (isHiRes) {
                    OutputPillInfo("USB · 24-BIT", OutputPillStyle.EMERALD)
                } else {
                    OutputPillInfo("USB DAC", OutputPillStyle.NEUTRAL)
                }
            }
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> {
                val label = if (cleanName.isNotBlank()) "BT · $cleanName" else "BT AUDIO"
                OutputPillInfo(label, OutputPillStyle.ACCENT_BLUE)
            }
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> OutputPillInfo("AUX · CAVO", OutputPillStyle.NEUTRAL)
            else -> OutputPillInfo("SPEAKER", OutputPillStyle.NEUTRAL)
        }
    }

    private val tickRunnable = Runnable {
        if (!isTicking) return@Runnable
        val state = activeController?.playbackState
        val now = SystemClock.elapsedRealtime()
        val musicActive = runCatching { audioManager?.isMusicActive == true }.getOrDefault(false)
        val recentLyric = !explicitlyPaused && lastLyricEventRealtimeMs > 0L && (now - lastLyricEventRealtimeMs) <= 12_000L
        val effectivelyPlaying = (state?.state == PlaybackState.STATE_PLAYING) ||
            (musicActive && activeController != null) ||
            recentLyric
        if (!effectivelyPlaying) {
            stopTicker()
            LyricsPlaybackStore.isPlaying.value = false
            syncLyrics(isPlaying = false, forceImmediate = true)
            return@Runnable
        }
        if (state != null && state.position >= 0L) {
            syncPlaybackClock(state, forceSync = false)
        }
        syncLyrics(isPlaying = true, forceImmediate = false)
        scheduleNextTick()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
        attachToPreferredSession(it)
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            handleMetadata(metadata)
        }

        override fun onExtrasChanged(extras: Bundle?) {
            refreshSourceQuality(activeController?.metadata, extras, activeController?.playbackState?.extras)
            syncLyrics(isPlaying = LyricsPlaybackStore.isPlaying.value, forceImmediate = false)
        }

        override fun onSessionEvent(event: String, extras: Bundle?) {
            refreshSourceQuality(activeController?.metadata, extras, activeController?.playbackState?.extras)
            syncLyrics(isPlaying = LyricsPlaybackStore.isPlaying.value, forceImmediate = false)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val rawState = state?.state ?: PlaybackState.STATE_NONE
            com.dynamiccore.core.HyperIslandNotificationRouter.logIslandEvent("PB", "state=$rawState")
            // Stati transitori di cambio traccia/buffering: mantieni attiva la pillola senza nasconderla
            if (isTransientBufferingOrTransitionState(rawState)) {
                skipGraceUntilMs = SystemClock.elapsedRealtime() + SKIP_GRACE_MS
                cancelDelayedHide()
                return
            }

            val clockChanged = syncPlaybackClock(state, forceSync = false)
            val playing = rawState == PlaybackState.STATE_PLAYING
            explicitlyPaused = rawState == PlaybackState.STATE_PAUSED
            if (playing) {
                cancelDelayedHide()
                activeController?.packageName?.let {
                    AppPreferences.rememberLastActivePackage(this@BitChordListenerService, it)
                }
            }
            if (clockChanged) {
                wearBridge.publishPlayback(
                    trackKey = currentTrackKey,
                    isPlaying = playing,
                    positionMs = LyricsPlaybackStore.currentPositionMs(),
                    speed = LyricsPlaybackStore.speed.value
                )
            }
            if (playing) {
                if (currentTitle.isBlank()) {
                    handleMetadata(activeController?.metadata)
                }
                startTicker()
                val inSkipGrace = SystemClock.elapsedRealtime() < skipGraceUntilMs
                syncLyrics(isPlaying = true, forceImmediate = clockChanged, coalesce = inSkipGrace)
            } else {
                val now = SystemClock.elapsedRealtime()
                if ((now - lastTrackChangeElapsedMs) < TRACK_SWITCH_GRACE_MS) {
                    cancelDelayedHide()
                    return
                }
                stopTicker()
                qualityFlashUntilElapsedMs = 0L
                lastRenderKey = ""
                if (isTerminalStoppedState(rawState)) {
                    // Debounce sulle pause/stop transitori del player tra un brano e l'altro
                    if (now < skipGraceUntilMs) {
                        scheduleDelayedHide()
                    } else if (currentTitle.isNotBlank() && DynamicCoreControlStore.isModuleEnabled(applicationContext, "lyrics")) {
                        syncLyrics(isPlaying = false, forceImmediate = false)
                        scheduleDelayedHide()
                    } else {
                        hidePhoneNotificationOnly()
                    }
                } else {
                    cancelDelayedHide()
                    syncLyrics(isPlaying = false, forceImmediate = true)
                }
            }
        }

        override fun onSessionDestroyed() {
            com.dynamiccore.core.HyperIslandNotificationRouter.logIslandEvent("SESSION", "destroyed")
            activeController?.unregisterCallback(this)
            activeController = null
            stopTicker()
            if (currentTitle.isNotBlank() && DynamicCoreControlStore.isModuleEnabled(applicationContext, "lyrics")) {
                // Evita flicker se il player ricrea la MediaSession su cambio traccia/focus audio
                LyricsPlaybackStore.isPlaying.value = false
                syncLyrics(isPlaying = false, forceImmediate = false)
                scheduleDelayedHide()
                handler.removeCallbacks(transientRecheckRunnable)
                handler.postDelayed(transientRecheckRunnable, TRANSIENT_RECHECK_DELAY_MS)
            } else {
                performClearAndHideMusicPill()
            }
            refreshActiveSessions()
        }
    }

    open override fun onCreate() {
        super.onCreate()
        instance = this
        AppPreferences.init(this)
        getSystemService(android.app.NotificationManager::class.java)?.cancel(LEGACY_FOREGROUND_SERVICE_NOTIFICATION_ID)
        notifier = HyperIslandNotifier(this)
        wearBridge = WearLyricsBridge(this)
        sessionManager = getSystemService(MediaSessionManager::class.java)
        uiModeManager = getSystemService(UiModeManager::class.java)
        powerManager = getSystemService(PowerManager::class.java)
        isScreenInteractive = try {
            powerManager.isInteractive
        } catch (_: Throwable) {
            true
        }

        val carFilter = IntentFilter().apply {
            addAction(UiModeManager.ACTION_ENTER_CAR_MODE)
            addAction(UiModeManager.ACTION_EXIT_CAR_MODE)
        }
        registerReceiver(carModeReceiver, carFilter, RECEIVER_NOT_EXPORTED)

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, screenFilter, RECEIVER_NOT_EXPORTED)

        if (!isAudioDeviceCallbackRegistered) {
            runCatching {
                audioManager?.registerAudioDeviceCallback(audioDeviceCallback, handler)
                isAudioDeviceCallbackRegistered = true
                refreshActiveAudioOutput(republish = false)
            }
        }

        LyricsPlaybackStore.onPlayPause = { handlePlayPauseCommand(pendingResult = null) }
        LyricsPlaybackStore.onNext = { handleNextCommand(pendingResult = null) }
        LyricsPlaybackStore.onPrevious = { handlePreviousCommand(pendingResult = null) }
        LyricsPlaybackStore.onSeekTo = { posMs -> handleSeekCommand(posMs) }

        scope.launch {
            LyricsPlaybackStore.syncOffsetMs.drop(1).collect { newOffset ->
                if (ignoredProgrammaticSyncMs == newOffset) {
                    ignoredProgrammaticSyncMs = null
                    return@collect
                }
                ignoredProgrammaticSyncMs = null
                lastRenderKey = ""
                val playing = activeController?.playbackState?.state == PlaybackState.STATE_PLAYING
                syncLyrics(isPlaying = playing, forceImmediate = true)
                if (playing) {
                    scheduleNextTick()
                }
            }
        }

        refreshActiveSessions()
    }

    private fun resolveFreshMediaController(): MediaController? {
        val component = ComponentName(packageName, CENTRAL_LISTENER_SERVICE)
        val sessions = try {
            sessionManager.getActiveSessions(component)
                ?.filter { it.packageName != packageName }
                ?.filterNot { isWebSource(it.packageName, it.metadata) }
                .orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        val preferred = AppPreferences.preferredPlayer.value
        val activePkg = currentPlayerPackage
            .ifBlank { LyricsPlaybackStore.activePlayerPackage.value }
            .ifBlank { AppPreferences.getLaunchTargetPackage(this).orEmpty() }

        val target = sessions.firstOrNull {
            activePkg.isNotBlank() && it.packageName == activePkg && it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull { activePkg.isNotBlank() && it.packageName == activePkg }
            ?: if (preferred != PreferredPlayer.AUTO) {
                sessions.firstOrNull { preferred.matches(it.packageName) }
            } else {
                null
            }
            ?: sessions.firstOrNull()
            ?: activeController

        if (target != null && target.sessionToken != activeController?.sessionToken && sessions.isNotEmpty()) {
            attachToPreferredSession(sessions)
        }
        return target
    }

    private fun handlePlayPauseCommand(pendingResult: PendingResult? = null) {
        captureActiveNotificationsMediaActions()
        val ctrl = resolveFreshMediaController()
        val targetPkg = ctrl?.packageName
            ?: currentPlayerPackage.ifBlank { AppPreferences.getLaunchTargetPackage(this) }
        val wasPlaying = ctrl?.playbackState?.let {
            it.state == PlaybackState.STATE_PLAYING
        } ?: LyricsPlaybackStore.isPlaying.value
        val optimisticPlaying = !wasPlaying
        val now = SystemClock.elapsedRealtime()
        val optimisticPosition = rawExtrapolatedPositionMs(now).coerceIn(
            0L,
            currentDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
        )
        trackAnchorPosMs = optimisticPosition
        trackAnchorElapsedMs = now
        LyricsPlaybackStore.basePositionMs.value = optimisticPosition
        LyricsPlaybackStore.baseRealtimeMs.value = now
        LyricsPlaybackStore.isPlaying.value = optimisticPlaying
        if (optimisticPlaying) startTicker() else stopTicker()
        syncLyrics(isPlaying = optimisticPlaying, forceImmediate = true)
        handler.postDelayed({
            val freshPlaybackState = resolveFreshMediaController()?.playbackState ?: return@postDelayed
            syncPlaybackClock(freshPlaybackState, forceSync = false)
            syncLyrics(
                isPlaying = freshPlaybackState.state == PlaybackState.STATE_PLAYING,
                forceImmediate = true
            )
        }, 900L)

        // Livello 1 (Prioritario): Notification.Action PendingIntent (funziona su BitChord v1.10.1)
        val level1Ok = fireCachedNotificationAction(
            context = this,
            preferredPkg = targetPkg,
            actionLabel = if (wasPlaying) "pause/toggle" else "play/toggle"
        ) { entry ->
            if (wasPlaying) {
                entry.pauseIntent ?: entry.playPauseIntent ?: entry.playIntent
            } else {
                entry.playIntent ?: entry.playPauseIntent ?: entry.pauseIntent
            }
        }
        if (level1Ok) {
            finishPendingSafe(pendingResult)
            return
        }

        // Livello 2 (Fallback): MediaController.transportControls
        val actionsMask = ctrl?.playbackState?.actions ?: 0L
        val supportsLevel2 = actionsMask == 0L ||
            (actionsMask and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE)) != 0L
        var level2Sent = false
        if (ctrl != null && supportsLevel2) {
            level2Sent = runCatching {
                if (wasPlaying) ctrl.transportControls?.pause() else ctrl.transportControls?.play()
                Log.d("MediaAction", "Level 2 MediaController(${ctrl.packageName}) invoked ${if (wasPlaying) "pause" else "play"}()")
                true
            }.getOrDefault(false)
        }
        // Livello 3 (Fallback): AudioManager.dispatchMediaKeyEvent
        if (!level2Sent) {
            MediaActionReceiver.dispatchMediaKey(
                context = this,
                keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                source = "play_pause_fallback_level3"
            )
            if (ctrl == null && !wasPlaying) {
                launchOrResumePreferredApp(this)
            }
        }
        finishPendingSafe(pendingResult)
    }

    private fun handleNextCommand(pendingResult: PendingResult? = null) {
        com.dynamiccore.core.HyperIslandNotificationRouter.logIslandEvent("SKIP", "next")
        val now = SystemClock.elapsedRealtime()
        lastTrackChangeElapsedMs = now
        if (skipBurstStartedMs == 0L || now >= skipBurstUntilMs) skipBurstStartedMs = now
        skipBurstUntilMs = now + SKIP_QUIET_FLUSH_MS
        skipGraceUntilMs = now + SKIP_GRACE_MS
        suppressWingBannerUntilMs = now + SKIP_WING_BANNER_SUPPRESS_MS
        explicitlyPaused = false
        cancelDelayedHide()
        captureActiveNotificationsMediaActions()
        val ctrl = resolveFreshMediaController()
        val targetPkg = ctrl?.packageName
            ?: currentPlayerPackage.ifBlank { AppPreferences.getLaunchTargetPackage(this) }

        // Livello 1 (Prioritario): Notification.Action PendingIntent
        val level1Ok = fireCachedNotificationAction(
            context = this,
            preferredPkg = targetPkg,
            actionLabel = "next"
        ) { it.nextIntent }
        if (level1Ok) {
            finishPendingSafe(pendingResult)
            return
        }

        // Livello 2 (Fallback): MediaController.transportControls
        val actionsMask = ctrl?.playbackState?.actions ?: 0L
        val supportsLevel2 = actionsMask == 0L || (actionsMask and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L
        val level2Sent = if (ctrl != null && supportsLevel2) {
            runCatching {
                ctrl.transportControls?.skipToNext()
                Log.d("MediaAction", "Level 2 MediaController(${ctrl.packageName}) invoked skipToNext()")
                true
            }.getOrDefault(false)
        } else false

        // Livello 3 (Fallback): AudioManager.dispatchMediaKeyEvent
        if (!level2Sent) {
            MediaActionReceiver.dispatchMediaKey(
                context = this,
                keyCode = KeyEvent.KEYCODE_MEDIA_NEXT,
                source = "next_fallback_level3"
            )
        }
        finishPendingSafe(pendingResult)
    }

    private fun handlePreviousCommand(pendingResult: PendingResult? = null) {
        val now = SystemClock.elapsedRealtime()
        lastTrackChangeElapsedMs = now
        if (skipBurstStartedMs == 0L || now >= skipBurstUntilMs) skipBurstStartedMs = now
        skipBurstUntilMs = now + SKIP_QUIET_FLUSH_MS
        skipGraceUntilMs = now + SKIP_GRACE_MS
        suppressWingBannerUntilMs = now + SKIP_WING_BANNER_SUPPRESS_MS
        explicitlyPaused = false
        cancelDelayedHide()
        captureActiveNotificationsMediaActions()
        val ctrl = resolveFreshMediaController()
        val targetPkg = ctrl?.packageName
            ?: currentPlayerPackage.ifBlank { AppPreferences.getLaunchTargetPackage(this) }

        // Livello 1 (Prioritario): Notification.Action PendingIntent
        val level1Ok = fireCachedNotificationAction(
            context = this,
            preferredPkg = targetPkg,
            actionLabel = "previous"
        ) { it.previousIntent }
        if (level1Ok) {
            finishPendingSafe(pendingResult)
            return
        }

        // Livello 2 (Fallback): MediaController.transportControls
        val actionsMask = ctrl?.playbackState?.actions ?: 0L
        val supportsLevel2 = actionsMask == 0L || (actionsMask and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L
        val level2Sent = if (ctrl != null && supportsLevel2) {
            runCatching {
                ctrl.transportControls?.skipToPrevious()
                Log.d("MediaAction", "Level 2 MediaController(${ctrl.packageName}) invoked skipToPrevious()")
                true
            }.getOrDefault(false)
        } else false

        // Livello 3 (Fallback): AudioManager.dispatchMediaKeyEvent
        if (!level2Sent) {
            MediaActionReceiver.dispatchMediaKey(
                context = this,
                keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                source = "previous_fallback_level3"
            )
        }
        finishPendingSafe(pendingResult)
    }

    private fun handleSeekCommand(posMs: Long) {
        val targetPos = posMs.coerceAtLeast(0L)
        val now = SystemClock.elapsedRealtime()
        userSeekGraceUntilMs = now + 1600L
        trackAnchorPosMs = targetPos
        trackAnchorElapsedMs = now
        LyricsPlaybackStore.basePositionMs.value = targetPos
        LyricsPlaybackStore.baseRealtimeMs.value = now
        LyricsPlaybackStore.resetMonotonicFloor("$currentTitle|$currentArtist", targetPos)
        lastLineIndex = -1
        lastRenderKey = ""
        val ctrl = resolveFreshMediaController()
        if (ctrl != null) {
            try {
                ctrl.transportControls?.seekTo(targetPos)
                Log.d("MediaAction", "Level 1 MediaController(${ctrl.packageName}) invoked seekTo($targetPos)")
            } catch (t: Throwable) {
                Log.w("MediaAction", "Level 1 MediaController seekTo failed: ${t.message}")
            }
        } else {
            Log.w("MediaAction", "Seek ($targetPos ms) applied locally: no active MediaController")
        }
        val playing = ctrl?.playbackState?.state == PlaybackState.STATE_PLAYING
        wearBridge.publishPlayback(
            trackKey = currentTrackKey,
            isPlaying = playing,
            positionMs = targetPos,
            speed = LyricsPlaybackStore.speed.value,
            force = true
        )
        syncLyrics(isPlaying = playing, forceImmediate = true)
        if (playing) scheduleNextTick()
    }

    private fun isCarModeActive(): Boolean {
        return uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_CAR
    }

    private fun hidePhoneNotificationOnly() {
        cancelDelayedHide()
        notifier.cancel()
        hasPostedPill = false
    }

    open override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        isServiceConnected.value = true
        if (DynamicCoreControlStore.isModuleEnabled(applicationContext, "weather")) {
            runCatching {
                val repoClass = Class.forName("com.dynamiccore.weather.data.weather.WeatherRepository")
                val instance = repoClass.getField("INSTANCE").get(null)
                val stateFlow = repoClass.getMethod("getState").invoke(instance) as? kotlinx.coroutines.flow.StateFlow<*>
                val cached = stateFlow?.value
                if (cached != null) {
                    val notifierClass = Class.forName("com.dynamiccore.weather.ui.weather.WeatherIslandNotifier")
                    val notifier = notifierClass.getConstructor(Context::class.java).newInstance(applicationContext)
                    notifierClass.getMethod("publishWeather", cached.javaClass).invoke(notifier, cached)
                }
                repoClass.getMethod("refreshAsync", Context::class.java, Boolean::class.javaPrimitiveType)
                    .invoke(instance, applicationContext, false)
            }
        }
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "lyrics")) {
            stopModuleWork()
            return
        }
        forceRepublishPill()
    }

    fun forceRepublishPill() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { forceRepublishPill() }
            return
        }
        lastRenderKey = ""
        notifier.resetCache()
        refreshActiveSessions()
        val ctrl = activeController
        if (ctrl != null) {
            handleMetadata(ctrl.metadata)
            syncPlaybackClock(ctrl.playbackState, forceSync = true)
            val playing = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
            if (playing) startTicker()
            syncLyrics(isPlaying = playing, forceImmediate = true)
        } else if (currentTitle.isNotBlank()) {
            val playing = LyricsPlaybackStore.isPlaying.value
            syncLyrics(isPlaying = playing, forceImmediate = true)
        }
    }

    open override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isServiceConnected.value = false
        isSessionsRegistered = false
        try {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        if (isAudioDeviceCallbackRegistered) {
            runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
            isAudioDeviceCallbackRegistered = false
        }
        forceHardRebind(applicationContext)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (isNotificationAccessGranted(this)) {
            try {
                requestRebind(ComponentName(packageName, CENTRAL_LISTENER_SERVICE))
            } catch (_: Throwable) {
            }
        }
    }

    fun refreshActiveSessions() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { refreshActiveSessions() }
            return
        }
        val component = ComponentName(packageName, CENTRAL_LISTENER_SERVICE)
        try {
            if (!isSessionsRegistered) {
                sessionManager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
                isSessionsRegistered = true
            }
            if (!isAudioDeviceCallbackRegistered) {
                runCatching {
                    audioManager?.registerAudioDeviceCallback(audioDeviceCallback, handler)
                    isAudioDeviceCallbackRegistered = true
                    refreshActiveAudioOutput(republish = false)
                }
            }
            attachToPreferredSession(sessionManager.getActiveSessions(component))
            captureActiveNotificationsMediaActions()
        } catch (_: SecurityException) {
        } catch (t: Throwable) {
            Log.e("BitChordListener", "Errore in refreshActiveSessions", t)
        }
    }

    private fun captureActiveNotificationsMediaActions() {
        val activeList = try {
            activeNotifications
        } catch (_: Throwable) {
            null
        } ?: return
        for (sbn in activeList) {
            if (sbn == null || sbn.packageName == packageName || isBrowserPackage(sbn.packageName)) continue
            val pkg = sbn.packageName
            val matchesPlayer = pkg == currentPlayerPackage ||
                pkg.contains("bitchord", ignoreCase = true) ||
                AppPreferences.preferredPlayer.value.matches(pkg) ||
                sbn.notification?.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
            if (matchesPlayer) {
                captureNotificationActions(sbn)
            }
        }
    }

    private fun captureNotificationActions(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val notif = sbn.notification ?: return
        val actions = notif.actions
        if (actions.isNullOrEmpty()) return

        var prevPi: PendingIntent? = null
        var playPi: PendingIntent? = null
        var pausePi: PendingIntent? = null
        var playPausePi: PendingIntent? = null
        var nextPi: PendingIntent? = null

        val pkgCtx = try {
            createPackageContext(pkg, 0)
        } catch (_: Throwable) {
            null
        }

        actions.forEach { action ->
            val pi = action.actionIntent ?: return@forEach
            val title = action.title?.toString()?.lowercase().orEmpty()
            val iconResName = try {
                val icon = action.getIcon()
                val resId = if (icon != null && icon.type == Icon.TYPE_RESOURCE) icon.resId else 0
                if (resId != 0) {
                    val resPkg = icon.resPackage.takeIf { it.isNotBlank() } ?: pkg
                    val resCtx = if (resPkg == pkg && pkgCtx != null) pkgCtx else createPackageContext(resPkg, 0)
                    resCtx.resources.getResourceEntryName(resId).lowercase()
                } else {
                    ""
                }
            } catch (_: Throwable) {
                ""
            }
            val hint = "$title $iconResName".trim()

            when {
                hint.contains("prev") || hint.contains("preced") ||
                    hint.contains("indietro") || hint.contains("rewind") ||
                    hint.contains("skip_previous") -> {
                    if (prevPi == null) prevPi = pi
                }
                hint.contains("next") || hint.contains("succ") ||
                    hint.contains("avanti") || hint.contains("forward") ||
                    hint.contains("skip_next") -> {
                    if (nextPi == null) nextPi = pi
                }
                (hint.contains("play") || hint.contains("riproduci")) &&
                    (hint.contains("pause") || hint.contains("pausa")) ||
                    hint.contains("toggle") -> {
                    if (playPausePi == null) playPausePi = pi
                }
                hint.contains("pause") || hint.contains("pausa") -> {
                    if (pausePi == null) pausePi = pi
                }
                hint.contains("play") || hint.contains("riproduci") || hint.contains("resume") -> {
                    if (playPi == null) playPi = pi
                }
            }
        }

        // Fallback posizionale MediaStyle per player con pulsanti senza label (es. BitChord)
        val compactIndices = notif.extras?.getIntArray(Notification.EXTRA_COMPACT_ACTIONS)
        if (prevPi == null || (playPausePi == null && playPi == null && pausePi == null) || nextPi == null) {
            when {
                compactIndices != null && compactIndices.size >= 3 -> {
                    val i0 = compactIndices[0]
                    val i1 = compactIndices[1]
                    val i2 = compactIndices[2]
                    if (prevPi == null && i0 in actions.indices) prevPi = actions[i0].actionIntent
                    if (playPausePi == null && playPi == null && pausePi == null && i1 in actions.indices) {
                        playPausePi = actions[i1].actionIntent
                    }
                    if (nextPi == null && i2 in actions.indices) nextPi = actions[i2].actionIntent
                }
                actions.size == 1 -> {
                    if (playPausePi == null && playPi == null && pausePi == null) {
                        playPausePi = actions[0].actionIntent
                    }
                }
                actions.size == 3 -> {
                    if (prevPi == null) prevPi = actions[0].actionIntent
                    if (playPausePi == null && playPi == null && pausePi == null) {
                        playPausePi = actions[1].actionIntent
                    }
                    if (nextPi == null) nextPi = actions[2].actionIntent
                }
                actions.size in 4..5 && prevPi == null && playPausePi == null && playPi == null && pausePi == null && nextPi == null -> {
                    prevPi = actions[1].actionIntent
                    playPausePi = actions[2].actionIntent
                    nextPi = actions[3].actionIntent
                }
            }
        }

        if (prevPi != null || playPausePi != null || playPi != null || pausePi != null || nextPi != null) {
            cachedNotificationActions[pkg] = NotificationMediaActions(
                packageName = pkg,
                playPauseIntent = playPausePi,
                playIntent = playPi,
                pauseIntent = pausePi,
                nextIntent = nextPi,
                previousIntent = prevPi
            )
            Log.d(
                "MediaAction",
                "Cached notification actions for $pkg (prev=${prevPi != null}, play=${playPi != null}, pause=${pausePi != null}, toggle=${playPausePi != null}, next=${nextPi != null})"
            )
        }
    }

    private fun attachToPreferredSession(controllers: List<MediaController>?) {
        val candidates = controllers
            ?.filter { it.packageName != packageName }
            ?.filterNot { isWebSource(it.packageName, it.metadata) }
            .orEmpty()
        val preferred = AppPreferences.preferredPlayer.value
        val lastPkg = AppPreferences.lastActiveMusicPackage.value

        val playingCandidates = candidates.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }

        val target = if (preferred == PreferredPlayer.AUTO) {
            playingCandidates.firstOrNull { it.packageName == lastPkg }
                ?: playingCandidates.firstOrNull()
                ?: candidates.firstOrNull { lastPkg.isNotBlank() && it.packageName == lastPkg }
                ?: if (lastPkg.isBlank()) candidates.firstOrNull() else null
        } else {
            val matching = candidates.filter { preferred.matches(it.packageName) }
            matching.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: matching.firstOrNull()
                ?: playingCandidates.firstOrNull()
        }

        if (target != null && target.playbackState?.state == PlaybackState.STATE_PLAYING) {
            AppPreferences.rememberLastActivePackage(this, target.packageName)
        }

        val switchingSession = target?.sessionToken != activeController?.sessionToken
        if (switchingSession) {
            currentNotificationCodec = null
            currentNotificationRateKhz = null
            currentNotificationBitDepth = null
            qualityFlashTrackKey = ""
            qualityFlashUntilElapsedMs = 0L
        }

        val nextPlayerPackage = target?.packageName.orEmpty()
        if (nextPlayerPackage != currentPlayerPackage) {
            resetArtworkAndAudioQuality()
        }
        currentPlayerPackage = nextPlayerPackage
        LyricsPlaybackStore.activePlayerPackage.value = currentPlayerPackage
        if (target != null) {
            refreshSourceQuality(target.metadata, target.extras, target.playbackState?.extras)
        }

        if (!switchingSession) {
            if (target != null) {
                cancelDelayedHide()
                handleMetadata(target.metadata)
                syncPlaybackClock(target.playbackState, forceSync = false)
                val rawState = target.playbackState?.state ?: PlaybackState.STATE_NONE
                val playing = rawState == PlaybackState.STATE_PLAYING || isTransientBufferingOrTransitionState(rawState)
                if (playing) {
                    startTicker()
                    if (!hasPostedPill) {
                        lastRenderKey = ""
                        notifier.resetCache()
                    }
                    syncLyrics(isPlaying = true, forceImmediate = !hasPostedPill)
                }
            }
            return
        }

        runCatching { activeController?.unregisterCallback(mediaCallback) }
        activeController = target
        runCatching { target?.registerCallback(mediaCallback, handler) }

        if (target != null) {
            cancelDelayedHide()
            lastRenderKey = ""
            lastLineIndex = -1
            handleMetadata(target.metadata)
            syncPlaybackClock(target.playbackState, forceSync = true)
            val rawState = target.playbackState?.state ?: PlaybackState.STATE_NONE
            val playing = rawState == PlaybackState.STATE_PLAYING || isTransientBufferingOrTransitionState(rawState)
            wearBridge.publishPlayback(
                trackKey = currentTrackKey,
                isPlaying = playing,
                positionMs = LyricsPlaybackStore.currentPositionMs(),
                speed = LyricsPlaybackStore.speed.value,
                force = true
            )
            if (playing) {
                startTicker()
            } else {
                stopTicker()
            }
            syncLyrics(isPlaying = playing, forceImmediate = true)
        } else {
            stopTicker()
            if (currentTitle.isNotBlank() && DynamicCoreControlStore.isModuleEnabled(this, "lyrics")) {
                LyricsPlaybackStore.isPlaying.value = false
                syncLyrics(isPlaying = false, forceImmediate = false)
                scheduleDelayedHide()
                handler.removeCallbacks(transientRecheckRunnable)
                handler.postDelayed(transientRecheckRunnable, TRANSIENT_RECHECK_DELAY_MS)
            } else {
                performClearAndHideMusicPill()
            }
        }
    }

    private data class ParsedAudioInfo(
        val codec: String? = null,
        val rateKhzRaw: String? = null,
        val bitDepth: String? = null
    )

    open override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "lyrics")) return
        if (sbn.packageName == packageName) return
        if (isBrowserPackage(sbn.packageName)) return
        if (sbn.packageName == currentPlayerPackage) {
            val extras = sbn.notification?.extras
            val notificationText = listOf(
                Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_TEXT,
                Notification.EXTRA_BIG_TEXT
            ).mapNotNull { extras?.getCharSequence(it)?.toString() }
            if (notificationText.any { REGEX_WEB_SOURCE.containsMatchIn(it) }) {
                refreshActiveSessions()
                return
            }
        }
        if (sbn.packageName == currentPlayerPackage ||
            sbn.packageName.contains("bitchord", ignoreCase = true) ||
            sbn.notification?.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
        ) {
            captureNotificationActions(sbn)
        }
        val pkg = currentPlayerPackage
        if (pkg.isBlank() || sbn.packageName != pkg) return

        val notifInfo = extractAudioInfoFromNotification(sbn)
        val changed = notifInfo.codec != currentNotificationCodec ||
            notifInfo.rateKhzRaw != currentNotificationRateKhz ||
            notifInfo.bitDepth != currentNotificationBitDepth
        if (changed) {
            currentNotificationCodec = notifInfo.codec
            currentNotificationRateKhz = notifInfo.rateKhzRaw
            currentNotificationBitDepth = notifInfo.bitDepth
            val prevCodec = currentCodecBadge
            val prevSpec = currentSpecBadge
            refreshSourceQuality(
                metadata = activeController?.metadata,
                controllerExtras = activeController?.extras,
                playbackExtras = activeController?.playbackState?.extras
            )
            if (currentCodecBadge != prevCodec || currentSpecBadge != prevSpec) {
                lastRenderKey = ""
                val playing = activeController?.playbackState?.state == PlaybackState.STATE_PLAYING
                syncLyrics(isPlaying = playing, forceImmediate = true)
            }
        }
    }

    private fun normalizeRateKhz(numStr: String, hasKiloPrefix: Boolean): String? {
        if (!hasKiloPrefix) {
            return when (numStr) {
                "44100" -> "44.1"
                "48000" -> "48"
                "88200" -> "88.2"
                "96000" -> "96"
                "176400" -> "176.4"
                "192000" -> "192"
                "352800" -> "352.8"
                "384000" -> "384"
                else -> null
            }
        }
        val num = numStr.toFloatOrNull() ?: return null
        if (num !in 22f..768f) return null
        return when {
            numStr.startsWith("44.") -> "44.1"
            numStr.startsWith("88.") -> "88.2"
            numStr.startsWith("176.") -> "176.4"
            numStr.startsWith("352.") -> "352.8"
            else -> num.toInt().toString()
        }
    }

    private fun parseAudioInfoFromFields(candidates: List<String>): ParsedAudioInfo {
        var codec: String? = null
        var rateKhzRaw: String? = null
        var bitDepth: String? = null

        for (text in candidates) {
            if (text.isBlank()) continue
            if (codec == null) {
                REGEX_CODEC_TAG.find(text)?.let { m ->
                    codec = m.groupValues[1].uppercase().take(7)
                }
            }
            if (bitDepth == null) {
                REGEX_BIT_DEPTH.find(text)?.let { m ->
                    val bits = m.groupValues[1].toIntOrNull()
                    if (bits in setOf(16, 24, 32, 64)) {
                        bitDepth = m.groupValues[1]
                    }
                }
            }
            if (rateKhzRaw == null) {
                REGEX_SAMPLE_RATE_RAW_HZ.find(text)?.let { m ->
                    rateKhzRaw = normalizeRateKhz(m.groupValues[1], hasKiloPrefix = false)
                }
            }
            if (rateKhzRaw == null) {
                REGEX_SAMPLE_RATE.find(text)?.let { m ->
                    val matchedLower = m.value.lowercase()
                    if (matchedLower.contains('k')) {
                        rateKhzRaw = normalizeRateKhz(m.groupValues[1], hasKiloPrefix = true)
                    }
                }
            }
        }

        return ParsedAudioInfo(
            codec = codec,
            rateKhzRaw = rateKhzRaw,
            bitDepth = bitDepth
        )
    }

    private fun formatSpecBadge(rateKhzRaw: String?, bitDepth: String?): String? {
        val cleanRate = rateKhzRaw?.let { if (it.endsWith(".0")) it.removeSuffix(".0") else it }?.takeIf { it.isNotBlank() }
        val cleanBit = bitDepth?.takeIf { it.isNotBlank() }
        return when {
            cleanRate != null && cleanBit != null -> {
                val full = "${cleanRate}k ${cleanBit}Bit"
                if (full.length <= 10) {
                    full
                } else {
                    val intRate = cleanRate.substringBefore('.')
                    val compact = "${intRate}k ${cleanBit}Bit"
                    if (compact.length <= 10) compact else "${intRate}k ${cleanBit}b"
                }
            }
            cleanBit != null -> "${cleanBit}Bit"
            cleanRate != null -> {
                val solo = "${cleanRate}kHz"
                if (solo.length <= 10) solo else "${cleanRate.substringBefore('.')}kHz"
            }
            else -> null
        }
    }

    private fun collectBundleQualityStrings(bundle: Bundle?, out: MutableList<String>) {
        bundle ?: return
        try {
            for (key in bundle.keySet()) {
                val keyLower = key.lowercase()
                if (keyLower.contains("bitmap") || keyLower.contains("icon") || keyLower.contains("art")) continue
                val cs = try {
                    bundle.getCharSequence(key)
                } catch (_: Throwable) {
                    null
                }
                if (!cs.isNullOrBlank()) {
                    out += cs.toString()
                    continue
                }
                if (keyLower.contains("sample") || keyLower.contains("rate") || keyLower.contains("freq")) {
                    val v = try { bundle.getLong(key, -1L) } catch (_: Throwable) { -1L }
                    when (v) {
                        44100L -> out += "44.1kHz"
                        48000L -> out += "48kHz"
                        88200L -> out += "88.2kHz"
                        96000L -> out += "96kHz"
                        176400L -> out += "176.4kHz"
                        192000L -> out += "192kHz"
                        352800L -> out += "352.8kHz"
                        384000L -> out += "384kHz"
                    }
                } else if (keyLower.contains("bit") && keyLower.contains("depth")) {
                    val v = try { bundle.getLong(key, -1L) } catch (_: Throwable) { -1L }
                    if (v in listOf(16L, 24L, 32L)) {
                        out += "${v}-bit"
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun extractAudioInfoFromNotification(sbn: StatusBarNotification): ParsedAudioInfo {
        return try {
            val extras = sbn.notification?.extras ?: return ParsedAudioInfo()
            val fields = mutableListOf<String>()
            listOf(
                Notification.EXTRA_TEXT,
                Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_BIG_TEXT,
                Notification.EXTRA_INFO_TEXT,
                Notification.EXTRA_SUMMARY_TEXT,
                Notification.EXTRA_TITLE,
                Notification.EXTRA_TITLE_BIG
            ).forEach { extraKey ->
                extras.getCharSequence(extraKey)?.toString()?.takeIf { it.isNotBlank() }?.let {
                    fields += it
                }
            }
            collectBundleQualityStrings(extras, fields)
            parseAudioInfoFromFields(fields)
        } catch (_: Throwable) {
            ParsedAudioInfo()
        }
    }

    private data class AudioQualityInfo(
        val codec: String,
        val bitDepth: String?,
        val sampleRate: String?
    )

    private fun extractAudioQuality(
        metadata: MediaMetadata?,
        state: android.media.session.PlaybackState?,
        sbn: StatusBarNotification?
    ): AudioQualityInfo? {
        val tokens = mutableListOf<String>()
        fun collectBundle(bundle: Bundle?) {
            if (bundle == null) return
            for (key in bundle.keySet()) {
                val value = bundle.get(key) ?: continue
                if (value is String || value is Int || value is Long || value is Float || value is Boolean) {
                    tokens += "$key=$value"
                }
            }
        }
        if (metadata != null) {
            for (key in metadata.keySet()) {
                val kl = key.lowercase()
                if (kl.contains("bitmap") || kl.contains("art") || kl.contains("icon")) continue
                val v = runCatching { metadata.getText(key)?.toString() ?: metadata.getString(key) }.getOrNull()
                if (!v.isNullOrBlank()) tokens += "$key=$v"
            }
        }
        collectBundle(state?.extras)
        sbn?.notification?.extras?.let { ex ->
            listOf(
                Notification.EXTRA_TITLE,
                Notification.EXTRA_TEXT,
                Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_INFO_TEXT,
                Notification.EXTRA_BIG_TEXT,
                Notification.EXTRA_SUMMARY_TEXT
            ).forEach { k ->
                ex.getCharSequence(k)?.toString()?.takeIf { it.isNotBlank() }?.let { tokens += it }
            }
            collectBundle(ex)
        }
        val combined = tokens.joinToString(" ").uppercase()
        if (combined.isBlank()) return null
        val lossless = listOf("FLAC", "ALAC", "WAV", "AIFF", "PCM", "DSD")
        val lossy = listOf("AAC", "MP3", "OPUS", "OGG", "VORBIS", "M4A")
        val losslessCodec = lossless.firstOrNull { Regex("\\b$it\\b").containsMatchIn(combined) }
            ?: if (combined.contains("LOSSLESS") || combined.contains("HI-RES") || combined.contains("HIRES")) "FLAC" else null
        val lossyCodec = if (losslessCodec == null) {
            lossy.firstOrNull { Regex("\\b$it\\b").containsMatchIn(combined) }
        } else {
            null
        }
        val codec = losslessCodec ?: lossyCodec ?: return null
        val bitDepth = Regex("\\b(16|18|20|24|32)\\s*-?\\s*BIT\\b").find(combined)?.groupValues?.getOrNull(1)?.let { "$it-BIT" }
        val kbps = Regex("\\b(\\d{2,4})\\s*KBPS\\b").find(combined)?.groupValues?.getOrNull(1)?.let { "$it kbps" }
        val sampleRate = Regex("\\b(44\\.1|48|88\\.2|96|176\\.4|192)\\s*KHZ\\b").find(combined)?.groupValues?.getOrNull(1)?.let { "$it kHz" }
            ?: Regex("\\b(44100|48000|88200|96000|176400|192000)\\b").find(combined)?.groupValues?.getOrNull(1)?.let {
                when (it) {
                    "44100" -> "44.1 kHz"
                    "48000" -> "48 kHz"
                    "88200" -> "88.2 kHz"
                    "96000" -> "96 kHz"
                    "176400" -> "176.4 kHz"
                    "192000" -> "192 kHz"
                    else -> null
                }
            }
        return AudioQualityInfo(codec = codec, bitDepth = bitDepth, sampleRate = sampleRate)
    }

    private fun refreshSourceQuality(
        metadata: MediaMetadata?,
        controllerExtras: Bundle? = activeController?.extras,
        playbackExtras: Bundle? = activeController?.playbackState?.extras
    ) {
        val pkgLower = currentPlayerPackage.lowercase()
        val isBitChord = pkgLower.contains("bitchord")
        val metadataFields = mutableListOf<String>()

        if (metadata != null) {
            try {
                metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf { it.isNotBlank() }?.let {
                    metadataFields += it
                }
                metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)?.takeIf { it.isNotBlank() }?.let {
                    metadataFields += it
                }
                for (key in metadata.keySet()) {
                    val keyLower = key.lowercase()
                    if (
                        keyLower.contains("bitmap") ||
                        keyLower.contains("art") ||
                        keyLower.contains("icon") ||
                        keyLower.contains("rating") ||
                        key == MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE ||
                        key == MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION
                    ) {
                        continue
                    }
                    val strVal = try {
                        metadata.getText(key)?.toString() ?: metadata.getString(key)
                    } catch (_: Throwable) {
                        null
                    }
                    if (!strVal.isNullOrBlank()) {
                        metadataFields += strVal
                        continue
                    }
                    if (keyLower.contains("sample") || keyLower.contains("rate") || keyLower.contains("freq")) {
                        val v = try { metadata.getLong(key) } catch (_: Throwable) { 0L }
                        when (v) {
                            44100L -> metadataFields += "44.1kHz"
                            48000L -> metadataFields += "48kHz"
                            88200L -> metadataFields += "88.2kHz"
                            96000L -> metadataFields += "96kHz"
                            176400L -> metadataFields += "176.4kHz"
                            192000L -> metadataFields += "192kHz"
                            352800L -> metadataFields += "352.8kHz"
                            384000L -> metadataFields += "384kHz"
                        }
                    } else if (keyLower.contains("bit") && keyLower.contains("depth")) {
                        val v = try { metadata.getLong(key) } catch (_: Throwable) { 0L }
                        if (v in listOf(16L, 24L, 32L)) {
                            metadataFields += "${v}-bit"
                        }
                    }
                }
                collectBundleQualityStrings(metadata.description?.extras, metadataFields)
            } catch (_: Throwable) {
            }
        }
        collectBundleQualityStrings(controllerExtras, metadataFields)
        collectBundleQualityStrings(playbackExtras, metadataFields)

        if (
            currentNotificationCodec == null &&
            currentNotificationRateKhz == null &&
            currentNotificationBitDepth == null &&
            currentPlayerPackage.isNotBlank()
        ) {
            val notifInfo = try {
                activeNotifications
                    ?.firstOrNull { it.packageName == currentPlayerPackage }
                    ?.let { extractAudioInfoFromNotification(it) }
            } catch (_: Throwable) {
                null
            }
            if (notifInfo != null) {
                currentNotificationCodec = notifInfo.codec
                currentNotificationRateKhz = notifInfo.rateKhzRaw
                currentNotificationBitDepth = notifInfo.bitDepth
            }
        }

        val parsedMeta = parseAudioInfoFromFields(metadataFields)
        val detectedCodec = parsedMeta.codec ?: currentNotificationCodec
        val detectedRate = parsedMeta.rateKhzRaw ?: currentNotificationRateKhz
        val detectedBit = parsedMeta.bitDepth ?: currentNotificationBitDepth

        val metadataSpec = formatSpecBadge(detectedRate, detectedBit)
            ?.takeIf { notifier.hasRealAudioSpec(it) }
        val trackQualityKey = LyricsPlaybackStore.buildTrackQualityKey(currentTitle, currentArtist)

        if (isBitChord) {
            if (metadataSpec != null) {
                val resolvedCodec = detectedCodec.orEmpty()
                currentCodecBadge = resolvedCodec
                currentSpecBadge = metadataSpec
                if (trackQualityKey.isNotBlank()) {
                    AppPreferences.putCachedBitChordQuality(this, trackQualityKey, resolvedCodec, metadataSpec)
                }
            } else {
                val cached = AppPreferences.getCachedBitChordQuality(this, trackQualityKey)
                if (cached != null && notifier.hasRealAudioSpec(cached.second)) {
                    currentCodecBadge = detectedCodec ?: cached.first
                    currentSpecBadge = cached.second
                } else {
                    currentCodecBadge = detectedCodec.orEmpty()
                    currentSpecBadge = ""
                }
            }
        } else {
            val defaultCodec = when {
                pkgLower.contains("spotify") -> "Spotify"
                pkgLower.contains("youtube.music") -> "YT Music"
                pkgLower.contains("apple.android.music") -> "Apple Music"
                pkgLower.contains("tidal") -> "TIDAL"
                pkgLower.contains("amazon.mp3") -> "Amazon"
                pkgLower.contains("deezer") -> "Deezer"
                pkgLower.contains("soundcloud") -> "SCloud"
                pkgLower.contains("qobuz") -> "Qobuz"
                else -> ""
            }
            currentCodecBadge = detectedCodec ?: defaultCodec
            currentSpecBadge = metadataSpec.orEmpty()
        }

        LyricsPlaybackStore.audioCodecBadge.value = currentCodecBadge
        LyricsPlaybackStore.audioSpecBadge.value = currentSpecBadge
    }

    private fun rawExtrapolatedPositionMs(now: Long): Long {
        if (!LyricsPlaybackStore.isPlaying.value) return trackAnchorPosMs
        val elapsed = (now - trackAnchorElapsedMs).coerceAtLeast(0L)
        return trackAnchorPosMs + (elapsed * LyricsPlaybackStore.speed.value).toLong()
    }

    private fun syncPlaybackClock(state: PlaybackState?, forceSync: Boolean): Boolean {
        state ?: return false
        val now = SystemClock.elapsedRealtime()
        val wasPlaying = LyricsPlaybackStore.isPlaying.value
        val playing = state.state == PlaybackState.STATE_PLAYING
        val incomingSpeed = if (state.playbackSpeed > 0f) state.playbackSpeed else 1f
        val incomingRealtime = if (state.lastPositionUpdateTime in 1L..now) {
            state.lastPositionUpdateTime
        } else {
            now
        }
        val rawIncomingPos = state.position.coerceAtLeast(0L)
        val hasPositivePos = state.position > 0L
        val incomingPosNow = if (playing) {
            rawIncomingPos + ((now - incomingRealtime) * incomingSpeed).toLong()
        } else {
            rawIncomingPos
        }.coerceAtLeast(0L)

        val inUserSeekGrace = now <= userSeekGraceUntilMs

        // Impedisci a state.position == 0L di azzerare l'ancora di un brano già in corso
        if (!hasPositivePos && (trackAnchorPosMs > 0L || wasPlaying)) {
            val livePosMs = rawExtrapolatedPositionMs(now).coerceIn(
                0L,
                currentDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
            )
            if (wasPlaying != playing || LyricsPlaybackStore.speed.value != incomingSpeed) {
                trackAnchorPosMs = livePosMs
                trackAnchorElapsedMs = now
                LyricsPlaybackStore.isPlaying.value = playing
                LyricsPlaybackStore.basePositionMs.value = livePosMs
                LyricsPlaybackStore.baseRealtimeMs.value = now
                LyricsPlaybackStore.speed.value = incomingSpeed
                return true
            }
            return false
        }

        if (!forceSync && !inUserSeekGrace && wasPlaying && playing) {
            val currentRawNow = rawExtrapolatedPositionMs(now)
            val delta = incomingPosNow - currentRawNow
            if (delta in -900L..220L) {
                if (LyricsPlaybackStore.speed.value != incomingSpeed) {
                    trackAnchorPosMs = currentRawNow
                    trackAnchorElapsedMs = now
                    LyricsPlaybackStore.basePositionMs.value = currentRawNow
                    LyricsPlaybackStore.baseRealtimeMs.value = now
                    LyricsPlaybackStore.speed.value = incomingSpeed
                    return true
                }
                return false
            }
            if (delta < -1200L) {
                lastLineIndex = -1
                trackAnchorPosMs = rawIncomingPos
                trackAnchorElapsedMs = incomingRealtime
                LyricsPlaybackStore.resetMonotonicFloor("$currentTitle|$currentArtist", incomingPosNow)
                LyricsPlaybackStore.isPlaying.value = playing
                LyricsPlaybackStore.basePositionMs.value = trackAnchorPosMs
                LyricsPlaybackStore.baseRealtimeMs.value = trackAnchorElapsedMs
                LyricsPlaybackStore.speed.value = incomingSpeed
                return true
            }
            if (delta < -BACKWARD_JITTER_GUARD_MS) {
                lastLineIndex = -1
            }
        }

        if (hasPositivePos || trackAnchorElapsedMs == 0L) {
            trackAnchorPosMs = rawIncomingPos
            trackAnchorElapsedMs = incomingRealtime
        }
        LyricsPlaybackStore.isPlaying.value = playing
        LyricsPlaybackStore.basePositionMs.value = trackAnchorPosMs
        LyricsPlaybackStore.baseRealtimeMs.value = trackAnchorElapsedMs
        LyricsPlaybackStore.speed.value = incomingSpeed
        return true
    }

    private fun quickCoverSignature(bmp: Bitmap): Long {
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return 0L
        return runCatching {
            val w = bmp.width
            val h = bmp.height
            var hash = (w.toLong() shl 32) xor h.toLong()
            val pts = arrayOf(
                w / 2 to h / 2,
                w / 4 to h / 4,
                (w * 3) / 4 to h / 4,
                w / 4 to (h * 3) / 4,
                (w * 3) / 4 to (h * 3) / 4
            )
            for ((x, y) in pts) {
                hash = hash * 31L + bmp.getPixel(x.coerceIn(0, w - 1), y.coerceIn(0, h - 1)).toLong()
            }
            hash
        }.getOrDefault((bmp.width.toLong() shl 32) xor bmp.height.toLong())
    }

    private fun pushTrackToWear() {
        if (currentTitle.isBlank()) return
        wearBridge.publishTrack(
            trackKey = currentTrackKey,
            title = currentTitle,
            artist = currentArtist,
            durationMs = currentDurationMs,
            lines = currentLines,
            cover = currentCover,
            palette = currentPalette
        )
    }

    private fun handleMetadata(metadata: MediaMetadata?) {
        metadata ?: return
        if (isWebSource(currentPlayerPackage, metadata)) {
            refreshActiveSessions()
            return
        }
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty().trim()
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty().trim()
        val rawDurationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val durationMs = if (rawDurationMs > 0L) {
            rawDurationMs
        } else {
            activeController?.playbackState?.extras?.getLong("duration", 0L)
                ?.takeIf { it > 0L }
                ?: activeController?.extras?.getLong("duration", 0L)?.takeIf { it > 0L }
                ?: 0L
        }

        if (title.isBlank()) return
        val key = LyricsPlaybackStore.buildTrackQualityKey(title, artist)
        val isNewTrack = key != currentTrackKey

        if (isNewTrack) {
            com.dynamiccore.core.HyperIslandNotificationRouter.logIslandEvent("TRACK", title.take(18))
            lastTrackChangeElapsedMs = SystemClock.elapsedRealtime()
            handler.removeCallbacks(coalescedNotifyRunnable)
            hasCoalescedNotifyPending = false
            coalescedNotifyForce = false
            skipGraceUntilMs = SystemClock.elapsedRealtime() + SKIP_GRACE_MS
            cancelDelayedHide()
            resetArtworkAndAudioQuality()
        }
        currentTitle = title
        currentArtist = artist
        if (durationMs > 0L) {
            currentDurationMs = durationMs
        } else if (isNewTrack) {
            currentDurationMs = 0L
        }
        if (isNewTrack) {
            trackAnchorPosMs = 0L
            trackAnchorElapsedMs = SystemClock.elapsedRealtime()
            LyricsPlaybackStore.resetMonotonicFloor("$title|$artist", 0L)
            currentNotificationCodec = null
            currentNotificationRateKhz = null
            currentNotificationBitDepth = null
            qualityFlashTrackKey = ""
            qualityFlashUntilElapsedMs = 0L
        }
        refreshSourceQuality(metadata, activeController?.extras, activeController?.playbackState?.extras)

        val rawCover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val cover = if (rawCover != null && !rawCover.isRecycled) {
            runCatching { rawCover.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                ?: rawCover.takeIf { !it.isRecycled && it.config != Bitmap.Config.HARDWARE }
        } else {
            null
        }

        if (cover != null && !cover.isRecycled) {
            val sig = quickCoverSignature(cover)
            if (isNewTrack || sig != currentCoverSig || currentCover == null) {
                currentCover = cover
                currentCoverSig = sig
                LyricsPlaybackStore.cover.value = cover
                paletteJob?.cancel()
                paletteJob = scope.launch {
                    val extracted = withContext(Dispatchers.Default) {
                        LyricsRepository.extractPalette(cover)
                    }
                    currentPalette = extracted
                    LyricsPlaybackStore.palette.value = extracted
                    pushTrackToWear()
                    lastRenderKey = ""
                    val stillPlaying = isEffectivelyPlaying(activeController?.playbackState)
                    syncLyrics(isPlaying = stillPlaying, forceImmediate = true, coalesce = true)
                }
            }
        }

        if (isNewTrack || (currentLines.isEmpty() && fetchJob?.isActive != true)) {
            if (isNewTrack) {
                DynamicCoreControlStore.recordWakeup(applicationContext, "lyrics")
            }
            currentTrackKey = key
            currentLines = emptyList()
            lastLineIndex = -1
            LyricsPlaybackStore.lines.value = emptyList()
            val trackOffset = AppPreferences.getEffectiveSyncOffsetMs(
                applicationContext,
                currentArtist,
                currentTitle
            )
            if (LyricsPlaybackStore.syncOffsetMs.value != trackOffset) {
                ignoredProgrammaticSyncMs = trackOffset
                LyricsPlaybackStore.syncOffsetMs.value = trackOffset
            } else {
                ignoredProgrammaticSyncMs = null
            }
            lastRenderKey = ""
            if (isNewTrack) {
                syncPlaybackClock(activeController?.playbackState, forceSync = true)
                syncLyrics(
                    isPlaying = isEffectivelyPlaying(activeController?.playbackState),
                    forceImmediate = true,
                    coalesce = true
                )
            }
            pushTrackToWear()

            val requestKey = key
            fetchJob?.cancel()
            fetchJob = scope.launch {
                val loaded = LyricsRepository.fetchSyncedLyrics(
                    currentTitle,
                    currentArtist,
                    currentDurationMs / 1000L
                )
                if (requestKey != currentTrackKey) return@launch
                if (durationMs > 0L && currentDurationMs == 0L) {
                    currentDurationMs = durationMs
                }
                currentLines = loaded
                lastLineIndex = -1
                LyricsPlaybackStore.lines.value = loaded
                pushTrackToWear()
                lastRenderKey = ""
                syncPlaybackClock(activeController?.playbackState, forceSync = true)
                val stillPlaying = isEffectivelyPlaying(activeController?.playbackState)
                wearBridge.publishPlayback(
                    trackKey = currentTrackKey,
                    isPlaying = stillPlaying,
                    positionMs = LyricsPlaybackStore.currentPositionMs(),
                    speed = LyricsPlaybackStore.speed.value,
                    force = true
                )
                syncLyrics(isPlaying = stillPlaying, forceImmediate = true, coalesce = true)
                if (stillPlaying) startTicker()
            }
        }
    }

    private fun startTicker() {
        isTicking = true
        scheduleNextTick()
    }

    private fun stopTicker() {
        isTicking = false
        handler.removeCallbacks(tickRunnable)
    }

    private fun deltaToNextRingStepMs(rawPosMs: Long, durMs: Long): Long {
        if (durMs <= 0L) return Long.MAX_VALUE
        val curStep = notifier.computeProgressStep(rawPosMs, durMs)
        if (curStep >= 10) return Long.MAX_VALUE
        val nextBoundaryMs = ceil(((curStep + 0.501) / 10.0) * durMs.toDouble()).toLong() + 30L
        return if (nextBoundaryMs > rawPosMs) (nextBoundaryMs - rawPosMs) else 40L
    }

    private fun isQualityFlashActive(nowRealtimeMs: Long): Boolean {
        if (qualityFlashUntilElapsedMs <= nowRealtimeMs) return false
        val activeKey = LyricsPlaybackStore.buildTrackQualityKey(currentTitle, currentArtist)
        return activeKey.isNotBlank() &&
            activeKey == qualityFlashTrackKey &&
            notifier.hasRealAudioSpec(currentSpecBadge)
    }

    private fun scheduleNextTick() {
        handler.removeCallbacks(tickRunnable)
        if (!isTicking || !LyricsPlaybackStore.isPlaying.value) return
        val screenOn = try {
            powerManager.isInteractive
        } catch (_: Throwable) {
            isScreenInteractive
        }
        if (!screenOn && !isCarModeActive()) return

        val speed = LyricsPlaybackStore.speed.value.coerceAtLeast(0.25f)
        val lyricPosMs = LyricsPlaybackStore.currentPositionMs() + PILL_REACTIVITY_LEAD_MS
        val nextIdx = if (currentLines.isNotEmpty()) findLineIndex(currentLines, lyricPosMs) + 1 else -1
        val lyricDelayMs = if (nextIdx in currentLines.indices) {
            val delta = ((currentLines[nextIdx].startMs - lyricPosMs) / speed).toLong()
            delta.coerceIn(MIN_TICK_DELAY_MS, PILL_POLL_INTERVAL_MS)
        } else {
            PILL_POLL_INTERVAL_MS
        }

        val now = SystemClock.elapsedRealtime()
        val rawPosMs = LyricsPlaybackStore.rawPositionMs().coerceAtLeast(0L)
        val durMs = currentDurationMs
        val hasRealSpec = notifier.hasRealAudioSpec(currentSpecBadge)
        val flashActive = isQualityFlashActive(now)

        val nextPhasePosMs = notifier.nextPhaseTransitionPosMs(
            rawPosMs = rawPosMs,
            title = currentTitle,
            artist = currentArtist,
            hasRealSpec = hasRealSpec
        )
        val deltaPhaseMs = if (nextPhasePosMs < Long.MAX_VALUE && nextPhasePosMs > rawPosMs) {
            ((nextPhasePosMs - rawPosMs + 15L) / speed).toLong().coerceAtLeast(MIN_TICK_DELAY_MS)
        } else {
            Long.MAX_VALUE
        }

        val deltaFlashMs = if (flashActive) {
            (qualityFlashUntilElapsedMs - now + 30L).coerceAtLeast(MIN_TICK_DELAY_MS)
        } else {
            Long.MAX_VALUE
        }

        val inPhase1NoRing = rawPosMs < 4_500L && !flashActive
        val deltaRingMs = if (!inPhase1NoRing && durMs > 0L) {
            ((deltaToNextRingStepMs(rawPosMs, durMs) / speed).toLong()).coerceAtLeast(MIN_TICK_DELAY_MS)
        } else {
            Long.MAX_VALUE
        }

        val wingDelayMs = minOf(deltaPhaseMs, deltaFlashMs, deltaRingMs)
        val nextDelayMs = if (currentLines.isNotEmpty()) {
            minOf(lyricDelayMs, wingDelayMs)
        } else {
            minOf(wingDelayMs, 10_000L)
        }
        if (nextDelayMs < Long.MAX_VALUE) {
            handler.postDelayed(tickRunnable, nextDelayMs.coerceAtLeast(MIN_TICK_DELAY_MS))
        }
    }

    private fun findLineIndex(lines: List<LyricLine>, posMs: Long): Int {
        var low = 0
        var high = lines.lastIndex
        var ans = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].startMs <= posMs) {
                ans = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return ans
    }

    private val skipBurstFlushRunnable: Runnable = Runnable {
        if (!hasDeferredSkipNotify) return@Runnable
        val now = SystemClock.elapsedRealtime()
        if (now < skipBurstUntilMs && (now - skipBurstStartedMs) < SKIP_BURST_MAX_HOLD_MS) {
            val remaining = (skipBurstUntilMs - now).coerceAtMost(SKIP_QUIET_FLUSH_MS).coerceAtLeast(80L)
            handler.postDelayed(skipBurstFlushRunnable, remaining)
            return@Runnable
        }
        hasDeferredSkipNotify = false
        val playFlag = deferredSkipPlaying
        val forceFlag = deferredSkipForce
        deferredSkipForce = false
        syncLyricsNow(isPlaying = playFlag, forceImmediate = forceFlag)
    }

    private val coalescedNotifyRunnable = Runnable {
        hasCoalescedNotifyPending = false
        val playing = coalescedNotifyPlaying
        val force = coalescedNotifyForce
        coalescedNotifyForce = false
        syncLyricsNow(isPlaying = playing, forceImmediate = force)
    }

    private fun syncLyrics(isPlaying: Boolean, forceImmediate: Boolean, coalesce: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (now < skipBurstUntilMs && (now - skipBurstStartedMs) < SKIP_BURST_MAX_HOLD_MS) {
            deferredSkipPlaying = isPlaying
            deferredSkipForce = deferredSkipForce || forceImmediate
            if (!hasDeferredSkipNotify) {
                hasDeferredSkipNotify = true
                handler.postDelayed(skipBurstFlushRunnable, SKIP_QUIET_FLUSH_MS)
            }
            return
        }
        if (coalesce) {
            coalescedNotifyPlaying = isPlaying
            coalescedNotifyForce = coalescedNotifyForce || forceImmediate
            if (!hasCoalescedNotifyPending) {
                hasCoalescedNotifyPending = true
                handler.postDelayed(coalescedNotifyRunnable, SKIP_NOTIFY_COALESCE_MS)
            }
        } else {
            hasCoalescedNotifyPending = false
            coalescedNotifyForce = false
            handler.removeCallbacks(coalescedNotifyRunnable)
            syncLyricsNow(isPlaying = isPlaying, forceImmediate = forceImmediate)
        }
    }

    private fun syncLyricsNow(isPlaying: Boolean, forceImmediate: Boolean) {
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "lyrics")) {
            hidePhoneNotificationOnly()
            return
        }
        if (currentTitle.isBlank()) {
            if ((SystemClock.elapsedRealtime() - lastTrackChangeElapsedMs) < TRACK_SWITCH_GRACE_MS) {
                return
            }
            hidePhoneNotificationOnly()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val lyricPosMs = LyricsPlaybackStore.currentPositionMs() + PILL_REACTIVITY_LEAD_MS
        val rawPosMs = LyricsPlaybackStore.rawPositionMs().coerceAtLeast(0L)

        var idx = if (currentLines.isEmpty()) -1 else findLineIndex(currentLines, lyricPosMs)

        if (
            isPlaying &&
            now > userSeekGraceUntilMs &&
            lastLineIndex in currentLines.indices &&
            idx < lastLineIndex
        ) {
            val lagBelowCurrentLine = currentLines[lastLineIndex].startMs - lyricPosMs
            if (lagBelowCurrentLine in 0L..LINE_HYSTERESIS_MS) {
                idx = lastLineIndex
            }
        }

        val currLine = if (idx in currentLines.indices) currentLines[idx] else null
        val forcePhase3Flash = isPlaying && isQualityFlashActive(now)
        val suppressWingBanner = now < suppressWingBannerUntilMs
        val wingState = notifier.computeDualWingState(
            title = currentTitle,
            artist = currentArtist,
            isPlaying = isPlaying,
            posMs = rawPosMs,
            durationMs = currentDurationMs,
            audioCodecBadge = currentCodecBadge,
            audioSpecBadge = currentSpecBadge,
            forcePhase3Flash = forcePhase3Flash,
            suppressWingBanner = suppressWingBanner
        )
        val albumArtHash = (currentCoverSig xor (currentCoverSig ushr 32)).toInt()

        val wingRenderKey = "${wingState.leftText}|${wingState.leftIconKey}|" +
            "${wingState.rightText}|${wingState.rightIconKey}|$isPlaying|$forcePhase3Flash"
        val wingChanged = wingRenderKey != lastWingRenderKey

        val renderKey = "$currentTrackKey|$idx|$isPlaying|$forcePhase3Flash|" +
            "${wingState.leftText}|${wingState.leftIconKey}|" +
            "${wingState.rightText}|${wingState.rightIconKey}|" +
            "${wingState.progressStep}|$currentCodecBadge|$currentSpecBadge|" +
            "${currentOutputPillInfo.text}|${currentOutputPillInfo.style}|$albumArtHash"
        if (!forceImmediate && renderKey == lastRenderKey) return

        // Non scartare mai i cambi fase/pagina/flash della pillola anche se vicini a una riga lyrics
        if (!forceImmediate && !wingChanged && hasPostedPill && now - lastNotifyRealtimeMs < MIN_LINE_INTERVAL_MS) {
            return
        }

        lastLineIndex = idx
        lastRenderKey = renderKey
        lastWingRenderKey = wingRenderKey
        lastNotifyRealtimeMs = now

        val prev2 = if (idx > 1) currentLines[idx - 2].fullText else ""
        val prev1 = if (idx > 0) currentLines[idx - 1].fullText else ""
        val currText = currLine?.fullText.orEmpty()
        val next1 = when {
            idx >= 0 && idx + 1 < currentLines.size -> currentLines[idx + 1].fullText
            idx == -1 && currentLines.isNotEmpty() -> currentLines[0].fullText
            else -> ""
        }
        val next2 = when {
            idx >= 0 && idx + 2 < currentLines.size -> currentLines[idx + 2].fullText
            idx == -1 && currentLines.size > 1 -> currentLines[1].fullText
            else -> ""
        }

        val autoKey = "$currentTrackKey|$idx|$isPlaying"
        if (autoKey != lastAutoStateKey) {
            lastAutoStateKey = autoKey
            AutoLyricsBridge.publish(
                AutoLyricsState(
                    trackKey = currentTrackKey,
                    lineIndex = idx,
                    title = currentTitle,
                    artist = currentArtist,
                    durationMs = currentDurationMs,
                    positionMs = lyricPosMs,
                    isPlaying = isPlaying,
                    prev2 = prev2,
                    prev1 = prev1,
                    curr = currText,
                    next1 = next1,
                    next2 = next2,
                    cover = currentCover,
                    palette = currentPalette
                )
            )
        }

        if (isCarModeActive()) {
            hidePhoneNotificationOnly()
            return
        }

        val hasSyncedLyrics = currentLines.isNotEmpty()
        notifier.update(
            title = currentTitle,
            artist = currentArtist,
            prevLyric = prev1,
            currentLine = currLine,
            nextLyric1 = next1,
            cover = currentCover,
            albumArtHash = albumArtHash,
            palette = currentPalette,
            isPlaying = isPlaying,
            posMs = rawPosMs,
            durationMs = currentDurationMs,
            audioCodecBadge = currentCodecBadge,
            audioSpecBadge = currentSpecBadge,
            hasSyncedLyrics = hasSyncedLyrics,
            forcePhase3Flash = forcePhase3Flash,
            outputPillInfo = currentOutputPillInfo,
            suppressWingBanner = suppressWingBanner
        )
        hasPostedPill = true
    }

    private fun stopModuleWork() {
        stopTicker()
        hasCoalescedNotifyPending = false
        hasDeferredSkipNotify = false
        skipBurstUntilMs = 0L
        skipBurstStartedMs = 0L
        handler.removeCallbacksAndMessages(null)
        fetchJob?.cancel()
        paletteJob?.cancel()
        runCatching { activeController?.unregisterCallback(mediaCallback) }
        activeController = null
        if (isSessionsRegistered && ::sessionManager.isInitialized) {
            runCatching { sessionManager.removeOnActiveSessionsChangedListener(sessionsListener) }
            isSessionsRegistered = false
        }
        runCatching { hidePhoneNotificationOnly() }
    }

    open override fun onDestroy() {
        isServiceConnected.value = false
        if (instance === this) instance = null
        stopTicker()
        hasCoalescedNotifyPending = false
        hasDeferredSkipNotify = false
        skipBurstUntilMs = 0L
        skipBurstStartedMs = 0L
        handler.removeCallbacksAndMessages(null)
        fetchJob?.cancel()
        paletteJob?.cancel()
        runCatching { activeController?.unregisterCallback(mediaCallback) }
        activeController = null
        isSessionsRegistered = false
        try {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        if (isAudioDeviceCallbackRegistered) {
            runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
            isAudioDeviceCallbackRegistered = false
        }
        try {
            unregisterReceiver(carModeReceiver)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        wearBridge.release()
        AutoLyricsBridge.clear()
        hidePhoneNotificationOnly()
        scope.cancel()
        super.onDestroy()
    }
}
