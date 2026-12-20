package com.bitchord.island

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.abs

data class LyricSyllable(
    val startMs: Long,
    val endMs: Long,
    val startChar: Int,
    val endChar: Int
)

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val syllables: List<LyricSyllable> = emptyList()
) {
    fun charsSungAt(positionMs: Long): Float {
        val cleanLen = text.trim().length
        if (cleanLen == 0) return 0f
        if (positionMs <= startMs) return 0f
        if (positionMs >= endMs) return cleanLen.toFloat()
        if (syllables.isEmpty()) {
            val span = (endMs - startMs).coerceAtLeast(1L).toFloat()
            return ((positionMs - startMs) / span).coerceIn(0f, 1f) * cleanLen
        }
        for (syl in syllables) {
            if (positionMs < syl.startMs) return syl.startChar.toFloat()
            if (positionMs < syl.endMs) {
                val span = (syl.endMs - syl.startMs).coerceAtLeast(1L).toFloat()
                val frac = ((positionMs - syl.startMs) / span).coerceIn(0f, 1f)
                return syl.startChar + frac * (syl.endChar - syl.startChar)
            }
        }
        return cleanLen.toFloat()
    }
}
data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val fullText: String,
    val words: List<LyricWord>,
    val hasWordTimestamps: Boolean = false,
    val translation: String? = null
)
data class CoverPalette(
    val primary: Color = Color(0xFF282038),
    val secondary: Color = Color(0xFF14111C),
    val accent: Color = Color(0xFF564787)
)

object LyricsRepository {
    private const val USER_AGENT = "BitChordIsland/3.0"

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val fastClient = OkHttpClient.Builder()
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(5500, TimeUnit.MILLISECONDS)
        .build()

    // Cache in memoria per gli ultimi 64 brani (riproduzioni ripetute istantanee a 0 rete)
    private val lyricsCache = LruCache<String, List<LyricLine>>(64)

    // Regex pre-compilate una sola volta
    private val leadingTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTagRegex = Regex("""<(\d{1,3}):(\d{2})[.:](\d{1,3})>([^<]*)""")
    private val regexExplicitEmoji = Regex("""^[🅴\s]+""")
    private val regexExplicitTag = Regex("""^[\[\(]E[\]\)]\s*""", RegexOption.IGNORE_CASE)
    private val regexMultiSpace = Regex("""\s+""")
    private val regexParens = Regex("""\s*[\(\[].*?[\)\]]""")
    private val regexFeat = Regex("""\s+(feat\.|ft\.).*$""", RegexOption.IGNORE_CASE)
    private val LYRICSPLUS_MIRRORS = listOf(
        "https://lyricsplus.prjktla.my.id/v2/lyrics/get",
        "https://lyricsplus.atomix.one/v2/lyrics/get",
        "https://lyricsplus.binimum.org/v2/lyrics/get",
        "https://lyricsplus.prjktla.workers.dev/v2/lyrics/get",
        "https://lyricsplus-seven.vercel.app/v2/lyrics/get",
        "https://lyrics-plus-backend.vercel.app/v2/lyrics/get"
    )
    private val lastGoodLyricsPlusMirror = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private const val BINI_BASE = "https://lyrics-api.binimum.org/"
    private const val LRC_RED_BASE = "https://lrc.red/"
    private const val BETTER_LYRICS_BASE = "https://lyrics-api.boidu.dev/getLyrics"
    private const val UNISON_BASE = "https://unison.boidu.dev/lyrics"

    private fun splitMainAndTranslation(raw: String): Pair<String, String?> {
        val caretIdx = raw.indexOf('^')
        if (caretIdx < 0) return raw.trim() to null
        val main = raw.substring(0, caretIdx).trim()
        val trans = raw.substring(caretIdx + 1).trim().takeIf { it.isNotEmpty() }
        return main to trans
    }

    private val regexDiacritics = Regex("""\p{InCombiningDiacriticalMarks}+""")

    suspend fun fetchSyncedLyrics(title: String, artist: String, durationSec: Long): List<LyricLine> =
        withContext(Dispatchers.IO) {
            val rawTitle = stripLeadingBadges(title)
            val rawArtist = artist.trim()
            if (rawTitle.isBlank()) return@withContext emptyList()

            val cacheKey = "${rawTitle.lowercase()}|${rawArtist.lowercase()}|$durationSec"
            lyricsCache.get(cacheKey)?.let { return@withContext it }

            val cleanTitle = cleanTrackTitle(rawTitle)
            val leetTitle = normalizeLeet(cleanTitle)
            val asciiTitle = stripAccents(leetTitle)
            val primaryArtist = rawArtist.split(",", "&", "feat.", "ft.", " x ", " X ")
                .firstOrNull()?.trim().orEmpty()

            val bestTitle = cleanTitle.ifBlank { rawTitle }
            val bestArtist = primaryArtist.ifBlank { rawArtist }

            val titleVariants = deduplicateCaseInsensitive(listOf(rawTitle, cleanTitle, leetTitle, asciiTitle))
            val artistVariants = deduplicateCaseInsensitive(
                buildList {
                    if (rawArtist.isNotBlank()) add(rawArtist)
                    if (primaryArtist.isNotBlank()) add(primaryArtist)
                    addAll(artistAliases(bestArtist))
                }
            )

            val result = coroutineScope {
                // 1. Identifica subito la registrazione (ISRC) via BiniLyrics in parallelo con gli altri
                val biniHitDeferred = async { identifyBini(bestTitle, bestArtist, durationSec) }
                val betterDeferred = async { queryBetterLyrics(bestTitle, bestArtist, durationSec) }
                val unisonDeferred = async { queryUnison(bestTitle, bestArtist, durationSec) }
                val lrclibDeferred = async {
                    fetchFromLrclib(titleVariants, artistVariants, durationSec, bestTitle, bestArtist, cleanTitle, leetTitle, asciiTitle)
                }

                val biniHit = runCatching { biniHitDeferred.await() }.getOrNull()
                val lrcRedDeferred = async { queryLrcRed(biniHit) }
                val lpDeferred = async { queryLyricsPlus(bestTitle, bestArtist, durationSec, biniHit?.isrc) }

                val candidates = listOf(
                    lrcRedDeferred,
                    betterDeferred,
                    lpDeferred,
                    unisonDeferred,
                    lrclibDeferred
                )

                var firstLineSynced: List<LyricLine> = emptyList()
                for (cand in candidates) {
                    val lines = runCatching { cand.await() }.getOrDefault(emptyList())
                    if (lines.any { it.hasWordTimestamps }) {
                        candidates.forEach { it.cancel() }
                        return@coroutineScope lines
                    }
                    if (firstLineSynced.isEmpty() && lines.isNotEmpty()) {
                        firstLineSynced = lines
                    }
                }
                firstLineSynced
            }

            if (result.isNotEmpty()) {
                lyricsCache.put(cacheKey, result)
            }
            result
        }

    private suspend fun fetchFromLrclib(
        titleVariants: List<String>,
        artistVariants: List<String>,
        durationSec: Long,
        expectedTitle: String,
        expectedArtist: String,
        cleanTitle: String,
        leetTitle: String,
        asciiTitle: String
    ): List<LyricLine> {
        // 1. Endpoint esatto /api/get
        for (t in titleVariants) {
            for (a in artistVariants) {
                currentCoroutineContext().ensureActive()
                val direct = queryGetEndpoint(t, a, durationSec)
                if (direct.isNotEmpty()) return direct
            }
        }

        // 2. Endpoint /api/search strutturato
        for (t in titleVariants) {
            for (a in artistVariants) {
                currentCoroutineContext().ensureActive()
                val found = querySearchEndpoint(
                    trackName = t,
                    artistName = a,
                    freeQuery = null,
                    durationSec = durationSec,
                    expectedTitle = expectedTitle,
                    expectedArtist = expectedArtist
                )
                if (found.isNotEmpty()) return found
            }
        }

        // 3. Fallback /api/search libero (?q=)
        val freeQueries = deduplicateCaseInsensitive(
            listOf(
                "$cleanTitle ${artistVariants.firstOrNull().orEmpty()}".trim(),
                "$leetTitle ${artistVariants.lastOrNull().orEmpty()}".trim(),
                "$asciiTitle ${artistVariants.lastOrNull().orEmpty()}".trim(),
                leetTitle
            )
        )
        for (q in freeQueries) {
            currentCoroutineContext().ensureActive()
            val found = querySearchEndpoint(
                trackName = null,
                artistName = null,
                freeQuery = q,
                durationSec = durationSec,
                expectedTitle = expectedTitle,
                expectedArtist = expectedArtist
            )
            if (found.isNotEmpty()) return found
        }

        return emptyList()
    }

    private fun deduplicateCaseInsensitive(items: List<String>): List<String> {
        val seen = HashSet<String>(items.size)
        val out = ArrayList<String>(items.size)
        for (item in items) {
            val trimmed = item.trim()
            if (trimmed.isNotEmpty() && seen.add(trimmed.lowercase())) {
                out.add(trimmed)
            }
        }
        return out
    }

    private fun stripLeadingBadges(raw: String): String {
        return raw
            .replace(regexExplicitEmoji, "")
            .replace(regexExplicitTag, "")
            .replace(regexMultiSpace, " ")
            .trim()
    }

    private fun cleanTrackTitle(raw: String): String {
        return raw
            .replace(regexParens, "")
            .replace(regexFeat, "")
            .replace(regexMultiSpace, " ")
            .trim()
    }

    private fun artistAliases(artist: String): List<String> {
        val lower = artist.lowercase().trim()
        return when (lower) {
            "tha supreme", "thasupreme" -> listOf("thasup")
            "thasup" -> listOf("tha Supreme")
            else -> emptyList()
        }
    }

    private fun normalizeLeet(text: String): String {
        val sb = StringBuilder(text.length)
        for (i in text.indices) {
            val ch = text[i]
            val prevIsLetter = i > 0 && text[i - 1].isLetter()
            val nextIsLetter = i + 1 < text.length && text[i + 1].isLetter()
            val mapped = when (ch) {
                '@' -> 'a'
                '$' -> 's'
                '!' -> if (prevIsLetter || nextIsLetter) 'i' else ch
                '+' -> if (prevIsLetter && nextIsLetter) 't' else ch
                '3' -> if (prevIsLetter || nextIsLetter) 'e' else ch
                '0' -> if (prevIsLetter || nextIsLetter) 'o' else ch
                '1' -> if (prevIsLetter || nextIsLetter) 'i' else ch
                '5' -> if (prevIsLetter || nextIsLetter) 's' else ch
                '7' -> if (prevIsLetter || nextIsLetter) 't' else ch
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString().replace(regexMultiSpace, " ").trim()
    }

    private fun stripAccents(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
        return normalized.replace(regexDiacritics, "")
    }

    private fun extractSyncedLrc(obj: JSONObject): String? {
        if (obj.isNull("syncedLyrics")) return null
        val synced = obj.optString("syncedLyrics", "").trim()
        return if (synced.isBlank() || synced.equals("null", ignoreCase = true)) null else synced
    }

    private suspend fun httpGetString(url: String): String? = suspendCancellableCoroutine { cont ->
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        val call = client.newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = try {
                    response.use { resp ->
                        if (resp.isSuccessful) resp.body?.string() else null
                    }
                } catch (_: Exception) {
                    null
                }
                if (cont.isActive) cont.resume(body)
            }
        })
    }

    private suspend fun httpGetStringFast(url: String): String? = suspendCancellableCoroutine { cont ->
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        val call = fastClient.newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = try {
                    response.use { resp ->
                        if (resp.isSuccessful) resp.body?.string() else null
                    }
                } catch (_: Exception) {
                    null
                }
                if (cont.isActive) cont.resume(body)
            }
        })
    }

    private suspend fun queryGetEndpoint(title: String, artist: String, durationSec: Long): List<LyricLine> {
        return try {
            val qTitle = URLEncoder.encode(title, "UTF-8")
            val qArtist = URLEncoder.encode(artist, "UTF-8")
            val url = "https://lrclib.net/api/get?track_name=$qTitle&artist_name=$qArtist" +
                if (durationSec > 0) "&duration=$durationSec" else ""
            val body = httpGetString(url) ?: return emptyList()
            val synced = extractSyncedLrc(JSONObject(body)) ?: return emptyList()
            parseLrc(synced)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun querySearchEndpoint(
        trackName: String?,
        artistName: String?,
        freeQuery: String?,
        durationSec: Long,
        expectedTitle: String = "",
        expectedArtist: String = ""
    ): List<LyricLine> {
        return try {
            val url = if (!freeQuery.isNullOrBlank()) {
                val q = URLEncoder.encode(freeQuery.trim(), "UTF-8")
                "https://lrclib.net/api/search?q=$q"
            } else {
                val qTitle = URLEncoder.encode(trackName.orEmpty().trim(), "UTF-8")
                val qArtist = URLEncoder.encode(artistName.orEmpty().trim(), "UTF-8")
                "https://lrclib.net/api/search?track_name=$qTitle&artist_name=$qArtist"
            }
            val body = httpGetString(url) ?: return emptyList()
            val arr = JSONArray(body)

            val normExpectedTitle = normalizeForMatch(expectedTitle.ifBlank { trackName.orEmpty() })
            val normExpectedArtist = normalizeForMatch(expectedArtist.ifBlank { artistName.orEmpty() })

            data class Candidate(val penalty: Int, val diff: Long, val synced: String)
            val candidates = ArrayList<Candidate>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val synced = extractSyncedLrc(obj) ?: continue
                val itemTitle = normalizeForMatch(obj.optString("trackName", obj.optString("name", "")))
                val itemArtist = normalizeForMatch(obj.optString("artistName", ""))
                val titleMatch = normExpectedTitle.isBlank() ||
                    itemTitle == normExpectedTitle ||
                    itemTitle.contains(normExpectedTitle) ||
                    normExpectedTitle.contains(itemTitle)
                val artistMatch = normExpectedArtist.isBlank() ||
                    itemArtist == normExpectedArtist ||
                    itemArtist.contains(normExpectedArtist) ||
                    normExpectedArtist.contains(itemArtist)

                // In free-text fallback, skip tracks that match neither title nor artist
                if (!freeQuery.isNullOrBlank() && !titleMatch) continue
                if (!freeQuery.isNullOrBlank() && normExpectedArtist.isNotBlank() && !artistMatch) continue

                val itemDur = obj.optDouble("duration", -1.0).toLong()
                val diff = if (durationSec > 0L && itemDur > 0L) {
                    abs(itemDur - durationSec)
                } else {
                    Long.MAX_VALUE
                }
                if (durationSec > 0L && diff != Long.MAX_VALUE && diff > 15L) continue

                val penalty = (if (itemTitle == normExpectedTitle) 0 else if (titleMatch) 1 else 4) +
                    (if (itemArtist == normExpectedArtist) 0 else if (artistMatch) 1 else 3)
                candidates.add(Candidate(penalty, diff, synced))
            }
            if (candidates.isEmpty()) return emptyList()

            val ordered = candidates.sortedWith(
                compareBy<Candidate> { it.penalty }
                    .thenBy { if (it.diff <= 4L) 0 else if (it.diff <= 12L) 1 else 2 }
                    .thenBy { it.diff }
            )

            for (cand in ordered) {
                val parsed = parseLrc(cand.synced)
                if (parsed.isNotEmpty()) return parsed
            }
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun normalizeForMatch(raw: String): String {
        if (raw.isBlank()) return ""
        return stripAccents(normalizeLeet(cleanTrackTitle(stripLeadingBadges(raw))))
            .lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(regexMultiSpace, " ")
            .trim()
    }

    private fun parseTimestampMs(minStr: String, secStr: String, msStr: String): Long {
        val min = minStr.toLongOrNull() ?: 0L
        val sec = secStr.toLongOrNull() ?: 0L
        if (msStr.isEmpty()) return min * 60_000L + sec * 1_000L
        val msRaw = msStr.toLongOrNull() ?: 0L
        val ms = when (msStr.length) {
            1 -> msRaw * 100L
            2 -> msRaw * 10L
            else -> msRaw
        }
        return min * 60_000L + sec * 1_000L + ms
    }

    fun parseLrc(rawLrc: String): List<LyricLine> {
        val rawEntries = ArrayList<Pair<Long, String>>()
        rawLrc.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed[0] != '[') return@forEach

            val timestamps = ArrayList<Long>(2)
            var cursor = 0
            while (cursor < trimmed.length) {
                val match = leadingTagRegex.find(trimmed, cursor)
                if (match == null || match.range.first != cursor) break
                timestamps.add(
                    parseTimestampMs(
                        match.groupValues[1],
                        match.groupValues[2],
                        match.groupValues[3]
                    )
                )
                cursor = match.range.last + 1
            }

            if (timestamps.isEmpty()) return@forEach
            val content = trimmed.substring(cursor).trim()
            if (content.isNotEmpty()) {
                for (ts in timestamps) {
                    rawEntries.add(ts to content)
                }
            }
        }

        val sorted = rawEntries.sortedBy { it.first }
        return sorted.mapIndexed { idx, (startMs, rawContent) ->
            val (content, lineTranslation) = splitMainAndTranslation(rawContent)
            val nextStart = sorted.getOrNull(idx + 1)?.first ?: (startMs + 4_500L)
            val endMs = nextStart.coerceAtLeast(startMs + 800L)
            val wordMatches = wordTagRegex.findAll(content).toList()
            if (wordMatches.isNotEmpty()) {
                val words = buildList {
                    val firstMatch = wordMatches.first()
                    val firstWordStart = parseTimestampMs(
                        firstMatch.groupValues[1],
                        firstMatch.groupValues[2],
                        firstMatch.groupValues[3]
                    )
                    if (firstMatch.range.first > 0) {
                        val leadingText = content.substring(0, firstMatch.range.first)
                        if (leadingText.isNotBlank()) {
                            add(LyricWord(leadingText, startMs, firstWordStart.coerceAtLeast(startMs + 80L)))
                        }
                    }
                    wordMatches.forEachIndexed { wIdx, m ->
                        val wStart = parseTimestampMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                        val wEnd = wordMatches.getOrNull(wIdx + 1)?.let { n ->
                            parseTimestampMs(n.groupValues[1], n.groupValues[2], n.groupValues[3])
                        } ?: endMs
                        add(LyricWord(m.groupValues[4], wStart, wEnd.coerceAtLeast(wStart + 80L)))
                    }
                }
                LyricLine(
                    startMs = startMs,
                    endMs = endMs,
                    fullText = words.joinToString("") { it.text }.trim(),
                    words = words,
                    hasWordTimestamps = true,
                    translation = lineTranslation
                )
            } else {
                val tokens = content.split(' ').filter { it.isNotEmpty() }
                val rawSpanMs = (endMs - startMs).coerceAtLeast(600L)
                val maxNaturalMs = (content.length * 105L).coerceIn(1400L, 9500L)
                val vocalDurationMs = minOf((rawSpanMs * 0.90f).toLong(), maxNaturalMs).coerceAtLeast(500L)
                val totalChars = tokens.sumOf { it.length }.coerceAtLeast(1)
                var cursor = startMs
                val words = tokens.mapIndexed { tIdx, token ->
                    val slice = (vocalDurationMs * token.length) / totalChars
                    val wStart = cursor
                    val wEnd = if (tIdx == tokens.lastIndex) (startMs + vocalDurationMs) else (cursor + slice)
                    cursor = wEnd
                    LyricWord(if (tIdx == tokens.lastIndex) token else "$token ", wStart, wEnd.coerceAtLeast(wStart + 60L))
                }
                LyricLine(
                    startMs = startMs,
                    endMs = endMs,
                    fullText = content,
                    words = words,
                    hasWordTimestamps = false,
                    translation = lineTranslation
                )
            }
        }
    }

    private data class BiniHit(val isrc: String?, val lyricsUrl: String?)

    private suspend fun identifyBini(title: String, artist: String, durationSec: Long): BiniHit? {
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val dur = if (durationSec > 0L) "&duration=$durationSec" else ""
        val body = httpGetStringFast("${BINI_BASE}?track=$qTitle&artist=$qArtist$dur")?.trim().orEmpty()
        if (!body.startsWith("{")) return null
        return runCatching {
            val obj = JSONObject(body)
            val isrc = obj.optString("isrc", "").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) }
            val url = obj.optString("lyricsUrl", obj.optString("url", "")).trim().takeIf { it.startsWith("http") }
            if (isrc != null || url != null) BiniHit(isrc, url) else null
        }.getOrNull()
    }

    private suspend fun fetchTtmlFromUrl(url: String): List<LyricLine> {
        val raw = httpGetStringFast(url)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val ttml = if (raw.startsWith("{")) {
            val obj = runCatching { JSONObject(raw) }.getOrNull()
            obj?.optString("ttml", obj.optString("lyrics", "")).orEmpty()
        } else raw
        return if (ttml.contains("<p", ignoreCase = true)) parseTtmlLyrics(ttml) else emptyList()
    }

    private suspend fun queryLrcRed(hit: BiniHit?): List<LyricLine> {
        val isrcUrl = hit?.isrc
            ?.trim()
            ?.uppercase()
            ?.takeIf { Regex("[A-Z]{2}[A-Z0-9]{3}\\d{7}").matches(it) }
            ?.let { "${LRC_RED_BASE}s/$it.ttml" }
        val targetUrl = hit?.lyricsUrl ?: isrcUrl ?: return emptyList()
        return fetchTtmlFromUrl(targetUrl)
    }

    private suspend fun queryUnison(title: String, artist: String, durationSec: Long): List<LyricLine> {
        if (title.isBlank()) return emptyList()
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val dur = if (durationSec > 0L) "&duration=$durationSec" else ""
        val body = httpGetStringFast("$UNISON_BASE?song=$qTitle&artist=$qArtist$dur")?.trim().orEmpty()
        if (!body.startsWith("{")) return emptyList()
        return runCatching {
            val root = JSONObject(body)
            if (!root.optBoolean("success", false)) return@runCatching emptyList()
            val data = root.optJSONObject("data") ?: return@runCatching emptyList()
            val raw = data.optString("lyrics", "").trim()
            if (raw.isEmpty()) return@runCatching emptyList()
            val fmt = data.optString("format", "")
            when {
                fmt.equals("ttml", true) || raw.contains("<p", true) -> parseTtmlLyrics(raw)
                else -> parseLrc(raw)
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun queryLyricsPlus(
        title: String,
        artist: String,
        durationSec: Long,
        isrc: String? = null
    ): List<LyricLine> = coroutineScope {
        if (title.isBlank()) return@coroutineScope emptyList()
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val durParam = if (durationSec > 0L) "&duration=$durationSec" else ""
        val isrcParam = if (!isrc.isNullOrBlank()) "&isrc=${URLEncoder.encode(isrc, "UTF-8")}" else ""

        val orderedMirrors = lastGoodLyricsPlusMirror.get()
            ?.let { listOf(it) + LYRICSPLUS_MIRRORS.filterNot { m -> m == it } }
            ?: LYRICSPLUS_MIRRORS

        val jobs = orderedMirrors.map { mirror ->
            mirror to async {
                val url = "$mirror?title=$qTitle&artist=$qArtist$durParam$isrcParam"
                val body = httpGetStringFast(url)?.trim().orEmpty()
                if (!body.startsWith("{")) return@async emptyList<LyricLine>()
                parseLyricsPlusJson(body)
            }
        }

        var fallbackLineSynced: List<LyricLine> = emptyList()
        for ((mirror, job) in jobs) {
            val res = runCatching { job.await() }.getOrDefault(emptyList())
            if (res.any { it.hasWordTimestamps }) {
                lastGoodLyricsPlusMirror.set(mirror)
                jobs.forEach { it.second.cancel() }
                return@coroutineScope res
            }
            if (fallbackLineSynced.isEmpty() && res.isNotEmpty()) {
                fallbackLineSynced = res
            }
        }
        fallbackLineSynced
    }

    private data class TimedRun(val startMs: Long, val endMs: Long, val raw: String)

    private fun Char.isUnspacedScript(): Boolean =
        this in '\u3400'..'\u9FFF' ||
            this in '\u3040'..'\u30FF' ||
            this in '\u0E00'..'\u0E7F'

    private fun normalizeSyllables(parts: List<LyricSyllable>, length: Int): List<LyricSyllable> {
        val usable = parts
            .filter { it.endChar > it.startChar && it.startChar < length }
            .sortedBy { it.startChar }
        if (usable.size < 2) return emptyList()
        return usable.mapIndexed { idx, part ->
            LyricSyllable(
                startMs = part.startMs,
                endMs = maxOf(part.startMs, part.endMs),
                startChar = if (idx == 0) 0 else part.startChar,
                endChar = usable.getOrNull(idx + 1)?.startChar ?: length
            )
        }
    }

    private fun mergeRunsIntoWords(runs: List<TimedRun>, spacingIsExplicit: Boolean = false): List<LyricWord> {
        val shouldGlue = spacingIsExplicit || runs.any { r -> r.raw.any(Char::isWhitespace) }
        val words = ArrayList<LyricWord>()
        val sb = StringBuilder()
        val syls = ArrayList<LyricSyllable>()
        var wStart = 0L
        var wEnd = 0L

        fun flush() {
            if (sb.isNotEmpty()) {
                val txt = sb.toString()
                words += LyricWord(
                    text = txt,
                    startMs = wStart,
                    endMs = maxOf(wStart, wEnd),
                    syllables = normalizeSyllables(syls, txt.length)
                )
            }
            sb.setLength(0)
            syls.clear()
        }

        for (run in runs) {
            val content = run.raw.trim()
            if (content.isEmpty()) {
                flush()
                continue
            }
            val joinsPrevious = shouldGlue &&
                sb.isNotEmpty() &&
                !run.raw.first().isWhitespace() &&
                !sb.last().isUnspacedScript() &&
                !content.first().isUnspacedScript()

            if (!joinsPrevious) flush()
            if (sb.isEmpty()) {
                wStart = run.startMs
                wEnd = run.startMs
            }
            val fromChar = sb.length
            sb.append(content)
            val runEnd = maxOf(run.startMs, run.endMs)
            syls += LyricSyllable(run.startMs, runEnd, fromChar, sb.length)
            wEnd = maxOf(wEnd, runEnd)
            if (!shouldGlue || run.raw.last().isWhitespace()) flush()
        }
        flush()
        return words
    }

    private fun parseLyricsPlusJson(body: String): List<LyricLine> {
        return runCatching {
            val root = JSONObject(body)
            val arr = root.optJSONArray("lyrics")
                ?: root.optJSONArray("data")
                ?: root.optJSONArray("lines")
                ?: return@runCatching emptyList<LyricLine>()

            val lines = mutableListOf<LyricLine>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lineStart = obj.optLong("time", obj.optLong("startTime", obj.optLong("startMs", -1L)))
                if (lineStart < 0L) continue
                val lineDur = obj.optLong("duration", 0L)
                val lineEnd = obj.optLong(
                    "endTime",
                    obj.optLong("endMs", if (lineDur > 0L) lineStart + lineDur else lineStart + 3000L)
                )

                val rawLineText = obj.optString("text", obj.optString("words", ""))
                val (cleanLineText, inlineTranslation) = splitMainAndTranslation(rawLineText)
                val explicitTranslation = obj.optString("translation", "").trim().takeIf { it.isNotEmpty() }
                var lineTranslation = explicitTranslation ?: inlineTranslation

                val wordArr = obj.optJSONArray("syllabus")
                    ?: obj.optJSONArray("words")
                    ?: obj.optJSONArray("syllables")

                if (wordArr != null && wordArr.length() > 0) {
                    val runs = mutableListOf<TimedRun>()
                    for (w in 0 until wordArr.length()) {
                        val wObj = wordArr.optJSONObject(w) ?: continue
                        val rawWText = wObj.optString("text", wObj.optString("word", wObj.optString("syllable", "")))
                        if (rawWText.isEmpty()) continue

                        val hasLeadingSpace = rawWText.firstOrNull()?.isWhitespace() == true
                        val hasTrailingSpace = rawWText.lastOrNull()?.isWhitespace() == true
                        val (cleanWText, wTrans) = splitMainAndTranslation(rawWText)
                        if (lineTranslation == null && wTrans != null) {
                            lineTranslation = wTrans
                        }
                        if (cleanWText.isEmpty()) continue

                        val wStart = wObj.optLong("time", wObj.optLong("startTime", wObj.optLong("startMs", lineStart)))
                        val wDur = wObj.optLong("duration", 0L)
                        val nextWStart = wordArr.optJSONObject(w + 1)?.let {
                            it.optLong("time", it.optLong("startTime", it.optLong("startMs", -1L))).takeIf { t -> t >= wStart }
                        }
                        val wEnd = wObj.optLong(
                            "endTime",
                            wObj.optLong("endMs", if (wDur > 0L) wStart + wDur else (nextWStart ?: lineEnd))
                        ).coerceAtLeast(wStart + 40L)

                        val preserved = buildString {
                            if (hasLeadingSpace) append(' ')
                            append(cleanWText)
                            if (hasTrailingSpace) append(' ')
                        }
                        runs += TimedRun(wStart, wEnd, preserved)
                    }
                    val words = mergeRunsIntoWords(runs, spacingIsExplicit = true)
                    if (words.isNotEmpty()) {
                        val joined = words.joinToString(" ") { it.text }.trim()
                        lines += LyricLine(
                            startMs = lineStart,
                            endMs = lineEnd.coerceAtLeast(words.last().endMs),
                            fullText = cleanLineText.ifBlank { joined },
                            words = words,
                            hasWordTimestamps = true,
                            translation = lineTranslation
                        )
                        continue
                    }
                }

                if (cleanLineText.isNotEmpty()) {
                    lines += LyricLine(
                        startMs = lineStart,
                        endMs = lineEnd,
                        fullText = cleanLineText,
                        words = emptyList(),
                        hasWordTimestamps = false,
                        translation = lineTranslation
                    )
                }
            }
            lines
        }.getOrDefault(emptyList())
    }

    private suspend fun queryBetterLyrics(title: String, artist: String, durationSec: Long): List<LyricLine> {
        if (title.isBlank()) return emptyList()
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val dur = if (durationSec > 0L) "&d=$durationSec" else ""
        val url = "$BETTER_LYRICS_BASE?s=$qTitle&a=$qArtist$dur"
        return fetchTtmlFromUrl(url)
    }

    private fun parseTtmlLyrics(ttml: String): List<LyricLine> {
        val pRegex = Regex("""<p\b([^>]*)>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val attrBeginRegex = Regex("""begin\s*=\s*"([^"]+)"""")
        val attrEndRegex = Regex("""end\s*=\s*"([^"]+)"""")
        val spanRegex = Regex("""<span\b([^>]*)>(.*?)</span>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val tagStripRegex = Regex("""<[^>]+>""")

        val lines = mutableListOf<LyricLine>()
        for (pMatch in pRegex.findAll(ttml)) {
            val pAttrs = pMatch.groupValues[1]
            val pBody = pMatch.groupValues[2]
            val pStart = parseTtmlTimestampMs(attrBeginRegex.find(pAttrs)?.groupValues?.get(1).orEmpty()) ?: continue
            val pEnd = parseTtmlTimestampMs(attrEndRegex.find(pAttrs)?.groupValues?.get(1).orEmpty()) ?: (pStart + 3000L)

            val runs = mutableListOf<TimedRun>()
            var lastSpanEnd = -1
            for (sMatch in spanRegex.findAll(pBody)) {
                val sAttrs = sMatch.groupValues[1]
                if (sAttrs.contains("x-bg", ignoreCase = true) ||
                    sAttrs.contains("x-translation", ignoreCase = true) ||
                    sAttrs.contains("x-roman", ignoreCase = true)
                ) {
                    continue
                }
                val rawSpanText = sMatch.groupValues[2].replace(tagStripRegex, "")
                val hasLeadingSpace = rawSpanText.firstOrNull()?.isWhitespace() == true
                val hasTrailingSpace = rawSpanText.lastOrNull()?.isWhitespace() == true
                val sText = rawSpanText.replace(Regex("""\s+"""), " ").trim()
                if (sText.isEmpty()) continue
                val sStart = parseTtmlTimestampMs(attrBeginRegex.find(sAttrs)?.groupValues?.get(1).orEmpty()) ?: continue
                val sEnd = (parseTtmlTimestampMs(attrEndRegex.find(sAttrs)?.groupValues?.get(1).orEmpty()) ?: pEnd)
                    .coerceAtLeast(sStart + 40L)

                if (lastSpanEnd >= 0 && runs.isNotEmpty()) {
                    val gap = pBody.substring(lastSpanEnd, sMatch.range.first)
                    if (gap.any(Char::isWhitespace) && !runs.last().raw.last().isWhitespace()) {
                        val prev = runs.removeAt(runs.lastIndex)
                        runs += prev.copy(raw = prev.raw + " ")
                    }
                }

                val preserved = buildString {
                    if (hasLeadingSpace) append(' ')
                    append(sText)
                    if (hasTrailingSpace) append(' ')
                }
                runs += TimedRun(sStart, sEnd, preserved)
                lastSpanEnd = sMatch.range.last + 1
            }

            val words = mergeRunsIntoWords(runs, spacingIsExplicit = true)
            if (words.isNotEmpty()) {
                lines += LyricLine(
                    startMs = pStart,
                    endMs = pEnd.coerceAtLeast(words.last().endMs),
                    fullText = words.joinToString(" ") { it.text }.trim(),
                    words = words,
                    hasWordTimestamps = true
                )
            } else {
                val plain = pBody.replace(tagStripRegex, "").replace(Regex("""\s+"""), " ").trim()
                if (plain.isNotEmpty()) {
                    lines += LyricLine(
                        startMs = pStart,
                        endMs = pEnd,
                        fullText = plain,
                        words = emptyList(),
                        hasWordTimestamps = false
                    )
                }
            }
        }
        return lines
    }

    private fun parseTtmlTimestampMs(raw: String): Long? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.endsWith("ms")) {
            return s.removeSuffix("ms").toDoubleOrNull()?.toLong()
        }
        if (s.endsWith("s") && !s.contains(":")) {
            return s.removeSuffix("s").toDoubleOrNull()?.let { (it * 1000.0).toLong() }
        }
        val parts = s.split(":")
        return when (parts.size) {
            1 -> parts[0].toDoubleOrNull()?.let { (it * 1000.0).toLong() }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val sec = parts[1].toDoubleOrNull() ?: return null
                m * 60_000L + (sec * 1000.0).toLong()
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toDoubleOrNull() ?: return null
                h * 3_600_000L + m * 60_000L + (sec * 1000.0).toLong()
            }
            else -> null
        }
    }

    fun extractPalette(bitmap: Bitmap?): CoverPalette {
        val extracted = AlbumPaletteExtractor.extract(bitmap) ?: return CoverPalette()
        return CoverPalette(
            primary = Color(extracted.bgColor1),
            secondary = Color(extracted.bgColor2),
            accent = Color(extracted.lyricColor)
        )
    }
}
