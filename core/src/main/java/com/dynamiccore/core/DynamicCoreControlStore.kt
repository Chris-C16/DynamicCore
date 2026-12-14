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

/**
 * Durata di permanenza sulla pillola Focus per singolo modulo.
 * - [AUTO]: il router gestisce la priorità dinamicamente in base all'attività reale.
 * - [SEC_1]..[SEC_10]: permanenza fissa in secondi prima di passare al modulo idoneo successivo.
 * - [NEVER]: resta sulla pillola finché l'utente non cambia con ⇄ o disattiva il modulo.
 */
enum class IslandPillDuration(val id: String, val label: String, val durationMs: Long?) {
    SEC_1("1s", "1s", 1_000L),
    SEC_2("2s", "2s", 2_000L),
    SEC_3("3s", "3s", 3_000L),
    SEC_5("5s", "5s", 5_000L),
    SEC_10("10s", "10s", 10_000L),
    NEVER("never", "Mai", null),
    AUTO("auto", "Automatico", null);

    companion object {
        fun fromId(raw: String?): IslandPillDuration =
            entries.firstOrNull { it.id == raw } ?: AUTO
    }
}

/**
 * GUIDA PER AGGIUNGERE UN NUOVO MODULO IN DYNAMICCORE:
 * 1. Registrazione ID e stato:
 *    - Aggiungi l'ID univoco del modulo in [ALL_MODULE_IDS] e definisci l'eventuale default in
 *      [defaultEnabledForModule].
 *    - Crea la definizione [IslandModule] in `IslandModuleRegistry.kt` e registrala in `DynamicCoreApp.onCreate()`.
 * 2. Preferenze e durata pillola:
 *    - La permanenza (`1s..10s`, `Mai`, `Automatico`) è già persistita automaticamente qui per ogni ID presente in
 *      [ALL_MODULE_IDS] tramite [getPillDuration] / [setPillDuration].
 * 3. Notifica Focus e ciclo di vita:
 *    - Crea il `Notifier` (usando `LiquidGlassIslandBitmapRenderer.getOrCreateMeshGlowBitmap(...)` +
 *      `bg_island_soft_clip` + `.setColorized(false)` per bordo traslucido uniforme stile Musica).
 *    - Registra il refresh handler in `HyperIslandNotificationRouter.registerModuleRefreshHandler(...)` e configura la
 *      priorità reale in `HyperIslandNotificationRouter.autoPriorityScoreLocked(...)`.
 *    - Gestisci accensione/spegnimento reale (stop worker/service/ticker) in `ModuleLifecycleManager.setModuleEnabled(...)`.
 * 4. UI, Impostazioni e Navigazione:
 *    - Aggiungi la card in `HubScreen.kt` (tra `MODULI PRINCIPALI` o `MODULI DI ROUTINE`), l'eventuale voce in
 *      `HomeTab` / `SECONDARY_MODULE_TABS` (`MainActivity.kt`) e la pagina dedicata in `SettingsSheet.kt` includendo
 *      `IOSPillDurationSection(moduleId)`.
 */
object DynamicCoreControlStore {
    private const val PREFS_NAME = "dynamiccore_control_prefs"
    private const val KEY_MODULE_PREFIX = "module_enabled_"
    private const val KEY_PILL_DURATION_PREFIX = "module_pill_duration_"
    private const val KEY_WEATHER_ENABLED = "is_weather_module_enabled"
    private const val KEY_TRACKER_ENABLED = "is_tracker_module_enabled"
    private const val KEY_PAUSE_WATER_MATCH = "auto_pause_water_live_match"
    private const val KEY_QUIET_WATER_OUTSIDE_HOME = "auto_quiet_water_outside_home"
    private const val KEY_OUTSIDE_HOME_KNOWN = "signal_outside_home_known"
    private const val KEY_OUTSIDE_HOME_VALUE = "signal_outside_home_value"
    private const val KEY_LAST_SELECTED_MODULE = "last_selected_island_module"
    private const val KEY_WAKEUPS_PREFIX = "diag_wakeups_"
    private const val WINDOW_24H_MS = 24L * 60L * 60L * 1000L
    private const val MAX_WAKEUP_EVENTS = 240

    val ALL_MODULE_IDS = listOf("lyrics", "football", "location", "water", "weather", "tracker", "anti-reels")

    private val lock = Any()

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _enabledModules = MutableStateFlow(
        ALL_MODULE_IDS.filter(::defaultEnabledForModule).toSet()
    )
    val enabledModules: StateFlow<Set<String>> = _enabledModules.asStateFlow()

    private val _pillDurations = MutableStateFlow(
        ALL_MODULE_IDS.associateWith { IslandPillDuration.AUTO }
    )
    val pillDurations: StateFlow<Map<String, IslandPillDuration>> = _pillDurations.asStateFlow()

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
                sp.getBoolean(prefKeyForModule(id), defaultEnabledForModule(id))
            }.toSet()
            _pillDurations.value = ALL_MODULE_IDS.associateWith { id ->
                IslandPillDuration.fromId(sp.getString("$KEY_PILL_DURATION_PREFIX$id", null))
            }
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
            sp.edit().putBoolean(prefKeyForModule(moduleId), enabled).apply()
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
                editor.putBoolean(prefKeyForModule(id), value)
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

    fun getLastSelectedModule(context: Context): String? {
        val sp = init(context)
        return sp.getString(KEY_LAST_SELECTED_MODULE, null)?.takeIf { it in ALL_MODULE_IDS }
    }

    fun getPillDuration(context: Context, moduleId: String): IslandPillDuration {
        init(context)
        return _pillDurations.value[moduleId] ?: IslandPillDuration.AUTO
    }

    fun setPillDuration(context: Context, moduleId: String, duration: IslandPillDuration) {
        if (moduleId !in ALL_MODULE_IDS) return
        val sp = init(context)
        synchronized(lock) {
            sp.edit().putString("$KEY_PILL_DURATION_PREFIX$moduleId", duration.id).apply()
            _pillDurations.value = _pillDurations.value + (moduleId to duration)
        }
        HyperIslandNotificationRouter.shared.onModuleDurationChanged(moduleId, duration)
    }

    fun setLastSelectedModule(context: Context, moduleId: String) {
        if (moduleId !in ALL_MODULE_IDS) return
        val sp = init(context)
        sp.edit().putString(KEY_LAST_SELECTED_MODULE, moduleId).apply()
    }

    private fun prefKeyForModule(moduleId: String): String = when (moduleId) {
        "weather" -> KEY_WEATHER_ENABLED
        "tracker" -> KEY_TRACKER_ENABLED
        else -> "$KEY_MODULE_PREFIX$moduleId"
    }

    private fun defaultEnabledForModule(moduleId: String): Boolean =
        moduleId != "weather" && moduleId != "tracker"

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
