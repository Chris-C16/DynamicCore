package com.dynamiccore.core

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    @Volatile
    private var notificationManager: NotificationManager? = null
    private var appContext: Context? = null
    private var collectorScope: CoroutineScope? = null
    private var lastRenderedNotification: Notification? = null
    private var lastRenderedModuleId: String? = null
    private var lastRenderedAlertId: String? = null
    private var lastSyncAtMs: Long = 0L
    private var activeDurationJob: Job? = null
    private var activeDurationModuleId: String? = null
    private var postGoalHoldJob: Job? = null
    private var postGoalPreviousModuleId: String? = null
    private var manualPinnedModuleId: String? = null
    private val expiredFixedDurationModules = mutableSetOf<String>()
    @Volatile
    private var renderGeneration: Long = 0L
    private var borderSettlementJob: Job? = null
    private val lastRefreshDispatchedAtMs = mutableMapOf<String, Long>()
    private val notifyExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HyperIslandNotifyWorker").apply { isDaemon = true }
    }
    private val refreshExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HyperIslandRefreshWorker").apply { isDaemon = true }
    }
    private val notifyCoalesceLock = Any()
    private val pendingNonAlertNotify = mutableMapOf<String, DispatchOp.Notify>()
    private val notifyHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val notifyFlushRunnables = mutableMapOf<String, Runnable>()
    private val lastNonAlertDispatchMs = mutableMapOf<String, Long>()

    private sealed interface DispatchOp {
        data class Notify(
            val notification: Notification,
            val moduleLabel: String,
            val isAlert: Boolean,
            val reason: String = "unknown",
            val immediate: Boolean = false,
            val forceCleanReinflate: Boolean = false
        ) : DispatchOp
        data class Cancel(val moduleId: String) : DispatchOp
    }

    private val _isNotificationPosted = MutableStateFlow(false)
    val isNotificationPosted: StateFlow<Boolean> = _isNotificationPosted.asStateFlow()

    fun isIslandNotificationPosted(context: Context): Boolean {
        val manager = notificationManager
            ?: context.applicationContext.getSystemService(NotificationManager::class.java)
            ?: return false
        return runCatching {
            manager.activeNotifications.any { it.id == HyperIslandCoordinator.NOTIFICATION_ID }
        }.getOrDefault(false)
    }

    fun syncActiveIslandAsync(context: Context, forceRepublish: Boolean = false) {
        val appCtx = context.applicationContext
        refreshExecutor.execute {
            runCatching { syncActiveIsland(appCtx, forceRepublish) }.onFailure { err ->
                Log.e(TAG, "Errore syncActiveIslandAsync", err)
            }
        }
    }

    fun syncActiveIsland(context: Context, forceRepublish: Boolean = false) {
        val appCtx = context.applicationContext
        val actuallyPosted = isIslandNotificationPosted(appCtx)
        val shouldForce = forceRepublish || !actuallyPosted
        val nowMs = SystemClock.elapsedRealtime()

        val refreshPair: Pair<String, () -> Unit>? = synchronized(lock) {
            _isNotificationPosted.value = actuallyPosted
            if (!shouldForce && actuallyPosted) {
                return@synchronized null
            }
            if (forceRepublish && actuallyPosted && nowMs - lastSyncAtMs < SYNC_DEBOUNCE_MS) {
                return@synchronized null
            }
            lastSyncAtMs = nowMs

            val currentState = coordinator.state.value
            val lastSelected = DynamicCoreControlStore.getLastSelectedModule(appCtx)
            val livePriorityModule = pickLiveColdStartModuleLocked(currentState, lastSelected)

            val targetModule = livePriorityModule
                ?: currentState.selectedModuleId.takeIf { it in enabledModules && it in currentState.modules }
                ?: lastSelected?.takeIf { it in enabledModules && it in moduleRefreshHandlers }
                ?: availableSwitchModulesLocked().firstOrNull()
                ?: MODULE_ORDER.firstOrNull { it in enabledModules && it in moduleRefreshHandlers }
                ?: return@synchronized null

            if (livePriorityModule != null && currentState.selectedModuleId != livePriorityModule) {
                if (!actuallyPosted || currentState.selectedModuleId == MODULE_WATER || currentState.selectedModuleId == "weather") {
                    coordinator.setModuleAvailable(livePriorityModule, true)
                    coordinator.selectCompactModule(livePriorityModule, manualOverride = false)
                    coordinator.selectExpandedModule(livePriorityModule)
                }
            }

            val hasActiveAlert = currentState.activeAlert != null &&
                alertNotifications.containsKey(currentState.activeAlert?.id)
            if (hasActiveAlert) {
                lastRenderedNotification = null
                lastRenderedModuleId = null
                lastRenderedAlertId = null
                render(forceNotify = true, reason = "syncActive")
                return@synchronized null
            }

            val hasBase = targetModule in baseNotifications && targetModule !in deferredBaseModules
            if (hasBase) {
                pendingModuleIds.remove(targetModule)
                val alreadyActiveIdentical = actuallyPosted &&
                    lastRenderedModuleId == targetModule &&
                    lastRenderedAlertId == null &&
                    lastRenderedNotification === baseNotifications[targetModule]
                if (!alreadyActiveIdentical) {
                    lastRenderedNotification = null
                    lastRenderedModuleId = null
                    lastRenderedAlertId = null
                    render(forceNotify = true, reason = "syncActive")
                }
                moduleRefreshHandlers[targetModule]?.let { targetModule to it }
            } else if (targetModule == "lyrics" && lastSelected == "lyrics") {
                // Keep MUSIC selected while BitChordListenerService binds; do not fall back to WATER.
                pendingModuleIds.add("lyrics")
                coordinator.setModuleAvailable("lyrics", true)
                coordinator.selectCompactModule("lyrics", manualOverride = false)
                coordinator.selectExpandedModule("lyrics")
                moduleRefreshHandlers["lyrics"]?.let { "lyrics" to it }
            } else {
                pendingModuleIds.remove(targetModule)
                moduleRefreshHandlers[targetModule]?.let { targetModule to it }
            }
        }
        if (refreshPair != null) {
            dispatchRefresh(refreshPair.first, refreshPair.second, force = true)
        }
    }

    private fun pickLiveColdStartModuleLocked(state: HyperIslandState, lastSelected: String? = null): String? {
        val lyricsContent = state.moduleContent["lyrics"] as? IslandContent.Music
        val hasLyricsBase = "lyrics" in baseNotifications && "lyrics" !in deferredBaseModules
        if ("lyrics" in enabledModules && (lyricsContent?.isPlaying == true || hasLyricsBase)) {
            return "lyrics"
        }
        if ("football" in enabledModules &&
            (state.moduleContent.containsKey("football") || ("football" in baseNotifications && "football" !in deferredBaseModules))
        ) {
            return "football"
        }
        if ("location" in enabledModules && "location" in baseNotifications && "location" !in deferredBaseModules) {
            return "location"
        }
        if ("anti-reels" in enabledModules && "anti-reels" in baseNotifications && "anti-reels" !in deferredBaseModules) {
            return "anti-reels"
        }
        if ("lyrics" in enabledModules && lastSelected == "lyrics") {
            return "lyrics"
        }
        return null
    }

    fun initialize(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext
            val nm = context.applicationContext
                .getSystemService(NotificationManager::class.java)
            if (nm == null) {
                Log.w(TAG, "NotificationManager non disponibile durante initialize")
                return
            }
            notificationManager = nm
            collectorScope?.cancel()
            val errorHandler = CoroutineExceptionHandler { _, throwable ->
                Log.e(TAG, "Errore nel collector dello stato HyperIsland", throwable)
            }
            collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errorHandler).also { scope ->
                scope.launch {
                    var previousModules: List<String>? = null
                    coordinator.state.collect { state ->
                        val refreshPair = synchronized(lock) {
                            val modulesChanged = previousModules != null &&
                                previousModules != state.modules
                            previousModules = state.modules
                            if (state.activeAlert == null && alertNotifications.isNotEmpty()) {
                                alertNotifications.clear()
                                eventKeyByAlertId.clear()
                                notificationByEventKey.clear()
                            }
                            render(reason = "collector")
                            val activeModuleId = state.selectedModuleId
                            if (modulesChanged &&
                                activeModuleId in baseNotifications &&
                                activeModuleId !in deferredBaseModules &&
                                activeModuleId !in pendingModuleIds
                            ) {
                                moduleRefreshHandlers[activeModuleId]?.let { activeModuleId to it }
                            } else {
                                null
                            }
                        }
                        if (refreshPair != null) {
                            dispatchRefresh(refreshPair.first, refreshPair.second, force = false)
                        }
                    }
                }
            }
        }
    }

    fun setModuleEnabled(moduleId: String, enabled: Boolean) {
        if (moduleId !in MODULE_IDS) return
        val refreshPair: Pair<String, () -> Unit>? = synchronized(lock) {
            if (enabled) {
                enabledModules.add(moduleId)
                val lastSelected = appContext?.let { DynamicCoreControlStore.getLastSelectedModule(it) }
                val shouldBeAvailable = moduleId in baseNotifications ||
                    (moduleId == MODULE_WATER && lastSelected == MODULE_WATER)
                coordinator.setModuleAvailable(moduleId, shouldBeAvailable)
                if (moduleId != MODULE_WATER) {
                    moduleRefreshHandlers[moduleId]?.let { moduleId to it }
                } else {
                    null
                }
            } else {
                enabledModules.remove(moduleId)
                baseNotifications.remove(moduleId)
                deferredBaseModules.remove(moduleId)
                pendingModuleIds.remove(moduleId)
                expiredFixedDurationModules.remove(moduleId)
                if (manualPinnedModuleId == moduleId) manualPinnedModuleId = null
                if (activeDurationModuleId == moduleId) {
                    activeDurationJob?.cancel()
                    activeDurationJob = null
                    activeDurationModuleId = null
                }
                if (coordinator.state.value.activeAlert?.content?.moduleId == moduleId) {
                    coordinator.dismissActiveAlert()
                }
                coordinator.setModuleAvailable(moduleId, false)
                render(forceNotify = true, reason = "enable")
                null
            }
        }
        if (refreshPair != null) {
            dispatchRefresh(refreshPair.first, refreshPair.second, force = true)
        }
    }

    fun onModuleDurationChanged(moduleId: String, duration: IslandPillDuration) {
        synchronized(lock) {
            expiredFixedDurationModules.remove(moduleId)
            if (coordinator.state.value.selectedModuleId == moduleId && coordinator.state.value.activeAlert == null) {
                activeDurationModuleId = null
                activeDurationJob?.cancel()
                activeDurationJob = null
                if (duration == IslandPillDuration.NEVER) {
                    manualPinnedModuleId = moduleId
                } else if (manualPinnedModuleId == moduleId && duration == IslandPillDuration.AUTO) {
                    manualPinnedModuleId = null
                }
                scheduleModuleDurationLocked(moduleId)
            }
        }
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
        deferUntilSelected: Boolean = false,
        immediate: Boolean = false,
        forceCleanReinflate: Boolean = false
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
            val activeMissingBase = activeModuleId !in baseNotifications && activeModuleId !in pendingModuleIds
            val activeDuration = appContext?.let {
                if (activeModuleId.isNotBlank()) DynamicCoreControlStore.getPillDuration(it, activeModuleId)
                else IslandPillDuration.AUTO
            } ?: IslandPillDuration.AUTO
            val activeIsPinned = activeDuration == IslandPillDuration.NEVER ||
                activeDuration.durationMs != null ||
                (activeModuleId == manualPinnedModuleId && activeModuleId.isNotBlank())

            val incomingDuration = appContext?.let {
                DynamicCoreControlStore.getPillDuration(it, moduleId)
            } ?: IslandPillDuration.AUTO
            val stateNow = coordinator.state.value
            val incomingAutoScore = autoPriorityScoreLocked(moduleId, stateNow)
            val activeAutoScore = autoPriorityScoreLocked(activeModuleId, stateNow)
            val canPreemptAuto = !activeIsPinned &&
                activeModuleId != moduleId &&
                incomingDuration == IslandPillDuration.AUTO &&
                moduleId !in expiredFixedDurationModules &&
                !coordinator.shouldSuppressBaseNotificationUpdatesFor(moduleId) &&
                incomingAutoScore > activeAutoScore &&
                moduleId !in deferredBaseModules

            if (canPreemptAuto) {
                coordinator.setModuleAvailable(moduleId, true)
                coordinator.selectCompactModule(moduleId, manualOverride = false)
                coordinator.selectExpandedModule(moduleId)
                activeModuleId = moduleId
            } else if ((activeModuleId in deferredBaseModules || activeMissingBase) && moduleId !in deferredBaseModules) {
                val fallbackModuleId = pickBestAutoModuleLocked(stateNow, excludeModuleId = null)
                    ?: availableSwitchModulesLocked()
                        .firstOrNull { it !in deferredBaseModules && it in baseNotifications }
                    ?: moduleId
                coordinator.selectCompactModule(fallbackModuleId)
                activeModuleId = fallbackModuleId
            }

            val shouldRender = activeModuleId == moduleId &&
                moduleId !in deferredBaseModules &&
                !coordinator.shouldSuppressBaseNotificationUpdatesFor(moduleId)
            if (shouldRender) {
                render(
                    forceNotify = forceCleanReinflate,
                    reason = if (forceCleanReinflate) "cleanReinflate" else "submitBase",
                    immediate = immediate || forceCleanReinflate,
                    forceCleanReinflate = forceCleanReinflate
                )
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
            render(forceNotify = isStillActive, reason = "submitAlert")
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
            render(forceNotify = true, reason = "submitAlert")
        }
    }

    fun removeBase(moduleId: String) {
        val caller = Throwable().stackTrace.drop(1).take(5).joinToString(" <- ") { "${it.fileName}:${it.lineNumber}" }
        android.util.Log.e("Cancel7901", "removeBase($moduleId) caller=$caller")
        PillDiagnosticLog.log("REMOVE_BASE", "mod=$moduleId caller=$caller")
        synchronized(lock) {
            baseNotifications.remove(moduleId)
            deferredBaseModules.remove(moduleId)
            pendingModuleIds.remove(moduleId)
            val keepAvailable = moduleId == MODULE_WATER && moduleId in enabledModules
            coordinator.setModuleAvailable(moduleId, keepAvailable)
            render(forceNotify = true, reason = "removeBase")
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
            cancelPostGoalHoldLocked()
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
                if (refreshHandler == null) {
                    Log.w(TAG, "Nessun refresh handler registrato per il modulo $moduleId")
                    return
                }
                pendingModuleIds.add(moduleId)
            } else {
                pendingModuleIds.remove(moduleId)
            }
            deferredBaseModules.remove(moduleId)
            expiredFixedDurationModules.remove(moduleId)
            manualPinnedModuleId = moduleId
            coordinator.autoRevertManualLock = false
            activeDurationModuleId = null
            activeDurationJob?.cancel()
            activeDurationJob = null
            coordinator.setModuleAvailable(moduleId, true)
            coordinator.selectCompactModule(moduleId, manualOverride = true)
            coordinator.selectExpandedModule(moduleId)
            appContext?.let { DynamicCoreControlStore.setLastSelectedModule(it, moduleId) }
            if (hasBaseNotification) {
                render(forceNotify = true, reason = "switch")
            }
            refreshHandler
        }
        if (refreshHandler != null) {
            dispatchRefresh(moduleId, refreshHandler, force = true)
        }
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

    /**
     * Punteggio di priorità per la modalità "Automatico":
     * 1. Moduli live ad alta dinamicità (Partita live = 100, Musica in play = 95)
     * 2. Moduli contestuali con stato/eventi rilevanti (Meteo pioggia = 70 / Meteo = 50, Anti-Reels attivo = 60 / pausa = 35)
     * 3. Moduli di routine (Luoghi = 30/20, Acqua = 25/15, Tracker = 20)
     * I moduli spenti ottengono 0 e non entrano mai in rotazione.
     */
    private fun autoPriorityScoreLocked(moduleId: String, state: HyperIslandState): Int =
        if (moduleId !in enabledModules) 0
        else computeAutoPriorityScore(moduleId, state, hasBaseNotification = moduleId in baseNotifications)

    private fun pickBestAutoModuleLocked(
        state: HyperIslandState,
        excludeModuleId: String?
    ): String? {
        val candidates = availableSwitchModulesLocked().filter { id ->
            id != excludeModuleId && id in baseNotifications && id !in deferredBaseModules
        }
        return candidates.maxByOrNull { autoPriorityScoreLocked(it, state) }
    }

    fun cancelPostGoalHold() {
        synchronized(lock) {
            cancelPostGoalHoldLocked()
        }
    }

    private fun cancelPostGoalHoldLocked() {
        postGoalHoldJob?.cancel()
        postGoalHoldJob = null
        postGoalPreviousModuleId = null
    }

    fun schedulePostGoalHold(durationMs: Long = 5_000L) {
        val refreshPair: Pair<String, () -> Unit>? = synchronized(lock) {
            if ("football" !in enabledModules || "football" !in baseNotifications) return
            val currentSelected = coordinator.state.value.selectedModuleId
            if (currentSelected != "football") {
                postGoalPreviousModuleId = currentSelected
            }
            postGoalHoldJob?.cancel()
            deferredBaseModules.remove("football")
            coordinator.setModuleAvailable("football", true)
            coordinator.selectCompactModule("football", manualOverride = false)
            coordinator.selectExpandedModule("football")
            render(forceNotify = true, reason = "switch")
            postGoalHoldJob = collectorScope?.launch {
                delay(durationMs)
                releasePostGoalHold()
            }
            null
        }
        refreshPair?.second?.invoke()
    }

    private fun releasePostGoalHold() {
        val refreshPair: Pair<String, () -> Unit>? = synchronized(lock) {
            postGoalHoldJob = null
            val target = postGoalPreviousModuleId
            postGoalPreviousModuleId = null
            val currentState = coordinator.state.value
            if (currentState.selectedModuleId != "football" || currentState.activeAlert != null) {
                return@synchronized null
            }
            if (manualPinnedModuleId == "football") {
                return@synchronized null
            }
            val nextModuleId = target?.takeIf {
                it != "football" && it in enabledModules && it in baseNotifications
            } ?: pickBestAutoModuleLocked(currentState, excludeModuleId = "football")
                ?: return@synchronized null
            deferredBaseModules.remove(nextModuleId)
            coordinator.setModuleAvailable(nextModuleId, true)
            coordinator.selectCompactModule(nextModuleId, manualOverride = false)
            coordinator.selectExpandedModule(nextModuleId)
            appContext?.let { DynamicCoreControlStore.setLastSelectedModule(it, nextModuleId) }
            render(forceNotify = true, reason = "duration")
            moduleRefreshHandlers[nextModuleId]?.let { nextModuleId to it }
        }
        if (refreshPair != null) {
            dispatchRefresh(refreshPair.first, refreshPair.second, force = true)
        }
    }

    private fun scheduleModuleDurationLocked(moduleId: String) {
        val ctx = appContext ?: return
        val duration = DynamicCoreControlStore.getPillDuration(ctx, moduleId)
        val durationMs = duration.durationMs
        if (durationMs == null || duration == IslandPillDuration.NEVER) {
            activeDurationJob?.cancel()
            activeDurationJob = null
            activeDurationModuleId = null
            return
        }
        if (activeDurationModuleId == moduleId && activeDurationJob?.isActive == true) {
            return
        }
        activeDurationJob?.cancel()
        activeDurationModuleId = moduleId
        activeDurationJob = collectorScope?.launch {
            delay(durationMs)
            onDurationExpired(moduleId)
        }
    }

    private fun onDurationExpired(moduleId: String) {
        val refreshPair: Pair<String, () -> Unit>? = synchronized(lock) {
            if (activeDurationModuleId != moduleId) return@synchronized null
            activeDurationModuleId = null
            activeDurationJob = null
            val currentState = coordinator.state.value
            if (currentState.selectedModuleId != moduleId || currentState.activeAlert != null) return@synchronized null
            if (manualPinnedModuleId == moduleId) manualPinnedModuleId = null
            expiredFixedDurationModules.add(moduleId)

            val nextModuleId = pickBestAutoModuleLocked(currentState, excludeModuleId = moduleId)
            if (nextModuleId != null) {
                deferredBaseModules.remove(nextModuleId)
                coordinator.setModuleAvailable(nextModuleId, true)
                coordinator.selectCompactModule(nextModuleId, manualOverride = false)
                coordinator.selectExpandedModule(nextModuleId)
                appContext?.let { DynamicCoreControlStore.setLastSelectedModule(it, nextModuleId) }
                render(forceNotify = true)
                moduleRefreshHandlers[nextModuleId]?.let { nextModuleId to it }
            } else {
                // Nessun altro modulo attivo: rimuovi la notifica temporanea dalla pillola
                // mantenendo il modulo disponibile in Hub e Impostazioni.
                baseNotifications.remove(moduleId)
                deferredBaseModules.remove(moduleId)
                pendingModuleIds.remove(moduleId)
                render(forceNotify = true, reason = "duration")
                null
            }
        }
        if (refreshPair != null) {
            dispatchRefresh(refreshPair.first, refreshPair.second, force = true)
        }
    }

    private fun dispatchRefresh(moduleId: String, handler: () -> Unit, force: Boolean) {
        val nowMs = SystemClock.elapsedRealtime()
        val shouldRun = synchronized(lock) {
            val prev = lastRefreshDispatchedAtMs[moduleId] ?: 0L
            if (!force && nowMs - prev < REFRESH_COOLDOWN_MS) {
                false
            } else {
                lastRefreshDispatchedAtMs[moduleId] = nowMs
                true
            }
        }
        if (!shouldRun) return
        refreshExecutor.execute {
            runCatching { handler.invoke() }.onFailure { err ->
                Log.e(TAG, "Errore refresh asincrono per modulo=$moduleId", err)
            }
        }
    }

    private fun clearPendingNonAlertLocked(exceptModuleLabel: String? = null, clearTimestamps: Boolean = false) {
        val keys = if (exceptModuleLabel == null) {
            (pendingNonAlertNotify.keys + notifyFlushRunnables.keys).toList()
        } else {
            (pendingNonAlertNotify.keys + notifyFlushRunnables.keys).filter { it != exceptModuleLabel }
        }
        for (key in keys) {
            pendingNonAlertNotify.remove(key)
            notifyFlushRunnables.remove(key)?.let { notifyHandler.removeCallbacks(it) }
            if (clearTimestamps) {
                lastNonAlertDispatchMs.remove(key)
            }
        }
    }

    private fun enqueueNotificationDispatch(manager: NotificationManager, op: DispatchOp) {
        if (op is DispatchOp.Notify && !op.isAlert) {
            if (op.immediate) {
                synchronized(notifyCoalesceLock) {
                    clearPendingNonAlertLocked(exceptModuleLabel = null)
                    lastNonAlertDispatchMs[op.moduleLabel] = SystemClock.elapsedRealtime()
                }
                dispatchImmediate(manager, op)
                return
            }
            var immediateOp: DispatchOp.Notify? = null
            synchronized(notifyCoalesceLock) {
                clearPendingNonAlertLocked(exceptModuleLabel = op.moduleLabel)
                val now = SystemClock.elapsedRealtime()
                val lastSent = lastNonAlertDispatchMs[op.moduleLabel] ?: 0L
                val elapsed = now - lastSent
                if (elapsed >= BASE_NOTIFY_COALESCE_MS && !notifyFlushRunnables.containsKey(op.moduleLabel)) {
                    lastNonAlertDispatchMs[op.moduleLabel] = now
                    pendingNonAlertNotify.remove(op.moduleLabel)
                    immediateOp = op
                } else {
                    pendingNonAlertNotify[op.moduleLabel] = op
                    if (!notifyFlushRunnables.containsKey(op.moduleLabel)) {
                        val waitMs = (BASE_NOTIFY_COALESCE_MS - elapsed).coerceIn(15L, BASE_NOTIFY_COALESCE_MS)
                        val runnable = Runnable {
                            val flushed = synchronized(notifyCoalesceLock) {
                                notifyFlushRunnables.remove(op.moduleLabel)
                                val next = pendingNonAlertNotify.remove(op.moduleLabel)
                                if (next != null) {
                                    lastNonAlertDispatchMs[op.moduleLabel] = SystemClock.elapsedRealtime()
                                }
                                next
                            }
                            if (flushed != null) {
                                dispatchImmediate(manager, flushed)
                            }
                        }
                        notifyFlushRunnables[op.moduleLabel] = runnable
                        notifyHandler.postDelayed(runnable, waitMs)
                    }
                }
            }
            immediateOp?.let { dispatchImmediate(manager, it) }
            return
        }
        synchronized(notifyCoalesceLock) {
            clearPendingNonAlertLocked(
                exceptModuleLabel = null,
                clearTimestamps = op is DispatchOp.Cancel
            )
        }
        dispatchImmediate(manager, op)
    }

    private fun dispatchImmediate(manager: NotificationManager, op: DispatchOp) {
        notifyExecutor.execute {
            when (op) {
                is DispatchOp.Notify -> runCatching {
                    val sizeBytes = runCatching {
                        val p = android.os.Parcel.obtain()
                        try {
                            op.notification.writeToParcel(p, 0)
                            p.dataSize()
                        } finally {
                            p.recycle()
                        }
                    }.getOrDefault(-1)
                    logIslandEvent("NOTIFY", "mod=${op.moduleLabel} alert=${op.isAlert}")
                    PillDiagnosticLog.log(
                        "NOTIFY",
                        "mod=${op.moduleLabel} kb=${if (sizeBytes >= 0) sizeBytes / 1024 else -1} ch=${op.notification.channelId} alert=${op.isAlert} gen=$renderGeneration reason=${op.reason}"
                    )
                    try {
                        if (op.forceCleanReinflate) {
                            logIslandEvent("REINFLATE", "mod=${op.moduleLabel}")
                            PillDiagnosticLog.log("REINFLATE", "id=7901 mod=${op.moduleLabel} gen=$renderGeneration")
                            runCatching { manager.cancel(HyperIslandCoordinator.NOTIFICATION_ID) }
                        }
                        manager.notify(HyperIslandCoordinator.NOTIFICATION_ID, op.notification)
                    } catch (t: Throwable) {
                        PillDiagnosticLog.log("ERR", "notify failed: ${t.javaClass.simpleName}: ${t.message}")
                        throw t
                    }
                }.onFailure { err ->
                    Log.e(
                        TAG,
                        if (op.isAlert) "Impossibile pubblicare alert ${op.moduleLabel}" else "Impossibile pubblicare notifica base per modulo=${op.moduleLabel}",
                        err
                    )
                    if (!op.isAlert && _isNotificationPosted.value) {
                        Log.e(
                            TAG,
                            "Skip fallback standard per non distruggere HyperIsland attiva (modulo=${op.moduleLabel})",
                            err
                        )
                    } else {
                        val ctx = appContext
                        if (ctx != null) {
                            runCatching {
                                val lyricsTrackTitle = if (op.moduleLabel == "lyrics") {
                                    (coordinator.state.value.moduleContent["lyrics"] as? IslandContent.Music)
                                        ?.title?.takeIf { it.isNotBlank() }
                                } else {
                                    null
                                }
                                val title = op.notification.extras?.getCharSequence(Notification.EXTRA_TITLE)
                                    ?.takeIf { it.isNotBlank() }
                                    ?: lyricsTrackTitle
                                    ?: "DynamicCore"
                                val text = op.notification.extras?.getCharSequence(Notification.EXTRA_TEXT) ?: "Servizio attivo"
                                val fallback = Notification.Builder(ctx, op.notification.channelId)
                                    .setSmallIcon(op.notification.smallIcon)
                                    .setContentTitle(title)
                                    .setContentText(text)
                                    .setContentIntent(op.notification.contentIntent)
                                    .setOnlyAlertOnce(true)
                                    .setShowWhen(false)
                                    .setOngoing((op.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
                                    .setCategory(op.notification.category ?: Notification.CATEGORY_SERVICE)
                                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                                    .build()
                                manager.notify(HyperIslandCoordinator.NOTIFICATION_ID, fallback)
                            }.onFailure { fallbackErr ->
                                Log.e(TAG, "Fallback notifica standard fallito per modulo=${op.moduleLabel}", fallbackErr)
                            }
                        }
                    }
                }
                is DispatchOp.Cancel -> runCatching {
                    val caller = Throwable().stackTrace.drop(1).take(6).joinToString(" <- ") { "${it.fileName}:${it.lineNumber}" }
                    android.util.Log.e("Cancel7901", "manager.cancel(7901) mod=${op.moduleId} caller=$caller")
                    logIslandEvent("CANCEL", "mod=${op.moduleId}")
                    PillDiagnosticLog.log("CANCEL", "id=7901 mod=${op.moduleId} caller=$caller")
                    manager.cancel(HyperIslandCoordinator.NOTIFICATION_ID)
                }.onFailure { err ->
                    Log.w(TAG, "Impossibile cancellare notifica isola per ${op.moduleId}", err)
                }
            }
        }
    }

    /**
     * Su HyperOS 4 la prima pubblicazione o il cambio canale/modulo in-place su NOTIFICATION_ID
     * viene spesso finalizzato meglio con un ri-applica immediato sul container Focus già espanso/agganciato
     * (equivalente automatico del tap su un pulsante della pillola, senza bisogno di click manuali).
     */
    private fun scheduleAutoBorderSettlementLocked(moduleId: String?, expectedGeneration: Long) {
        borderSettlementJob?.cancel()
        if (moduleId.isNullOrBlank() || moduleId == "lyrics") {
            borderSettlementJob = null
            return
        }
        val scope = collectorScope ?: return
        borderSettlementJob = scope.launch {
            delay(AUTO_BORDER_SETTLEMENT_DELAY_MS)
            var handlerToInvoke: (() -> Unit)? = null
            val manager = notificationManager ?: return@launch
            val notifToRepublish = synchronized(lock) {
                val currentState = coordinator.state.value
                if (currentState.activeAlert != null || currentState.selectedModuleId != moduleId) {
                    return@launch
                }
                handlerToInvoke = if (moduleId == "lyrics") null else moduleRefreshHandlers[moduleId]
                baseNotifications[moduleId]
            }
            if (notifToRepublish != null) {
                // Ri-applica subito la notifica sul container Focus già attivo per fissare il bordo traslucido su HyperOS 4
                enqueueNotificationDispatch(
                    manager,
                    DispatchOp.Notify(notifToRepublish, moduleId, isAlert = false, reason = "borderSettle")
                )
            }
            if (handlerToInvoke != null) {
                dispatchRefresh(moduleId, handlerToInvoke!!, force = true)
            }
        }
    }

    private fun render(
        forceNotify: Boolean = false,
        reason: String = "unknown",
        immediate: Boolean = false,
        forceCleanReinflate: Boolean = false
    ) {
        val manager = notificationManager ?: return
        val currentState = coordinator.state.value
        val activeAlert = currentState.activeAlert
        if (activeAlert != null) {
            val notification = alertNotifications[activeAlert.id] ?: return
            val channelChanged = lastRenderedNotification?.channelId != notification.channelId
            val alertChanged = lastRenderedAlertId != activeAlert.id
            if (forceNotify || channelChanged || notification !== lastRenderedNotification) {
                renderGeneration++
                lastRenderedNotification = notification
                // Aggiorna in-place sullo stesso NOTIFICATION_ID su worker ordinato senza bloccare lock/MainThread
                enqueueNotificationDispatch(
                    manager,
                    DispatchOp.Notify(notification, activeAlert.id, isAlert = true, reason = reason)
                )
            }
            if (alertChanged || channelChanged) {
                borderSettlementJob?.cancel()
                borderSettlementJob = null
            }
            _isNotificationPosted.value = true
            lastRenderedModuleId = null
            lastRenderedAlertId = activeAlert.id
        } else {
            val moduleId = currentState.selectedModuleId
            if (moduleId in deferredBaseModules || moduleId in pendingModuleIds) return
            val notification = baseNotifications[moduleId]
            if (notification == null) {
                borderSettlementJob?.cancel()
                borderSettlementJob = null
                renderGeneration++
                enqueueNotificationDispatch(manager, DispatchOp.Cancel(moduleId))
                _isNotificationPosted.value = false
                lastRenderedNotification = null
                lastRenderedModuleId = null
                lastRenderedAlertId = null
                return
            }
            val channelChanged = lastRenderedNotification?.channelId != notification.channelId
            val moduleChanged = lastRenderedModuleId != moduleId
            val isDuplicateLyricsNotify = moduleId == "lyrics" &&
                _isNotificationPosted.value &&
                !channelChanged &&
                !moduleChanged &&
                notification === lastRenderedNotification
            val needsPublish = !isDuplicateLyricsNotify &&
                (forceNotify || channelChanged || notification !== lastRenderedNotification)
            val currentGen = if (needsPublish) {
                renderGeneration += 1
                lastRenderedNotification = notification
                enqueueNotificationDispatch(
                    manager,
                    DispatchOp.Notify(
                        notification = notification,
                        moduleLabel = moduleId,
                        isAlert = false,
                        reason = reason,
                        immediate = immediate,
                        forceCleanReinflate = forceCleanReinflate
                    )
                )
                renderGeneration
            } else {
                renderGeneration
            }
            val isFirstOrSwitched = lastRenderedModuleId == null || moduleChanged || channelChanged
            _isNotificationPosted.value = true
            lastRenderedModuleId = moduleId
            lastRenderedAlertId = null
            scheduleModuleDurationLocked(moduleId)
            if (isFirstOrSwitched) {
                scheduleAutoBorderSettlementLocked(moduleId, currentGen)
            }
        }
    }

    companion object {
        private const val TAG = "HyperIslandRouter"
        private const val MODULE_WATER = "water"
        private const val MAX_DISMISSED_EVENTS = 32
        private const val SYNC_DEBOUNCE_MS = 1_500L
        private const val REFRESH_COOLDOWN_MS = 350L
        private const val AUTO_BORDER_SETTLEMENT_DELAY_MS = 320L
        private const val BASE_NOTIFY_COALESCE_MS = 140L
        private val eventLogLock = Any()
        private val eventLogBuffer = ArrayDeque<String>()
        private val eventTimeFormat = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
        private val _recentEvents = MutableStateFlow<List<String>>(emptyList())
        val recentEvents: StateFlow<List<String>> = _recentEvents.asStateFlow()

        fun logIslandEvent(tag: String, detail: String) {
            synchronized(eventLogLock) {
                val stamp = eventTimeFormat.format(java.util.Date())
                val line = "$stamp [$tag]$detail"
                eventLogBuffer.addFirst(line)
                while (eventLogBuffer.size > 15) eventLogBuffer.removeLast()
                _recentEvents.value = eventLogBuffer.toList()
            }
        }
        private val MODULE_ORDER = listOf("lyrics", "football", "location", "water", "weather", "tracker", "anti-reels")
        private val MODULE_IDS = MODULE_ORDER.toSet()
        val shared = HyperIslandNotificationRouter(
            coordinator = HyperIslandCoordinator.shared.apply {
                autoRevertManualLock = false
            }
        )
    }
}

internal fun computeAutoPriorityScore(
    moduleId: String,
    state: HyperIslandState,
    hasBaseNotification: Boolean
): Int {
    if (moduleId.isBlank()) return 0
    val content = state.moduleContent[moduleId]
    return when (moduleId) {
        "lyrics" -> when {
            (content as? IslandContent.Music)?.isPlaying == true -> 110
            content != null || hasBaseNotification -> 90
            else -> 10
        }
        "football" -> if (content is IslandContent.Match) 85 else 10
        "weather" -> {
            val custom = content as? IslandContent.Custom
            val rain = custom?.details?.any { it.contains("Pioggia prevista", ignoreCase = true) } == true
            if (rain) 70 else 50
        }
        "anti-reels" -> {
            val custom = content as? IslandContent.Custom
            val paused = custom?.title?.contains("Pausa", ignoreCase = true) == true
            if (paused) 35 else 60
        }
        "location" -> {
            val loc = content as? IslandContent.Location
            if (loc != null && loc.title.contains("attivo", ignoreCase = true)) 30 else 20
        }
        "water" -> if (hasBaseNotification) 25 else 15
        "tracker" -> 20
        else -> 10
    }
}