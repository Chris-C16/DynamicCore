package com.dynamiccore.core

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class IslandModuleSwitchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SELECT_MODULE) return
        val moduleId = intent.getStringExtra(EXTRA_MODULE_ID) ?: return
        if (moduleId !in MODULE_REQUEST_CODES) return
        HyperIslandNotificationRouter.shared.switchToModule(moduleId)
    }

    companion object {
        const val ACTION_SELECT_MODULE = "com.dynamiccore.core.action.SELECT_MODULE"
        const val EXTRA_MODULE_ID = "com.dynamiccore.core.extra.MODULE_ID"

        private val MODULE_REQUEST_CODES = mapOf(
            "lyrics" to 101,
            "football" to 102,
            "location" to 103
        )

        fun pendingIntent(context: Context, moduleId: String): PendingIntent {
            val requestCode = requireNotNull(MODULE_REQUEST_CODES[moduleId]) {
                "Unknown island module: $moduleId"
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, IslandModuleSwitchReceiver::class.java).apply {
                    action = ACTION_SELECT_MODULE
                    setPackage(context.packageName)
                    putExtra(EXTRA_MODULE_ID, moduleId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun nextPendingIntent(context: Context, currentModuleId: String): PendingIntent? {
            val nextModule = HyperIslandCoordinator.shared.nextAvailableModuleId(currentModuleId)
                ?: return null
            return pendingIntent(context, nextModule)
        }
    }
}

internal fun nextIslandModuleId(currentModuleId: String): String = when (currentModuleId) {
    "lyrics" -> "football"
    "football" -> "location"
    "location" -> "lyrics"
    else -> error("Unknown island module: $currentModuleId")
}
