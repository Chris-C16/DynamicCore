package com.dynamiccore.app

import android.app.Application
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.FootballIslandModule
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.LyricsIslandModule
import com.dynamiccore.core.LocationIslandModule
import com.dynamiccore.core.TrackerIslandModule
import com.dynamiccore.core.WaterIslandModule
import com.dynamiccore.core.WeatherIslandModule
import com.dynamiccore.tracker.data.tracker.TrackerPreferences
import com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier
import com.dynamiccore.weather.data.weather.WeatherRepository
import com.dynamiccore.location.LocationIslandNotifier
import com.dynamiccore.location.LocationPollingService
import com.dynamiccore.water.WaterIslandNotifier
import com.dynamiccore.water.WaterPreferences
import com.dynamiccore.water.WaterReminderScheduler
import com.livematch.island.AppPreferences as FootballPreferences
import com.livematch.island.TargetFps as FootballTargetFps
import com.livematch.island.island.MatchIslandForegroundService
import com.livematch.island.island.MatchIslandNotifier
import com.livematch.island.engine.MatchStateRepository
import com.bitchord.island.BitChordListenerService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class DynamicCoreApp : Application() {
    private val appScope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, t ->
                android.util.Log.e("DynamicCoreApp", "Eccezione non gestita in appScope", t)
            }
    )

    override fun onCreate() {
        super.onCreate()
        DynamicCoreControlStore.init(this)
        runCatching {
            AntiReelsPreferences.init(this)
            AntiReelsPreferences.refreshServiceStatus(this)
        }.onFailure { android.util.Log.e("DynamicCoreApp", "AntiReels init failed", it) }
        runCatching {
            LyricsPreferences.init(this)
        }.onFailure { android.util.Log.e("DynamicCoreApp", "LyricsPreferences init failed", it) }
        runCatching {
            FootballPreferences.init(this)
            FootballPreferences.setTargetFps(
                this,
                FootballTargetFps.fromFps(LyricsPreferences.targetFps.value.fps)
            )
            MatchStateRepository.init(this)
        }.onFailure { android.util.Log.e("DynamicCoreApp", "Football init failed", it) }
        runCatching {
            LocationPollingService.cancelNotificationIfIdle(this)
        }.onFailure { android.util.Log.e("DynamicCoreApp", "Location init failed", it) }
        HyperIslandCoordinator.shared.registerModules(
            listOf(
                LyricsIslandModule,
                FootballIslandModule,
                LocationIslandModule,
                WaterIslandModule,
                WeatherIslandModule,
                TrackerIslandModule,
                AntiReelsIslandModule
            )
        )
        val router = HyperIslandNotificationRouter.shared
        router.initialize(this)
        router.registerModuleRefreshHandler(AntiReelsIslandNotifier.MODULE_ID) {
            AntiReelsPreferences.refreshServiceStatus(this)
            if (AntiReelsForegroundService.shouldRunForeground(this) && !AntiReelsForegroundService.isRunning) {
                AntiReelsForegroundService.syncNow(this, forceSelect = false)
            } else {
                AntiReelsIslandNotifier(this).publishState(AntiReelsPreferences.state.value)
            }
        }
        DynamicCoreControlStore.ALL_MODULE_IDS.forEach { moduleId ->
            router.setModuleEnabled(moduleId, DynamicCoreControlStore.isModuleEnabled(this, moduleId))
        }
        appScope.launch(Dispatchers.Default) {
            AntiReelsPreferences.state.collect { state ->
                if (DynamicCoreControlStore.isModuleEnabled(this@DynamicCoreApp, AntiReelsIslandNotifier.MODULE_ID)) {
                    if (AntiReelsForegroundService.shouldRunForeground(this@DynamicCoreApp) && !AntiReelsForegroundService.isRunning) {
                        AntiReelsForegroundService.syncNow(this@DynamicCoreApp)
                    } else {
                        AntiReelsIslandNotifier(this@DynamicCoreApp).publishState(state)
                    }
                } else {
                    AntiReelsForegroundService.stop(this@DynamicCoreApp)
                    AntiReelsIslandNotifier(this@DynamicCoreApp).cancelIsland()
                }
            }
        }
        appScope.launch(Dispatchers.Default) {
            HyperIslandCoordinator.shared.state
                .map { islandState ->
                    AntiReelsForegroundService.shouldRunForeground(this@DynamicCoreApp, islandState)
                }
                .distinctUntilChanged()
                .collect { shouldRun ->
                    if (shouldRun) {
                        if (!AntiReelsForegroundService.isRunning) {
                            AntiReelsForegroundService.syncNow(this@DynamicCoreApp)
                        }
                    } else if (AntiReelsForegroundService.isRunning) {
                        AntiReelsForegroundService.stop(this@DynamicCoreApp)
                    }
                }
        }
        router.registerModuleRefreshHandler("lyrics") {
            if (DynamicCoreControlStore.isModuleEnabled(this, "lyrics")) {
                BitChordListenerService.ensureConnected(this, forceRepublish = true)
            }
        }
        router.registerModuleRefreshHandler("football") {
            if (!DynamicCoreControlStore.isModuleEnabled(this, "football")) {
                MatchIslandForegroundService.stop(this)
                return@registerModuleRefreshHandler
            }
            val activeMatch = MatchStateRepository.getActiveMatch()
            if (activeMatch == null) {
                MatchIslandNotifier(this).cancelIslandNotification()
            } else if (System.currentTimeMillis() - activeMatch.updatedAtMs > 30_000L) {
                MatchIslandForegroundService.refreshScoreboardNow(this)
            } else {
                MatchIslandForegroundService.syncNow(
                    this,
                    forceFloat = false,
                    isCriticalEvent = false,
                    forceNotify = true
                )
            }
        }
        router.registerModuleRefreshHandler("location") {
            if (!DynamicCoreControlStore.isModuleEnabled(this, "location")) {
                LocationIslandNotifier(this).clearAll()
                return@registerModuleRefreshHandler
            }
            if (LocationPollingService.isRunning) {
                LocationPollingService.refreshNow(this)
            } else {
                LocationIslandNotifier(this).publishInitialSnapshot()
            }
        }
        router.registerModuleRefreshHandler("water") {
            if (DynamicCoreControlStore.isModuleEnabled(this, "water")) {
                WaterIslandNotifier(this).publishManualSnapshot()
            }
        }
        router.registerModuleRefreshHandler("weather") {
            if (DynamicCoreControlStore.isModuleEnabled(this, "weather")) {
                WeatherRepository.state.value?.let { cached ->
                    com.dynamiccore.weather.ui.weather.WeatherIslandNotifier(this).publishWeather(cached)
                }
                WeatherRepository.refreshAsync(this)
            }
        }
        router.registerModuleRefreshHandler("tracker") {
            if (DynamicCoreControlStore.isModuleEnabled(this, "tracker")) {
                val state = TrackerPreferences.init(this)
                TrackerIslandNotifier(this).publishTracker(state)
            }
        }
        // Cold-start reconciliation asincrona: evita blocchi/ANR e fetch sul Main Thread in startup
        appScope.launch(Dispatchers.IO) {
            runCatching {
                MatchStateRepository.cleanupExpiredMatches(System.currentTimeMillis())
                DynamicCoreControlStore.setLiveMatchActive(
                    this@DynamicCoreApp,
                    MatchStateRepository.getSnapshotMatches().isNotEmpty()
                )
                MatchIslandForegroundService.cancelNotificationIfIdle(this@DynamicCoreApp)
            }.onFailure { android.util.Log.e("DynamicCoreApp", "Football reconcile failed", it) }
            runCatching {
                if (DynamicCoreControlStore.isModuleEnabled(this@DynamicCoreApp, "lyrics")) {
                    BitChordListenerService.ensureConnected(this@DynamicCoreApp, forceRepublish = true)
                }
            }.onFailure { android.util.Log.e("DynamicCoreApp", "Lyrics service connect failed", it) }
            runCatching {
                if (DynamicCoreControlStore.isModuleEnabled(this@DynamicCoreApp, "water")) {
                    val snap = WaterPreferences(this@DynamicCoreApp).snapshot()
                    val waterAlreadySelected = HyperIslandCoordinator.shared.state.value.selectedModuleId == "water"
                    HyperIslandCoordinator.shared.updateBase(
                        IslandContent.Custom(
                            moduleId = "water",
                            title = "Acqua · ${snap.intakeMl} ml",
                            subtitle = "Obiettivo ${snap.goalMl} ml",
                            details = listOf("Serie: ${snap.streakDays} giorni")
                        ),
                        markAvailable = waterAlreadySelected
                    )
                    WaterReminderScheduler.ensureScheduled(this@DynamicCoreApp)
                    if (waterAlreadySelected) {
                        WaterIslandNotifier(this@DynamicCoreApp).publishManualSnapshot()
                    }
                } else {
                    WaterReminderScheduler.cancel(this@DynamicCoreApp)
                }
            }.onFailure { android.util.Log.e("DynamicCoreApp", "Water init failed", it) }
            if (DynamicCoreControlStore.isModuleEnabled(this@DynamicCoreApp, "location")) {
                LocationIslandNotifier(this@DynamicCoreApp).publishInitialSnapshot()
            } else {
                LocationPollingService.stop(this@DynamicCoreApp)
            }
            if (DynamicCoreControlStore.isModuleEnabled(this@DynamicCoreApp, "tracker")) {
                val trackerState = TrackerPreferences.init(this@DynamicCoreApp)
                HyperIslandCoordinator.shared.updateBase(
                    IslandContent.Custom(
                        moduleId = "tracker",
                        title = "${trackerState.label} · ${trackerState.expandedValueText}",
                        subtitle = if (trackerState.isGoalReached) "Obiettivo raggiunto" else "Passo +${trackerState.step}",
                        details = listOf(trackerState.compactValueText)
                    ),
                    markAvailable = HyperIslandCoordinator.shared.state.value.selectedModuleId == "tracker"
                )
            }
            if (DynamicCoreControlStore.isModuleEnabled(this@DynamicCoreApp, "weather")) {
                WeatherRepository.state.value?.let { cached ->
                    com.dynamiccore.weather.ui.weather.WeatherIslandNotifier(this@DynamicCoreApp)
                        .publishWeather(cached)
                }
                WeatherRepository.refreshAsync(this@DynamicCoreApp)
            }
            router.syncActiveIsland(this@DynamicCoreApp, forceRepublish = true)
        }
    }
}
