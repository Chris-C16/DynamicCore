package com.dynamiccore.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

data class SmartAutomationsState(
    val pauseWaterDuringLiveMatch: Boolean = false,
    val quietWaterOutsideHome: Boolean = false
)

object DynamicCoreControlStore {
    private const val PREFS_NAME = "dynamiccore_control_prefs"
    private const val KEY_MODULE_PREFIX = "module_enabled_"
    private const val KEY_PAUSE_WATER_MATCH = "auto_pause_water_live_match"
    private const val KEY_QUIET_WATER_OUTSIDE_HOME = "auto_quiet_water_outside_home"
    private const val KEY_OUTSIDE_HOME_KNOWN = "signal_outside_home_known"
    private const val KEY_OUTSIDE_HOME_VALUE = "signal_outside_home_value"
    private const val KEY_WAKEUPS_PREFIX = "diag_wakeups_"
    private const val WINDOW_24H_MS = 24L * 60L * 60L * 1000L
    private const val MAX_WAKEUP_EVENTS = 240

    val ALL_MODULE_IDS = listOf("lyrics", "football", "location", "water")

    private val lock = Any()

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _enabledModules = MutableStateFlow(ALL_MODULE_IDS.toSet())
    val enabledModules: StateFlow<Set<String>> = _enabledModules.asStateFlow()

    private val _automations = MutableStateFlow(SmartAutomationsState())
    val automations: StateFlow<SmartAutomationsState> = _automations.asStateFlow()

    private val _liveMatchActive = MutableStateFlow(false)
    val liveMatchActive: StateFlow<Boolean> = _liveMatchActive.asStateFlow()

    private val _outsideHomeGeofence = MutableStateFlow<Boolean?>(null)
    val outsideHomeGeofence: StateFlow<Boolean?> = _outsideHomeGeofence.asStateFlow()

    private val _wakeups24h = MutableStateFlow<Map<String, Int>>(emptyMap())
    val wakeups24h: StateFlow<Map<String, Int>> = _wakeups24h.asStateFlow()

    fun init(context: Context): SharedPreferences {
        prefs?.let { return it }
        return synchronized(lock) {
            prefs?.let { return@synchronized it }
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _enabledModules.value = ALL_MODULE_IDS.filter { id ->
                sp.getBoolean("$KEY_MODULE_PREFIX$id", true)
            }.toSet()
            _automations.value = SmartAutomationsState(
                pauseWaterDuringLiveMatch = sp.getBoolean(KEY_PAUSE_WATER_MATCH, false),
                quietWaterOutsideHome = sp.getBoolean(KEY_QUIET_WATER_OUTSIDE_HOME, false)
            )
            _outsideHomeGeofence.value = if (sp.getBoolean(KEY_OUTSIDE_HOME_KNOWN, false)) {
                sp.getBoolean(KEY_OUTSIDE_HOME_VALUE, false)
            } else {
                null
            }
            _wakeups24h.value = computeWakeups24hLocked(sp, System.currentTimeMillis())
            sp
        }
    }

    fun isModuleEnabled(context: Context, moduleId: String): Boolean {
        init(context)
        return moduleId in _enabledModules.value
    }

    fun setModuleEnabled(context: Context, moduleId: String, enabled: Boolean) {
        if (moduleId !in ALL_MODULE_IDS) return
        val sp = init(context)
        synchronized(lock) {
            sp.edit().putBoolean("$KEY_MODULE_PREFIX$moduleId", enabled).apply()
            _enabledModules.value = if (enabled) {
                _enabledModules.value + moduleId
            } else {
                _enabledModules.value - moduleId
            }
        }
        HyperIslandNotificationRouter.shared.setModuleEnabled(moduleId, enabled)
    }

    fun applyEnabledModules(context: Context, enabledMap: Map<String, Boolean>) {
        val sp = init(context)
        synchronized(lock) {
            val editor = sp.edit()
            val updated = _enabledModules.value.toMutableSet()
            ALL_MODULE_IDS.forEach { id ->
                val value = enabledMap[id] ?: return@forEach
                editor.putBoolean("$KEY_MODULE_PREFIX$id", value)
                if (value) updated.add(id) else updated.remove(id)
            }
            editor.apply()
            _enabledModules.value = updated
        }
        ALL_MODULE_IDS.forEach { id ->
            val value = enabledMap[id] ?: return@forEach
            HyperIslandNotificationRouter.shared.setModuleEnabled(id, value)
        }
    }

    fun setPauseWaterDuringLiveMatch(context: Context, enabled: Boolean) {
        val sp = init(context)
        synchronized(lock) {
            sp.edit().putBoolean(KEY_PAUSE_WATER_MATCH, enabled).apply()
            _automations.value = _automations.value.copy(pauseWaterDuringLiveMatch = enabled)
        }
    }

    fun setQuietWaterOutsideHome(context: Context, enabled: Boolean) {
        val sp = init(context)
        synchronized(lock) {
            sp.edit().putBoolean(KEY_QUIET_WATER_OUTSIDE_HOME, enabled).apply()
            _automations.value = _automations.value.copy(quietWaterOutsideHome = enabled)
        }
    }

    fun setLiveMatchActive(context: Context?, active: Boolean) {
        context?.let(::init)
        _liveMatchActive.value = active
    }

    fun setOutsideHomeGeofence(context: Context, outsideHome: Boolean?) {
        val sp = init(context)
        synchronized(lock) {
            val editor = sp.edit()
            if (outsideHome == null) {
                editor.putBoolean(KEY_OUTSIDE_HOME_KNOWN, false).remove(KEY_OUTSIDE_HOME_VALUE)
            } else {
                editor.putBoolean(KEY_OUTSIDE_HOME_KNOWN, true).putBoolean(KEY_OUTSIDE_HOME_VALUE, outsideHome)
            }
            editor.apply()
            _outsideHomeGeofence.value = outsideHome
        }
    }

    fun recordWakeup(context: Context, moduleId: String, nowMs: Long = System.currentTimeMillis()) {
        if (moduleId !in ALL_MODULE_IDS) return
        val sp = init(context)
        synchronized(lock) {
            val cutoff = nowMs - WINDOW_24H_MS
            val list = readTimestampsLocked(sp, moduleId, cutoff).toMutableList()
            list.add(nowMs)
            val trimmed = if (list.size > MAX_WAKEUP_EVENTS) {
                list.takeLast(MAX_WAKEUP_EVENTS)
            } else {
                list
            }
            val arr = JSONArray()
            trimmed.forEach { arr.put(it) }
            sp.edit().putString("$KEY_WAKEUPS_PREFIX$moduleId", arr.toString()).apply()
            _wakeups24h.value = _wakeups24h.value + (moduleId to trimmed.size)
        }
    }

    fun refreshWakeups24h(context: Context, nowMs: Long = System.currentTimeMillis()): Map<String, Int> {
        val sp = init(context)
        return synchronized(lock) {
            computeWakeups24hLocked(sp, nowMs).also { _wakeups24h.value = it }
        }
    }

    private fun computeWakeups24hLocked(sp: SharedPreferences, nowMs: Long): Map<String, Int> {
        val cutoff = nowMs - WINDOW_24H_MS
        return ALL_MODULE_IDS.associateWith { id ->
            readTimestampsLocked(sp, id, cutoff).size
        }
    }

    private fun readTimestampsLocked(sp: SharedPreferences, moduleId: String, cutoffMs: Long): List<Long> {
        val raw = sp.getString("$KEY_WAKEUPS_PREFIX$moduleId", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optLong(idx, -1L).takeIf { it >= cutoffMs }
            }
        }.getOrDefault(emptyList())
    }
}
