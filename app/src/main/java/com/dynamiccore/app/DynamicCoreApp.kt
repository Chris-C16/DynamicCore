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
import com.dynamiccore.core.WaterIslandModule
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

class DynamicCoreApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicCoreControlStore.init(this)
        LyricsPreferences.init(this)
        FootballPreferences.init(this)
        FootballPreferences.setTargetFps(
            this,
            FootballTargetFps.fromFps(LyricsPreferences.targetFps.value.fps)
        )
        MatchStateRepository.init(this)
        MatchStateRepository.cleanupExpiredMatches(System.currentTimeMillis())
        DynamicCoreControlStore.setLiveMatchActive(this, MatchStateRepository.getSnapshotMatches().isNotEmpty())
        MatchIslandForegroundService.cancelNotificationIfIdle(this)
        LocationPollingService.cancelNotificationIfIdle(this)
        HyperIslandCoordinator.shared.registerModules(
            listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule, WaterIslandModule)
        )
        val router = HyperIslandNotificationRouter.shared
        router.initialize(this)
        DynamicCoreControlStore.ALL_MODULE_IDS.forEach { moduleId ->
            router.setModuleEnabled(moduleId, DynamicCoreControlStore.isModuleEnabled(this, moduleId))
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
        if (DynamicCoreControlStore.isModuleEnabled(this, "water")) {
            val snap = WaterPreferences(this).snapshot()
            HyperIslandCoordinator.shared.updateBase(
                IslandContent.Custom(
                    moduleId = "water",
                    title = "Acqua · ${snap.intakeMl} ml",
                    subtitle = "Obiettivo ${snap.goalMl} ml",
                    details = listOf("Serie: ${snap.streakDays} giorni")
                ),
                markAvailable = true
            )
            WaterReminderScheduler.ensureScheduled(this)
        } else {
            WaterReminderScheduler.cancel(this)
        }
        if (DynamicCoreControlStore.isModuleEnabled(this, "location")) {
            LocationIslandNotifier(this).publishInitialSnapshot()
        } else {
            LocationPollingService.stop(this)
        }
    }
}
