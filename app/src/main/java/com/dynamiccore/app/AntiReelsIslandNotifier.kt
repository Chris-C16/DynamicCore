package com.dynamiccore.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.IslandModule
import com.dynamiccore.core.IslandModuleSwitchReceiver
import com.dynamiccore.core.ui.glass.LiquidGlassIslandBitmapRenderer
import com.livematch.island.island.MatchIslandForegroundService
import org.json.JSONObject

internal object AntiReelsIslandModule : IslandModule {
    override val id: String = AntiReelsIslandNotifier.MODULE_ID
    override val label: String = "Anti-Reels"
    override val priority: Int = 70
}

class AntiReelsIslandNotifier(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager = appContext.getSystemService(NotificationManager::class.java)

    init {
        ensureChannel()
    }

    fun ensureChannel() {
        val nm = notificationManager ?: return
        runCatching {
            LEGACY_CHANNELS.forEach { oldId ->
                if (nm.getNotificationChannel(oldId) != null) {
                    nm.deleteNotificationChannel(oldId)
                }
            }
        }
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Anti-Reels HyperIsland",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Stato e controlli rapidi Anti-Reels & Shorts"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
    }

    fun buildInstantForegroundPlaceholder(): Notification {
        ensureChannel()
        val openIntent = openModulePendingIntent()
        return Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_anti_reels)
            .setContentTitle("Anti-Reels & Shorts")
            .setContentText("Protezione attiva")
            .setColor(Color.parseColor(HIGHLIGHT_COLOR_HEX))
            .setColorized(false)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .build()
    }

    fun buildInstantForegroundNotification(state: AntiReelsState): Notification {
        ensureChannel()
        return buildNotification(state, System.currentTimeMillis())
    }

    fun publishState(state: AntiReelsState, forceSelect: Boolean = false) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, MODULE_ID)) {
            cancelIsland()
            return
        }
        ensureChannel()
        val nowMs = System.currentTimeMillis()
        val coordState = HyperIslandCoordinator.shared.state.value
        val selectedNow = coordState.selectedModuleId
        val musicPlaying = (coordState.moduleContent["lyrics"] as? IslandContent.Music)?.isPlaying == true
        val footballLive = coordState.moduleContent.containsKey("football") ||
            MatchIslandForegroundService.isRunning
        val isWaterPriority = HyperIslandNotificationRouter.shared.isWaterPriorityMode
        val hasRenderedIsland = HyperIslandNotificationRouter.shared.currentRenderedNotification() != null
        val suppressedByCoordinator = HyperIslandCoordinator.shared.shouldSuppressBaseNotificationUpdatesFor(MODULE_ID)

        val shouldDefer = if (forceSelect) {
            false
        } else if (!hasRenderedIsland && !musicPlaying && !footballLive && !isWaterPriority && !suppressedByCoordinator) {
            false
        } else {
            musicPlaying ||
                footballLive ||
                isWaterPriority ||
                (selectedNow.isNotEmpty() && selectedNow != MODULE_ID)
        }

        val canSwitch = HyperIslandNotificationRouter.shared.hasOtherAvailableModule(MODULE_ID)
        val pauseMins = if (state.isPaused) state.remainingPauseMinutes(nowMs) else 0
        val signature = buildString {
            append(state.isBlockingEnabled).append('|')
            append(state.isPaused).append('|')
            append(pauseMins).append('|')
            append(state.isServiceRunning).append('|')
            append(state.blockedCount).append('|')
            append(state.lastBlockedApp).append('|')
            append(state.instagramEnabled).append(state.youtubeEnabled)
                .append(state.facebookEnabled).append(state.tikTokEnabled).append('|')
            append(canSwitch).append('|')
            append(shouldDefer)
        }
        if (!forceSelect && signature == lastPublishedSignature) {
            return
        }
        lastPublishedSignature = signature

        val notification = buildNotification(state, nowMs, canSwitch)
        val content = IslandContent.Custom(
            moduleId = MODULE_ID,
            title = compactLeftText(state, nowMs),
            subtitle = "Anti-Reels & Shorts",
            details = listOf(
                chipText(state, nowMs),
                "${state.blockedCount} blocchi oggi",
                lastBlockedText(state),
                statusLineText(state, nowMs)
            )
        )

        HyperIslandCoordinator.shared.updateBase(content, markAvailable = true)
        HyperIslandNotificationRouter.shared.submitBase(
            moduleId = MODULE_ID,
            notification = notification,
            deferUntilSelected = shouldDefer
        )

        if (forceSelect && HyperIslandCoordinator.shared.state.value.selectedModuleId != MODULE_ID) {
            HyperIslandNotificationRouter.shared.switchToModule(MODULE_ID)
        }
    }

    fun cancelIsland() {
        lastPublishedSignature = null
        HyperIslandNotificationRouter.shared.removeBase(MODULE_ID)
    }

    private fun buildNotification(
        state: AntiReelsState,
        nowMs: Long,
        canSwitch: Boolean = HyperIslandNotificationRouter.shared.hasOtherAvailableModule(MODULE_ID)
    ): Notification {
        val openPending = openModulePendingIntent()
        val badgeBitmap96 = getOrCreateBadgeBitmap96(appContext)
        val badgeIcon = getOrCreateBadgeIcon(appContext)
        val isActivelyProtecting = state.isBlockingEnabled && !state.isPaused && state.isServiceRunning
        val (meshPrimary, meshSecondary) = when {
            !state.isBlockingEnabled -> 0xFF64748B.toInt() to 0xFF475569.toInt()
            state.isPaused -> 0xFFF59E0B.toInt() to 0xFFFB7185.toInt()
            !state.isServiceRunning -> 0xFFEF4444.toInt() to 0xFF7C3AED.toInt()
            else -> 0xFFFB7185.toInt() to 0xFF9333EA.toInt()
        }
        val meshBg = LiquidGlassIslandBitmapRenderer.getOrCreateMeshGlowBitmap(
            meshPrimary,
            meshSecondary
        )

        val chipLabel = chipText(state, nowMs)
        val statusLabel = statusLineText(state, nowMs)
        val lastBlockedLabel = lastBlockedText(state)
        val appsLabel = compactAppsText(state)
        val leftTitle = compactLeftText(state, nowMs)
        val rightTitle = compactRightText(state, nowMs)
        val highlightRight = state.isPaused || (state.isBlockingEnabled && !state.isServiceRunning)
        val highlightHex = when {
            state.isPaused -> "#F59E0B"
            state.isBlockingEnabled && !state.isServiceRunning -> "#FCA5A5"
            else -> HIGHLIGHT_COLOR_HEX
        }

        val expandedRv = runCatching {
            RemoteViews(appContext.packageName, R.layout.island_anti_reels_expanded).apply {
                setImageViewBitmap(R.id.iv_anti_reels_bg, meshBg)
                setImageViewBitmap(R.id.iv_anti_reels_badge, badgeBitmap96)
                if (isActivelyProtecting) {
                    setViewVisibility(R.id.pb_anti_reels_pulse, View.VISIBLE)
                    setProgressBar(R.id.pb_anti_reels_pulse, 0, 0, true)
                } else {
                    setViewVisibility(R.id.pb_anti_reels_pulse, View.GONE)
                }
                setViewVisibility(R.id.btn_switch_anti_reels_mode, if (canSwitch) View.VISIBLE else View.GONE)
                setOnClickPendingIntent(
                    R.id.btn_switch_anti_reels_mode,
                    IslandModuleSwitchReceiver.nextPendingIntent(appContext, MODULE_ID)
                )

                setTextViewText(R.id.tv_anti_reels_title, "Anti-Reels & Shorts")
                setTextViewText(R.id.tv_anti_reels_status_chip, chipLabel)
                setTextColor(
                    R.id.tv_anti_reels_status_chip,
                    when {
                        !state.isBlockingEnabled -> 0xFFD1D5DB.toInt()
                        state.isPaused -> 0xFFFDE68A.toInt()
                        state.isServiceRunning -> 0xFF86EFAC.toInt()
                        else -> 0xFFFCA5A5.toInt()
                    }
                )

                setTextViewText(R.id.tv_anti_reels_count, state.blockedCount.toString())
                setTextViewText(
                    R.id.tv_anti_reels_count_label,
                    if (state.blockedCount == 1) "blocco oggi" else "blocchi oggi"
                )
                setTextViewText(R.id.tv_anti_reels_status, statusLabel)
                setTextViewText(R.id.tv_anti_reels_last_block, lastBlockedLabel)
                setTextViewText(R.id.tv_anti_reels_apps, appsLabel)

                setTextViewText(
                    R.id.btn_anti_reels_toggle,
                    if (state.isBlockingEnabled) "Disattiva" else "Attiva"
                )
                setViewVisibility(
                    R.id.btn_anti_reels_pause,
                    if (state.isBlockingEnabled) View.VISIBLE else View.GONE
                )
                setTextViewText(
                    R.id.btn_anti_reels_pause,
                    if (state.isPaused) "Riprendi" else "Pausa 5m"
                )

                setOnClickPendingIntent(R.id.btn_anti_reels_toggle, actionPendingIntent(ACTION_TOGGLE))
                setOnClickPendingIntent(
                    R.id.btn_anti_reels_pause,
                    actionPendingIntent(if (state.isPaused) ACTION_RESUME else ACTION_PAUSE_5M)
                )
                setOnClickPendingIntent(R.id.btn_anti_reels_open, openPending)
            }
        }.getOrNull()

        val payload = buildFocusPayload(
            leftTitle = leftTitle,
            rightTitle = rightTitle,
            highlightHex = highlightHex,
            highlightRight = highlightRight
        )
        val picsBundle = Bundle().apply {
            putParcelable(PIC_LEFT_KEY, badgeIcon)
            putParcelable(PIC_SMALL_KEY, badgeIcon)
        }
        val accentColor = Color.parseColor(highlightHex)

        val builder = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_anti_reels)
            .setLargeIcon(badgeBitmap96)
            .setContentTitle("Anti-Reels & Shorts · $chipLabel")
            .setContentText("$statusLabel · ${state.blockedCount} blocchi oggi")
            .setColor(accentColor)
            .setColorized(false)
            .setWhen(nowMs)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)

        if (expandedRv != null) {
            val focusExtras = Bundle().apply {
                putString(EXTRA_FOCUS_PARAM, payload.paramJson)
                putString(EXTRA_FOCUS_PARAM_CUSTOM, payload.customJson)
                putBoolean(EXTRA_FOCUS_ENABLE_FLOAT, false)
                putBundle(EXTRA_FOCUS_PICS, picsBundle)
                putParcelable(EXTRA_FOCUS_RV, expandedRv)
                putParcelable(EXTRA_FOCUS_RV_ISLAND_EXPAND, expandedRv)
                putString(EXTRA_FOCUS_TICKER, payload.ticker)
            }
            builder.addExtras(focusExtras)
        }

        return builder.build()
    }

    private data class FocusPayload(
        val paramJson: String,
        val customJson: String,
        val ticker: String
    )

    private fun buildFocusPayload(
        leftTitle: String,
        rightTitle: String,
        highlightHex: String,
        highlightRight: Boolean
    ): FocusPayload {
        val ticker = "$leftTitle • $rightTitle"
        val aodTitle = "Anti-Reels · $leftTitle"

        val leftNode = JSONObject().apply {
            put("type", 1)
            put(
                "picInfo",
                JSONObject().apply {
                    put("type", 1)
                    put("pic", PIC_LEFT_KEY)
                }
            )
            put(
                "textInfo",
                JSONObject().apply {
                    put("title", leftTitle)
                    put("narrowFont", true)
                    put("showHighlightColor", false)
                }
            )
        }

        val rightNode = JSONObject().apply {
            put("type", 2)
            put(
                "textInfo",
                JSONObject().apply {
                    put("title", rightTitle)
                    put("narrowFont", true)
                    put("showHighlightColor", highlightRight)
                }
            )
        }

        val bigIslandArea = JSONObject().apply {
            put("imageTextInfoLeft", leftNode)
            put("imageTextInfoRight", rightNode)
        }

        val smallIslandArea = JSONObject().apply {
            put(
                "picInfo",
                JSONObject().apply {
                    put("type", 1)
                    put("pic", PIC_SMALL_KEY)
                }
            )
            put(
                "combinePicInfo",
                JSONObject().apply {
                    put(
                        "picInfo",
                        JSONObject().apply {
                            put("type", 1)
                            put("pic", PIC_SMALL_KEY)
                        }
                    )
                }
            )
        }

        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("dismissible", false)
            put("highlightColor", highlightHex)
            put("bigIslandArea", bigIslandArea)
            put("smallIslandArea", smallIslandArea)
        }

        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", BUSINESS_ID)
            put("updatable", true)
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("reopen", "reopen")
            put("aodTitle", aodTitle)
            put("aodPic", PIC_SMALL_KEY)
            put("ticker", ticker)
            put("tickerPic", PIC_LEFT_KEY)
            put("param_island", paramIsland)
        }

        val root = JSONObject().apply {
            put("param_v2", paramV2)
        }

        val customRoot = JSONObject().apply {
            put("business", BUSINESS_ID)
            put("ticker", ticker)
            put("tickerPic", PIC_LEFT_KEY)
            put("aodTitle", aodTitle)
            put("aodPic", PIC_SMALL_KEY)
            put("updatable", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("isShowNotification", true)
            put("reopen", true)
            put("param_island", paramIsland)
        }

        return FocusPayload(
            paramJson = root.toString(),
            customJson = customRoot.toString(),
            ticker = ticker
        )
    }

    private fun chipText(state: AntiReelsState, nowMs: Long): String = when {
        !state.isBlockingEnabled -> "Spento"
        state.isPaused -> "In pausa · ${state.remainingPauseMinutes(nowMs)}m"
        state.isServiceRunning -> "Attivo"
        else -> "Accessibilità"
    }

    private fun statusLineText(state: AntiReelsState, nowMs: Long): String = when {
        !state.isBlockingEnabled -> "Blocco generale disattivato"
        state.isPaused -> "Riprende tra ${state.remainingPauseMinutes(nowMs)} min"
        state.isServiceRunning -> {
            val count = state.enabledTargetCount()
            if (count > 0) "Protezione attiva · $count app" else "Nessuna app selezionata"
        }
        else -> "Attiva il servizio Accessibilità"
    }

    private fun lastBlockedText(state: AntiReelsState): String =
        state.lastBlockedApp.takeIf(String::isNotBlank)
            ?.let { "Ultimo blocco · ${AntiReelsPreferences.appLabel(it)}" }
            ?: "Nessun blocco registrato oggi"

    private fun compactAppsText(state: AntiReelsState): String =
        buildList {
            if (state.instagramEnabled) add("IG")
            if (state.youtubeEnabled) add("YT")
            if (state.facebookEnabled) add("FB")
            if (state.tikTokEnabled) add("TT")
        }.joinToString(" · ").ifEmpty { "Nessuna app attiva" }

    private fun compactLeftText(state: AntiReelsState, nowMs: Long): String = when {
        !state.isBlockingEnabled -> "Spento"
        state.isPaused -> "Pausa ${state.remainingPauseMinutes(nowMs)}m"
        state.isServiceRunning -> "${state.blockedCount} blocchi"
        else -> "Setup"
    }

    private fun compactRightText(state: AntiReelsState, nowMs: Long): String = when {
        !state.isBlockingEnabled -> "OFF"
        state.isPaused -> "Pausa"
        state.isServiceRunning -> "Attivo"
        else -> "Access."
    }

    private fun actionPendingIntent(action: String): PendingIntent {
        val requestCode = when (action) {
            ACTION_TOGGLE -> 8401
            ACTION_PAUSE_5M -> 8402
            ACTION_RESUME -> 8403
            else -> error("Azione Anti-Reels non supportata: $action")
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            Intent(appContext, AntiReelsIslandActionReceiver::class.java).apply {
                this.action = action
                data = Uri.parse("dynamiccore://anti-reels/action/$requestCode")
                setPackage(appContext.packageName)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openModulePendingIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ANTI_REELS, true)
        }
        return PendingIntent.getActivity(
            appContext,
            8400,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val MODULE_ID = "anti-reels"
        const val ACTION_TOGGLE = "com.dynamiccore.app.anti_reels.ACTION_TOGGLE"
        const val ACTION_PAUSE_5M = "com.dynamiccore.app.anti_reels.ACTION_PAUSE_5M"
        const val ACTION_RESUME = "com.dynamiccore.app.anti_reels.ACTION_RESUME"

        private val LEGACY_CHANNELS = listOf(
            "dynamiccore_anti_reels_island",
            "dynamiccore_anti_reels_island_v2",
            "dynamiccore_anti_reels_focus_v1",
            "dynamiccore_anti_reels_focus_v2"
        )
        private const val CHANNEL_ID = "dynamiccore_anti_reels_focus_v3"
        private const val BUSINESS_ID = "dynamiccore_anti_reels"
        private const val HIGHLIGHT_COLOR_HEX = "#FB7185"
        private const val ISLAND_ICON_SIZE_PX = 96

        private const val EXTRA_FOCUS_PARAM = "miui.focus.param"
        private const val EXTRA_FOCUS_PARAM_CUSTOM = "miui.focus.param.custom"
        private const val EXTRA_FOCUS_ENABLE_FLOAT = "miui.focus.enableFloat"
        private const val EXTRA_FOCUS_PICS = "miui.focus.pics"
        private const val EXTRA_FOCUS_RV = "miui.focus.rv"
        private const val EXTRA_FOCUS_RV_ISLAND_EXPAND = "miui.focus.rv.island.expand"
        private const val EXTRA_FOCUS_TICKER = "miui.focus.ticker"

        private const val PIC_LEFT_KEY = "miui.focus.pic_anti_reels_left"
        private const val PIC_SMALL_KEY = "miui.focus.pic_anti_reels_small"

        private val BADGE_LOCK = Any()

        @Volatile
        private var lastPublishedSignature: String? = null

        @Volatile
        private var cachedBadgeBitmap96: Bitmap? = null

        @Volatile
        private var cachedBadgeIcon: Icon? = null

        private fun getOrCreateBadgeBitmap96(context: Context): Bitmap {
            cachedBadgeBitmap96?.let { if (!it.isRecycled) return it }
            return synchronized(BADGE_LOCK) {
                cachedBadgeBitmap96?.let { if (!it.isRecycled) return@synchronized it }
                renderBadgeBitmap(context, ISLAND_ICON_SIZE_PX).also { cachedBadgeBitmap96 = it }
            }
        }

        private fun getOrCreateBadgeIcon(context: Context): Icon {
            cachedBadgeIcon?.let { return it }
            return synchronized(BADGE_LOCK) {
                cachedBadgeIcon?.let { return@synchronized it }
                Icon.createWithBitmap(getOrCreateBadgeBitmap96(context)).also { cachedBadgeIcon = it }
            }
        }

        private fun renderBadgeBitmap(context: Context, sizePx: Int): Bitmap {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val inset = (sizePx * 0.10f).toInt().coerceAtLeast(6)
            ContextCompat.getDrawable(context, R.drawable.ic_anti_reels)?.apply {
                setBounds(inset, inset, sizePx - inset, sizePx - inset)
                draw(canvas)
            }
            return bmp
        }
    }
}

class AntiReelsIslandActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        AntiReelsPreferences.init(appCtx)
        when (intent?.action) {
            AntiReelsIslandNotifier.ACTION_TOGGLE -> {
                val current = AntiReelsPreferences.state.value.isBlockingEnabled
                AntiReelsPreferences.setBlockingEnabled(appCtx, !current)
            }
            AntiReelsIslandNotifier.ACTION_PAUSE_5M -> {
                AntiReelsPreferences.pauseFor(appCtx, 5 * 60_000L)
            }
            AntiReelsIslandNotifier.ACTION_RESUME -> {
                AntiReelsPreferences.resume(appCtx)
            }
            else -> return
        }
        AntiReelsPreferences.refreshServiceStatus(appCtx)
        AntiReelsIslandNotifier(appCtx).publishState(
            state = AntiReelsPreferences.state.value,
            forceSelect = true
        )
    }
}
