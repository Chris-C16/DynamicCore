package com.dynamiccore.weather.ui.weather

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
import android.os.Bundle
import android.util.LruCache
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.IslandModuleSwitchReceiver
import com.dynamiccore.weather.R
import com.dynamiccore.weather.data.weather.WeatherCodeMapper
import com.dynamiccore.weather.data.weather.WeatherLocationProvider
import com.dynamiccore.weather.data.weather.WeatherState
import org.json.JSONObject
import kotlin.math.roundToInt

class WeatherIslandNotifier(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(NotificationManager::class.java)
            ?: error("NotificationManager non disponibile")

    fun publishWeather(state: WeatherState) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "weather")) {
            cancelIsland()
            return
        }
        ensureChannel()
        val isNight = WeatherCodeMapper.isNightNow()
        val colors = WeatherThemePalette.forWeatherCode(state.weatherCode, isNight)
        val tempStr = "${state.temp.roundToInt()}°"
        val condLabel = WeatherCodeMapper.label(state.weatherCode, isNight)
        val rainAlertEnabled = WeatherLocationProvider.isRainAlertEnabled(appContext)
        val nowcastLine = when {
            !rainAlertEnabled -> "Avviso pioggia disattivato"
            state.isRainImminent -> "Pioggia prevista tra ${state.imminentRainInMinutes ?: 30} min"
            else -> "Nessuna pioggia nei prossimi 60 min"
        }

        val content = IslandContent.Custom(
            moduleId = "weather",
            title = "$tempStr · $condLabel",
            subtitle = state.locationLabel,
            details = listOf(nowcastLine)
        )

        val notification = buildIslandNotification(state, colors, tempStr, condLabel, nowcastLine, isNight)
        val coordState = HyperIslandCoordinator.shared.state.value
        val selectedNow = coordState.selectedModuleId
        val isMusicPlaying = (coordState.moduleContent["lyrics"] as? IslandContent.Music)?.isPlaying == true
        val hasHigherPriorityLive = isMusicPlaying || coordState.moduleContent.containsKey("football")
        val shouldPreemptForRain = rainAlertEnabled && state.isRainImminent &&
            (!hasHigherPriorityLive || selectedNow == "weather")

        HyperIslandCoordinator.shared.updateBase(
            content,
            markAvailable = shouldPreemptForRain || selectedNow == "weather" || "weather" in coordState.modules
        )
        HyperIslandNotificationRouter.shared.submitBase(
            moduleId = "weather",
            notification = notification,
            deferUntilSelected = !shouldPreemptForRain && selectedNow != "weather"
        )

        if (shouldPreemptForRain) {
            val alertKey = "weather_rain_${state.lastUpdated / 600_000L}"
            HyperIslandNotificationRouter.shared.submitAlert(
                eventKey = alertKey,
                content = IslandContent.Alert(
                    moduleId = "weather",
                    title = "Pioggia imminente",
                    subtitle = "${state.locationLabel} · tra ${state.imminentRainInMinutes ?: 30} min",
                    details = listOf("$tempStr $condLabel")
                ),
                notification = notification,
                priority = HyperIslandCoordinator.ALERT_PRIORITY_INFO,
                durationMs = RAIN_ALERT_DURATION_MS
            )
        }
    }

    fun cancelIsland() {
        HyperIslandNotificationRouter.shared.removeBase("weather")
    }

    private fun buildIslandNotification(
        state: WeatherState,
        colors: WeatherGlassColors,
        tempStr: String,
        condLabel: String,
        nowcastLine: String,
        isNight: Boolean
    ): Notification {
        val symbol = WeatherCodeMapper.symbol(state.weatherCode, isNight)
        val frames = WeatherFrameAnimator.getFrames(
            weatherCode = state.weatherCode,
            isNight = isNight,
            accentColor = colors.primaryColor
        )
        val rv = RemoteViews(appContext.packageName, R.layout.island_weather_expanded).apply {
            setImageViewBitmap(
                R.id.iv_weather_bg,
                com.dynamiccore.core.ui.glass.LiquidGlassIslandBitmapRenderer.getOrCreateMeshGlowBitmap(
                    colors.primaryColor,
                    colors.secondaryColor
                )
            )
            setTextViewText(R.id.tv_weather_title, "$tempStr · $condLabel")
            setTextColor(R.id.tv_weather_title, colors.primaryTextColor)
            setTextViewText(R.id.tv_weather_subtitle, state.locationLabel)
            setTextColor(R.id.tv_weather_subtitle, colors.secondaryTextColor)
            setTextViewText(R.id.tv_weather_nowcast, nowcastLine)
            setTextColor(R.id.tv_weather_nowcast, colors.secondaryTextColor)
            setImageViewBitmap(R.id.iv_weather_f0, frames[0])
            setImageViewBitmap(R.id.iv_weather_f1, frames[1])
            setImageViewBitmap(R.id.iv_weather_f2, frames[2])
            setImageViewBitmap(R.id.iv_weather_f3, frames[3])
            setOnClickPendingIntent(
                R.id.btn_switch_weather_mode,
                IslandModuleSwitchReceiver.nextPendingIntent(appContext, "weather")
            )
        }

        val compactBitmap = WeatherFrameAnimator.getCompactIcon(
            weatherCode = state.weatherCode,
            isNight = isNight,
            accentColor = colors.primaryColor
        )
        val shortCond = WeatherCodeMapper.shortLabel(state.weatherCode, isNight)

        val leftText = tempStr
        val rightText = if (state.isRainImminent) {
            "Pioggia ${state.imminentRainInMinutes ?: 30}m"
        } else {
            shortCond
        }
        val category = WeatherCodeMapper.classify(state.weatherCode)
        val isThunder = WeatherCodeMapper.isThunderstorm(state.weatherCode)
        val picKey = "miui.focus.pic_weather_${category.name}_${if (isNight) "night" else "day"}_${if (isThunder) "bolt" else "std"}"

        val (focusJson, customFocusJson) = buildFocusJsonPair(
            leftText = leftText,
            rightText = rightText,
            accentHex = colors.accentHex,
            picKey = picKey
        )

        val compactFrameIcon = Icon.createWithBitmap(compactBitmap)
        val focusPics = Bundle().apply {
            putParcelable(picKey, compactFrameIcon)
        }
        val extras = Bundle().apply {
            putString("miui.focus.param", focusJson)
            putString("miui.focus.param.custom", customFocusJson)
            putBundle("miui.focus.pics", focusPics)
            putParcelable("miui.focus.rv", rv)
            putParcelable("miui.focus.rv.island.expand", rv)
        }

        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP }
            ?: Intent()
        val pi = PendingIntent.getActivity(
            appContext,
            7920,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(compactFrameIcon)
            .setLargeIcon(compactBitmap)
            .setContentTitle("$tempStr · $condLabel")
            .setContentText("${state.locationLabel} • $nowcastLine")
            .setColor(colors.primaryColor)
            .setColorized(false)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi)
            .addExtras(extras)
            .build()
    }

    private fun buildFocusJsonPair(
        leftText: String,
        rightText: String,
        accentHex: String,
        picKey: String
    ): Pair<String, String> {
        val bigIslandArea = JSONObject().apply {
            put(
                "imageTextInfoLeft",
                JSONObject().apply {
                    put("type", 1)
                    put(
                        "picInfo",
                        JSONObject().apply {
                            put("type", 1)
                            put("pic", picKey)
                        }
                    )
                    put(
                        "textInfo",
                        JSONObject().apply {
                            put("title", leftText)
                            put("narrowFont", true)
                            put("showHighlightColor", false)
                        }
                    )
                }
            )
            put(
                "imageTextInfoRight",
                JSONObject().apply {
                    put("type", 2)
                    put(
                        "textInfo",
                        JSONObject().apply {
                            put("title", rightText)
                            put("narrowFont", true)
                            put("showHighlightColor", false)
                        }
                    )
                }
            )
        }
        val smallIslandArea = JSONObject().apply {
            put(
                "picInfo",
                JSONObject().apply {
                    put("type", 1)
                    put("pic", picKey)
                }
            )
            put(
                "combinePicInfo",
                JSONObject().apply {
                    put(
                        "picInfo",
                        JSONObject().apply {
                            put("type", 1)
                            put("pic", picKey)
                        }
                    )
                }
            )
        }
        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("highlightColor", accentHex)
            put("bigIslandArea", bigIslandArea)
            put("smallIslandArea", smallIslandArea)
        }
        val tickerText = "$leftText • $rightText"
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", "dynamiccore_weather")
            put("updatable", true)
            put("reopen", true)
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("isShowNotification", true)
            put("aodTitle", tickerText)
            put("aodPic", picKey)
            put("ticker", tickerText)
            put("tickerPic", picKey)
            put("param_island", paramIsland)
        }
        val focusParam = JSONObject().apply {
            put("param_v2", paramV2)
        }.toString()
        val customFocusParam = JSONObject().apply {
            put("ticker", tickerText)
            put("tickerPic", picKey)
            put("aodTitle", tickerText)
            put("aodPic", picKey)
            put("updatable", true)
            put("reopen", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", paramIsland)
        }.toString()
        return focusParam to customFocusParam
    }

    private fun getOrCreateRoundedMeshBg(colors: WeatherGlassColors): Bitmap {
        val key = "${colors.primaryColor}_${colors.secondaryColor}"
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

        // Glow 1 (Primario): basso a destra, alpha max 0x66 -> 0x00
        val glow1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.82f,
                h * 0.85f,
                w * 0.65f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(colors.primaryColor, 0x66),
                    ColorUtils.setAlphaComponent(colors.primaryColor, 0x2E),
                    ColorUtils.setAlphaComponent(colors.primaryColor, 0x00)
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, glow1)

        // Glow 2 (Secondario): basso a sinistra, alpha max 0x4D -> 0x00
        val glow2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.16f,
                h * 0.82f,
                w * 0.62f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(colors.secondaryColor, 0x4D),
                    ColorUtils.setAlphaComponent(colors.secondaryColor, 0x20),
                    ColorUtils.setAlphaComponent(colors.secondaryColor, 0x00)
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, glow2)
        canvas.restore()

        bgCache.put(key, bmp)
        return bmp
    }

    private fun ensureChannel() {
        val existing = notificationManager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "DynamicCore · Meteo",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            }
        )
    }

    companion object {
        private const val CHANNEL_ID = "dynamiccore_weather_island"
        private const val PIC_WEATHER_ICON = "miui.focus.pic_weather"
        private const val BG_WIDTH = 320
        private const val BG_HEIGHT = 120
        private const val RAIN_ALERT_DURATION_MS = 10_000L
        private val bgCache = LruCache<String, Bitmap>(12)
    }
}
