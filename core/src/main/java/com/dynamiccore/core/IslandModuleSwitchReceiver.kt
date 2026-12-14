package com.dynamiccore.core

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

class IslandModuleSwitchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        runCatching {
            when (intent?.action) {
                ACTION_CYCLE_MODULE -> {
                    val fromModuleId = intent.getStringExtra(EXTRA_FROM_MODULE)
                    HyperIslandNotificationRouter.shared.cycleModule(fromModuleId)
                }
                ACTION_SELECT_MODULE -> {
                    val moduleId = intent.getStringExtra(EXTRA_MODULE_ID) ?: return
                    if (moduleId !in MODULE_REQUEST_CODES) return
                    HyperIslandNotificationRouter.shared.switchToModule(moduleId)
                }
            }
        }.onFailure { err ->
            Log.e("IslandSwitchReceiver", "Errore durante cambio modulo Focus", err)
        }
    }

    companion object {
        const val ACTION_SELECT_MODULE = "com.dynamiccore.core.action.SELECT_MODULE"
        const val ACTION_CYCLE_MODULE = "com.dynamiccore.core.action.CYCLE_MODULE"
        const val EXTRA_MODULE_ID = "com.dynamiccore.core.extra.MODULE_ID"
        const val EXTRA_FROM_MODULE = "com.dynamiccore.core.extra.FROM_MODULE"

        private val MODULE_REQUEST_CODES = mapOf(
            "lyrics" to 101,
            "football" to 102,
            "location" to 103,
            "weather" to 105,
            "water" to 104,
            "tracker" to 106,
            "anti-reels" to 107
        )

        private val CYCLE_REQUEST_CODES = mapOf(
            "lyrics" to 201,
            "football" to 202,
            "location" to 203,
            "weather" to 205,
            "water" to 204,
            "tracker" to 206,
            "anti-reels" to 207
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
                    data = Uri.parse("dynamiccore://island-select/$moduleId")
                    setPackage(context.packageName)
                    putExtra(EXTRA_MODULE_ID, moduleId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun nextPendingIntent(context: Context, currentModuleId: String): PendingIntent {
            val requestCode = requireNotNull(CYCLE_REQUEST_CODES[currentModuleId]) {
                "Unknown island module: $currentModuleId"
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, IslandModuleSwitchReceiver::class.java).apply {
                    action = ACTION_CYCLE_MODULE
                    data = Uri.parse("dynamiccore://island-cycle/$currentModuleId")
                    setPackage(context.packageName)
                    putExtra(EXTRA_FROM_MODULE, currentModuleId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}

internal fun nextIslandModuleId(currentModuleId: String): String = when (currentModuleId) {
    "lyrics" -> "football"
    "football" -> "location"
    "location" -> "water"
    "water" -> "weather"
    "weather" -> "tracker"
    "tracker" -> "anti-reels"
    "anti-reels" -> "lyrics"
    else -> error("Unknown island module: $currentModuleId")
}