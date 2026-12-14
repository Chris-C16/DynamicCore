package com.dynamiccore.tracker.data.tracker

import android.content.Context
import android.content.SharedPreferences
import com.dynamiccore.core.DynamicCoreControlStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object TrackerPreferences {
    private const val PREFS_NAME = "dynamiccore_tracker_prefs"
    private const val KEY_ITEMS_JSON = "tracker_items_json"
    private const val KEY_ACTIVE_ITEM_ID = "tracker_active_item_id"

    // Legacy single-counter keys for seamless migration
    private const val KEY_LABEL = "tracker_label"
    private const val KEY_COUNT = "tracker_count"
    private const val KEY_STEP = "tracker_step"
    private const val KEY_TARGET = "tracker_target"
    private const val KEY_ACCENT_HEX = "tracker_accent_hex"
    private const val KEY_ICON_KEY = "tracker_icon_key"

    private val lock = Any()

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _state = MutableStateFlow(TrackerState())
    val state: StateFlow<TrackerState> = _state.asStateFlow()

    fun init(context: Context): TrackerState {
        val appCtx = context.applicationContext
        val enabled = DynamicCoreControlStore.isModuleEnabled(appCtx, "tracker")
        synchronized(lock) {
            val sp = ensurePrefsLocked(appCtx)
            val loaded = readLocked(sp, enabled)
            _state.value = loaded
            return loaded
        }
    }

    fun selectActiveItem(context: Context, itemId: String): TrackerState {
        val appCtx = context.applicationContext
        val enabled = DynamicCoreControlStore.isModuleEnabled(appCtx, "tracker")
        return synchronized(lock) {
            val sp = ensurePrefsLocked(appCtx)
            val current = readLocked(sp, enabled)
            if (current.items.none { it.id == itemId }) return@synchronized current
            sp.edit().putString(KEY_ACTIVE_ITEM_ID, itemId).apply()
            current.copy(activeItemId = itemId).also { _state.value = it }
        }
    }

    fun increment(context: Context, itemId: String? = null): TrackerState =
        mutateItem(context, itemId) { item ->
            item.copy(count = (item.count + item.step).coerceAtLeast(0))
        }

    fun decrement(context: Context, itemId: String? = null): TrackerState =
        mutateItem(context, itemId) { item ->
            item.copy(count = (item.count - item.step).coerceAtLeast(0))
        }

    /**
     * Manual reset only: the counter never auto-resets at midnight or app restart.
     */
    fun reset(context: Context, itemId: String? = null): TrackerState =
        mutateItem(context, itemId) { item ->
            item.copy(count = 0)
        }

    fun addItem(
        context: Context,
        label: String,
        step: Int = 1,
        target: Int? = null,
        accentColorHex: String = "#38BDF8",
        iconKey: String = TrackerState.ICON_STAR,
        pinToPill: Boolean = true
    ): TrackerState {
        val appCtx = context.applicationContext
        val enabled = DynamicCoreControlStore.isModuleEnabled(appCtx, "tracker")
        return synchronized(lock) {
            val sp = ensurePrefsLocked(appCtx)
            val current = readLocked(sp, enabled)
            val pinnedCount = current.items.count { it.pinnedToPill }
            val newItem = TrackerItem(
                id = UUID.randomUUID().toString().take(8),
                label = label.trim().ifBlank { "Contatore" },
                count = 0,
                step = step.coerceIn(1, 100),
                target = target?.takeIf { it > 0 },
                accentColorHex = accentColorHex,
                iconKey = iconKey,
                pinnedToPill = pinToPill && pinnedCount < TrackerState.MAX_PILL_COUNTERS
            )
            val updatedItems = current.items + newItem
            writeLocked(sp, updatedItems, newItem.id)
            TrackerState(
                isEnabled = enabled,
                items = updatedItems,
                activeItemId = newItem.id
            ).also { _state.value = it }
        }
    }

    fun deleteItem(context: Context, itemId: String): TrackerState {
        val appCtx = context.applicationContext
        val enabled = DynamicCoreControlStore.isModuleEnabled(appCtx, "tracker")
        return synchronized(lock) {
            val sp = ensurePrefsLocked(appCtx)
            val current = readLocked(sp, enabled)
            if (current.items.size <= 1) return@synchronized current
            val remaining = current.items.filterNot { it.id == itemId }
            val nextActive = if (current.activeItemId == itemId) remaining.first().id else current.activeItemId
            writeLocked(sp, remaining, nextActive)
            TrackerState(
                isEnabled = enabled,
                items = remaining,
                activeItemId = nextActive
            ).also { _state.value = it }
        }
    }

    fun setPinnedToPill(context: Context, itemId: String, pinned: Boolean): TrackerState {
        val appCtx = context.applicationContext
        val enabled = DynamicCoreControlStore.isModuleEnabled(appCtx, "tracker")
        return synchronized(lock) {
            val sp = ensurePrefsLocked(appCtx)
            val current = readLocked(sp, enabled)
            var updatedItems = current.items.map { item ->
                if (item.id == itemId) item.copy(pinnedToPill = pinned) else item
            }
            // Enforce max 2 pinned counters on the pill
            if (pinned) {
                val pinnedIds = updatedItems.filter { it.pinnedToPill }.map { it.id }
                if (pinnedIds.size > TrackerState.MAX_PILL_COUNTERS) {
                    val toUnpin = pinnedIds.firstOrNull { it != itemId }
                    if (toUnpin != null) {
                        updatedItems = updatedItems.map { item ->
                            if (item.id == toUnpin) item.copy(pinnedToPill = false) else item
                        }
                    }
                }
            }
            writeLocked(sp, updatedItems, current.activeItemId)
            current.copy(items = updatedItems).also { _state.value = it }
        }
    }

    fun updateConfig(
        context: Context,
        itemId: String? = null,
        label: String? = null,
        step: Int? = null,
        target: Int? = _state.value.target,
        clearTarget: Boolean = false,
        accentColorHex: String? = null,
        iconKey: String? = null
    ): TrackerState {
        return mutateItem(context, itemId) { current ->
            val nextLabel = label?.trim()?.takeIf { it.isNotEmpty() } ?: current.label
            val nextStep = (step ?: current.step).coerceIn(1, 100)
            val nextTarget = when {
                clearTarget -> null
                target == null || target <= 0 -> null
                else -> target
            }
            val nextAccent = accentColorHex?.takeIf { it.startsWith("#") } ?: current.accentColorHex
            val nextIcon = iconKey ?: current.iconKey
            current.copy(
                label = nextLabel,
                step = nextStep,
                target = nextTarget,
                accentColorHex = nextAccent,
                iconKey = nextIcon
            )
        }
    }

    fun applyPreset(context: Context, preset: TrackerPreset, itemId: String? = null): TrackerState {
        return updateConfig(
            context = context,
            itemId = itemId,
            label = preset.label,
            step = preset.step,
            target = preset.target,
            clearTarget = preset.target == null,
            accentColorHex = preset.accentColorHex,
            iconKey = preset.iconKey
        )
    }

    private inline fun mutateItem(
        context: Context,
        targetItemId: String?,
        transform: (TrackerItem) -> TrackerItem
    ): TrackerState {
        val appCtx = context.applicationContext
        val enabled = DynamicCoreControlStore.isModuleEnabled(appCtx, "tracker")
        return synchronized(lock) {
            val sp = ensurePrefsLocked(appCtx)
            val current = readLocked(sp, enabled)
            val resolvedId = targetItemId ?: current.activeItemId
            val updatedItems = current.items.map { item ->
                if (item.id == resolvedId) transform(item) else item
            }
            writeLocked(sp, updatedItems, current.activeItemId)
            current.copy(items = updatedItems).also { _state.value = it }
        }
    }

    private fun ensurePrefsLocked(appCtx: Context): SharedPreferences =
        prefs ?: appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { prefs = it }

    private fun writeLocked(sp: SharedPreferences, items: List<TrackerItem>, activeId: String) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("label", item.label)
                    put("count", item.count)
                    put("step", item.step)
                    if (item.target != null) put("target", item.target)
                    put("accentColorHex", item.accentColorHex)
                    put("iconKey", item.iconKey)
                    put("pinnedToPill", item.pinnedToPill)
                }
            )
        }
        sp.edit()
            .putString(KEY_ITEMS_JSON, arr.toString())
            .putString(KEY_ACTIVE_ITEM_ID, activeId)
            .apply()
    }

    private fun readLocked(sp: SharedPreferences, enabled: Boolean): TrackerState {
        val rawJson = sp.getString(KEY_ITEMS_JSON, null)
        val items: List<TrackerItem> = if (!rawJson.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(rawJson)
                (0 until arr.length()).mapNotNull { idx ->
                    val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                    val rawTarget = obj.optInt("target", -1)
                    TrackerItem(
                        id = obj.optString("id").ifBlank { "item_$idx" },
                        label = obj.optString("label", "Contatore").ifBlank { "Contatore" },
                        count = obj.optInt("count", 0).coerceAtLeast(0),
                        step = obj.optInt("step", 1).coerceIn(1, 100),
                        target = rawTarget.takeIf { it > 0 },
                        accentColorHex = obj.optString("accentColorHex", "#38BDF8").ifBlank { "#38BDF8" },
                        iconKey = obj.optString("iconKey", TrackerState.ICON_STAR).ifBlank { TrackerState.ICON_STAR },
                        pinnedToPill = obj.optBoolean("pinnedToPill", idx < TrackerState.MAX_PILL_COUNTERS)
                    )
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val resolvedItems = if (items.isNotEmpty()) {
            items
        } else {
            // Migrate legacy single-counter values if present
            val rawTarget = sp.getInt(KEY_TARGET, -1)
            listOf(
                TrackerItem(
                    id = TrackerItem.DEFAULT_ID,
                    label = sp.getString(KEY_LABEL, "Contatore")?.takeIf { it.isNotBlank() } ?: "Contatore",
                    count = sp.getInt(KEY_COUNT, 0).coerceAtLeast(0),
                    step = sp.getInt(KEY_STEP, 1).coerceIn(1, 100),
                    target = rawTarget.takeIf { it > 0 },
                    accentColorHex = sp.getString(KEY_ACCENT_HEX, "#38BDF8") ?: "#38BDF8",
                    iconKey = sp.getString(KEY_ICON_KEY, TrackerState.ICON_STAR) ?: TrackerState.ICON_STAR,
                    pinnedToPill = true
                )
            )
        }

        val savedActive = sp.getString(KEY_ACTIVE_ITEM_ID, null)
        val activeId = resolvedItems.firstOrNull { it.id == savedActive }?.id ?: resolvedItems.first().id
        return TrackerState(
            isEnabled = enabled,
            items = resolvedItems,
            activeItemId = activeId
        )
    }
}
