package com.dynamiccore.weather.ui.weather

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dynamiccore.core.ui.glass.LiquidButtonStyle
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.weather.data.weather.WeatherCodeMapper
import com.dynamiccore.weather.data.weather.WeatherLocationProvider
import com.dynamiccore.weather.data.weather.WeatherRepository
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val WeatherHeroCardShape = RoundedCornerShape(26.dp)
private val WeatherNowcastCardShape = RoundedCornerShape(22.dp)
private val WeatherErrorBannerShape = RoundedCornerShape(12.dp)
private val WeatherActionButtonPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)

@Composable
fun WeatherScreen(
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    showTopBar: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val weather by WeatherRepository.state.collectAsState()
    val isLoading by WeatherRepository.isLoading.collectAsState()
    val error by WeatherRepository.error.collectAsState()
    var hadPermissionBeforeResume by remember {
        mutableStateOf(WeatherLocationProvider.hasLocationPermission(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val hasNow = WeatherLocationProvider.hasLocationPermission(context)
                if (hasNow && !hadPermissionBeforeResume && WeatherLocationProvider.isGpsEnabled(context)) {
                    WeatherRepository.refreshAsync(context, force = true)
                }
                hadPermissionBeforeResume = hasNow
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(context) {
        if (WeatherLocationProvider.isGpsEnabled(context) &&
            !WeatherLocationProvider.hasLocationPermission(context)
        ) {
            context.findActivity()?.requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ),
                7921
            )
        }
        if (WeatherRepository.state.value == null) {
            WeatherRepository.refresh(context)
        }
    }

    val currentWeather = weather
    val cachedLocationLabel = remember(context, currentWeather) {
        WeatherLocationProvider.getCachedLabel(context)
    }
    val glassColors = remember(currentWeather?.weatherCode) {
        WeatherThemePalette.forWeatherCode(currentWeather?.weatherCode ?: 0)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = if (showTopBar) 24.dp else 116.dp,
            bottom = 112.dp,
            start = 18.dp,
            end = 18.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!showTopBar) {
            item(key = "weather_header") {
                Column(
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Meteo",
                        color = Color.White,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.9).sp
                    )
                    Text(
                        text = "Previsioni live e Nowcast pioggia",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 15.sp
                    )
                }
            }
        }

        item(key = "weather_hero") {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                token = LiquidGlassTokens.RegularGlass,
                shape = WeatherHeroCardShape,
                accentTintColor = Color(glassColors.primaryColor).copy(alpha = 0.22f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = currentWeather?.locationLabel
                                    ?: cachedLocationLabel
                                    ?: if (isLoading) "Rilevamento posizione..." else "Posizione attuale",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(glassColors.secondaryTextColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (currentWeather != null) {
                                    "${currentWeather.temp.roundToInt()}°"
                                } else {
                                    "--°"
                                },
                                fontSize = 46.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1.5).sp,
                                color = Color(glassColors.primaryTextColor)
                            )
                        }
                        Text(
                            text = WeatherCodeMapper.symbol(currentWeather?.weatherCode ?: 0),
                            fontSize = 44.sp
                        )
                    }

                    Text(
                        text = if (currentWeather != null) {
                            WeatherCodeMapper.label(currentWeather.weatherCode)
                        } else if (isLoading) {
                            "Aggiornamento meteo..."
                        } else {
                            "Tocca Aggiorna per caricare il meteo"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )

                    if (currentWeather != null) {
                        val timeFormatted = remember(currentWeather.lastUpdated) {
                            SimpleDateFormat("HH:mm", Locale.ITALIAN)
                                .format(Date(currentWeather.lastUpdated))
                        }
                        Text(
                            text = "Aggiornato alle $timeFormatted · Open-Meteo",
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                    }

                    if (!error.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(WeatherErrorBannerShape)
                                .background(Color(0xFFEF4444).copy(alpha = 0.16f))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = error.orEmpty(),
                                fontSize = 12.sp,
                                color = Color(0xFFFCA5A5),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        item(key = "weather_nowcast") {
            val imminent = currentWeather?.isRainImminent == true
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                token = LiquidGlassTokens.RegularGlass,
                shape = WeatherNowcastCardShape,
                accentTintColor = if (imminent) {
                    Color(0xFF06B6D4).copy(alpha = 0.24f)
                } else {
                    Color(glassColors.secondaryColor).copy(alpha = 0.16f)
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (imminent) Color(0xFF22D3EE) else Color(0xFF34C759)
                            )
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Nowcast 15 min",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = when {
                                currentWeather == null -> "In attesa dei dati precipitazioni"
                                imminent -> "Pioggia imminente tra ${currentWeather.imminentRainInMinutes ?: 30} minuti"
                                else -> "Nessuna precipitazione prevista nei prossimi 60 minuti"
                            },
                            fontSize = 12.5.sp,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }
                }
            }
        }

        item(key = "weather_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiquidGlassButton(
                    modifier = Modifier.weight(0.85f),
                    style = LiquidButtonStyle.Neutral,
                    enabled = !isLoading,
                    contentPadding = WeatherActionButtonPadding,
                    onClick = {
                        if (WeatherLocationProvider.isGpsEnabled(context) &&
                            !WeatherLocationProvider.hasLocationPermission(context)
                        ) {
                            context.findActivity()?.requestPermissions(
                                arrayOf(
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.ACCESS_FINE_LOCATION
                                ),
                                7921
                            )
                        }
                        scope.launch { WeatherRepository.refresh(context, force = true) }
                    }
                ) {
                    Text(
                        text = if (isLoading) "Attendi..." else "Aggiorna",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                LiquidGlassButton(
                    modifier = Modifier.weight(1.35f),
                    style = LiquidButtonStyle.Accent,
                    accentColor = Color(0xFF38BDF8),
                    contentPadding = WeatherActionButtonPadding,
                    onClick = {
                        scope.launch {
                            val cached = WeatherRepository.state.value
                            if (cached != null) {
                                WeatherIslandNotifier(context).publishWeather(cached)
                            } else {
                                WeatherRepository.refresh(context)
                            }
                            com.dynamiccore.core.HyperIslandNotificationRouter.shared.switchToModule("weather")
                        }
                    }
                ) {
                    Text(
                        text = "Mostra su Pillola",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (!showTopBar) {
                    LiquidGlassButton(
                        modifier = Modifier.weight(1f),
                        style = LiquidButtonStyle.Neutral,
                        contentPadding = WeatherActionButtonPadding,
                        onClick = onOpenSettings
                    ) {
                        Text(
                            text = "Impostazioni",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
