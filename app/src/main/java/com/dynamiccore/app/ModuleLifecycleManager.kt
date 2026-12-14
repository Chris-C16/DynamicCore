package com.dynamiccore.app

import android.content.Context
import com.bitchord.island.BitChordListenerService
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.location.LocationIslandNotifier
import com.dynamiccore.location.LocationPollingService
import com.dynamiccore.water.WaterIslandNotifier
import com.dynamiccore.water.WaterPreferences
import com.dynamiccore.water.WaterReminderScheduler
import com.dynamiccore.weather.data.weather.WeatherRepository
import com.dynamiccore.weather.ui.weather.WeatherIslandNotifier
import com.livematch.island.island.MatchIslandForegroundService

/**
 * GUIDA FUTURI MODULI (Ciclo di vita & risparmio batteria):
 * Aggiungi un ramo `when (moduleId)` in [setModuleEnabled] per ogni nuovo modulo:
 * - Quando `enabled == true`: avvia/sincronizza il notifier o il servizio necessario.
 * - Quando `enabled == false`: ferma davvero worker/service/ticker e rimuovi la notifica dal router
 *   così il modulo spento non consuma batteria né entra nella rotazione Focus.
 */
internal object ModuleLifecycleManager {
    fun setModuleEnabled(context: Context, moduleId: String, enabled: Boolean) {
        val appContext = context.applicationContext
        DynamicCoreControlStore.setModuleEnabled(appContext, moduleId, enabled)
        when (moduleId) {
            "lyrics" -> {
                if (enabled) {
                    BitChordListenerService.ensureConnected(appContext, forceRepublish = true)
                } else {
                    BitChordListenerService.onModuleDisabled(appContext)
                }
            }
            "football" -> {
                if (enabled) {
                    MatchIslandForegroundService.syncNow(
                        appContext,
                        forceFloat = false,
                        isCriticalEvent = false,
                        forceNotify = true
                    )
                } else {
                    MatchIslandForegroundService.stop(appContext)
                    HyperIslandCoordinator.shared.clearModuleContent("football")
                }
            }
            "location" -> {
                if (enabled) {
                    LocationIslandNotifier(appContext).publishInitialSnapshot()
                } else {
                    LocationPollingService.stop(appContext)
                    LocationIslandNotifier(appContext).clearAll()
                }
            }
            "water" -> {
                if (enabled) {
                    val snap = WaterPreferences(appContext).snapshot()
                    HyperIslandCoordinator.shared.updateBase(
                        IslandContent.Custom(
                            moduleId = "water",
                            title = "Acqua · ${snap.intakeMl} ml",
                            subtitle = "Obiettivo ${snap.goalMl} ml",
                            details = listOf("Serie: ${snap.streakDays} giorni")
                        ),
                        markAvailable = true
                    )
                    WaterReminderScheduler.ensureScheduled(appContext)
                } else {
                    WaterReminderScheduler.cancel(appContext)
                    WaterIslandNotifier(appContext).cancelReminder()
                    HyperIslandCoordinator.shared.clearModuleContent("water")
                }
            }
            "weather" -> {
                if (enabled) {
                    WeatherRepository.refreshAsync(appContext)
                } else {
                    WeatherIslandNotifier(appContext).cancelIsland()
                    HyperIslandCoordinator.shared.clearModuleContent("weather")
                }
            }
            "tracker" -> {
                if (enabled) {
                    val state = com.dynamiccore.tracker.data.tracker.TrackerPreferences.init(appContext)
                    com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(appContext).publishTracker(state)
                } else {
                    com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(appContext).cancelIsland()
                    HyperIslandCoordinator.shared.clearModuleContent("tracker")
                }
            }
            "anti-reels" -> {
                if (enabled) {
                    AntiReelsPreferences.refreshServiceStatus(appContext)
                    if (AntiReelsForegroundService.shouldRunForeground(appContext)) {
                        AntiReelsForegroundService.syncNow(appContext, forceSelect = true)
                    } else {
                        AntiReelsIslandNotifier(appContext).publishState(
                            state = AntiReelsPreferences.state.value,
                            forceSelect = false
                        )
                    }
                } else {
                    AntiReelsPreferences.cancelPauseTicker()
                    AntiReelsForegroundService.stop(appContext)
                    AntiReelsIslandNotifier(appContext).cancelIsland()
                    HyperIslandCoordinator.shared.clearModuleContent(AntiReelsIslandNotifier.MODULE_ID)
                }
            }
        }
    }

    fun applyModuleStates(context: Context, states: Map<String, Boolean>) {
        DynamicCoreControlStore.ALL_MODULE_IDS.forEach { id ->
            states[id]?.let { enabled -> setModuleEnabled(context, id, enabled) }
        }
    }
}
