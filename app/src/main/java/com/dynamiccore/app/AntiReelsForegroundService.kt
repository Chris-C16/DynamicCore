package com.dynamiccore.app

import android.content.Context
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandState

/**
 * No-op shim temporaneo: AntiReelsForegroundService (FGS ID 7902) è stato dismesso perché
 * il blocco Reels/Shorts è gestito al 100% da [AntiReelsAccessibilityService] senza notifiche
 * persistenti né ForegroundService.
 *
 * I 2 call-site residui in `SettingsSheet.kt` (`isRunning`, `syncNow`) verranno rimossi nel Round 4.
 */
object AntiReelsForegroundService {
    // Dedicated legacy ID distinct from Focus Island 7901; kept only for one-time startup cleanup.
    const val FOREGROUND_NOTIFICATION_ID = 7902

    const val isRunning: Boolean = false

    fun shouldRunForeground(
        context: Context,
        islandState: HyperIslandState = HyperIslandCoordinator.shared.state.value
    ): Boolean = false

    fun syncNow(context: Context, forceSelect: Boolean = false) = Unit

    fun stop(context: Context) = Unit
}
