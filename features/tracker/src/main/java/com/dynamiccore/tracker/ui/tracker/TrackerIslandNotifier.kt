package com.dynamiccore.tracker.ui.tracker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.IslandModuleSwitchReceiver
import com.dynamiccore.tracker.R
import com.dynamiccore.tracker.data.tracker.TrackerItem
import com.dynamiccore.tracker.data.tracker.TrackerState
import org.json.JSONObject

class TrackerIslandNotifier(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(NotificationManager::class.java)
            ?: error("NotificationManager non disponibile")

    fun publishTracker(state: TrackerState, forceSelect: Boolean = false) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "tracker")) {
            cancelIsland()
            return
        }
        ensureChannel()

        val pillItems = state.pillItems()
        val first = pillItems.firstOrNull() ?: state.activeItem
        val second = pillItems.getOrNull(1)

        val coordState = HyperIslandCoordinator.shared.state.value
        val selectedNow = coordState.selectedModuleId
        val shouldDefer = !forceSelect && selectedNow != "tracker"
        val canSwitch = HyperIslandNotificationRouter.shared.hasOtherAvailableModule("tracker")

        val signature = buildString {
            append(first.id).append(':').append(first.label).append(':').append(first.count)
                .append(':').append(first.target).append(':').append(first.step)
                .append(':').append(first.iconKey).append(':').append(first.accentColorHex).append('|')
            if (second != null) {
                append(second.id).append(':').append(second.label).append(':').append(second.count)
                    .append(':').append(second.target).append(':').append(second.step)
                    .append(':').append(second.iconKey).append(':').append(second.accentColorHex)
            }
            append('|').append(canSwitch).append('|').append(shouldDefer)
        }
        if (!forceSelect && signature == lastBaseSignature) return
        lastBaseSignature = signature

        val primaryColor = runCatching { Color.parseColor(first.accentColorHex) }
            .getOrDefault(0xFF38BDF8.toInt())
        val secondaryColor = if (second != null) {
            runCatching { Color.parseColor(second.accentColorHex) }
                .getOrDefault(deriveSecondaryColor(primaryColor))
        } else {
            deriveSecondaryColor(primaryColor)
        }
        val primaryTextColor = derivePastelText(primaryColor, 0.35f, 0.94f)
        val secondaryTextColor = ColorUtils.setAlphaComponent(
            derivePastelText(primaryColor, 0.60f, 0.84f),
            0xE6
        )

        val summaryTitle = if (second != null) {
            "${first.label} ${first.compactValueText} · ${second.label} ${second.compactValueText}"
        } else {
            "${first.label} · ${first.expandedValueText}"
        }
        val content = IslandContent.Custom(
            moduleId = "tracker",
            title = summaryTitle,
            subtitle = if (first.isGoalReached) "Obiettivo raggiunto" else "Passo +${first.step}",
            details = pillItems.map { "${it.label}: ${it.compactValueText}" }
        )

        val notification = buildNotification(
            first = first,
            second = second,
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            primaryTextColor = primaryTextColor,
            secondaryTextColor = secondaryTextColor,
            canSwitch = canSwitch
        )

        HyperIslandCoordinator.shared.updateBase(
            content,
            markAvailable = forceSelect || selectedNow == "tracker" || "tracker" in coordState.modules
        )
        HyperIslandNotificationRouter.shared.submitBase(
            moduleId = "tracker",
            notification = notification,
            deferUntilSelected = shouldDefer
        )
    }

    fun cancelIsland() {
        lastBaseSignature = null
        HyperIslandNotificationRouter.shared.removeBase("tracker")
    }

    private fun buildNotification(
        first: TrackerItem,
        second: TrackerItem?,
        primaryColor: Int,
        secondaryColor: Int,
        primaryTextColor: Int,
        secondaryTextColor: Int,
        canSwitch: Boolean
    ): Notification {
        val iconBitmap1 = TrackerIconRenderer.getIconBitmap(first.iconKey, primaryTextColor)
        val picKey1 = "miui.focus.pic_tracker_1_${first.iconKey}_${Integer.toHexString(primaryColor)}"
        val compactIcon1 = iconCache.get(picKey1) ?: Icon.createWithBitmap(iconBitmap1).also {
            iconCache.put(picKey1, it)
        }

        val secondTextColor = derivePastelText(secondaryColor, 0.35f, 0.94f)
        val secondSubColor = ColorUtils.setAlphaComponent(
            derivePastelText(secondaryColor, 0.60f, 0.84f),
            0xE6
        )
        val iconBitmap2 = second?.let { TrackerIconRenderer.getIconBitmap(it.iconKey, secondTextColor) }
        val picKey2 = second?.let { "miui.focus.pic_tracker_2_${it.iconKey}_${Integer.toHexString(secondaryColor)}" }
        val compactIcon2 = if (picKey2 != null && iconBitmap2 != null) {
            iconCache.get(picKey2) ?: Icon.createWithBitmap(iconBitmap2).also {
                iconCache.put(picKey2, it)
            }
        } else {
            null
        }

        val goalBadgeText = when {
            first.isGoalReached && second?.isGoalReached == true -> "Obiettivi ✓"
            first.isGoalReached -> "${first.label} ✓"
            second?.isGoalReached == true -> "${second.label} ✓"
            else -> "Obiettivo ✓"
        }

        val expandedRv = runCatching {
            RemoteViews(appContext.packageName, R.layout.island_tracker_expanded).apply {
                setImageViewBitmap(
                    R.id.iv_tracker_bg,
                    getOrCreateDualTrackerGlowBitmap(primaryColor, secondaryColor, hasSecond = second != null)
                )
                setTextViewText(
                    R.id.tv_tracker_title,
                    if (second != null) "Tracker" else "Tracker · ${first.label}"
                )
                setTextColor(R.id.tv_tracker_title, primaryTextColor)
                val anyGoalReached = first.isGoalReached || second?.isGoalReached == true
                setViewVisibility(R.id.tv_tracker_goal_badge, if (anyGoalReached) View.VISIBLE else View.GONE)
                if (anyGoalReached) {
                    setTextViewText(R.id.tv_tracker_goal_badge, goalBadgeText)
                }

                // Left Half: Counter 1
                setImageViewBitmap(R.id.iv_tracker_icon, iconBitmap1)
                setTextViewText(R.id.tv_tracker_label_1, first.label)
                setTextColor(R.id.tv_tracker_label_1, secondaryTextColor)
                setTextViewText(R.id.tv_tracker_count, first.compactValueText)
                setTextColor(R.id.tv_tracker_count, primaryTextColor)
                if (first.hasTarget) {
                    val target = (first.target ?: 1).coerceAtLeast(1)
                    setViewVisibility(R.id.pb_tracker_progress, View.VISIBLE)
                    setProgressBar(R.id.pb_tracker_progress, target, first.count.coerceAtMost(target), false)
                    setColorStateList(R.id.pb_tracker_progress, "setProgressTintList", ColorStateList.valueOf(primaryColor))
                } else {
                    setViewVisibility(R.id.pb_tracker_progress, View.GONE)
                }
                setTextViewText(R.id.btn_tracker_dec, "-${first.step}")
                setTextColor(R.id.btn_tracker_dec, secondaryTextColor)
                setTextViewText(R.id.btn_tracker_inc, "+${first.step}")
                setTextColor(R.id.btn_tracker_inc, primaryTextColor)
                setTextColor(R.id.btn_tracker_reset, secondaryTextColor)

                setViewVisibility(R.id.btn_switch_tracker_mode, if (canSwitch) View.VISIBLE else View.GONE)
                setOnClickPendingIntent(
                    R.id.btn_switch_tracker_mode,
                    IslandModuleSwitchReceiver.nextPendingIntent(appContext, "tracker")
                )
                setOnClickPendingIntent(
                    R.id.btn_tracker_dec,
                    actionPendingIntent(TrackerActionReceiver.ACTION_DECREMENT, REQUEST_DEC_1, first.id)
                )
                setOnClickPendingIntent(
                    R.id.btn_tracker_inc,
                    actionPendingIntent(TrackerActionReceiver.ACTION_INCREMENT, REQUEST_INC_1, first.id)
                )
                setOnClickPendingIntent(
                    R.id.btn_tracker_reset,
                    actionPendingIntent(TrackerActionReceiver.ACTION_RESET, REQUEST_RESET_1, first.id)
                )

                // Right Half: Counter 2 (50/50 split when present)
                if (second != null && iconBitmap2 != null) {
                    setViewVisibility(R.id.v_tracker_divider, View.VISIBLE)
                    setViewVisibility(R.id.ll_tracker_row_2, View.VISIBLE)
                    setViewVisibility(R.id.ll_tracker_actions_2, View.VISIBLE)
                    setImageViewBitmap(R.id.iv_tracker_icon_2, iconBitmap2)
                    setTextViewText(R.id.tv_tracker_label_2, second.label)
                    setTextColor(R.id.tv_tracker_label_2, secondSubColor)
                    setTextViewText(R.id.tv_tracker_count_2, second.compactValueText)
                    setTextColor(R.id.tv_tracker_count_2, secondTextColor)
                    if (second.hasTarget) {
                        val target2 = (second.target ?: 1).coerceAtLeast(1)
                        setViewVisibility(R.id.pb_tracker_progress_2, View.VISIBLE)
                        setProgressBar(R.id.pb_tracker_progress_2, target2, second.count.coerceAtMost(target2), false)
                        setColorStateList(R.id.pb_tracker_progress_2, "setProgressTintList", ColorStateList.valueOf(secondaryColor))
                    } else {
                        setViewVisibility(R.id.pb_tracker_progress_2, View.GONE)
                    }
                    setTextViewText(R.id.btn_tracker_dec_2, "-${second.step}")
                    setTextColor(R.id.btn_tracker_dec_2, secondSubColor)
                    setTextViewText(R.id.btn_tracker_inc_2, "+${second.step}")
                    setTextColor(R.id.btn_tracker_inc_2, secondTextColor)
                    setTextColor(R.id.btn_tracker_reset_2, secondSubColor)

                    setOnClickPendingIntent(
                        R.id.btn_tracker_dec_2,
                        actionPendingIntent(TrackerActionReceiver.ACTION_DECREMENT, REQUEST_DEC_2, second.id)
                    )
                    setOnClickPendingIntent(
                        R.id.btn_tracker_inc_2,
                        actionPendingIntent(TrackerActionReceiver.ACTION_INCREMENT, REQUEST_INC_2, second.id)
                    )
                    setOnClickPendingIntent(
                        R.id.btn_tracker_reset_2,
                        actionPendingIntent(TrackerActionReceiver.ACTION_RESET, REQUEST_RESET_2, second.id)
                    )
                } else {
                    setViewVisibility(R.id.v_tracker_divider, View.GONE)
                    setViewVisibility(R.id.ll_tracker_row_2, View.GONE)
                    setViewVisibility(R.id.ll_tracker_actions_2, View.GONE)
                }
            }
        }.getOrNull()

        val leftText = first.compactValueText
        val rightText = second?.compactValueText ?: ""
        val (focusJson, customFocusJson) = buildFocusJsonPair(
            leftText = leftText,
            rightText = rightText,
            accentHex = first.accentColorHex,
            picKey1 = picKey1,
            picKey2 = picKey2,
            highlightLeft = first.isGoalReached,
            highlightRight = second?.isGoalReached == true
        )

        val focusPics = Bundle().apply {
            putParcelable(picKey1, compactIcon1)
            if (picKey2 != null && compactIcon2 != null) {
                putParcelable(picKey2, compactIcon2)
            }
        }
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP }
            ?: Intent()
        val pi = PendingIntent.getActivity(
            appContext,
            7940,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(compactIcon1)
            .setLargeIcon(iconBitmap1)
            .setContentTitle("${first.label} · ${first.expandedValueText}")
            .setContentText(second?.let { "${it.label} · ${it.expandedValueText}" } ?: "Passo +${first.step}")
            .setColor(primaryColor)
            .setColorized(false)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi)

        if (expandedRv != null) {
            val extras = Bundle().apply {
                putString("miui.focus.param", focusJson)
                putString("miui.focus.param.custom", customFocusJson)
                putBundle("miui.focus.pics", focusPics)
                putParcelable("miui.focus.rv", expandedRv)
                putParcelable("miui.focus.rv.island.expand", expandedRv)
            }
            builder.addExtras(extras)
        }

        return builder.build()
    }

    private fun buildFocusJsonPair(
        leftText: String,
        rightText: String,
        accentHex: String,
        picKey1: String,
        picKey2: String?,
        highlightLeft: Boolean,
        highlightRight: Boolean
    ): Pair<String, String> {
        val bigIslandArea = JSONObject().apply {
            put(
                "imageTextInfoLeft",
                JSONObject().apply {
                    put("type", 1)
                    put("picInfo", JSONObject().put("type", 1).put("pic", picKey1))
                    put(
                        "textInfo",
                        JSONObject()
                            .put("title", leftText)
                            .put("narrowFont", true)
                            .put("showHighlightColor", highlightLeft)
                    )
                }
            )
            if (picKey2 != null && rightText.isNotBlank()) {
                put(
                    "imageTextInfoRight",
                    JSONObject().apply {
                        put("type", 2)
                        put("picInfo", JSONObject().put("type", 1).put("pic", picKey2))
                        put(
                            "textInfo",
                            JSONObject()
                                .put("title", rightText)
                                .put("narrowFont", true)
                                .put("showHighlightColor", highlightRight)
                        )
                    }
                )
            }
        }
        val smallIslandArea = JSONObject().apply {
            put("picInfo", JSONObject().put("type", 1).put("pic", picKey1))
            put(
                "combinePicInfo",
                JSONObject().put("picInfo", JSONObject().put("type", 1).put("pic", picKey2 ?: picKey1))
            )
        }
        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("dismissible", false)
            put("highlightColor", accentHex)
            put("bigIslandArea", bigIslandArea)
            put("smallIslandArea", smallIslandArea)
        }
        val tickerText = if (rightText.isNotBlank()) "$leftText • $rightText" else leftText
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", "dynamiccore_tracker")
            put("updatable", true)
            put("reopen", "reopen")
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("aodTitle", tickerText)
            put("aodPic", picKey1)
            put("ticker", tickerText)
            put("tickerPic", picKey1)
            put("param_island", paramIsland)
        }
        val focusParam = JSONObject().put("param_v2", paramV2).toString()
        val customFocusParam = JSONObject().apply {
            put("ticker", tickerText)
            put("tickerPic", picKey1)
            put("aodTitle", tickerText)
            put("aodPic", picKey1)
            put("updatable", true)
            put("reopen", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", paramIsland)
        }.toString()
        return focusParam to customFocusParam
    }

    private fun getOrCreateDualTrackerGlowBitmap(
        leftColor: Int,
        rightColor: Int,
        hasSecond: Boolean
    ): Bitmap {
        val key = "${leftColor}_${rightColor}_$hasSecond"
        bgCache.get(key)?.let { if (!it.isRecycled) return it }

        val w = BG_WIDTH
        val h = BG_HEIGHT
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val cornerRadius = 27f
        val clipPath = Path().apply {
            addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.16f,
                h * 0.72f,
                w * 0.44f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(leftColor, 98),
                    ColorUtils.setAlphaComponent(leftColor, 38),
                    ColorUtils.setAlphaComponent(leftColor, 0x00)
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, leftPaint)

        val rightAccent = if (hasSecond) rightColor else leftColor
        val rightAlpha = if (hasSecond) 98 else 72
        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.84f,
                h * 0.72f,
                w * 0.44f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(rightAccent, rightAlpha),
                    ColorUtils.setAlphaComponent(rightAccent, 0x20),
                    ColorUtils.setAlphaComponent(rightAccent, 0x00)
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, rightPaint)

        // Subtle top glass specular sheen matching LiquidGlassIslandBitmapRenderer
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.50f,
                0f,
                w * 0.72f,
                intArrayOf(Color.argb(22, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h * 0.42f, sheenPaint)
        canvas.restore()

        bgCache.put(key, bmp)
        return bmp
    }

    private fun actionPendingIntent(action: String, requestCode: Int, itemId: String): PendingIntent {
        val intent = Intent(appContext, TrackerActionReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("dynamiccore://tracker/$requestCode/$itemId")
            setPackage(appContext.packageName)
            putExtra(TrackerActionReceiver.EXTRA_ITEM_ID, itemId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun deriveSecondaryColor(primaryColor: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(primaryColor, hsl)
        hsl[0] = (hsl[0] + 24f) % 360f
        hsl[2] = (hsl[2] * 0.85f).coerceIn(0.25f, 0.72f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun derivePastelText(baseColor: Int, sat: Float, light: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(baseColor, hsl)
        hsl[1] = sat
        hsl[2] = light
        return ColorUtils.HSLToColor(hsl)
    }

    private fun ensureChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "DynamicCore · Tracker",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            }
        )
    }

    companion object {
        private const val CHANNEL_ID = "dynamiccore_tracker_island"
        private const val BG_WIDTH = 320
        private const val BG_HEIGHT = 128
        private val bgCache = LruCache<String, Bitmap>(16)
        private val iconCache = LruCache<String, Icon>(16)

        @Volatile
        private var lastBaseSignature: String? = null
        private const val REQUEST_DEC_1 = 7101
        private const val REQUEST_INC_1 = 7102
        private const val REQUEST_RESET_1 = 7103
        private const val REQUEST_DEC_2 = 7104
        private const val REQUEST_INC_2 = 7105
        private const val REQUEST_RESET_2 = 7106
    }
}
