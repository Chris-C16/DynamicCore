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
import com.livematch.island.island.MatchIslandForegroundService

internal object ModuleLifecycleManager {
    fun setModuleEnabled(context: Context, moduleId: String, enabled: Boolean) {
        val appContext = context.applicationContext
        DynamicCoreControlStore.setModuleEnabled(appContext, moduleId, enabled)
        when (moduleId) {
            "lyrics" -> {
                if (enabled) {
                    BitChordListenerService.ensureConnected(appContext, forceRepublish = true)
                } else {
                    HyperIslandNotificationRouter.shared.removeBase("lyrics")
                    HyperIslandCoordinator.shared.clearModuleContent("lyrics")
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
        }
    }

    fun applyModuleStates(context: Context, states: Map<String, Boolean>) {
        DynamicCoreControlStore.ALL_MODULE_IDS.forEach { id ->
            states[id]?.let { enabled -> setModuleEnabled(context, id, enabled) }
        }
    }
}
