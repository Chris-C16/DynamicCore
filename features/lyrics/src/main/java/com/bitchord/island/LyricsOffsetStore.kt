package com.bitchord.island

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Provider canonici dei testi usati per l'auto-offset per provider
 * (priorità: trackKey > provider > 0 ms).
 */
enum class LyricsSource(val id: String, val label: String) {
    TTML("ttml", "TTML"),
    LRCLIB("lrclib", "LRCLIB"),
    APPLE_MUSIC("apple_music", "Apple Music"),
    MUSIXMATCH("musixmatch", "Musixmatch"),
    QQ_MUSIC("qq_music", "QQ Music"),
    NETEASE("netease", "NetEase"),
    BETTER_LYRICS("better_lyrics", "BetterLyrics"),
    OTHER("other", "Altro");

    companion object {
        fun fromId(id: String?): LyricsSource? {
            val clean = id?.trim().orEmpty()
            if (clean.isEmpty()) return null
            return entries.firstOrNull {
                it.id.equals(clean, ignoreCase = true) || it.name.equals(clean, ignoreCase = true)
            }
        }

        fun fromRawSource(raw: String?): LyricsSource? {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) return null
            val lower = clean.lowercase()
            return when {
                lower.contains("ttml") || lower.contains("amll") -> TTML
                lower.contains("apple") -> APPLE_MUSIC
                lower.contains("lrclib") -> LRCLIB
                lower.contains("musixmatch") || lower.contains("mxm") -> MUSIXMATCH
                lower.contains("qq") || lower.contains("qrc") -> QQ_MUSIC
                lower.contains("netease") || lower.contains("ncm") -> NETEASE
                lower.contains("better") || lower.contains("paxsenix") || lower.contains("kugou") -> BETTER_LYRICS
                else -> OTHER
            }
        }
    }
}

enum class LyricsOffsetOrigin(val label: String) {
    TRACK("Brano"),
    PROVIDER("Provider"),
    DEFAULT("Default")
}

data class ResolvedLyricsOffset(
    val offsetMs: Long,
    val origin: LyricsOffsetOrigin,
    val trackKey: String? = null,
    val provider: LyricsSource? = null
)

/**
 * Tabella pura JVM-testabile (zero dipendenze Android) per gli offset di sincronizzazione testi:
 * - Priorità di risoluzione: trackKey > provider > fallbackMs (default 0 ms)
 * - Clamp rigoroso in [-5000 ms, +5000 ms]
 * - Cap LRU su [maxTracks] brani (default 200), aggiornando la recenza anche sui lookup hit.
 */
class LyricsOffsetTable(
    val maxTracks: Int = MAX_TRACK_ENTRIES
) {
    init {
        require(maxTracks > 0) { "maxTracks must be positive" }
    }

    private val lock = Any()
    private val trackOffsets = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > maxTracks
        }
    }
    private val providerOffsets = LinkedHashMap<LyricsSource, Long>()

    fun setTrackOffset(trackKey: String, offsetMs: Long): Long {
        val clamped = clampOffset(offsetMs)
        val cleanKey = trackKey.trim()
        if (cleanKey.isEmpty()) return clamped
        synchronized(lock) {
            trackOffsets[cleanKey] = clamped
        }
        return clamped
    }

    fun getTrackOffset(trackKey: String): Long? {
        val cleanKey = trackKey.trim()
        if (cleanKey.isEmpty()) return null
        return synchronized(lock) {
            trackOffsets[cleanKey]
        }
    }

    fun hasTrackOffset(trackKey: String): Boolean {
        val cleanKey = trackKey.trim()
        if (cleanKey.isEmpty()) return false
        return synchronized(lock) {
            trackOffsets.containsKey(cleanKey)
        }
    }

    fun setProviderOffset(provider: LyricsSource, offsetMs: Long): Long {
        val clamped = clampOffset(offsetMs)
        synchronized(lock) {
            providerOffsets[provider] = clamped
        }
        return clamped
    }

    fun getProviderOffset(provider: LyricsSource): Long? {
        return synchronized(lock) {
            providerOffsets[provider]
        }
    }

    fun resolveOffset(
        trackKey: String?,
        provider: LyricsSource?,
        fallbackMs: Long = DEFAULT_OFFSET_MS
    ): Long = resolveOffsetDetail(trackKey, provider, fallbackMs).offsetMs

    fun resolveOffsetDetail(
        trackKey: String?,
        provider: LyricsSource?,
        fallbackMs: Long = DEFAULT_OFFSET_MS
    ): ResolvedLyricsOffset {
        val cleanKey = trackKey?.trim().orEmpty()
        val safeFallback = clampOffset(fallbackMs)
        return synchronized(lock) {
            if (cleanKey.isNotEmpty()) {
                val perTrack = trackOffsets[cleanKey]
                if (perTrack != null) {
                    return@synchronized ResolvedLyricsOffset(
                        offsetMs = perTrack,
                        origin = LyricsOffsetOrigin.TRACK,
                        trackKey = cleanKey,
                        provider = provider
                    )
                }
            }
            if (provider != null) {
                val perProvider = providerOffsets[provider]
                if (perProvider != null) {
                    return@synchronized ResolvedLyricsOffset(
                        offsetMs = perProvider,
                        origin = LyricsOffsetOrigin.PROVIDER,
                        trackKey = cleanKey.ifEmpty { null },
                        provider = provider
                    )
                }
            }
            ResolvedLyricsOffset(
                offsetMs = safeFallback,
                origin = LyricsOffsetOrigin.DEFAULT,
                trackKey = cleanKey.ifEmpty { null },
                provider = provider
            )
        }
    }

    fun resetTrackOffset(trackKey: String): Boolean {
        val cleanKey = trackKey.trim()
        if (cleanKey.isEmpty()) return false
        return synchronized(lock) {
            trackOffsets.remove(cleanKey) != null
        }
    }

    fun resetProviderOffset(provider: LyricsSource): Boolean {
        return synchronized(lock) {
            providerOffsets.remove(provider) != null
        }
    }

    fun resetAll() {
        synchronized(lock) {
            trackOffsets.clear()
            providerOffsets.clear()
        }
    }

    fun trackCount(): Int = synchronized(lock) { trackOffsets.size }

    fun providerCount(): Int = synchronized(lock) { providerOffsets.size }

    fun exportTracks(): Map<String, Long> = synchronized(lock) { LinkedHashMap(trackOffsets) }

    fun exportProviders(): Map<LyricsSource, Long> = synchronized(lock) { LinkedHashMap(providerOffsets) }

    fun importTracks(entries: Map<String, Long>) {
        synchronized(lock) {
            trackOffsets.clear()
            entries.entries.toList().takeLast(maxTracks).forEach { (k, v) ->
                val cleanKey = k.trim()
                if (cleanKey.isNotEmpty()) {
                    trackOffsets[cleanKey] = clampOffset(v)
                }
            }
        }
    }

    fun importProviders(entries: Map<LyricsSource, Long>) {
        synchronized(lock) {
            providerOffsets.clear()
            entries.forEach { (provider, offsetMs) ->
                providerOffsets[provider] = clampOffset(offsetMs)
            }
        }
    }

    companion object {
        const val MAX_TRACK_ENTRIES = 200
        const val MIN_OFFSET_MS = -5_000L
        const val MAX_OFFSET_MS = 5_000L
        const val DEFAULT_OFFSET_MS = 0L

        private val REGEX_WHITESPACE = Regex("""\s+""")

        fun clampOffset(offsetMs: Long): Long = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

        fun normalizeTrackKey(artist: String, title: String): String {
            val cleanTitle = title.trim().lowercase().replace(REGEX_WHITESPACE, " ")
            if (cleanTitle.isBlank()) return ""
            val cleanArtist = artist.trim().lowercase().replace(REGEX_WHITESPACE, " ")
            return "$cleanArtist|$cleanTitle"
        }
    }
}

/**
 * Store persistente per auto-offset per brano (cap LRU 200) e per provider ([LyricsSource]).
 * Condivide il file SharedPreferences di [AppPreferences] preservando la chiave legacy
 * `per_track_sync_offsets_v1` per retrocompatibilità completa.
 */
object LyricsOffsetStore {
    const val MAX_TRACK_ENTRIES = LyricsOffsetTable.MAX_TRACK_ENTRIES
    const val MIN_OFFSET_MS = LyricsOffsetTable.MIN_OFFSET_MS
    const val MAX_OFFSET_MS = LyricsOffsetTable.MAX_OFFSET_MS
    const val DEFAULT_OFFSET_MS = LyricsOffsetTable.DEFAULT_OFFSET_MS

    private const val PREFS_NAME = "dynamic_lyrics_prefs"
    private const val KEY_PER_TRACK_OFFSET_MAP = "per_track_sync_offsets_v1"
    private const val KEY_PER_PROVIDER_OFFSET_MAP = "per_provider_sync_offsets_v1"

    private val table = LyricsOffsetTable(MAX_TRACK_ENTRIES)

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        init(sp)
    }

    @Synchronized
    fun init(sharedPreferences: SharedPreferences) {
        if (prefs === sharedPreferences) return
        prefs = sharedPreferences
        loadFromPrefsLocked(sharedPreferences)
        bumpRevision()
    }

    fun normalizeTrackKey(artist: String, title: String): String =
        LyricsOffsetTable.normalizeTrackKey(artist, title)

    fun setTrackOffset(trackKey: String, offsetMs: Long): Long {
        val clamped = table.setTrackOffset(trackKey, offsetMs)
        persistTracks()
        bumpRevision()
        return clamped
    }

    fun getTrackOffset(trackKey: String): Long? = table.getTrackOffset(trackKey)

    fun hasTrackOffset(trackKey: String): Boolean = table.hasTrackOffset(trackKey)

    fun setProviderOffset(provider: LyricsSource, offsetMs: Long): Long {
        val clamped = table.setProviderOffset(provider, offsetMs)
        persistProviders()
        bumpRevision()
        return clamped
    }

    fun getProviderOffset(provider: LyricsSource): Long? = table.getProviderOffset(provider)

    fun resolveOffset(
        trackKey: String?,
        provider: LyricsSource?,
        fallbackMs: Long = DEFAULT_OFFSET_MS
    ): Long = table.resolveOffset(trackKey, provider, fallbackMs)

    fun resolveOffsetDetail(
        trackKey: String?,
        provider: LyricsSource?,
        fallbackMs: Long = DEFAULT_OFFSET_MS
    ): ResolvedLyricsOffset = table.resolveOffsetDetail(trackKey, provider, fallbackMs)

    fun resetTrackOffset(trackKey: String): Boolean {
        val removed = table.resetTrackOffset(trackKey)
        if (removed) {
            persistTracks()
            bumpRevision()
        }
        return removed
    }

    fun resetProviderOffset(provider: LyricsSource): Boolean {
        val removed = table.resetProviderOffset(provider)
        if (removed) {
            persistProviders()
            bumpRevision()
        }
        return removed
    }

    fun resetAll() {
        table.resetAll()
        persistTracks()
        persistProviders()
        bumpRevision()
    }

    fun trackCount(): Int = table.trackCount()

    fun providerCount(): Int = table.providerCount()

    fun exportTracks(): Map<String, Long> = table.exportTracks()

    fun exportProviders(): Map<LyricsSource, Long> = table.exportProviders()

    fun importTracks(entries: Map<String, Long>) {
        table.importTracks(entries)
        persistTracks()
        bumpRevision()
    }

    fun importProviders(entries: Map<LyricsSource, Long>) {
        table.importProviders(entries)
        persistProviders()
        bumpRevision()
    }

    internal fun resetForTests() {
        prefs = null
        table.resetAll()
        _revision.value = 0L
    }

    private fun bumpRevision() {
        _revision.value = _revision.value + 1L
    }

    private fun loadFromPrefsLocked(sp: SharedPreferences) {
        val rawTracks = runCatching { sp.getString(KEY_PER_TRACK_OFFSET_MAP, "") }.getOrNull().orEmpty()
        if (rawTracks.isNotBlank()) {
            val loaded = LinkedHashMap<String, Long>()
            runCatching {
                val obj = JSONObject(rawTracks)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key.isNotBlank()) {
                        loaded[key] = LyricsOffsetTable.clampOffset(obj.optLong(key, DEFAULT_OFFSET_MS))
                    }
                }
            }
            table.importTracks(loaded)
        }

        val rawProviders = runCatching { sp.getString(KEY_PER_PROVIDER_OFFSET_MAP, "") }.getOrNull().orEmpty()
        if (rawProviders.isNotBlank()) {
            val loaded = LinkedHashMap<LyricsSource, Long>()
            runCatching {
                val obj = JSONObject(rawProviders)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val source = LyricsSource.fromId(key) ?: continue
                    loaded[source] = LyricsOffsetTable.clampOffset(obj.optLong(key, DEFAULT_OFFSET_MS))
                }
            }
            table.importProviders(loaded)
        }
    }

    private fun persistTracks() {
        val sp = prefs ?: return
        val entries = table.exportTracks()
        runCatching {
            val obj = JSONObject()
            for ((k, v) in entries) {
                obj.put(k, v)
            }
            sp.edit().putString(KEY_PER_TRACK_OFFSET_MAP, obj.toString()).apply()
        }
    }

    private fun persistProviders() {
        val sp = prefs ?: return
        val entries = table.exportProviders()
        runCatching {
            val obj = JSONObject()
            for ((provider, offset) in entries) {
                obj.put(provider.id, offset)
            }
            sp.edit().putString(KEY_PER_PROVIDER_OFFSET_MAP, obj.toString()).apply()
        }
    }
}
