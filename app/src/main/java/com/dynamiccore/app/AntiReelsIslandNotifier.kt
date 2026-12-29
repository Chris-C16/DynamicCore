package com.dynamiccore.app

import android.app.NotificationManager
import android.content.Context
import com.dynamiccore.core.HyperIslandNotificationRouter

/**
 * No-op shim temporaneo: la notifica persistente / Focus Island di Anti-Reels & Shorts è stata
 * rimossa perché il blocco è gestito interamente da [AntiReelsAccessibilityService].
 *
 * Espone [MODULE_ID] e le firme minime ancora referenziate da `SettingsSheet.kt` (pulizia in Round 4)
 * oltre a [cleanupLegacyNotifications] per rimuovere eventuali canali/notifiche residui da versioni precedenti.
 */
class AntiReelsIslandNotifier(context: Context) {

    @Suppress("UNUSED_PARAMETER")
    fun publishState(state: AntiReelsState, forceSelect: Boolean = false) = Unit

    fun cancelIsland() {
        runCatching {
            HyperIslandNotificationRouter.shared.removeBase(MODULE_ID)
        }
    }

    companion object {
        const val MODULE_ID = "anti-reels"

        private val OBSOLETE_CHANNELS = listOf(
            "dynamiccore_anti_reels_island",
            "dynamiccore_anti_reels_island_v2",
            "dynamiccore_anti_reels_focus_v1",
            "dynamiccore_anti_reels_focus_v2",
            "dynamiccore_anti_reels_focus_v3"
        )

        fun cleanupLegacyNotifications(context: Context) {
            val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
            if (nm != null) {
                runCatching { nm.cancel(AntiReelsForegroundService.FOREGROUND_NOTIFICATION_ID) }
                OBSOLETE_CHANNELS.forEach { channelId ->
                    runCatching {
                        if (nm.getNotificationChannel(channelId) != null) {
                            nm.deleteNotificationChannel(channelId)
                        }
                    }
                }
            }
            runCatching {
                HyperIslandNotificationRouter.shared.removeBase(MODULE_ID)
            }
        }
    }
}
