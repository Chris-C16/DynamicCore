package com.dynamiccore.core

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class HyperIslandNotificationRouter(
    private val coordinator: HyperIslandCoordinator = HyperIslandCoordinator.shared
) {
    private val lock = Any()
    private val baseNotifications = mutableMapOf<String, Notification>()
    private val alertNotifications = mutableMapOf<String, Notification>()
    private val notificationByEventKey = mutableMapOf<String, String>()
    private val moduleRefreshHandlers = mutableMapOf<String, () -> Unit>()
    private var notificationManager: NotificationManager? = null
    private var collectorScope: CoroutineScope? = null
    private var lastRenderedNotification: Notification? = null
    private var lastRenderedModuleId: String? = null
    private var lastRenderedAlertId: String? = null

    fun initialize(context: Context) {
        synchronized(lock) {
            notificationManager = context.applicationContext
                .getSystemService(NotificationManager::class.java)
                ?: error("NotificationManager non disponibile")
            collectorScope?.cancel()
            collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope ->
                scope.launch {
                    coordinator.state.collect { render() }
                }
            }
        }
    }

    fun submitBase(moduleId: String, notification: Notification) {
        synchronized(lock) {
            baseNotifications[moduleId] = notification
            coordinator.setModuleAvailable(moduleId, true)
            if (coordinator.shouldSuppressBaseNotificationUpdates()) return
            render()
        }
    }

    fun submitAlert(
        eventKey: String,
        content: IslandContent.Alert,
        notification: Notification,
        priority: Int,
        durationMs: Long
    ) {
        require(eventKey.isNotBlank()) { "Alert event key must not be blank" }
        synchronized(lock) {
            val existingId = notificationByEventKey[eventKey]
            if (existingId != null) {
                alertNotifications[existingId] = notification
                render()
                return
            }
            val id = coordinator.enqueueAlert(content, priority, durationMs)
            notificationByEventKey[eventKey] = id
            alertNotifications[id] = notification
            render()
        }
    }

    fun removeBase(moduleId: String) {
        synchronized(lock) {
            baseNotifications.remove(moduleId)
            coordinator.setModuleAvailable(moduleId, false)
            render()
        }
    }

    fun registerModuleRefreshHandler(moduleId: String, handler: () -> Unit) {
        require(moduleId in MODULE_IDS) { "Unknown island module: $moduleId" }
        synchronized(lock) {
            moduleRefreshHandlers[moduleId] = handler
        }
    }

    fun switchToModule(moduleId: String) {
        require(moduleId in MODULE_IDS) { "Unknown island module: $moduleId" }
        val refreshHandler = synchronized(lock) {
            if (moduleId !in coordinator.state.value.modules ||
                moduleId !in baseNotifications
            ) {
                return
            }
            coordinator.selectCompactModule(moduleId, manualOverride = true)
            coordinator.selectExpandedModule(moduleId)
            render()
            moduleRefreshHandlers[moduleId]
        }
        refreshHandler?.invoke()
    }

    private fun render() {
        val manager = notificationManager ?: return
        val updatesLocked = coordinator.shouldSuppressBaseNotificationUpdates()
        val currentState = coordinator.state.value
        val activeAlert = currentState.activeAlert
        if (activeAlert != null) {
            val notification = alertNotifications[activeAlert.id] ?: return
            if (notification !== lastRenderedNotification) {
                manager.notify(HyperIslandCoordinator.NOTIFICATION_ID, notification)
                lastRenderedNotification = notification
            }
            lastRenderedModuleId = null
            lastRenderedAlertId = activeAlert.id
        } else {
            val moduleId = currentState.selectedModuleId
            val notification = baseNotifications[moduleId]
            if (notification == null) {
                manager.cancel(HyperIslandCoordinator.NOTIFICATION_ID)
                lastRenderedNotification = null
                lastRenderedModuleId = null
                lastRenderedAlertId = null
                return
            }
            if (updatesLocked &&
                lastRenderedAlertId == null &&
                lastRenderedModuleId == moduleId
            ) {
                return
            }
            if (notification !== lastRenderedNotification) {
                manager.notify(HyperIslandCoordinator.NOTIFICATION_ID, notification)
                lastRenderedNotification = notification
            }
            lastRenderedModuleId = moduleId
            lastRenderedAlertId = null
        }
    }

    companion object {
        private val MODULE_IDS = setOf("lyrics", "football", "location")
        val shared = HyperIslandNotificationRouter()
    }
}
