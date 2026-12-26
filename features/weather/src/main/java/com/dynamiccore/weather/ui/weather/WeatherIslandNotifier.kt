package com.dynamiccore.weather.ui.weather

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.Keep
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

@Keep
class WeatherIslandNotifier(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(NotificationManager::class.java)
            ?: error("NotificationManager non disponibile")

    @Keep
    fun publishWeather(state: WeatherState) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "weather")) {
            cancelIsland()
            return
        }
        ensureChannel()
        val isNight = !state.isDay
        val colors = WeatherThemePalette.forWeatherCode(state.weatherCode, isNight)
        val tempStr = "${state.temp.roundToInt()}°"
        val condLabel = WeatherCodeMapper.label(state.weatherCode, isNight)
        val rainAlertEnabled = WeatherLocationProvider.isRainAlertEnabled(appContext)
        val nowcastLine = when {
            !rainAlertEnabled -> "Avviso pioggia disattivato"
            state.isRainImminent -> "Pioggia prevista tra ${state.imminentRainInMinutes ?: 30} min"
            else -> "Nessuna pioggia nei prossimi 60 min"
        }

        val coordState = HyperIslandCoordinator.shared.state.value
        val selectedNow = coordState.selectedModuleId
        val isMusicPlaying = (coordState.moduleContent["lyrics"] as? IslandContent.Music)?.isPlaying == true
        val hasHigherPriorityLive = isMusicPlaying || coordState.moduleContent.containsKey("football")
        val shouldPreemptForRain = rainAlertEnabled && state.isRainImminent &&
            (!hasHigherPriorityLive || selectedNow == "weather")
        val canSwitch = HyperIslandNotificationRouter.shared.hasOtherAvailableModule("weather")
        val deferUntilSelected = !shouldPreemptForRain && selectedNow != "weather"

        val signature = buildString {
            append(state.tempC).append('|')
            append(state.wmoCode).append('|')
            append(state.isDay).append('|')
            append(state.locationShort).append('|')
            append(state.minTempC).append('/').append(state.maxTempC).append('|')
            append(state.conditionLabel).append('|')
            append(state.rainSummary).append('|')
            append(state.isRainImminent).append(':').append(state.imminentRainInMinutes).append('|')
            append(rainAlertEnabled).append('|')
            append(canSwitch).append('|')
            append(deferUntilSelected).append('|')
            state.hourlySlots.take(4).forEach {
                append(it.hourLabel).append(':').append(it.tempC).append(':').append(it.wmoCode).append(':').append(it.isDay).append(',')
            }
        }
        if (signature == lastBaseSignature && !shouldPreemptForRain) {
            return
        }
        lastBaseSignature = signature

        val content = IslandContent.Custom(
            moduleId = "weather",
            title = "$tempStr · $condLabel",
            subtitle = state.locationLabel,
            details = listOf(nowcastLine)
        )

        val notification = buildIslandNotification(
            state = state,
            colors = colors,
            tempStr = tempStr,
            condLabel = condLabel,
            nowcastLine = nowcastLine,
            isNight = isNight,
            rainAlertEnabled = rainAlertEnabled,
            canSwitch = canSwitch
        )

        HyperIslandCoordinator.shared.updateBase(
            content,
            markAvailable = shouldPreemptForRain || selectedNow == "weather" || "weather" in coordState.modules
        )
        HyperIslandNotificationRouter.shared.submitBase(
            moduleId = "weather",
            notification = notification,
            deferUntilSelected = deferUntilSelected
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
        lastBaseSignature = null
        HyperIslandNotificationRouter.shared.removeBase("weather")
    }

    private fun buildIslandNotification(
        state: WeatherState,
        colors: WeatherGlassColors,
        tempStr: String,
        condLabel: String,
        nowcastLine: String,
        isNight: Boolean,
        rainAlertEnabled: Boolean,
        canSwitch: Boolean
    ): Notification {
        val nowMs = System.currentTimeMillis()
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP }
            ?: Intent()
        val pi = PendingIntent.getActivity(
            appContext,
            7920,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val shortLoc = state.locationShort
            .let { if (it.contains("·")) it.split("·").first().trim() else it.trim() }

        val rv = runCatching {
            RemoteViews(appContext.packageName, R.layout.island_weather_expanded).apply {
                setOnClickPendingIntent(R.id.weather_island_root, pi)
                setImageViewBitmap(
                    R.id.weather_mesh_bg,
                    WeatherGlassRenderer.renderMeshBackground(
                        weatherCode = state.wmoCode,
                        isNight = !state.isDay,
                        width = BG_WIDTH,
                        height = BG_HEIGHT
                    )
                )
                applyWeatherAmbientAnimation(this, state.wmoCode, state.isDay)
                setViewVisibility(R.id.weather_btn_switch_module, if (canSwitch) View.VISIBLE else View.GONE)
                setImageViewResource(
                    R.id.weather_switch_icon,
                    com.dynamiccore.core.R.drawable.ic_island_switch_arrows
                )
                setOnClickPendingIntent(
                    R.id.weather_btn_switch_module,
                    IslandModuleSwitchReceiver.nextPendingIntent(appContext, "weather")
                )
                setImageViewResource(
                    R.id.weather_header_icon,
                    WeatherIcons.drawableFor(state.wmoCode, state.isDay)
                )
                val headerTitle = if (shortLoc.isBlank()) "Meteo" else "Meteo · $shortLoc"
                setTextViewText(R.id.weather_header_title, headerTitle)
                if (state.minTempC != null && state.maxTempC != null) {
                    setTextViewText(R.id.weather_minmax_badge, "Min ${state.minTempC}° · Max ${state.maxTempC}°")
                    setViewVisibility(R.id.weather_minmax_badge, View.VISIBLE)
                } else {
                    setViewVisibility(R.id.weather_minmax_badge, View.GONE)
                }
                setTextViewText(R.id.weather_hero_temp, "${state.tempC}°")
                setTextViewText(R.id.weather_hero_condition, state.conditionLabel)
                setTextViewText(R.id.weather_hero_subtitle, state.rainSummary.ifBlank { nowcastLine })
                setTextColor(
                    R.id.weather_hero_subtitle,
                    if (state.isRainImminent && rainAlertEnabled) 0xFF7DD3FC.toInt() else 0xB8FFFFFF.toInt()
                )
                setImageViewResource(
                    R.id.weather_hero_icon,
                    WeatherIcons.drawableFor(state.wmoCode, state.isDay)
                )

                val chipIds = intArrayOf(
                    R.id.weather_hour_chip_0,
                    R.id.weather_hour_chip_1,
                    R.id.weather_hour_chip_2,
                    R.id.weather_hour_chip_3
                )
                val timeIds = intArrayOf(
                    R.id.weather_hour_time_0,
                    R.id.weather_hour_time_1,
                    R.id.weather_hour_time_2,
                    R.id.weather_hour_time_3
                )
                val iconIds = intArrayOf(
                    R.id.weather_hour_icon_0,
                    R.id.weather_hour_icon_1,
                    R.id.weather_hour_icon_2,
                    R.id.weather_hour_icon_3
                )
                val tempIds = intArrayOf(
                    R.id.weather_hour_temp_0,
                    R.id.weather_hour_temp_1,
                    R.id.weather_hour_temp_2,
                    R.id.weather_hour_temp_3
                )
                if (state.hourlySlots.isEmpty()) {
                    setViewVisibility(R.id.weather_hourly_container, View.GONE)
                } else {
                    setViewVisibility(R.id.weather_hourly_container, View.VISIBLE)
                    for (i in 0..3) {
                        if (i < state.hourlySlots.size) {
                            val slot = state.hourlySlots[i]
                            setViewVisibility(chipIds[i], View.VISIBLE)
                            setTextViewText(timeIds[i], slot.hourLabel)
                            setTextViewText(tempIds[i], "${slot.tempC}°")
                            setImageViewResource(
                                iconIds[i],
                                WeatherIcons.drawableFor(slot.wmoCode, slot.isDay)
                            )
                        } else {
                            setViewVisibility(chipIds[i], View.GONE)
                        }
                    }
                }
            }
        }.getOrNull()

        val compactBitmap = WeatherFrameAnimator.getCompactIcon(
            weatherCode = state.weatherCode,
            isNight = isNight,
            accentColor = colors.primaryColor
        )
        val shortCond = WeatherCodeMapper.shortLabel(state.weatherCode, isNight)

        val leftText = tempStr
        val showRainBadge = state.isRainImminent && rainAlertEnabled
        val rightText = if (showRainBadge) {
            "Pioggia ${state.imminentRainInMinutes ?: 30}m"
        } else {
            shortCond
        }
        val category = WeatherCodeMapper.classify(state.weatherCode)
        val isThunder = WeatherCodeMapper.isThunderstorm(state.weatherCode)
        val picKey = "miui.focus.pic_weather_${category.name}_${if (isNight) "night" else "day"}_${if (isThunder) "bolt" else "std"}"

        val tickerText = "$leftText • $rightText"
        val aodTitle = if (shortLoc.isNotBlank()) "$tempStr · $condLabel · $shortLoc" else "$tempStr · $condLabel"
        val (focusJson, customFocusJson) = buildFocusJsonPair(
            leftText = leftText,
            rightText = rightText,
            tickerText = tickerText,
            aodTitle = aodTitle,
            accentHex = colors.accentHex,
            picKey = picKey,
            highlightRight = showRainBadge
        )

        val compactFrameIcon = iconCache.get(picKey) ?: Icon.createWithBitmap(compactBitmap).also {
            iconCache.put(picKey, it)
        }
        val focusPics = Bundle().apply {
            putParcelable(picKey, compactFrameIcon)
        }
        val builder = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(compactFrameIcon)
            .setLargeIcon(compactBitmap)
            .setContentTitle("$tempStr · $condLabel")
            .setContentText("${state.locationLabel} • $nowcastLine")
            .setColor(colors.primaryColor)
            .setColorized(false)
            .setWhen(nowMs)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi)

        if (rv != null) {
            val extras = Bundle().apply {
                putString("miui.focus.param", focusJson)
                putString("miui.focus.param.custom", customFocusJson)
                putBoolean("miui.focus.enableFloat", false)
                putBundle("miui.focus.pics", focusPics)
                putParcelable("miui.focus.rv", rv)
                putParcelable("miui.focus.rv.island.expand", rv)
                putString("miui.focus.ticker", tickerText)
            }
            builder.addExtras(extras)
        }

        return builder.build()
    }

    private fun buildFocusJsonPair(
        leftText: String,
        rightText: String,
        tickerText: String,
        aodTitle: String,
        accentHex: String,
        picKey: String,
        highlightRight: Boolean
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
                            put("showHighlightColor", highlightRight)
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
            put("dismissible", false)
            put("highlightColor", accentHex)
            put("bigIslandArea", bigIslandArea)
            put("smallIslandArea", smallIslandArea)
        }
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", "dynamiccore_weather")
            put("updatable", true)
            put("reopen", "reopen")
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("aodTitle", aodTitle)
            put("aodPic", picKey)
            put("ticker", tickerText)
            put("tickerPic", picKey)
            put("param_island", paramIsland)
        }
        val focusParam = JSONObject().apply {
            put("param_v2", paramV2)
        }.toString()
        val customFocusParam = JSONObject().apply {
            put("business", "dynamiccore_weather")
            put("ticker", tickerText)
            put("tickerPic", picKey)
            put("aodTitle", aodTitle)
            put("aodPic", picKey)
            put("updatable", true)
            put("reopen", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", paramIsland)
        }.toString()
        return focusParam to customFocusParam
    }

    private fun applyWeatherAmbientAnimation(rv: RemoteViews, wmoCode: Int, isDay: Boolean) {
        val allAnimIds = intArrayOf(
            R.id.pb_weather_anim_clear_day,
            R.id.pb_weather_anim_clear_night,
            R.id.pb_weather_anim_partly_cloudy_day,
            R.id.pb_weather_anim_partly_cloudy_night,
            R.id.pb_weather_anim_cloudy,
            R.id.pb_weather_anim_fog,
            R.id.pb_weather_anim_drizzle,
            R.id.pb_weather_anim_rain,
            R.id.pb_weather_anim_snow,
            R.id.pb_weather_anim_thunderstorm
        )
        val activeIds = when (wmoCode) {
            0 -> intArrayOf(if (isDay) R.id.pb_weather_anim_clear_day else R.id.pb_weather_anim_clear_night)
            1, 2 -> intArrayOf(if (isDay) R.id.pb_weather_anim_partly_cloudy_day else R.id.pb_weather_anim_partly_cloudy_night)
            3 -> intArrayOf(R.id.pb_weather_anim_cloudy)
            45, 48 -> intArrayOf(R.id.pb_weather_anim_fog)
            51, 53, 55, 56, 57 -> intArrayOf(R.id.pb_weather_anim_drizzle)
            61, 63, 65, 66, 67, 80, 81, 82 -> intArrayOf(R.id.pb_weather_anim_rain)
            71, 73, 75, 77, 85, 86 -> intArrayOf(R.id.pb_weather_anim_snow)
            95 -> intArrayOf(R.id.pb_weather_anim_thunderstorm)
            96, 99 -> intArrayOf(R.id.pb_weather_anim_thunderstorm, R.id.pb_weather_anim_rain)
            else -> intArrayOf(if (isDay) R.id.pb_weather_anim_partly_cloudy_day else R.id.pb_weather_anim_partly_cloudy_night)
        }
        for (id in allAnimIds) {
            val isVisible = id in activeIds
            rv.setViewVisibility(id, if (isVisible) View.VISIBLE else View.GONE)
            if (isVisible) {
                rv.setProgressBar(id, 0, 0, true)
            }
        }
    }

    private fun ensureChannel() {
        runCatching {
            if (notificationManager.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
                notificationManager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
            }
        }
        val existing = notificationManager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "DynamicCore · Meteo",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    companion object {
        private const val LEGACY_CHANNEL_ID = "dynamiccore_weather_island"
        private const val CHANNEL_ID = "dynamiccore_weather_island_v2"
        private const val BG_WIDTH = 320
        private const val BG_HEIGHT = 160
        private const val RAIN_ALERT_DURATION_MS = 10_000L
        private val iconCache = LruCache<String, Icon>(16)

        @Volatile
        private var lastBaseSignature: String? = null
    }
}
