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
    private val deferredBaseModules = mutableSetOf<String>()
    private val pendingModuleIds = mutableSetOf<String>()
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
                    var previousModules: List<String>? = null
                    coordinator.state.collect { state ->
                        val refreshHandler = synchronized(lock) {
                            val modulesChanged = previousModules != null &&
                                previousModules != state.modules
                            previousModules = state.modules
                            render()
                            val activeModuleId = coordinator.state.value.selectedModuleId
                            if (modulesChanged &&
                                activeModuleId in baseNotifications &&
                                activeModuleId !in deferredBaseModules &&
                                activeModuleId !in pendingModuleIds
                            ) {
                                moduleRefreshHandlers[activeModuleId]
                            } else {
                                null
                            }
                        }
                        refreshHandler?.invoke()
                    }
                }
            }
        }
    }

    fun submitBase(
        moduleId: String,
        notification: Notification,
        deferUntilSelected: Boolean = false
    ) {
        synchronized(lock) {
            baseNotifications[moduleId] = notification
            pendingModuleIds.remove(moduleId)
            if (deferUntilSelected) {
                deferredBaseModules.add(moduleId)
            } else {
                deferredBaseModules.remove(moduleId)
            }
            coordinator.setModuleAvailable(moduleId, true)

            var activeModuleId = coordinator.state.value.selectedModuleId
            if (activeModuleId in deferredBaseModules) {
                val fallbackModuleId = availableSwitchModulesLocked()
                    .firstOrNull { it !in deferredBaseModules }
                if (fallbackModuleId != null) {
                    coordinator.selectCompactModule(fallbackModuleId)
                    activeModuleId = fallbackModuleId
                }
            }

            val shouldRender = activeModuleId == moduleId &&
                moduleId !in deferredBaseModules &&
                !coordinator.shouldSuppressBaseNotificationUpdatesFor(moduleId)
            if (shouldRender) {
                render()
            }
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
            deferredBaseModules.remove(moduleId)
            pendingModuleIds.remove(moduleId)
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

    fun hasOtherAvailableModule(currentModuleId: String): Boolean = synchronized(lock) {
        val candidates = availableSwitchModulesLocked()
        candidates.any { it != currentModuleId }
    }

    fun refreshManualLock(moduleId: String) {
        if (moduleId !in MODULE_IDS) return
        synchronized(lock) {
            if (moduleId in coordinator.state.value.modules) {
                coordinator.selectCompactModule(moduleId, manualOverride = true)
                coordinator.selectExpandedModule(moduleId)
            }
        }
    }

    fun cycleModule(fromModuleId: String?) {
        val targetModuleId = synchronized(lock) {
            val candidates = MODULE_ORDER
            val origin = coordinator.state.value.selectedModuleId.takeIf { it in candidates }
                ?: fromModuleId?.takeIf { it in candidates }
                ?: candidates.first()
            val originIndex = candidates.indexOf(origin)
            candidates[(originIndex + 1) % candidates.size]
        }
        switchToModule(targetModuleId)
    }

    fun switchToModule(moduleId: String) {
        require(moduleId in MODULE_IDS) { "Unknown island module: $moduleId" }
        val refreshHandler = synchronized(lock) {
            val hasBaseNotification = moduleId in baseNotifications
            val refreshHandler = moduleRefreshHandlers[moduleId]
            if (!hasBaseNotification) {
                checkNotNull(refreshHandler) {
                    "No refresh handler registered for module: $moduleId"
                }
                pendingModuleIds.add(moduleId)
            } else {
                pendingModuleIds.remove(moduleId)
            }
            deferredBaseModules.remove(moduleId)
            coordinator.setModuleAvailable(moduleId, true)
            coordinator.selectCompactModule(moduleId, manualOverride = true)
            coordinator.selectExpandedModule(moduleId)
            if (hasBaseNotification) {
                render()
            }
            refreshHandler
        }
        refreshHandler?.invoke()
    }

    private fun availableSwitchModulesLocked(): List<String> {
        val registered = coordinator.state.value.modules
        return MODULE_ORDER.filter { id ->
            id in registered && id in baseNotifications
        }
    }

    private fun render() {
        val manager = notificationManager ?: return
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
            if (moduleId in deferredBaseModules || moduleId in pendingModuleIds) return
            val notification = baseNotifications[moduleId]
            if (notification == null) {
                manager.cancel(HyperIslandCoordinator.NOTIFICATION_ID)
                lastRenderedNotification = null
                lastRenderedModuleId = null
                lastRenderedAlertId = null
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
        private val MODULE_ORDER = listOf("lyrics", "football", "location")
        private val MODULE_IDS = MODULE_ORDER.toSet()
        val shared = HyperIslandNotificationRouter()
    }
}