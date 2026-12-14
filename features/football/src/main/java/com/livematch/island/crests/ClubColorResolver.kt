package com.livematch.island.crests

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object ClubColorResolver {
    private const val PREFERENCES_NAME = "club_color_cache"
    private const val PREFERENCES_PREFIX = "club."
    private const val FALLBACK_CACHE_TTL_MS = 30L * 60L * 1000L
    private const val CONNECT_TIMEOUT_MS = 2_500
    private const val READ_TIMEOUT_MS = 2_500
    private const val MAX_API_RESPONSE_BYTES = 1_000_000
    private const val MAX_BADGE_BYTES = 5_000_000

    private data class CacheEntry(
        val colors: TeamGlassColors,
        val fallbackExpiresAtMs: Long? = null
    )

    private data class ApiTeam(
        val colors: TeamGlassColors?,
        val badgeUrl: String?
    )

    private val memoryCache = ConcurrentHashMap<String, CacheEntry>()

    private val localColors = buildMap {
        fun register(colors: TeamGlassColors, vararg names: String) {
            names.forEach { name -> put(normalizeTeamKey(name), colors) }
        }

        register(teamColors(0xFF8B1E3F, 0xFFE6B84A), "AS Roma", "Roma")
        register(teamColors(0xFF0756A8, 0xFFB51F3A), "FC Barcelona", "Barcelona", "Barcellona", "Barça")
        register(
            teamColors(0xFF0877B8, 0xFFE4B84B),
            "Inter", "Inter Milan", "Inter Milano", "FC Internazionale",
            "Internazionale", "FC Internazionale Milano"
        )
        register(teamColors(0xFFB51F32, 0xFF242424), "AC Milan", "Milan")
        register(teamColors(0xFF30343B, 0xFFC7A744), "Juventus", "Juventus FC", "Juve")
        register(teamColors(0xFF168CCB, 0xFF07518A), "SSC Napoli", "Napoli")
        register(teamColors(0xFF168AC0, 0xFF213B72), "SS Lazio", "Lazio")
        register(teamColors(0xFFDB2638, 0xFFE6B84A), "Arsenal")
        register(teamColors(0xFFC8102E, 0xFFE4B33B), "Manchester United", "Man Utd", "Man United")
        register(teamColors(0xFFCC2030, 0xFFE6B84A), "Liverpool")
        register(teamColors(0xFFC8102E, 0xFF183B70), "Bayern Munich", "Bayern", "Bayern Monaco")
        register(teamColors(0xFF17457B, 0xFFC72C4B), "Paris Saint-Germain", "PSG")
        register(teamColors(0xFFBFA253, 0xFF174A8B), "Real Madrid")
        register(teamColors(0xFF0871B9, 0xFFE5B735), "Manchester City", "Man City")
        register(teamColors(0xFF123C78, 0xFFE2B544), "Chelsea")
        register(teamColors(0xFF17478A, 0xFFDA2437), "Atletico Madrid", "Atletico de Madrid")
    }

    fun resolveLocal(teamName: String): TeamGlassColors? =
        localColors[normalizeTeamKey(teamName)] ?: Big5ClubRegistry.findClub(teamName)?.let { club ->
            val p = runCatching { Color.parseColor(club.primaryColorHex) }.getOrNull() ?: return@let null
            val s = runCatching { Color.parseColor(club.secondaryColorHex) }.getOrNull() ?: p
            teamColors(p.toLong() and 0xFFFFFFFFL, s.toLong() and 0xFFFFFFFFL)
        }

    suspend fun resolve(
        context: Context,
        teamName: String,
        badgeBitmap: Bitmap? = null
    ): TeamGlassColors = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val key = normalizeTeamKey(teamName)
        if (key.isBlank()) return@withContext deterministicFallback(teamName)

        resolveLocal(teamName)?.let { colors ->
            cache(appContext, key, colors, persist = false)
            return@withContext colors
        }
        readCache(appContext, key)?.let { return@withContext it }

        val apiTeam = queryTheSportsDb(teamName)
        apiTeam?.colors?.let { colors ->
            cache(appContext, key, colors, persist = true)
            return@withContext colors
        }

        val suppliedBadge = badgeBitmap?.takeUnless { it.isRecycled }
        suppliedBadge?.let(TeamPaletteExtractor::extractTeamColorsOrNull)?.let { colors ->
            cache(appContext, key, colors, persist = true)
            return@withContext colors
        }

        val downloadedBadge = apiTeam?.badgeUrl?.let(::downloadBadge)
        if (downloadedBadge != null) {
            val colors = try {
                TeamPaletteExtractor.extractTeamColorsOrNull(downloadedBadge)
            } finally {
                downloadedBadge.recycle()
            }
            colors?.let {
                cache(appContext, key, it, persist = true)
                return@withContext it
            }
        }

        deterministicFallback(teamName).also { colors ->
            cache(appContext, key, colors, persist = false, fallback = true)
        }
    }

    fun resolveImmediate(
        context: Context,
        teamName: String,
        badgeBitmap: Bitmap? = null
    ): TeamGlassColors {
        val appContext = context.applicationContext
        val key = normalizeTeamKey(teamName)
        if (key.isBlank()) return deterministicFallback(teamName)

        resolveLocal(teamName)?.let { colors ->
            cache(appContext, key, colors, persist = false)
            return colors
        }
        readCache(appContext, key)?.let { return it }

        val image = badgeBitmap?.takeUnless { it.isRecycled }
        if (image != null) {
            TeamPaletteExtractor.extractTeamColorsOrNull(image)?.let { colors ->
                cache(appContext, key, colors, persist = true)
                return colors
            }
        }

        return deterministicFallback(teamName)
    }

    fun deterministicFallback(teamName: String): TeamGlassColors {
        val palette = intArrayOf(
            0xFF2563EB.toInt(),
            0xFFDB334A.toInt(),
            0xFF0F9B72.toInt(),
            0xFFB87912.toInt(),
            0xFF8052C8.toInt(),
            0xFF078DA5.toInt(),
            0xFFC13A89.toInt(),
            0xFFCB5B18.toInt()
        )
        val index = Math.floorMod(normalizeTeamKey(teamName).hashCode(), palette.size)
        return deriveColors(palette[index])
    }

    private fun queryTheSportsDb(teamName: String): ApiTeam? {
        val query = TeamAliasRegistry.resolveSearchAlias(teamName).ifBlank { teamName.trim() }
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val response = httpGetString(
            "https://www.thesportsdb.com/api/v1/json/123/searchteams.php?t=$encoded"
        ) ?: return null
        return try {
            val teams = JSONObject(response).optJSONArray("teams") ?: return null
            val expectedKey = normalizeTeamKey(teamName)
            val expectedTokens = TeamAliasRegistry.normalizedTokens(teamName).toSet()
            var selected: JSONObject? = null
            var selectedScore = -1

            for (index in 0 until teams.length()) {
                val candidate = teams.optJSONObject(index) ?: continue
                val sport = candidate.optString("strSport")
                if (sport.isNotBlank() && !sport.equals("Soccer", ignoreCase = true)) continue
                val candidateName = candidate.optString("strTeam")
                val candidateKey = normalizeTeamKey(candidateName)
                val candidateTokens = TeamAliasRegistry.normalizedTokens(candidateName).toSet()
                val matches = candidateKey == expectedKey ||
                    (expectedTokens.isNotEmpty() && candidateTokens == expectedTokens)
                if (!matches) continue

                val score = if (candidateKey == expectedKey) 2 else 1
                if (score > selectedScore) {
                    selected = candidate
                    selectedScore = score
                }
            }

            val team = selected ?: return null
            ApiTeam(
                colors = readApiColors(team),
                badgeUrl = team.optString("strBadge").takeIf { it.startsWith("https://", true) }
                    ?: team.optString("strTeamBadge").takeIf { it.startsWith("https://", true) }
            )
        } catch (_: JSONException) {
            null
        }
    }

    private fun readApiColors(team: JSONObject): TeamGlassColors? {
        val candidates = listOf(
            "strTeamColour1", "strTeamColor1", "strColour1", "strColor1",
            "strKitColour1", "strKitColor1", "strTeamColour2", "strTeamColor2",
            "strColour2", "strColor2", "strKitColour2", "strKitColor2",
            "strTeamColour3", "strTeamColor3", "strColour3", "strColor3",
            "strKitColour3", "strKitColor3"
        ).mapNotNull { key -> parseClubColor(team.optString(key)) }
            .filter(::isUsableClubColor)
            .distinct()
        val primary = candidates.firstOrNull() ?: return null
        return deriveColors(primary, candidates.getOrNull(1))
    }

    private fun parseClubColor(value: String): Int? {
        val cleaned = value.trim()
        if (cleaned.isEmpty() || cleaned.equals("null", true)) return null
        val named = when (cleaned.lowercase(Locale.ROOT)) {
            "navy", "navy blue" -> "#001F5B"
            "sky blue", "light blue" -> "#38A8E0"
            "royal blue" -> "#4169E1"
            "maroon", "claret" -> "#7A1235"
            "gold" -> "#D4A72C"
            "silver" -> "#AEB8C2"
            "orange" -> "#F07818"
            "purple" -> "#7438A8"
            else -> null
        }
        if (named != null) return Color.parseColor(named)
        val normalized = if (cleaned.matches(Regex("(?i)[0-9a-f]{6}"))) "#$cleaned" else cleaned
        return try {
            Color.parseColor(normalized)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun isUsableClubColor(color: Int): Boolean {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        return hsl[1] >= 0.22f && hsl[2] in 0.14f..0.84f
    }

    private fun deriveColors(primary: Int, secondary: Int? = null): TeamGlassColors {
        val primaryHsl = FloatArray(3)
        ColorUtils.colorToHSL(primary, primaryHsl)
        primaryHsl[1] = primaryHsl[1].coerceIn(0.48f, 0.88f)
        primaryHsl[2] = primaryHsl[2].coerceIn(0.32f, 0.66f)
        val saturatedPrimary = ColorUtils.HSLToColor(primaryHsl)

        val secondaryColor = secondary?.takeIf { it != primary } ?: run {
            val secondaryHsl = primaryHsl.copyOf()
            secondaryHsl[0] = (secondaryHsl[0] + 36f) % 360f
            secondaryHsl[1] = 0.74f
            secondaryHsl[2] = 0.48f
            ColorUtils.HSLToColor(secondaryHsl)
        }
        val textHsl = primaryHsl.copyOf()
        textHsl[1] = 0.45f
        textHsl[2] = 0.90f
        return TeamGlassColors(
            primary = saturatedPrimary,
            secondary = secondaryColor,
            pastelTextColor = ColorUtils.HSLToColor(textHsl)
        )
    }

    private fun downloadBadge(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "DynamicCore/1.0")
            }
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readNBytes(MAX_BADGE_BYTES + 1) }
            if (bytes.size > MAX_BADGE_BYTES) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: IOException) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun httpGetString(url: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "DynamicCore/1.0")
            }
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readNBytes(MAX_API_RESPONSE_BYTES + 1) }
            if (bytes.size > MAX_API_RESPONSE_BYTES) return null
            String(bytes, Charsets.UTF_8)
        } catch (_: IOException) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun cache(
        context: Context,
        key: String,
        colors: TeamGlassColors,
        persist: Boolean,
        fallback: Boolean = false
    ) {
        val expiresAt = if (fallback) System.currentTimeMillis() + FALLBACK_CACHE_TTL_MS else null
        memoryCache[key] = CacheEntry(colors, expiresAt)
        if (persist) {
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(
                    "$PREFERENCES_PREFIX$key",
                    listOf(colors.primary, colors.secondary, colors.pastelTextColor)
                        .joinToString("|", transform = ::colorToHex)
                )
                .apply()
        }
    }

    private fun readCache(context: Context, key: String): TeamGlassColors? {
        val cached = memoryCache[key]
        if (cached != null) {
            val expiry = cached.fallbackExpiresAtMs
            if (expiry == null || expiry > System.currentTimeMillis()) return cached.colors
            memoryCache.remove(key, cached)
        }

        val stored = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getString("$PREFERENCES_PREFIX$key", null)
            ?: return null
        val colors = stored.split('|').takeIf { it.size == 3 }
            ?.mapNotNull(::parseClubColor)
            ?.takeIf { it.size == 3 }
            ?.let { TeamGlassColors(it[0], it[1], it[2]) }
            ?: return null
        memoryCache[key] = CacheEntry(colors)
        return colors
    }

    private fun colorToHex(color: Int): String =
        String.format(Locale.ROOT, "#%08X", color)

    private fun normalizeTeamKey(teamName: String): String =
        TeamAliasRegistry.canonicalMatchSlug(teamName.trim())

    private fun teamColors(primary: Long, secondary: Long): TeamGlassColors =
        TeamGlassColors(primary.toInt(), secondary.toInt(), 0xFFF1F5F9.toInt())
}
