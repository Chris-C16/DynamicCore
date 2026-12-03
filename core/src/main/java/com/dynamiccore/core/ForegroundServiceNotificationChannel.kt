package com.dynamiccore.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

object ForegroundServiceNotificationChannel {
    const val ID = "dynamiccore_persistent_services"

    fun ensureCreated(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.applicationContext.getSystemService(NotificationManager::class.java)
            ?: error("NotificationManager non disponibile")
        if (manager.getNotificationChannel(ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                ID,
                "Servizi DynamicCore",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Notifiche silenziose necessarie ai servizi persistenti"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
        )
    }
}
