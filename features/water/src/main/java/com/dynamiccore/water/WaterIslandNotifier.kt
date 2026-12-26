package com.dynamiccore.water

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.IslandModuleSwitchReceiver
import org.json.JSONObject

class WaterIslandNotifier(context: Context) {
    var isWaterPriorityMode: Boolean
        get() = HyperIslandNotificationRouter.shared.isWaterPriorityMode
        set(value) {
            val router = HyperIslandNotificationRouter.shared
            if (router.isWaterPriorityMode == value) return
            router.isWaterPriorityMode = value
        }

    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(NotificationManager::class.java)
            ?: error("NotificationManager non disponibile")
    private val focusIcon: android.graphics.drawable.Icon
        get() = cachedFocusIcon ?: synchronized(FOCUS_ICON_LOCK) {
            cachedFocusIcon ?: buildFocusIcon().also { cachedFocusIcon = it }
        }

    fun hasActiveReminder(): Boolean =
        HyperIslandCoordinator.shared.state.value.activeAlert?.content?.moduleId == "water"

    fun publishManualSnapshot(snapshot: WaterSnapshot = WaterPreferences(appContext).snapshot()) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "water")) return
        ensureChannels()
        notificationManager.cancel(REMINDER_NOTIFICATION_ID)
        val coordState = HyperIslandCoordinator.shared.state.value
        val selectedNow = coordState.selectedModuleId
        val musicActive = (coordState.moduleContent["lyrics"] as? IslandContent.Music)?.isPlaying == true
        val liveMatchActive = coordState.moduleContent.containsKey("football")
        val shouldDefer = (musicActive || liveMatchActive) && selectedNow != "water"
        val canSwitch = HyperIslandNotificationRouter.shared.hasOtherAvailableModule("water")

        val signature = "${snapshot.intakeMl}|${snapshot.goalMl}|${snapshot.streakDays}|$canSwitch|$shouldDefer"
        if (signature == lastBaseSignature) return
        lastBaseSignature = signature

        val content = IslandContent.Custom(
            moduleId = "water",
            title = "Acqua · ${snapshot.intakeMl} ml",
            subtitle = "Obiettivo ${snapshot.goalMl} ml",
            details = listOf("Serie: ${snapshot.streakDays} giorni")
        )

        val notification = buildIslandNotification(snapshot, canSwitch = canSwitch)
        HyperIslandCoordinator.shared.updateBase(
            content,
            markAvailable = true
        )
        HyperIslandNotificationRouter.shared.submitBase(
            moduleId = "water",
            notification = notification,
            deferUntilSelected = shouldDefer
        )
    }

    fun postReminder(
        snapshot: WaterSnapshot,
        missedYesterday: Boolean,
        silentOutsideHome: Boolean = false
    ) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "water")) return
        ensureChannels()
        lastBaseSignature = null
        notificationManager.cancel(REMINDER_NOTIFICATION_ID)
        HyperIslandNotificationRouter.shared.removeBase("water")
        val copy = WaterIronicCopy.reminderCopy(snapshot, missedYesterday)
        val reminderNotification = buildIslandNotification(
            snapshot = snapshot,
            reminderTitle = copy.title,
            reminderMessage = copy.message,
            silentChannel = silentOutsideHome
        )
        HyperIslandNotificationRouter.shared.submitAlert(
            eventKey = "$WATER_REMINDER_EVENT_KEY:${System.currentTimeMillis() / 1000L}",
            content = IslandContent.Alert(
                moduleId = "water",
                title = copy.title,
                subtitle = "${snapshot.intakeMl} / ${snapshot.goalMl} ml",
                details = listOf(copy.message)
            ),
            notification = reminderNotification,
            priority = HyperIslandCoordinator.ALERT_PRIORITY_INFO,
            durationMs = REMINDER_ALERT_DURATION_MS
        )
    }

    fun completeReminderAndAutoDismiss(
        snapshot: WaterSnapshot,
        addedMl: Int = WaterReminderReceiver.DEFAULT_ACTION_AMOUNT_ML
    ) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "water")) {
            cancelReminder()
            return
        }
        ensureChannels()
        lastBaseSignature = null
        notificationManager.cancel(REMINDER_NOTIFICATION_ID)
        HyperIslandNotificationRouter.shared.cancelActiveAlertFor("water", userAction = true)
        HyperIslandNotificationRouter.shared.removeBase("water")
        val title = if (snapshot.goalReached) {
            "Obiettivo salvato · +$addedMl ml"
        } else {
            "+$addedMl ml registrati ✓"
        }
        val message = if (snapshot.goalReached) {
            WaterIronicCopy.celebrationSubtitle(snapshot.streakDays)
        } else {
            "Totale di oggi: ${snapshot.intakeMl} / ${snapshot.goalMl} ml"
        }
        val confirmNotification = buildIslandNotification(
            snapshot = snapshot,
            reminderTitle = title,
            reminderMessage = message,
            tickerOverride = "+$addedMl ml ✓",
            silentChannel = true
        )
        HyperIslandNotificationRouter.shared.submitAlert(
            eventKey = "$WATER_REMINDER_COMPLETE_KEY:${System.currentTimeMillis()}",
            content = IslandContent.Alert(
                moduleId = "water",
                title = title,
                subtitle = "${snapshot.intakeMl} / ${snapshot.goalMl} ml",
                details = listOf(message)
            ),
            notification = confirmNotification,
            priority = HyperIslandCoordinator.ALERT_PRIORITY_INFO,
            durationMs = REMINDER_COMPLETE_AUTO_DISMISS_MS
        )
    }

    fun cancelReminder() {
        lastBaseSignature = null
        notificationManager.cancel(REMINDER_NOTIFICATION_ID)
        HyperIslandNotificationRouter.shared.cancelActiveAlertFor("water", userAction = true)
        HyperIslandNotificationRouter.shared.removeBase("water")
    }

    private fun buildIslandNotification(
        snapshot: WaterSnapshot,
        reminderTitle: String? = null,
        reminderMessage: String? = null,
        tickerOverride: String? = null,
        silentChannel: Boolean = false,
        canSwitch: Boolean = HyperIslandNotificationRouter.shared.hasOtherAvailableModule("water")
    ): Notification {
        val isReminder = reminderTitle != null
        val goalSafe = snapshot.goalMl.coerceAtLeast(1)
        val pct = ((snapshot.intakeMl * 100f) / goalSafe).toInt().coerceIn(0, 999)
        val remainingMl = (goalSafe - snapshot.intakeMl).coerceAtLeast(0)
        val (meshPrimary, meshSecondary) = if (snapshot.goalReached) {
            0xFF10B981.toInt() to 0xFF38BDF8.toInt()
        } else {
            0xFF0284C7.toInt() to 0xFF38BDF8.toInt()
        }
        val summaryLine = reminderMessage ?: if (snapshot.goalReached) {
            "Obiettivo raggiunto · Serie ${snapshot.streakDays} gg"
        } else {
            "Mancano $remainingMl ml · Serie ${snapshot.streakDays} gg"
        }
        val badgeText = if (snapshot.goalReached) {
            "$pct% · Obiettivo ✓"
        } else {
            "$pct% · ${snapshot.intakeMl}/${snapshot.goalMl} ml"
        }
        val expanded = runCatching {
            RemoteViews(appContext.packageName, R.layout.island_water_expanded).apply {
                setImageViewBitmap(
                    R.id.iv_water_bg,
                    com.dynamiccore.core.ui.glass.LiquidGlassIslandBitmapRenderer.getOrCreateMeshGlowBitmap(
                        meshPrimary,
                        meshSecondary
                    )
                )
                setTextViewText(R.id.tv_water_title, reminderTitle ?: "Idratazione")
                setTextViewText(R.id.tv_water_amount, "${snapshot.intakeMl} ml")
                setTextViewText(R.id.tv_water_summary, summaryLine)
                setTextViewText(R.id.tv_water_badge, badgeText)
                setTextColor(
                    R.id.tv_water_badge,
                    if (snapshot.goalReached) 0xFF86EFAC.toInt() else 0xFFBAE6FD.toInt()
                )
                setProgressBar(R.id.pb_water_progress, goalSafe, snapshot.intakeMl.coerceAtMost(goalSafe), false)
                setProgressBar(R.id.pb_water_wave_anim, 0, 0, true)
                setViewVisibility(R.id.btn_switch_island_mode, if (canSwitch) View.VISIBLE else View.GONE)
                setOnClickPendingIntent(
                    R.id.btn_switch_island_mode,
                    IslandModuleSwitchReceiver.nextPendingIntent(appContext, "water")
                )
                setOnClickPendingIntent(
                    R.id.btn_water_add,
                    actionPendingIntent(
                        action = WaterReminderReceiver.ACTION_ADD_WATER,
                        requestCode = REQUEST_ADD_WATER,
                        amountMl = WaterReminderReceiver.DEFAULT_ACTION_AMOUNT_ML
                    )
                )
                setOnClickPendingIntent(
                    R.id.btn_water_add_500,
                    actionPendingIntent(
                        action = WaterReminderReceiver.ACTION_ADD_WATER,
                        requestCode = REQUEST_ADD_WATER_500,
                        amountMl = 500
                    )
                )
            }
        }.getOrNull()
        val leftText = tickerOverride ?: if (isReminder) "Pausa acqua" else "${snapshot.intakeMl} ml"
        val rightText = if (snapshot.goalReached) "$pct% ✓" else "$pct%"
        val aodTitle = "Acqua · ${snapshot.intakeMl}/${snapshot.goalMl} ml ($pct%)"
        val highlightRight = isReminder || snapshot.goalReached || tickerOverride != null
        val highlightHex = if (snapshot.goalReached) "#34D399" else "#38BDF8"
        val (focusParam, customFocusParam) = buildIslandPayload(
            leftText = leftText,
            rightText = rightText,
            aodTitle = aodTitle,
            highlightHex = highlightHex,
            highlightRight = highlightRight
        )
        val focusPictures = Bundle().apply {
            putParcelable(PIC_WATER, focusIcon)
        }
        val openIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val channelId = when {
            isReminder && silentChannel -> REMINDER_SILENT_CHANNEL_ID
            isReminder -> REMINDER_CHANNEL_ID
            else -> ISLAND_CHANNEL_ID
        }
        val builder = Notification.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_water)
            .setLargeIcon(focusIconBitmap())
            .setContentTitle(reminderTitle ?: "Idratazione · $pct%")
            .setContentText(summaryLine)
            .setColor(meshPrimary)
            .setColorized(false)
            .setShowWhen(false)
            .setOngoing(!isReminder)
            .setAutoCancel(isReminder)
            .setOnlyAlertOnce(!isReminder || silentChannel)
            .setCategory(if (isReminder) Notification.CATEGORY_REMINDER else Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (expanded != null) {
            val focusExtras = Bundle().apply {
                putString(EXTRA_FOCUS_PARAM, focusParam)
                putString(EXTRA_FOCUS_PARAM_CUSTOM, customFocusParam)
                putBundle(EXTRA_FOCUS_PICS, focusPictures)
                putParcelable(EXTRA_FOCUS_RV, expanded)
                putParcelable(EXTRA_FOCUS_RV_ISLAND_EXPAND, expanded)
            }
            builder.addExtras(focusExtras)
        }
        if (isReminder) {
            val addIntent = actionPendingIntent(
                action = WaterReminderReceiver.ACTION_ADD_WATER,
                requestCode = REQUEST_ADD_WATER,
                amountMl = WaterReminderReceiver.DEFAULT_ACTION_AMOUNT_ML
            )
            val snoozeIntent = actionPendingIntent(
                action = WaterReminderReceiver.ACTION_SNOOZE,
                requestCode = REQUEST_SNOOZE
            )
            val dismissIntent = actionPendingIntent(
                action = WaterReminderReceiver.ACTION_DISMISS,
                requestCode = REQUEST_DISMISS
            )
            builder
                .setStyle(Notification.BigTextStyle().bigText(reminderMessage))
                .setDeleteIntent(dismissIntent)
                .addAction(
                    Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(appContext, R.drawable.ic_water),
                        "Bevuto +250 ml",
                        addIntent
                    ).build()
                )
                .addAction(
                    Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(appContext, R.drawable.ic_water),
                        "Rimanda 30 min",
                        snoozeIntent
                    ).build()
                )
        }
        if (openIntent != null) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    appContext,
                    REQUEST_OPEN_APP,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
        return builder.build()
    }

    private fun actionPendingIntent(action: String, requestCode: Int, amountMl: Int? = null): PendingIntent {
        val intent = Intent(appContext, WaterReminderReceiver::class.java).apply {
            this.action = action
            data = android.net.Uri.parse("dynamiccore://water/$requestCode")
            setPackage(appContext.packageName)
            amountMl?.let { putExtra(WaterReminderReceiver.EXTRA_AMOUNT_ML, it) }
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannels() {
        if (notificationManager.getNotificationChannel(ISLAND_CHANNEL_ID) == null) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    ISLAND_CHANNEL_ID,
                    "HyperIsland · Acqua",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Stato del modulo Acqua nella HyperIsland"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
            )
        }
        if (notificationManager.getNotificationChannel(REMINDER_CHANNEL_ID) == null) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    REMINDER_CHANNEL_ID,
                    "Promemoria acqua",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Promemoria facoltativi per registrare l'acqua bevuta"
                    setShowBadge(false)
                }
            )
        }
        if (notificationManager.getNotificationChannel(REMINDER_SILENT_CHANNEL_ID) == null) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    REMINDER_SILENT_CHANNEL_ID,
                    "Promemoria acqua (discreti)",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Promemoria silenziosi quando sei fuori casa"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
            )
        }
    }

    private fun buildIslandPayload(
        leftText: String,
        rightText: String,
        aodTitle: String,
        highlightHex: String,
        highlightRight: Boolean
    ): Pair<String, String> {
        val compactLeft = leftText.take(14)
        val compactRight = rightText.take(10)
        val ticker = "$compactLeft • $compactRight"
        val left = JSONObject().apply {
            put("type", 1)
            put("picInfo", JSONObject().put("type", 1).put("pic", PIC_WATER))
            put(
                "textInfo",
                JSONObject()
                    .put("title", compactLeft)
                    .put("narrowFont", true)
                    .put("showHighlightColor", false)
            )
        }
        val right = JSONObject().apply {
            put("type", 2)
            put(
                "textInfo",
                JSONObject()
                    .put("title", compactRight)
                    .put("narrowFont", true)
                    .put("showHighlightColor", highlightRight)
            )
        }
        val island = JSONObject().apply {
            put("islandProperty", 1)
            put("dismissible", false)
            put("highlightColor", highlightHex)
            put("bigIslandArea", JSONObject().apply {
                put("imageTextInfoLeft", left)
                put("imageTextInfoRight", right)
            })
            put("smallIslandArea", JSONObject().apply {
                put("picInfo", JSONObject().put("type", 1).put("pic", PIC_WATER))
                put(
                    "combinePicInfo",
                    JSONObject().put(
                        "picInfo",
                        JSONObject().put("type", 1).put("pic", PIC_WATER)
                    )
                )
            })
        }
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", "dynamiccore_water")
            put("updatable", true)
            put("reopen", "reopen")
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("aodTitle", aodTitle)
            put("aodPic", PIC_WATER)
            put("ticker", ticker)
            put("tickerPic", PIC_WATER)
            put("param_island", island)
        }
        val focusParam = JSONObject().put("param_v2", paramV2).toString()
        val customFocusParam = JSONObject().apply {
            put("business", "dynamiccore_water")
            put("ticker", ticker)
            put("tickerPic", PIC_WATER)
            put("aodTitle", aodTitle)
            put("aodPic", PIC_WATER)
            put("updatable", true)
            put("reopen", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", island)
        }.toString()
        return focusParam to customFocusParam
    }

    private fun buildFocusIcon(): android.graphics.drawable.Icon =
        android.graphics.drawable.Icon.createWithBitmap(focusIconBitmap())

    private fun focusIconBitmap(): Bitmap {
        cachedFocusBitmap?.takeIf { !it.isRecycled }?.let { return it }
        return synchronized(FOCUS_ICON_LOCK) {
            cachedFocusBitmap?.takeIf { !it.isRecycled }?.let { return@synchronized it }
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val drawable = appContext.getDrawable(R.drawable.ic_water)
                ?: error("Icona Acqua non disponibile")
            drawable.setBounds(0, 0, 96, 96)
            drawable.draw(Canvas(bitmap))
            cachedFocusBitmap = bitmap
            bitmap
        }
    }

    companion object {
        private const val ISLAND_CHANNEL_ID = "dynamiccore_water_island"
        private const val REMINDER_CHANNEL_ID = "dynamiccore_water_reminders"
        private const val REMINDER_SILENT_CHANNEL_ID = "dynamiccore_water_reminders_silent"
        private const val REMINDER_NOTIFICATION_ID = 7912
        private const val WATER_REMINDER_EVENT_KEY = "water:reminder"
        private const val WATER_REMINDER_COMPLETE_KEY = "water:complete"
        private const val REMINDER_ALERT_DURATION_MS = 9_000L
        private const val REMINDER_COMPLETE_AUTO_DISMISS_MS = 2_500L
        private const val REQUEST_ADD_WATER = 7801
        private const val REQUEST_ADD_WATER_500 = 7805
        private const val REQUEST_SNOOZE = 7802
        private const val REQUEST_DISMISS = 7803
        private const val REQUEST_OPEN_APP = 7804
        private const val PIC_WATER = "dynamiccore_water_icon"
        private const val EXTRA_FOCUS_PARAM = "miui.focus.param"
        private const val EXTRA_FOCUS_PARAM_CUSTOM = "miui.focus.param.custom"
        private const val EXTRA_FOCUS_PICS = "miui.focus.pics"
        private const val EXTRA_FOCUS_RV = "miui.focus.rv"
        private const val EXTRA_FOCUS_RV_ISLAND_EXPAND = "miui.focus.rv.island.expand"
        private val FOCUS_ICON_LOCK = Any()

        @Volatile
        private var lastBaseSignature: String? = null

        @Volatile
        private var cachedFocusIcon: android.graphics.drawable.Icon? = null

        @Volatile
        private var cachedFocusBitmap: Bitmap? = null
    }
}
