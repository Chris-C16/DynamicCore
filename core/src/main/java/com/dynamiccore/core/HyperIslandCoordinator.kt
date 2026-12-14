package com.dynamiccore.core

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.PriorityQueue
import java.util.UUID

data class HyperIslandState(
    val modules: List<String> = emptyList(),
    val selectedModuleId: String = "",
    val expandedModuleId: String = "",
    val moduleContent: Map<String, IslandContent> = emptyMap(),
    val activeAlert: IslandAlert? = null
) {
    val compactContent: IslandContent?
        get() = activeAlert?.content ?: moduleContent[selectedModuleId]

    val expandedContent: IslandContent?
        get() = moduleContent[expandedModuleId]
}

class HyperIslandCoordinator(
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, t -> Log.e("HyperIslandCoord", "Errore alert coroutine", t) }
    ),
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private data class QueuedAlert(val alert: IslandAlert, val sequence: Long)

    private val lock = Any()
    private val queue = PriorityQueue<QueuedAlert>(
        compareByDescending<QueuedAlert> { it.alert.priority }.thenBy { it.sequence }
    )
    private var sequence = 0L
    private var activeAlertJob: Job? = null
    private var activeAlertEndsAt = 0L
    private var manualOverrideModuleId: String? = null
    private var manualOverrideUntilMs = 0L
    @Volatile
    var autoRevertManualLock: Boolean = true
    private var registeredModuleIds = listOf("lyrics", "football", "location", "water", "weather", "tracker", "anti-reels")
    private val availableModuleIds = linkedSetOf<String>()
    private val mutableState = MutableStateFlow(HyperIslandState())
    val state: StateFlow<HyperIslandState> = mutableState.asStateFlow()

    fun registerModules(modules: List<IslandModule>) {
        require(modules.map { it.id }.distinct().size == modules.size) {
            "Island module ids must be unique"
        }
        synchronized(lock) {
            val ids = modules.map { it.id }
            val current = mutableState.value
            registeredModuleIds = ids
            availableModuleIds.retainAll(ids.toSet())
            if (manualOverrideModuleId !in availableModuleIds) {
                manualOverrideModuleId = null
                manualOverrideUntilMs = 0L
            }
            val available = ids.filter(availableModuleIds::contains)
            val selected = current.selectedModuleId.takeIf(available::contains)
                ?: available.firstOrNull().orEmpty()
            val expanded = current.expandedModuleId.takeIf(available::contains) ?: selected
            mutableState.value = current.copy(
                modules = available,
                selectedModuleId = selected,
                expandedModuleId = expanded
            )
        }
    }

    fun updateBase(content: IslandContent, markAvailable: Boolean = true) {
        synchronized(lock) {
            if (markAvailable) {
                availableModuleIds.add(content.moduleId)
            }
            val available = registeredModuleIds.filter(availableModuleIds::contains)
            val current = mutableState.value
            mutableState.value = mutableState.value.copy(
                modules = available,
                selectedModuleId = current.selectedModuleId.takeIf(available::contains)
                    ?: available.firstOrNull().orEmpty(),
                expandedModuleId = current.expandedModuleId.takeIf(available::contains)
                    ?: available.firstOrNull().orEmpty(),
                moduleContent = current.moduleContent + (content.moduleId to content)
            )
        }
    }

    fun clearModuleContent(moduleId: String) {
        synchronized(lock) {
            mutableState.value = mutableState.value.copy(
                moduleContent = mutableState.value.moduleContent - moduleId
            )
        }
    }

    fun setModuleAvailable(moduleId: String, available: Boolean) {
        synchronized(lock) {
            if (moduleId !in registeredModuleIds) return
            if (available) {
                availableModuleIds.add(moduleId)
            } else {
                availableModuleIds.remove(moduleId)
                if (manualOverrideModuleId == moduleId) {
                    manualOverrideModuleId = null
                    manualOverrideUntilMs = 0L
                }
            }
            val modules = registeredModuleIds.filter(availableModuleIds::contains)
            val current = mutableState.value
            val selected = current.selectedModuleId.takeIf(modules::contains)
                ?: modules.firstOrNull().orEmpty()
            mutableState.value = current.copy(
                modules = modules,
                selectedModuleId = selected,
                expandedModuleId = current.expandedModuleId.takeIf(modules::contains) ?: selected,
                moduleContent = if (available) current.moduleContent
                    else current.moduleContent - moduleId
            )
        }
    }

    fun nextAvailableModuleId(currentModuleId: String): String? {
        synchronized(lock) {
            val modules = mutableState.value.modules
            if (modules.size < 2) return null
            val currentIndex = registeredModuleIds.indexOf(currentModuleId)
            return modules.firstOrNull {
                registeredModuleIds.indexOf(it) > currentIndex
            } ?: modules.first()
        }
    }

    fun selectCompactModule(moduleId: String, manualOverride: Boolean = false) {
        synchronized(lock) {
            if (moduleId in mutableState.value.modules) {
                mutableState.value = mutableState.value.copy(selectedModuleId = moduleId)
                if (manualOverride) {
                    manualOverrideModuleId = moduleId
                    manualOverrideUntilMs = elapsedRealtimeMs() + MANUAL_SELECTION_LOCK_MS
                }
            }
        }
    }

    fun shouldSuppressBaseNotificationUpdates(): Boolean = synchronized(lock) {
        val now = elapsedRealtimeMs()
        if (manualOverrideUntilMs > 0L && now >= manualOverrideUntilMs) {
            val expiredModuleId = manualOverrideModuleId
            manualOverrideModuleId = null
            manualOverrideUntilMs = 0L
            if (autoRevertManualLock &&
                expiredModuleId in setOf("football", "location") &&
                "lyrics" in mutableState.value.modules &&
                mutableState.value.selectedModuleId == expiredModuleId
            ) {
                mutableState.value = mutableState.value.copy(selectedModuleId = "lyrics")
            }
        }
        mutableState.value.activeAlert != null ||
            (manualOverrideModuleId != null && now < manualOverrideUntilMs)
    }

    fun shouldSuppressBaseNotificationUpdatesFor(moduleId: String): Boolean = synchronized(lock) {
        val suppressed = shouldSuppressBaseNotificationUpdates()
        if (!suppressed) return false
        if (mutableState.value.activeAlert != null) return true
        // Blocca gli altri moduli in background, MA lascia sempre passare gli aggiornamenti del modulo attivo
        moduleId != mutableState.value.selectedModuleId
    }

    fun selectExpandedModule(moduleId: String) {
        synchronized(lock) {
            if (moduleId in mutableState.value.modules) {
                mutableState.value = mutableState.value.copy(expandedModuleId = moduleId)
            }
        }
    }

    fun dismissActiveAlert() {
        synchronized(lock) {
            activeAlertJob?.cancel()
            activateNextOrRestore(System.currentTimeMillis())
        }
    }

    fun dismissAllAlertsForUserAction() {
        synchronized(lock) {
            activeAlertJob?.cancel()
            activeAlertJob = null
            activeAlertEndsAt = 0L
            queue.clear()
            mutableState.value = mutableState.value.copy(activeAlert = null)
        }
    }

    fun enqueueAlert(
        content: IslandContent.Alert,
        priority: Int,
        durationMs: Long
    ): String {
        require(durationMs > 0) { "Alert duration must be positive" }
        val alert = IslandAlert(UUID.randomUUID().toString(), content, priority, durationMs)
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val active = mutableState.value.activeAlert
            if (active == null) {
                activate(alert, now)
            } else if (priority >= active.priority) {
                val remaining = activeAlertEndsAt - now
                if (remaining > 0 && active.content.moduleId != content.moduleId) {
                    queue.add(QueuedAlert(active.copy(durationMs = remaining), sequence++))
                }
                activate(alert, now)
            } else {
                queue.add(QueuedAlert(alert, sequence++))
            }
        }
        return alert.id
    }

    private fun activate(alert: IslandAlert, nowMs: Long) {
        activeAlertJob?.cancel()
        activeAlertEndsAt = nowMs + alert.durationMs
        mutableState.value = mutableState.value.copy(activeAlert = alert)
        activeAlertJob = scope.launch {
            delay(alert.durationMs)
            synchronized(lock) {
                if (mutableState.value.activeAlert?.id == alert.id) {
                    activateNextOrRestore(System.currentTimeMillis())
                }
            }
        }
    }

    private fun activateNextOrRestore(nowMs: Long) {
        while (queue.isNotEmpty()) {
            val next = queue.remove().alert
            activate(next.copy(createdAtMs = nowMs), nowMs)
            return
        }
        activeAlertJob = null
        activeAlertEndsAt = 0L
        mutableState.value = mutableState.value.copy(activeAlert = null)
    }

    companion object {
        private const val MANUAL_SELECTION_LOCK_MS = 60_000L
        const val ALERT_PRIORITY_GOAL = 130
        const val ALERT_PRIORITY_LOCATION = 100
        const val ALERT_PRIORITY_MATCH = 80
        const val ALERT_PRIORITY_INFO = 40
        const val ALERT_PRIORITY_ALERT = 120
        const val NOTIFICATION_ID = 7901

        val shared by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { HyperIslandCoordinator() }
    }
}
