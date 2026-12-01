package com.dynamiccore.app

import android.app.Application
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.dynamiccore.core.FootballIslandModule
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.LyricsIslandModule
import com.dynamiccore.core.LocationIslandModule
import com.dynamiccore.location.LocationIslandNotifier
import com.dynamiccore.location.LocationPollingService
import com.livematch.island.AppPreferences as FootballPreferences
import com.livematch.island.island.MatchIslandForegroundService
import com.livematch.island.engine.MatchStateRepository
import com.bitchord.island.BitChordListenerService

class DynamicCoreApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LyricsPreferences.init(this)
        FootballPreferences.init(this)
        MatchStateRepository.init(this)
        HyperIslandCoordinator.shared.registerModules(
            listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule)
        )
        val router = HyperIslandNotificationRouter.shared
        router.initialize(this)
        router.registerModuleRefreshHandler("lyrics") {
            BitChordListenerService.ensureConnected(this, forceRepublish = true)
        }
        router.registerModuleRefreshHandler("football") {
            val activeMatch = MatchStateRepository.getActiveMatch()
            if (activeMatch != null &&
                System.currentTimeMillis() - activeMatch.updatedAtMs > 30_000L
            ) {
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
            LocationPollingService.refreshNow(this)
        }
        LocationIslandNotifier(this).publishInitialSnapshot()
    }
}
