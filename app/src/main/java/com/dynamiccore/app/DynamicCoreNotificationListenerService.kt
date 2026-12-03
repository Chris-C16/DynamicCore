package com.dynamiccore.app

import android.service.notification.StatusBarNotification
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
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "football")) return
        footballHandler.onListenerConnected(
            context = applicationContext,
            activeNotifications = activeNotifications,
            cancelNotification = { key -> cancelNotification(key) }
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "football")) return
        footballHandler.onNotificationPosted(applicationContext, sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "football")) return
        footballHandler.onNotificationRemoved(applicationContext, activeNotifications)
    }

    override fun onListenerDisconnected() {
        footballHandler.onListenerDisconnected()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        footballHandler.onDestroy()
        super.onDestroy()
    }
}
