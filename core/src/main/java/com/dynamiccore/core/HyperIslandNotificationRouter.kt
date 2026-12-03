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
    @Volatile
    var isWaterPriorityMode: Boolean = false

    private val lock = Any()
    private val enabledModules = MODULE_ORDER.toMutableSet()
    private val baseNotifications = mutableMapOf<String, Notification>()
    private val deferredBaseModules = mutableSetOf<String>()
    private val pendingModuleIds = mutableSetOf<String>()
    private val alertNotifications = mutableMapOf<String, Notification>()
    private val notificationByEventKey = mutableMapOf<String, String>()
    private val eventKeyByAlertId = mutableMapOf<String, String>()
    private val dismissedEventKeys = ArrayDeque<String>()
    private val dismissedEventKeySet = mutableSetOf<String>()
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

    fun setModuleEnabled(moduleId: String, enabled: Boolean) {
        if (moduleId !in MODULE_IDS) return
        val refreshHandler = synchronized(lock) {
            if (enabled) {
                enabledModules.add(moduleId)
                val shouldBeAvailable = moduleId in baseNotifications || moduleId == MODULE_WATER
                coordinator.setModuleAvailable(moduleId, shouldBeAvailable)
                if (moduleId != MODULE_WATER) moduleRefreshHandlers[moduleId] else null
            } else {
                enabledModules.remove(moduleId)
                baseNotifications.remove(moduleId)
                deferredBaseModules.remove(moduleId)
                pendingModuleIds.remove(moduleId)
                if (coordinator.state.value.activeAlert?.content?.moduleId == moduleId) {
                    coordinator.dismissActiveAlert()
                }
                coordinator.setModuleAvailable(moduleId, false)
                render(forceNotify = true)
                null
            }
        }
        refreshHandler?.invoke()
    }

    fun isModuleEnabled(moduleId: String): Boolean = synchronized(lock) {
        moduleId in enabledModules
    }

    fun currentRenderedNotification(): Notification? = synchronized(lock) {
        lastRenderedNotification
    }

    fun submitBase(
        moduleId: String,
        notification: Notification,
        deferUntilSelected: Boolean = false
    ) {
        synchronized(lock) {
            if (moduleId !in enabledModules) {
                baseNotifications.remove(moduleId)
                deferredBaseModules.remove(moduleId)
                pendingModuleIds.remove(moduleId)
                coordinator.setModuleAvailable(moduleId, false)
                return
            }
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
            if (content.moduleId !in enabledModules) return
            if (eventKey in dismissedEventKeySet) return
            val existingId = notificationByEventKey[eventKey]
            val isStillActive = existingId != null &&
                coordinator.state.value.activeAlert?.id == existingId
            if (isStillActive) {
                alertNotifications.remove(existingId)
                eventKeyByAlertId.remove(existingId)
                notificationByEventKey.remove(eventKey)
                coordinator.dismissActiveAlert()
            } else if (existingId != null) {
                alertNotifications.remove(existingId)
                eventKeyByAlertId.remove(existingId)
                notificationByEventKey.remove(eventKey)
            }
            val id = coordinator.enqueueAlert(content, priority, durationMs)
            notificationByEventKey[eventKey] = id
            eventKeyByAlertId[id] = eventKey
            alertNotifications[id] = notification
            render(forceNotify = isStillActive)
        }
    }

    fun cancelActiveAlertFor(moduleId: String, userAction: Boolean = true) {
        synchronized(lock) {
            val active = coordinator.state.value.activeAlert
            if (active?.content?.moduleId != moduleId) return
            if (userAction) {
                eventKeyByAlertId[active.id]?.let(::markEventDismissedLocked)
            }
            alertNotifications.remove(active.id)
            eventKeyByAlertId.remove(active.id)?.let(notificationByEventKey::remove)
            coordinator.dismissAllAlertsForUserAction()
            render(forceNotify = true)
        }
    }

    fun removeBase(moduleId: String) {
        synchronized(lock) {
            baseNotifications.remove(moduleId)
            deferredBaseModules.remove(moduleId)
            pendingModuleIds.remove(moduleId)
            val keepAvailable = moduleId == MODULE_WATER && moduleId in enabledModules
            coordinator.setModuleAvailable(moduleId, keepAvailable)
            render(forceNotify = true)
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
            if (moduleId in enabledModules && moduleId in coordinator.state.value.modules) {
                coordinator.selectCompactModule(moduleId, manualOverride = true)
                coordinator.selectExpandedModule(moduleId)
            }
        }
    }

    fun cycleModule(fromModuleId: String?) {
        val targetModuleId = synchronized(lock) {
            val candidates = availableSwitchModulesLocked()
            if (candidates.isEmpty()) return@synchronized null
            val activeAlertModuleId = coordinator.state.value.activeAlert?.content?.moduleId
            val origin = activeAlertModuleId?.takeIf { it in candidates }
                ?: coordinator.state.value.selectedModuleId.takeIf { it in candidates }
                ?: fromModuleId?.takeIf { it in candidates }
                ?: candidates.first()
            val originIndex = candidates.indexOf(origin)
            val nextIndex = if (originIndex >= 0) (originIndex + 1) % candidates.size else 0
            candidates[nextIndex]
        } ?: return
        switchToModule(targetModuleId)
    }

    fun switchToModule(moduleId: String) {
        require(moduleId in MODULE_IDS) { "Unknown island module: $moduleId" }
        val refreshHandler = synchronized(lock) {
            if (moduleId !in enabledModules) return
            val previousSelected = coordinator.state.value.selectedModuleId
            coordinator.state.value.activeAlert?.id?.let { activeId ->
                eventKeyByAlertId[activeId]?.let(::markEventDismissedLocked)
                alertNotifications.remove(activeId)
                eventKeyByAlertId.remove(activeId)?.let(notificationByEventKey::remove)
            }
            coordinator.dismissAllAlertsForUserAction()

            // Quando si esce manualmente da Acqua verso un altro modulo, rimuovi la notifica base Acqua
            // mantenendo però Acqua disponibile nel ciclo ⇄.
            if (previousSelected == MODULE_WATER && moduleId != MODULE_WATER) {
                baseNotifications.remove(MODULE_WATER)
                deferredBaseModules.remove(MODULE_WATER)
                pendingModuleIds.remove(MODULE_WATER)
            }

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
                render(forceNotify = true)
            }
            refreshHandler
        }
        refreshHandler?.invoke()
    }

    private fun markEventDismissedLocked(eventKey: String) {
        if (!dismissedEventKeySet.add(eventKey)) return
        dismissedEventKeys.addLast(eventKey)
        while (dismissedEventKeys.size > MAX_DISMISSED_EVENTS) {
            val oldest = dismissedEventKeys.removeFirst()
            dismissedEventKeySet.remove(oldest)
        }
    }

    private fun availableSwitchModulesLocked(): List<String> {
        val registered = coordinator.state.value.modules
        return MODULE_ORDER.filter { id ->
            id in enabledModules &&
                id in registered &&
                (id in baseNotifications || (id == MODULE_WATER && id in moduleRefreshHandlers))
        }
    }

    private fun render(forceNotify: Boolean = false) {
        val manager = notificationManager ?: return
        val currentState = coordinator.state.value
        val activeAlert = currentState.activeAlert
        if (activeAlert != null) {
            val notification = alertNotifications[activeAlert.id] ?: return
            if (forceNotify || notification !== lastRenderedNotification) {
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
            if (forceNotify || notification !== lastRenderedNotification) {
                manager.notify(HyperIslandCoordinator.NOTIFICATION_ID, notification)
                lastRenderedNotification = notification
            }
            lastRenderedModuleId = moduleId
            lastRenderedAlertId = null
        }
    }

    companion object {
        private const val MODULE_WATER = "water"
        private const val MAX_DISMISSED_EVENTS = 32
        private val MODULE_ORDER = listOf("lyrics", "football", "location", "water")
        private val MODULE_IDS = MODULE_ORDER.toSet()
        val shared = HyperIslandNotificationRouter()
    }
}