package com.bitchord.island

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

enum class TargetFps(val fps: Int, val label: String) {
    FPS_30(30, "30 FPS"),
    FPS_60(60, "60 FPS"),
    FPS_120(120, "120 FPS");

    companion object {
        fun fromFps(value: Int): TargetFps {
            return entries.firstOrNull { it.fps == value } ?: FPS_60
        }
    }
}

enum class HyperOs3CompatMode(val id: String, val label: String) {
    AUTO("auto", "AUTO"),
    ON("on", "ON"),
    OFF("off", "OFF");

    companion object {
        fun fromId(id: String?): HyperOs3CompatMode {
            return entries.firstOrNull { it.id == id } ?: AUTO
        }
    }
}

enum class PreferredPlayer(
    val id: String,
    val label: String,
    val packageHints: List<String>,
    val defaultPackage: String?
) {
    AUTO("auto", "Automatico", emptyList(), null),
    BITCHORD("bitchord", "BitChord", listOf("bitchord"), null),
    SPOTIFY("spotify", "Spotify", listOf("com.spotify.music", "spotify"), "com.spotify.music"),
    YOUTUBE_MUSIC("ytmusic", "YT Music", listOf("com.google.android.apps.youtube.music"), "com.google.android.apps.youtube.music"),
    APPLE_MUSIC("applemusic", "Apple Music", listOf("com.apple.android.music"), "com.apple.android.music");

    fun matches(packageName: String): Boolean {
        if (this == AUTO) return true
        val lower = packageName.lowercase()
        return packageHints.any { lower.contains(it) }
    }

    companion object {
        fun fromId(id: String?): PreferredPlayer {
            return entries.firstOrNull { it.id == id } ?: AUTO
        }
    }
}

object AppPreferences {
    private const val PREFS_NAME = "dynamic_lyrics_prefs"
    private const val KEY_PLAYER_ID = "preferred_player_id"
    private const val KEY_DEFAULT_OFFSET_MS = "default_sync_offset_ms"
    private const val KEY_APP_INFO_DONE = "app_info_step_done"
    private const val KEY_LAST_ACTIVE_PKG = "last_active_music_pkg"
    private const val KEY_LAST_PKG_PREFIX = "last_pkg_"
    private const val KEY_TARGET_FPS = "target_fps"
    private const val KEY_SHOW_AUDIO_QUALITY_ON_PILL = "show_audio_quality_on_pill"
    private const val KEY_SHOW_LYRICS_ON_PILL = "show_lyrics_on_pill"
    private const val KEY_PILL_BLUR_INTENSITY = "pill_blur_intensity"
    private const val KEY_PILL_HYPEROS3_COMPAT_MODE = "pill_hyperos3_compat_mode"
    private const val KEY_LAST_CRASH = "last_uncaught_crash"
    private const val KEY_SHADER_SAFE_MODE = "shader_safe_mode"
    private const val KEY_SHADER_PENDING_FRAME = "shader_pending_frame"
    private const val KEY_BITCHORD_QUALITY_LRU = "bitchord_quality_lru_v1"
    private const val MAX_QUALITY_CACHE_ENTRIES = 100
    private val REGEX_REAL_SPEC = Regex("""\d+\s*(?:k|khz|bit|b)\b""", RegexOption.IGNORE_CASE)

    const val FACTORY_DEFAULT_OFFSET_MS = 0L

    private val qualityLock = Any()
    private val qualityCache = object : LinkedHashMap<String, Pair<String, String>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, String>>?): Boolean {
            return size > MAX_QUALITY_CACHE_ENTRIES
        }
    }

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var crashHandlerInstalled = false

    @Volatile
    private var crashInProgress = false

    val preferredPlayer = MutableStateFlow(PreferredPlayer.AUTO)
    val defaultSyncOffsetMs = MutableStateFlow(FACTORY_DEFAULT_OFFSET_MS)
    val appInfoStepDone = MutableStateFlow(false)
    val lastActiveMusicPackage = MutableStateFlow("")
    val targetFps = MutableStateFlow(TargetFps.FPS_60)
    val showAudioQualityOnPill = MutableStateFlow(true)
    val showLyricsOnPill = MutableStateFlow(true)
    val pillBlurIntensity = MutableStateFlow(100)
    val pillHyperOs3CompatMode = MutableStateFlow(HyperOs3CompatMode.AUTO)
    val lastUncaughtCrash = MutableStateFlow("")
    val shaderSafeMode = MutableStateFlow(false)

    private fun safeString(sp: SharedPreferences, key: String, fallback: String): String {
        return try {
            sp.getString(key, fallback) ?: fallback
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun safeLong(sp: SharedPreferences, key: String, fallback: Long): Long {
        return try {
            sp.getLong(key, fallback)
        } catch (_: Throwable) {
            try {
                sp.getInt(key, fallback.toInt()).toLong()
            } catch (_: Throwable) {
                fallback
            }
        }
    }

    private fun safeBoolean(sp: SharedPreferences, key: String, fallback: Boolean): Boolean {
        return try {
            sp.getBoolean(key, fallback)
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun safeInt(sp: SharedPreferences, key: String, fallback: Int): Int {
        return try {
            sp.getInt(key, fallback)
        } catch (_: Throwable) {
            fallback
        }
    }

    @Synchronized
    @SuppressLint("ApplySharedPref")
    fun init(context: Context) {
        installCrashLogger(context)
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        preferredPlayer.value = PreferredPlayer.fromId(safeString(sp, KEY_PLAYER_ID, PreferredPlayer.AUTO.id))
        defaultSyncOffsetMs.value = safeLong(sp, KEY_DEFAULT_OFFSET_MS, FACTORY_DEFAULT_OFFSET_MS)
        appInfoStepDone.value = safeBoolean(sp, KEY_APP_INFO_DONE, false)
        lastActiveMusicPackage.value = safeString(sp, KEY_LAST_ACTIVE_PKG, "")
        targetFps.value = TargetFps.fromFps(safeInt(sp, KEY_TARGET_FPS, TargetFps.FPS_60.fps))
        showAudioQualityOnPill.value = safeBoolean(sp, KEY_SHOW_AUDIO_QUALITY_ON_PILL, true)
        showLyricsOnPill.value = safeBoolean(sp, KEY_SHOW_LYRICS_ON_PILL, true)
        pillBlurIntensity.value = safeInt(sp, KEY_PILL_BLUR_INTENSITY, 100).coerceIn(0, 150)
        val loadedCompatMode = HyperOs3CompatMode.fromId(
            safeString(sp, KEY_PILL_HYPEROS3_COMPAT_MODE, HyperOs3CompatMode.AUTO.id)
        )
        pillHyperOs3CompatMode.value = loadedCompatMode
        Pill7901Diagnostics.updateHyperOs3CompatState(
            mode = loadedCompatMode,
            active = resolveHyperOs3CompatActive(loadedCompatMode)
        )
        lastUncaughtCrash.value = safeString(sp, KEY_LAST_CRASH, "")
        loadQualityCacheLocked(sp)
        LyricsOffsetStore.init(sp)

        val wasPending = safeBoolean(sp, KEY_SHADER_PENDING_FRAME, false)
        val savedSafeMode = safeBoolean(sp, KEY_SHADER_SAFE_MODE, false)
        if (wasPending) {
            try {
                // Synchronous commit required before shader frame draw to persist crash-recovery flag
                sp.edit()
                    .putBoolean(KEY_SHADER_PENDING_FRAME, false)
                    .putBoolean(KEY_SHADER_SAFE_MODE, true)
                    .commit()
            } catch (_: Throwable) {
            }
            shaderSafeMode.value = true
        } else {
            shaderSafeMode.value = savedSafeMode
        }

        LyricsPlaybackStore.applyTrackOffsetMs(
            getEffectiveSyncOffsetMs(
                context,
                LyricsPlaybackStore.artist.value,
                LyricsPlaybackStore.title.value
            )
        )
    }

    @SuppressLint("ApplySharedPref")
    fun markShaderPendingFrameSync(context: Context, pending: Boolean) {
        init(context)
        try {
            // Synchronous commit required before native shader frame execution
            prefs?.edit()?.putBoolean(KEY_SHADER_PENDING_FRAME, pending)?.commit()
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("ApplySharedPref")
    fun setShaderSafeMode(context: Context, enabled: Boolean) {
        init(context)
        shaderSafeMode.value = enabled
        try {
            // Synchronous commit required so safe-mode state survives immediate restart
            prefs?.edit()
                ?.putBoolean(KEY_SHADER_SAFE_MODE, enabled)
                ?.putBoolean(KEY_SHADER_PENDING_FRAME, false)
                ?.commit()
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("ApplySharedPref")
    fun installCrashLogger(context: Context) {
        if (crashHandlerInstalled) return
        val procName = try {
            Application.getProcessName()
        } catch (_: Throwable) {
            ""
        }
        if (procName.endsWith(":crash")) return

        crashHandlerInstalled = true
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (crashInProgress) {
                previous?.uncaughtException(thread, throwable)
                return@setDefaultUncaughtExceptionHandler
            }
            crashInProgress = true

            var launchedCrashUi = false
            try {
                val sw = StringWriter()
                val pw = PrintWriter(sw)
                throwable.printStackTrace(pw)
                pw.flush()

                val fullReport = buildString {
                    append("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / SDK ${Build.VERSION.SDK_INT})\n")
                    append("Thread: ${thread.name}\n\n")
                    append(sw.toString().trim())
                }

                try {
                    appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_LAST_CRASH, fullReport.take(2200))
                        .commit()
                    lastUncaughtCrash.value = fullReport.take(2200)
                } catch (_: Throwable) {
                }

                val reportIntent = Intent(appCtx, CrashReportActivity::class.java).apply {
                    putExtra(CrashReportActivity.EXTRA_STACKTRACE, fullReport.take(16_000))
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                    )
                }
                appCtx.startActivity(reportIntent)
                launchedCrashUi = true
                try {
                    Thread.sleep(140L)
                } catch (_: Throwable) {
                }
            } catch (_: Throwable) {
            }

            if (launchedCrashUi) {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            } else {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    fun clearLastCrash(context: Context) {
        init(context)
        lastUncaughtCrash.value = ""
        prefs?.edit()?.remove(KEY_LAST_CRASH)?.apply()
    }

    fun setPreferredPlayer(context: Context, player: PreferredPlayer) {
        init(context)
        preferredPlayer.value = player
        prefs?.edit()?.putString(KEY_PLAYER_ID, player.id)?.apply()
    }

    fun setTargetFps(context: Context, fps: TargetFps) {
        init(context)
        targetFps.value = fps
        prefs?.edit()?.putInt(KEY_TARGET_FPS, fps.fps)?.apply()
    }

    fun setShowAudioQualityOnPill(context: Context, enabled: Boolean) {
        init(context)
        showAudioQualityOnPill.value = enabled
        prefs?.edit()?.putBoolean(KEY_SHOW_AUDIO_QUALITY_ON_PILL, enabled)?.apply()
    }

    fun setShowLyricsOnPill(context: Context, enabled: Boolean) {
        init(context)
        showLyricsOnPill.value = enabled
        prefs?.edit()?.putBoolean(KEY_SHOW_LYRICS_ON_PILL, enabled)?.apply()
    }

    fun setPillBlurIntensity(context: Context, percent: Int) {
        init(context)
        val clamped = percent.coerceIn(0, 150)
        pillBlurIntensity.value = clamped
        prefs?.edit()?.putInt(KEY_PILL_BLUR_INTENSITY, clamped)?.apply()
    }

    fun setPillHyperOs3CompatMode(context: Context, mode: HyperOs3CompatMode) {
        init(context)
        pillHyperOs3CompatMode.value = mode
        prefs?.edit()?.putString(KEY_PILL_HYPEROS3_COMPAT_MODE, mode.id)?.apply()
        Pill7901Diagnostics.updateHyperOs3CompatState(
            mode = mode,
            active = resolveHyperOs3CompatActive(mode)
        )
    }

    internal fun isXiaomiFamilyDevice(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean {
        val combined = "$manufacturer $brand".lowercase()
        return combined.contains("xiaomi") ||
            combined.contains("poco") ||
            combined.contains("redmi")
    }

    internal fun resolveHyperOs3CompatActive(
        mode: HyperOs3CompatMode,
        sdkInt: Int = Build.VERSION.SDK_INT,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean = when (mode) {
        HyperOs3CompatMode.ON -> true
        HyperOs3CompatMode.OFF -> false
        HyperOs3CompatMode.AUTO -> sdkInt <= 36 && isXiaomiFamilyDevice(manufacturer, brand)
    }

    fun isHyperOs3CompatActive(context: Context): Boolean {
        init(context)
        val mode = pillHyperOs3CompatMode.value
        val active = resolveHyperOs3CompatActive(mode)
        val diagSnap = Pill7901Diagnostics.state.value
        if (diagSnap.hyperOs3CompatMode != mode || diagSnap.hyperOs3CompatActive != active) {
            Pill7901Diagnostics.updateHyperOs3CompatState(mode = mode, active = active)
        }
        return active
    }

    fun setDefaultSyncOffsetMs(context: Context, offsetMs: Long) {
        init(context)
        val clamped = LyricsOffsetTable.clampOffset(offsetMs)
        defaultSyncOffsetMs.value = clamped
        prefs?.edit()?.putLong(KEY_DEFAULT_OFFSET_MS, clamped)?.apply()
        val key = normalizeTrackKey(LyricsPlaybackStore.artist.value, LyricsPlaybackStore.title.value)
        val provider = LyricsSource.fromRawSource(LyricsPlaybackStore.lyricsSource.value)
        val hasPerTrack = key.isNotEmpty() && LyricsOffsetStore.hasTrackOffset(key)
        val hasPerProvider = provider != null && LyricsOffsetStore.getProviderOffset(provider) != null
        if (!hasPerTrack && !hasPerProvider) {
            LyricsPlaybackStore.applyTrackOffsetMs(clamped)
        }
    }

    fun normalizeTrackKey(artist: String, title: String): String =
        LyricsOffsetStore.normalizeTrackKey(artist, title)

    fun getTrackSyncOffsetMs(context: Context, artist: String, title: String): Long? {
        init(context)
        val key = normalizeTrackKey(artist, title)
        if (key.isEmpty()) return null
        return LyricsOffsetStore.getTrackOffset(key)
    }

    fun getProviderSyncOffsetMs(context: Context, provider: LyricsSource): Long? {
        init(context)
        return LyricsOffsetStore.getProviderOffset(provider)
    }

    fun getEffectiveSyncOffsetMs(context: Context, artist: String, title: String): Long {
        return getEffectiveSyncOffsetMs(
            context = context,
            artist = artist,
            title = title,
            provider = LyricsSource.fromRawSource(LyricsPlaybackStore.lyricsSource.value)
        )
    }

    fun getEffectiveSyncOffsetMs(
        context: Context,
        artist: String,
        title: String,
        provider: LyricsSource?
    ): Long {
        init(context)
        val key = normalizeTrackKey(artist, title)
        return LyricsOffsetStore.resolveOffset(
            trackKey = key,
            provider = provider,
            fallbackMs = defaultSyncOffsetMs.value
        )
    }

    fun getEffectiveSyncOffsetDetail(
        context: Context,
        artist: String,
        title: String,
        provider: LyricsSource? = LyricsSource.fromRawSource(LyricsPlaybackStore.lyricsSource.value)
    ): ResolvedLyricsOffset {
        init(context)
        val key = normalizeTrackKey(artist, title)
        return LyricsOffsetStore.resolveOffsetDetail(
            trackKey = key,
            provider = provider,
            fallbackMs = defaultSyncOffsetMs.value
        )
    }

    fun setTrackSyncOffsetMs(context: Context, artist: String, title: String, offsetMs: Long): Long {
        init(context)
        val clamped = LyricsOffsetTable.clampOffset(offsetMs)
        val key = normalizeTrackKey(artist, title)
        if (key.isEmpty()) {
            setDefaultSyncOffsetMs(context, clamped)
            return clamped
        }
        val saved = LyricsOffsetStore.setTrackOffset(key, clamped)
        LyricsPlaybackStore.applyTrackOffsetMs(saved)
        return saved
    }

    fun setProviderSyncOffsetMs(context: Context, provider: LyricsSource, offsetMs: Long): Long {
        init(context)
        val saved = LyricsOffsetStore.setProviderOffset(provider, offsetMs)
        val effective = getEffectiveSyncOffsetMs(
            context,
            LyricsPlaybackStore.artist.value,
            LyricsPlaybackStore.title.value
        )
        LyricsPlaybackStore.applyTrackOffsetMs(effective)
        return saved
    }

    fun clearTrackSyncOffset(context: Context, artist: String, title: String): Long {
        init(context)
        val key = normalizeTrackKey(artist, title)
        if (key.isNotEmpty()) {
            LyricsOffsetStore.resetTrackOffset(key)
        }
        val effective = getEffectiveSyncOffsetMs(context, artist, title)
        return LyricsPlaybackStore.applyTrackOffsetMs(effective)
    }

    fun clearProviderSyncOffset(context: Context, provider: LyricsSource): Long {
        init(context)
        LyricsOffsetStore.resetProviderOffset(provider)
        val effective = getEffectiveSyncOffsetMs(
            context,
            LyricsPlaybackStore.artist.value,
            LyricsPlaybackStore.title.value
        )
        return LyricsPlaybackStore.applyTrackOffsetMs(effective)
    }

    fun resetCurrentSyncOffsetToZero(context: Context): Long {
        init(context)
        val artist = LyricsPlaybackStore.artist.value
        val title = LyricsPlaybackStore.title.value
        val key = normalizeTrackKey(artist, title)
        val provider = LyricsSource.fromRawSource(LyricsPlaybackStore.lyricsSource.value)
        if (key.isNotEmpty()) {
            LyricsOffsetStore.resetTrackOffset(key)
        }
        if (provider != null) {
            LyricsOffsetStore.resetProviderOffset(provider)
        }
        if (defaultSyncOffsetMs.value != FACTORY_DEFAULT_OFFSET_MS) {
            defaultSyncOffsetMs.value = FACTORY_DEFAULT_OFFSET_MS
            prefs?.edit()?.putLong(KEY_DEFAULT_OFFSET_MS, FACTORY_DEFAULT_OFFSET_MS)?.apply()
        }
        return LyricsPlaybackStore.applyTrackOffsetMs(FACTORY_DEFAULT_OFFSET_MS)
    }

    fun exportTrackOffsets(context: Context): Map<String, Long> {
        init(context)
        return LyricsOffsetStore.exportTracks()
    }

    fun importTrackOffsets(context: Context, entries: Map<String, Long>) {
        init(context)
        LyricsOffsetStore.importTracks(entries)
        LyricsPlaybackStore.applyTrackOffsetMs(
            getEffectiveSyncOffsetMs(
                context,
                LyricsPlaybackStore.artist.value,
                LyricsPlaybackStore.title.value
            )
        )
    }

    fun markAppInfoDone(context: Context, done: Boolean = true) {
        init(context)
        appInfoStepDone.value = done
        prefs?.edit()?.putBoolean(KEY_APP_INFO_DONE, done)?.apply()
    }

    fun rememberLastActivePackage(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        init(context)
        lastActiveMusicPackage.value = packageName
        val editor = prefs?.edit()?.putString(KEY_LAST_ACTIVE_PKG, packageName)
        PreferredPlayer.entries.forEach { player ->
            if (player != PreferredPlayer.AUTO && player.matches(packageName)) {
                editor?.putString("$KEY_LAST_PKG_PREFIX${player.id}", packageName)
            }
        }
        editor?.apply()
    }

    fun getLaunchTargetPackage(context: Context): String? {
        init(context)
        val preferred = preferredPlayer.value
        if (preferred != PreferredPlayer.AUTO) {
            return prefs?.getString("$KEY_LAST_PKG_PREFIX${preferred.id}", null)
                ?: preferred.defaultPackage
                ?: lastActiveMusicPackage.value.takeIf { it.isNotBlank() }
        }
        return lastActiveMusicPackage.value.takeIf { it.isNotBlank() }
    }

    private fun isRealRateOrBitSpec(spec: String): Boolean {
        if (spec.isBlank()) return false
        return REGEX_REAL_SPEC.containsMatchIn(spec)
    }

    private fun loadQualityCacheLocked(sp: SharedPreferences) {
        val raw = safeString(sp, KEY_BITCHORD_QUALITY_LRU, "")
        if (raw.isBlank()) return
        synchronized(qualityLock) {
            qualityCache.clear()
            try {
                val arr = JSONArray(raw)
                val start = (arr.length() - MAX_QUALITY_CACHE_ENTRIES).coerceAtLeast(0)
                for (i in start until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val k = obj.optString("k")
                    val c = obj.optString("c")
                    val s = obj.optString("s")
                    if (k.isNotBlank() && c.isNotBlank() && isRealRateOrBitSpec(s)) {
                        qualityCache[k] = c to s
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun getCachedBitChordQuality(context: Context, trackKey: String): Pair<String, String>? {
        if (trackKey.isBlank()) return null
        init(context)
        return synchronized(qualityLock) {
            qualityCache[trackKey]?.takeIf { isRealRateOrBitSpec(it.second) }
        }
    }

    fun putCachedBitChordQuality(
        context: Context,
        trackKey: String,
        codec: String,
        spec: String
    ) {
        if (trackKey.isBlank() || codec.isBlank() || !isRealRateOrBitSpec(spec)) return
        init(context)
        val serialized = synchronized(qualityLock) {
            qualityCache[trackKey] = codec to spec
            val arr = JSONArray()
            for ((k, v) in qualityCache) {
                arr.put(
                    JSONObject().apply {
                        put("k", k)
                        put("c", v.first)
                        put("s", v.second)
                    }
                )
            }
            arr.toString()
        }
        try {
            prefs?.edit()?.putString(KEY_BITCHORD_QUALITY_LRU, serialized)?.apply()
        } catch (_: Throwable) {
        }
    }
}
