package com.dynamiccore.app

import android.content.Context
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.location.LocationSettingsStore
import com.dynamiccore.water.WaterPreferences
import com.dynamiccore.water.WaterReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object DynamicCoreBackupManager {
    private const val BACKUP_VERSION = 1

    suspend fun exportJson(context: Context): String = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        DynamicCoreControlStore.init(appCtx)
        LyricsPreferences.init(appCtx)

        val enabledSet = DynamicCoreControlStore.enabledModules.value
        val enabledObj = JSONObject().apply {
            DynamicCoreControlStore.ALL_MODULE_IDS.forEach { id ->
                put(id, id in enabledSet)
            }
        }

        val automations = DynamicCoreControlStore.automations.value
        val automationsObj = JSONObject().apply {
            put("pauseWaterDuringLiveMatch", automations.pauseWaterDuringLiveMatch)
            put("quietWaterOutsideHome", automations.quietWaterOutsideHome)
        }

        val perTrackObj = JSONObject().apply {
            LyricsPreferences.exportTrackOffsets(appCtx).forEach { (key, offsetMs) ->
                put(key, offsetMs)
            }
        }
        val lyricsObj = JSONObject().apply {
            put("defaultSyncOffsetMs", LyricsPreferences.defaultSyncOffsetMs.value)
            put("targetFps", LyricsPreferences.targetFps.value.fps)
            put("perTrackOffsets", perTrackObj)
        }

        val waterObj = WaterPreferences(appCtx).exportBackupJson()
        val locationObj = LocationSettingsStore(appCtx).exportBackupJson()

        JSONObject().apply {
            put("version", BACKUP_VERSION)
            put("exportedAtMs", System.currentTimeMillis())
            put("enabledModules", enabledObj)
            put("automations", automationsObj)
            put("lyrics", lyricsObj)
            put("water", waterObj)
            put("location", locationObj)
        }.toString(2)
    }

    suspend fun importJson(context: Context, rawJson: String): Unit = withContext(Dispatchers.IO) {
        require(rawJson.isNotBlank()) { "Il file di backup è vuoto" }
        val appCtx = context.applicationContext
        val root = JSONObject(rawJson)

        root.optJSONObject("automations")?.let { auto ->
            DynamicCoreControlStore.setPauseWaterDuringLiveMatch(
                appCtx,
                auto.optBoolean("pauseWaterDuringLiveMatch", false)
            )
            DynamicCoreControlStore.setQuietWaterOutsideHome(
                appCtx,
                auto.optBoolean("quietWaterOutsideHome", false)
            )
        }

        root.optJSONObject("lyrics")?.let { lyrics ->
            if (lyrics.has("defaultSyncOffsetMs")) {
                LyricsPreferences.setDefaultSyncOffsetMs(
                    appCtx,
                    lyrics.optLong("defaultSyncOffsetMs", LyricsPreferences.FACTORY_DEFAULT_OFFSET_MS)
                )
            }
            lyrics.optJSONObject("perTrackOffsets")?.let { mapObj ->
                val importedMap = linkedMapOf<String, Long>()
                val keys = mapObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k.isNotBlank()) {
                        importedMap[k] = mapObj.optLong(k, LyricsPreferences.FACTORY_DEFAULT_OFFSET_MS)
                    }
                }
                LyricsPreferences.importTrackOffsets(appCtx, importedMap)
            }
        }

        root.optJSONObject("water")?.let { waterObj ->
            WaterPreferences(appCtx).importBackupJson(waterObj)
            WaterReminderScheduler.reschedule(appCtx)
        }

        root.optJSONObject("location")?.let { locationObj ->
            LocationSettingsStore(appCtx).importBackupJson(locationObj)
        }

        root.optJSONObject("enabledModules")?.let { modulesObj ->
            val map = DynamicCoreControlStore.ALL_MODULE_IDS.associateWith { id ->
                modulesObj.optBoolean(id, true)
            }
            ModuleLifecycleManager.applyModuleStates(appCtx, map)
        }
    }
}
