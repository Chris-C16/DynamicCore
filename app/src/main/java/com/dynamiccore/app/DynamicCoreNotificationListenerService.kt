package com.dynamiccore.app

import android.service.notification.StatusBarNotification
import android.util.Log
import com.bitchord.island.BitChordListenerService
import com.dynamiccore.core.DynamicCoreControlStore
import com.livematch.island.engine.FootballNotificationHandler

class DynamicCoreNotificationListenerService : BitChordListenerService() {
    private lateinit var footballHandler: FootballNotificationHandler

    override fun onCreate() {
        super.onCreate()
        DynamicCoreControlStore.init(applicationContext)
        footballHandler = FootballNotificationHandler().also {
            it.onServiceCreated(applicationContext)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (!::footballHandler.isInitialized) return
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "football")) return
        runCatching {
            footballHandler.onListenerConnected(
                context = applicationContext,
                activeNotifications = activeNotifications,
                cancelNotification = { key -> cancelNotification(key) }
            )
        }.onFailure { err ->
            Log.w("DynamicCoreListener", "Errore in onListenerConnected", err)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (!::footballHandler.isInitialized) return
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "football")) return
        runCatching {
            footballHandler.onNotificationPosted(applicationContext, sbn)
        }.onFailure { err ->
            Log.w("DynamicCoreListener", "Errore in onNotificationPosted", err)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (!::footballHandler.isInitialized) return
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "football")) return
        runCatching {
            footballHandler.onNotificationRemoved(applicationContext, activeNotifications)
        }.onFailure { err ->
            Log.w("DynamicCoreListener", "Errore in onNotificationRemoved", err)
        }
    }

    override fun onListenerDisconnected() {
        if (::footballHandler.isInitialized) {
            runCatching { footballHandler.onListenerDisconnected() }
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (::footballHandler.isInitialized) {
            runCatching { footballHandler.onDestroy() }
        }
        super.onDestroy()
    }
}
