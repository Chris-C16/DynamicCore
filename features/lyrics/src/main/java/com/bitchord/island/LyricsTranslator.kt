package com.bitchord.island

import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object LyricsTranslator {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    // Cache in memoria: trackKey -> mappa (indice riga -> traduzione italiana)
    private val cache = LruCache<String, Map<Int, String>>(32)

    suspend fun translateToItalian(
        trackKey: String,
        lines: List<LyricLine>
    ): Map<Int, String> = withContext(Dispatchers.IO) {
        if (trackKey.isBlank() || lines.isEmpty()) return@withContext emptyMap()
        cache.get(trackKey)?.let { return@withContext it }

        val result = HashMap<Int, String>(lines.size)
        val nonEmpty = lines.mapIndexedNotNull { idx, line ->
            val t = line.fullText.trim()
            if (t.isNotEmpty()) idx to t else null
        }
        if (nonEmpty.isEmpty()) return@withContext emptyMap()

        // Traduce a blocchi di max 20 righe per stare entro i limiti URL
        val chunks = nonEmpty.chunked(20)
        var detectedItalian = false

        for (chunk in chunks) {
            currentCoroutineContext().ensureActive()
            val joined = chunk.joinToString("\n") { it.second }
            val encoded = URLEncoder.encode(joined, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=it&dt=t&q=$encoded"
            val body = try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: continue

            runCatching {
                val root = JSONArray(body)
                val detectedLang = root.optString(2, "")
                if (detectedLang.equals("it", ignoreCase = true)) {
                    detectedItalian = true
                    return@runCatching
                }
                val segments = root.optJSONArray(0) ?: return@runCatching
                val sb = StringBuilder()
                for (i in 0 until segments.length()) {
                    val seg = segments.optJSONArray(i) ?: continue
                    sb.append(seg.optString(0, ""))
                }
                val translatedLines = sb.toString().split('\n')
                chunk.forEachIndexed { cIdx, (origIdx, origText) ->
                    val tr = translatedLines.getOrNull(cIdx)?.trim().orEmpty()
                    if (tr.isNotEmpty() && !tr.equals(origText, ignoreCase = true)) {
                        result[origIdx] = tr
                    }
                }
            }
            if (detectedItalian) break
        }

        if (detectedItalian) {
            cache.put(trackKey, emptyMap())
            return@withContext emptyMap()
        }
        if (result.isNotEmpty()) {
            cache.put(trackKey, result)
        }
        result
    }
}
