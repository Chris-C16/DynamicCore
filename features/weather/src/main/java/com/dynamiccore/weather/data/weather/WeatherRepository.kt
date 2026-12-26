package com.dynamiccore.weather.data.weather

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.weather.ui.weather.WeatherIslandNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Keep
object WeatherRepository {
    private val scope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.IO +
            CoroutineExceptionHandler { _, t ->
                Log.e("WeatherRepository", "Eccezione asincrona in WeatherRepository", t)
            }
    )
    private val apiClient = WeatherApiClient()
    private val refreshMutex = Mutex()

    @Keep
    private val _state = MutableStateFlow<WeatherState?>(null)
    @get:Keep
    val state: StateFlow<WeatherState?> = _state.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    @Keep
    fun refreshAsync(context: Context, force: Boolean = false) {
        val appCtx = context.applicationContext
        scope.launch {
            refresh(appCtx, force = force)
        }
    }

    suspend fun refresh(context: Context, force: Boolean = false): WeatherState? {
        val appCtx = context.applicationContext
        if (!DynamicCoreControlStore.isModuleEnabled(appCtx, "weather")) return null
        if (_isLoading.value && !force) return _state.value
        return refreshMutex.withLock {
            if (!DynamicCoreControlStore.isModuleEnabled(appCtx, "weather")) return@withLock null
            _isLoading.value = true
            _error.value = null
            try {
                val coords = WeatherLocationProvider.resolveCoordinates(appCtx)
                val fetched = apiClient.fetchForecast(
                    latitude = coords.latitude,
                    longitude = coords.longitude,
                    locationLabel = coords.label,
                    model = WeatherLocationProvider.getModel(appCtx)
                )
                _state.value = fetched
                DynamicCoreControlStore.recordWakeup(appCtx, "weather")
                WeatherIslandNotifier(appCtx).publishWeather(fetched)
                fetched
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                _error.value = t.message ?: "Errore aggiornamento meteo"
                _state.value
            } finally {
                _isLoading.value = false
            }
        }
    }
}
