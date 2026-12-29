package com.bitchord.island

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToLong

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
enum class VocalRole {
    PRIMARY,
    SECONDARY,
    DUET_ALT
}

/**
 * Ritorna true SOLO per testi in veri script RTL (arabo, ebraico, siriaco, thaana).
 * Per lingue LTR (inglese, italiano, ecc.) ritorna sempre false anche se la riga è allineata a destra.
 */
fun isRtlText(text: String): Boolean {
    for (ch in text) {
        val dir = Character.getDirectionality(ch)
        if (dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
        ) {
            return true
        }
        if (dir == Character.DIRECTIONALITY_LEFT_TO_RIGHT) {
            return false
        }
    }
    return false
}

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val fullText: String,
    val words: List<LyricWord>,
    val hasWordTimestamps: Boolean = false,
    val translation: String? = null,
    val vocalRole: VocalRole = VocalRole.PRIMARY,
    val subText: String? = null,
    val endTimeMs: Long = endMs,
    val voiceSlot: Int = if (vocalRole == VocalRole.DUET_ALT) 1 else 0
) {
    val effectiveEndMs: Long
        get() = maxOf(
            endMs,
            endTimeMs,
            words.maxOfOrNull { it.endMs } ?: endMs,
            startMs + 250L
        )
}

/**
 * Offset percettivo di pre-roll per l'anticipo visivo delle parole nel renderer/sweep (Agente 2).
 * Convive con `BitChordListenerService.PILL_REACTIVITY_LEAD_MS` (85 ms, compensazione latenza IPC/RemoteViews):
 * `PRE_ROLL_OFFSET_MS` rappresenta l'anticipo percettivo puro (-20 ms) applicabile a valle sul timing parola.
 */
const val PRE_ROLL_OFFSET_MS: Long = -20L

internal const val WORD_GAP_CLOSE_THRESHOLD_MS: Long = 80L
internal const val WORD_MIN_VISUAL_DURATION_MS: Long = 150L

/**
 * Pass di normalizzazione puro sui word timings (eseguito off-main e cachato in L1/L2):
 * 1. Garantisce ordine temporale non decrescente sugli `startMs` e durata visiva minima
 *    (`minDurationMs = 150 ms`) per evitare sfarfallii o skip su parole monosillabiche brevi.
 * 2. Chiude micro-gap (`0 < gap < gapThresholdMs`, default `< 80 ms`) tra `word[i].endMs`
 *    e `word[i+1].startMs` rendendo continuo il passaggio, preservando i gap reali (`>= 80 ms`).
 * 3. Elimina sovrapposizioni spurie quando la durata minima è già soddisfatta, senza mai
 *    creare inversioni (`endMs < startMs`) né spostare in avanti lo `startMs` delle parole successive.
 */
internal fun normalizeWordTimings(
    words: List<LyricWord>,
    lineEndMs: Long = Long.MIN_VALUE,
    gapThresholdMs: Long = WORD_GAP_CLOSE_THRESHOLD_MS,
    minDurationMs: Long = WORD_MIN_VISUAL_DURATION_MS
): List<LyricWord> {
    if (words.isEmpty()) return words
    val safeMinDur = minDurationMs.coerceAtLeast(1L)
    val safeGapThreshold = gapThresholdMs.coerceAtLeast(0L)
    val out = ArrayList<LyricWord>(words.size)

    for (i in words.indices) {
        val w = words[i]
        val prevStart = out.lastOrNull()?.startMs
        val start = if (prevStart != null && w.startMs < prevStart) prevStart else w.startMs
        val rawEnd = maxOf(w.endMs, start + safeMinDur)
        val nextStart = words.getOrNull(i + 1)?.startMs?.let { ns ->
            if (ns < start) start else ns
        }

        var end = rawEnd
        if (nextStart != null) {
            if (end > nextStart) {
                end = maxOf(nextStart, start + safeMinDur)
            } else {
                val gap = nextStart - end
                if (gap in 1L until safeGapThreshold) {
                    end = nextStart
                }
            }
        } else if (lineEndMs != Long.MIN_VALUE && lineEndMs > end) {
            val tailGap = lineEndMs - end
            if (tailGap in 1L until safeGapThreshold) {
                end = lineEndMs
            }
        }

        out.add(w.copy(startMs = start, endMs = maxOf(end, start + safeMinDur)))
    }
    return out
}

/**
 * Wrapper compatibile verso [normalizeWordTimings] per il post-processing delle strofe word-synced.
 */
fun normalizeContiguousWordTimings(words: List<LyricWord>, lineEndMs: Long): List<LyricWord> =
    normalizeWordTimings(words = words, lineEndMs = lineEndMs)

/**
 * Tracker monotono anti-skip (reattività 5x):
 * impedisce che un singolo tick o jitter in avanti salti completamente una parola breve/intermedia,
 * garantendo che ogni parola passi per lo stato di reveal prima di consolidarsi, senza smoothing pesante.
 */
class MonotonicWordSweepTracker {
    private var trackedLineStartMs: Long = Long.MIN_VALUE
    private var lastPosMs: Long = Long.MIN_VALUE
    private var lastRevealedChars: Float = 0f

    fun reset() {
        trackedLineStartMs = Long.MIN_VALUE
        lastPosMs = Long.MIN_VALUE
        lastRevealedChars = 0f
    }

    fun step(line: LyricLine, positionMs: Long, rawTargetChars: Float): Float {
        val maxLen = line.fullText.length.toFloat()
        val target = rawTargetChars.coerceIn(0f, maxLen)

        if (line.startMs != trackedLineStartMs) {
            trackedLineStartMs = line.startMs
            lastPosMs = positionMs
            lastRevealedChars = target
            return target
        }

        // Seek esplicito (> 1200ms) o backward seek (> 250ms): aggancio immediato
        val dtPos = positionMs - lastPosMs
        if (dtPos > 1_200L || dtPos < -250L) {
            lastPosMs = positionMs
            lastRevealedChars = target
            return target
        }

        // Micro-jitter backward (<= 250ms): mai tornare indietro
        if (target <= lastRevealedChars) {
            lastPosMs = maxOf(lastPosMs, positionMs)
            return lastRevealedChars
        }

        // Controlla se un singolo tick ha scavalcato interamente una parola breve/intermedia
        val wordBounds = line.words
        var nextRevealed = target
        if (wordBounds.size >= 2 && dtPos in 1L..260L) {
            // Trova la fine della parola in cui si trovava lastRevealedChars e della parola successiva
            var cursor = 0
            for (w in wordBounds) {
                val cleanLen = w.text.trim().length
                if (cleanLen == 0) continue
                val wStart = cursor.toFloat()
                val wEnd = (cursor + cleanLen).toFloat()
                cursor += w.text.length
                // Se siamo appena entrati o siamo prima di questa parola e il target la scavalca del tutto:
                // fermiamo questo singolo frame all'80% della parola intermedia così viene visivamente illuminata
                // prima del consolidamento al frame successivo (reattività 5x, zero lag percepito!).
                if (lastRevealedChars <= wStart + 0.25f && target > wEnd + 0.5f) {
                    nextRevealed = (wStart + cleanLen * 0.80f).coerceIn(lastRevealedChars, target)
                    break
                }
            }
        }

        lastPosMs = positionMs
        lastRevealedChars = nextRevealed
        return nextRevealed
    }
}

/**
 * Soglia minima di salto all'indietro esplicito dell'utente per sbloccare il latch monotono per traccia.
 */
internal const val EXPLICIT_BACKWARD_SEEK_RESET_MS: Long = 1_500L
internal const val MAX_UNCONFIRMED_FORWARD_SPIKE_MS: Long = 1_200L

/**
 * Clamp monotono per traccia: impedisce micro-ritorni di millisecondi o 1–3s dovuti a jitter
 * della MediaSession, resettando la soglia solo su cambio brano reale o seek esplicito (> 3.0s).
 */
class MonotonicTrackClock(
    private val backwardSeekThresholdMs: Long = EXPLICIT_BACKWARD_SEEK_RESET_MS
) {
    private var currentTrackKey: String = ""
    private var floorPosMs: Long = 0L

    fun reset(trackKey: String, newPosMs: Long = 0L) {
        currentTrackKey = trackKey
        floorPosMs = newPosMs.coerceAtLeast(0L)
    }

    fun sample(trackKey: String, rawPosMs: Long, explicitSeek: Boolean = false): Long {
        val safeRaw = rawPosMs.coerceAtLeast(0L)
        if (trackKey != currentTrackKey || explicitSeek) {
            currentTrackKey = trackKey
            floorPosMs = safeRaw
            return safeRaw
        }
        // Seek backward confermato (> 3.0s): aggiorna la soglia
        if (safeRaw + backwardSeekThresholdMs < floorPosMs) {
            floorPosMs = safeRaw
            return safeRaw
        }
        val clamped = maxOf(safeRaw, floorPosMs)
        floorPosMs = clamped
        return clamped
    }
}

/**
 * Latch monotono duro per traccia condiviso tra BitChordListenerService, LyricsRepository e HyperIslandNotifier:
 * - `highWaterMarkMs`: effectiveTrackMs = maxOf(highWaterMarkMs, computedTrackMs) — non decresce mai.
 * - `lastRenderedLineIndex`: l'indice riga attiva non arretra mai per jitter/echo/cambio slice.
 * - `lastWordProgress`: il `fillProgress` della parola/slice corrente non arretra mai.
 * Resettato ESCLUSIVAMENTE su cambio traccia reale (trackKey diverso) o seek indietro esplicito (> 3000 ms).
 */
class MonotonicTrackLatch(
    private val backwardSeekResetThresholdMs: Long = EXPLICIT_BACKWARD_SEEK_RESET_MS
) {
    private val lock = Any()

    @Volatile
    var currentTrackKey: String = ""
        private set

    @Volatile
    var highWaterMarkMs: Long = 0L
        private set

    @Volatile
    var lastRenderedLineIndex: Int = -1
        private set

    @Volatile
    var lastWordProgress: Float = 0f
        private set

    private var lastWordCompositeKey: String = ""
    private var pendingForwardSpikeMs: Long = Long.MIN_VALUE

    fun reset(trackKey: String, newPosMs: Long = 0L) {
        synchronized(lock) {
            currentTrackKey = trackKey
            highWaterMarkMs = newPosMs.coerceAtLeast(0L)
            lastRenderedLineIndex = -1
            lastWordCompositeKey = ""
            lastWordProgress = 0f
            pendingForwardSpikeMs = Long.MIN_VALUE
        }
    }

    fun latchTrackMs(
        trackKey: String,
        computedTrackMs: Long,
        explicitSeek: Boolean = false
    ): Long {
        val safeMs = computedTrackMs.coerceAtLeast(0L)
        synchronized(lock) {
            val trackChanged = trackKey != currentTrackKey
            val confirmedBackwardSeek = !trackChanged && (highWaterMarkMs - safeMs) > backwardSeekResetThresholdMs
            if (trackChanged || explicitSeek || confirmedBackwardSeek) {
                currentTrackKey = trackKey
                highWaterMarkMs = safeMs
                lastRenderedLineIndex = -1
                lastWordCompositeKey = ""
                lastWordProgress = 0f
                pendingForwardSpikeMs = Long.MIN_VALUE
                return safeMs
            }
            // Sanity check anti-spike in avanti: ignora un salto isolato > MAX_UNCONFIRMED_FORWARD_SPIKE_MS
            // finché non viene confermato da un secondo tick consecutivo coerente.
            if (highWaterMarkMs > 0L && (safeMs - highWaterMarkMs) > MAX_UNCONFIRMED_FORWARD_SPIKE_MS) {
                val confirmedBySecondTick = pendingForwardSpikeMs != Long.MIN_VALUE &&
                    kotlin.math.abs(safeMs - pendingForwardSpikeMs) <= MAX_UNCONFIRMED_FORWARD_SPIKE_MS
                if (!confirmedBySecondTick) {
                    pendingForwardSpikeMs = safeMs
                    return highWaterMarkMs
                }
            }
            pendingForwardSpikeMs = Long.MIN_VALUE
            val effective = maxOf(highWaterMarkMs, safeMs)
            highWaterMarkMs = effective
            return effective
        }
    }

    fun latchLineIndex(
        trackKey: String,
        candidateLineIndex: Int,
        linesCount: Int
    ): Int {
        synchronized(lock) {
            if (trackKey != currentTrackKey) {
                currentTrackKey = trackKey
                lastRenderedLineIndex = candidateLineIndex
                lastWordCompositeKey = ""
                lastWordProgress = 0f
                return candidateLineIndex
            }
            if (linesCount <= 0) {
                return candidateLineIndex
            }
            if (candidateLineIndex < 0) {
                return if (lastRenderedLineIndex in 0 until linesCount) lastRenderedLineIndex else candidateLineIndex
            }
            val safeLast = lastRenderedLineIndex.coerceAtMost(linesCount - 1)
            val clamped = maxOf(safeLast, candidateLineIndex)
            if (clamped != lastRenderedLineIndex) {
                lastRenderedLineIndex = clamped
                lastWordCompositeKey = ""
                lastWordProgress = 0f
            }
            return clamped
        }
    }

    fun latchWordProgress(
        trackKey: String,
        lineKey: String,
        sliceKey: String,
        rawFillProgress: Float
    ): Float {
        val safeProgress = rawFillProgress.coerceIn(0f, 1f)
        synchronized(lock) {
            if (trackKey != currentTrackKey) {
                currentTrackKey = trackKey
                lastRenderedLineIndex = -1
                lastWordCompositeKey = "$trackKey|$lineKey|$sliceKey"
                lastWordProgress = safeProgress
                return safeProgress
            }
            val compositeKey = "$trackKey|$lineKey|$sliceKey"
            if (compositeKey != lastWordCompositeKey) {
                lastWordCompositeKey = compositeKey
                lastWordProgress = safeProgress
                return safeProgress
            }
            val clamped = maxOf(lastWordProgress, safeProgress)
            lastWordProgress = clamped
            return clamped
        }
    }
}

internal val SharedMonotonicTrackLatch = MonotonicTrackLatch()

private val voiceSlotNumberRegex = Regex("""v(\d+)""", RegexOption.IGNORE_CASE)

internal fun resolveVoiceSlotFromTag(tag: String): Int {
    val norm = tag.trim().lowercase()
    if (norm.isEmpty() || norm == "v1" || norm == "main" || norm == "v1000") return 0
    val numMatch = voiceSlotNumberRegex.find(norm)
    if (numMatch != null) {
        val n = numMatch.groupValues[1].toIntOrNull() ?: 2
        return (n - 1).coerceAtLeast(0)
    }
    return when {
        norm.contains("duet") || norm.contains("alt") || norm.contains("female") || norm == "f" -> 1
        norm.contains("3") -> 2
        norm.contains("4") -> 3
        else -> 1
    }
}

data class ActiveVocalFrame(
    val primary: LyricLine? = null,
    val primaryIndex: Int = -1,
    val duet: LyricLine? = null,
    val duetIndex: Int = -1,
    val background: LyricLine? = null,
    val backgroundIndex: Int = -1,
    val prevLine: LyricLine? = null,
    val nextLine: LyricLine? = null
) {
    val secondaryOrDuet: LyricLine? get() = duet ?: background
    val primaryOrSecondary: LyricLine? get() = primary ?: duet ?: background
    val hasOverlap: Boolean get() = primary != null && (duet != null || background != null)
    val isOnlySecondaryOrDuet: Boolean get() = primary == null && (duet != null || background != null)
    val anchorIndex: Int
        get() = when {
            primaryIndex >= 0 -> primaryIndex
            duetIndex >= 0 -> duetIndex
            backgroundIndex >= 0 -> backgroundIndex
            else -> -1
        }
}

private val duetPrefixRegex = Regex(
    """^(?:\[\s*(v\d+|duet|alt|female|f|m|singer\s*\d+)\s*]|\(\s*(v\d+|duet|alt)\s*\)|(v\d+|duet)\s*:|>>)\s*""",
    RegexOption.IGNORE_CASE
)
private val fullParenLineRegex = Regex("""^\(([^()]+)\)$""")
private val inlineParenRegex = Regex("""\(([^()]{2,})\)""")
private val sectionHeaderRegex = Regex(
    """^[\[(]\s*(?:verse|chorus|bridge|intro|outro|pre-chorus|hook|refrain|instrumental|solo)\b.*[\])]$""",
    RegexOption.IGNORE_CASE
)
private val adLibTokens = setOf(
    "yeah", "yea", "oh", "ooh", "oooh", "ah", "aah", "uh", "uhh",
    "hey", "ay", "ayy", "woah", "whoa", "mmm", "hmm", "la", "na", "ha", "eh"
)
private val adLibNonAlphaRegex = Regex("[^a-z\\s']")
private val adLibWhitespaceRegex = Regex("\\s+")
private val multiSpaceCollapseRegex = Regex("""\s{2,}""")
private val matchNonAlnumRegex = Regex("[^a-z0-9 ]")

private fun isShortAdLibText(text: String): Boolean {
    val clean = text.lowercase()
        .replace(adLibNonAlphaRegex, " ")
        .trim()
    if (clean.isEmpty() || clean.length > 26) return false
    val tokens = clean.split(adLibWhitespaceRegex).filter { it.isNotEmpty() }
    if (tokens.isEmpty() || tokens.size > 4) return false
    return tokens.all { tok ->
        tok in adLibTokens || adLibTokens.any { base -> tok.startsWith(base) && tok.length <= base.length + 2 }
    }
}

private fun filterWordsByCharRange(
    line: LyricLine,
    fullText: String,
    rangeStart: Int,
    rangeEnd: Int
): List<LyricWord> {
    if (line.words.isEmpty()) return emptyList()
    val matched = ArrayList<LyricWord>(line.words.size)
    var cursor = 0
    for (w in line.words) {
        val tok = w.text.trim()
        if (tok.isEmpty()) continue
        val idx = fullText.indexOf(tok, cursor, ignoreCase = true)
        if (idx < 0) continue
        val end = idx + tok.length
        cursor = end
        if (end > rangeStart && idx < rangeEnd) {
            matched.add(w)
        }
    }
    return matched
}

/**
 * Post-pass locale multi-voce (equivalente a withBackgroundVocals()):
 * classifica parentesi (...), ad-lib sovrapposti e marcatori di cambio voce/duetto
 * senza mai tagliare o scartare alcuna frase secondaria o sovrapposta.
 */
fun List<LyricLine>.withBackgroundVocals(): List<LyricLine> {
    if (isEmpty()) return this
    val out = ArrayList<LyricLine>(size + 8)
    var lastPrimaryEndMs = Long.MIN_VALUE

    for (rawLine in this) {
        val trimmed = rawLine.fullText.trim()
        if (trimmed.isEmpty()) continue
        val lineEnd = rawLine.effectiveEndMs

        // 1. Se già classificata dal parser (TTML x-bg / ttm:agent="v2" o LyricsPlus isBackground/duet), preserva intatta
        if (rawLine.vocalRole != VocalRole.PRIMARY) {
            val normWords = if (rawLine.hasWordTimestamps && rawLine.words.isNotEmpty()) {
                normalizeWordTimings(rawLine.words, lineEnd)
            } else {
                rawLine.words
            }
            val normEnd = maxOf(lineEnd, normWords.lastOrNull()?.endMs ?: lineEnd)
            out.add(rawLine.copy(fullText = trimmed, words = normWords, endMs = normEnd, endTimeMs = normEnd))
            continue
        }

        // 2. Marcatori espliciti di cambio voce / duetto (v2, v3, v4, ...)
        val duetMatch = duetPrefixRegex.find(trimmed)
        if (duetMatch != null) {
            val matchedTag = duetMatch.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty()
            val slot = resolveVoiceSlotFromTag(matchedTag).coerceAtLeast(1)
            val cleanedDuet = trimmed.substring(duetMatch.range.last + 1).trim().ifEmpty { trimmed }
            val cleanedWords = if (rawLine.words.isNotEmpty()) {
                filterWordsByCharRange(rawLine, trimmed, duetMatch.range.last + 1, trimmed.length)
                    .ifEmpty { rawLine.words }
            } else {
                emptyList()
            }
            val normWords = if (rawLine.hasWordTimestamps && cleanedWords.isNotEmpty()) {
                normalizeWordTimings(cleanedWords, lineEnd)
            } else {
                cleanedWords
            }
            val normEnd = maxOf(lineEnd, normWords.lastOrNull()?.endMs ?: lineEnd)
            out.add(
                rawLine.copy(
                    fullText = cleanedDuet,
                    words = normWords,
                    vocalRole = VocalRole.DUET_ALT,
                    voiceSlot = slot,
                    endMs = normEnd,
                    endTimeMs = normEnd
                )
            )
            continue
        }

        // 3. Riga interamente tra parentesi (...) -> SECONDARY (coro / background)
        val fullParen = fullParenLineRegex.matchEntire(trimmed)
        if (fullParen != null && !sectionHeaderRegex.matches(trimmed)) {
            val innerText = fullParen.groupValues[1].trim().ifEmpty { trimmed }
            val normWords = if (rawLine.hasWordTimestamps && rawLine.words.isNotEmpty()) {
                normalizeWordTimings(rawLine.words, lineEnd)
            } else {
                rawLine.words
            }
            val normEnd = maxOf(lineEnd, normWords.lastOrNull()?.endMs ?: lineEnd)
            out.add(
                rawLine.copy(
                    fullText = innerText,
                    words = normWords,
                    vocalRole = VocalRole.SECONDARY,
                    endMs = normEnd,
                    endTimeMs = normEnd
                )
            )
            continue
        }

        // 4. Riga con frase principale + parentesi inline (...) -> split non distruttivo in PRIMARY + SECONDARY
        val inlineMatches = inlineParenRegex.findAll(trimmed).toList()
        if (inlineMatches.isNotEmpty() && !sectionHeaderRegex.matches(trimmed)) {
            val bgTexts = ArrayList<String>(inlineMatches.size)
            val bgWordsAll = ArrayList<LyricWord>()
            val primaryBuilder = StringBuilder(trimmed.length)
            var cursor = 0
            for (m in inlineMatches) {
                if (m.range.first > cursor) {
                    primaryBuilder.append(trimmed, cursor, m.range.first)
                }
                val inner = m.groupValues[1].trim()
                if (inner.isNotEmpty()) {
                    bgTexts.add(inner)
                    bgWordsAll.addAll(filterWordsByCharRange(rawLine, trimmed, m.range.first, m.range.last + 1))
                }
                cursor = m.range.last + 1
            }
            if (cursor < trimmed.length) {
                primaryBuilder.append(trimmed, cursor, trimmed.length)
            }
            val mainText = primaryBuilder.toString().replace(multiSpaceCollapseRegex, " ").trim()
            val combinedBgText = bgTexts.joinToString(" ").trim()

            if (mainText.isNotEmpty() && combinedBgText.isNotEmpty()) {
                val bgWordSet = bgWordsAll.toSet()
                val mainWords = if (rawLine.words.isNotEmpty()) {
                    rawLine.words.filter { it !in bgWordSet }
                } else {
                    emptyList()
                }
                val mainStart = mainWords.firstOrNull()?.startMs ?: rawLine.startMs
                val totalSpan = (lineEnd - rawLine.startMs).coerceAtLeast(400L)
                val firstParenAtStart = inlineMatches.first().range.first == 0
                val bgStart = bgWordsAll.firstOrNull()?.startMs ?: if (firstParenAtStart) {
                    rawLine.startMs
                } else {
                    rawLine.startMs + (totalSpan * 0.50f).roundToLong()
                }
                val bgEnd = (bgWordsAll.lastOrNull()?.endMs ?: lineEnd).coerceAtLeast(bgStart + 350L)
                // La finestra di PRIMARY resta strettamente legata alle proprie parole (non estesa fino alla fine della SECONDARY!)
                val mainEnd = when {
                    mainWords.isNotEmpty() -> mainWords.last().endMs.coerceAtLeast(mainStart + 250L)
                    !firstParenAtStart -> bgStart.coerceAtLeast(mainStart + 250L)
                    else -> lineEnd.coerceAtLeast(mainStart + 250L)
                }

                val normMainWords = if (rawLine.hasWordTimestamps && mainWords.isNotEmpty()) {
                    normalizeWordTimings(mainWords, mainEnd)
                } else {
                    mainWords
                }
                val normBgWords = if (rawLine.hasWordTimestamps && bgWordsAll.isNotEmpty()) {
                    normalizeWordTimings(bgWordsAll, bgEnd)
                } else {
                    bgWordsAll
                }
                val finalMainEnd = maxOf(mainEnd, normMainWords.lastOrNull()?.endMs ?: mainEnd)
                val finalBgEnd = maxOf(bgEnd, normBgWords.lastOrNull()?.endMs ?: bgEnd)

                out.add(
                    rawLine.copy(
                        startMs = mainStart,
                        endMs = finalMainEnd,
                        endTimeMs = finalMainEnd,
                        fullText = mainText,
                        words = normMainWords,
                        hasWordTimestamps = rawLine.hasWordTimestamps && normMainWords.isNotEmpty(),
                        vocalRole = VocalRole.PRIMARY,
                        subText = combinedBgText
                    )
                )
                out.add(
                    LyricLine(
                        startMs = bgStart,
                        endMs = finalBgEnd,
                        endTimeMs = finalBgEnd,
                        fullText = combinedBgText,
                        words = normBgWords,
                        hasWordTimestamps = rawLine.hasWordTimestamps && normBgWords.isNotEmpty(),
                        vocalRole = VocalRole.SECONDARY
                    )
                )
                lastPrimaryEndMs = maxOf(lastPrimaryEndMs, maxOf(finalMainEnd, lineEnd))
                continue
            }
        }

        // 5. Ad-lib breve che inizia mentre la strofa PRIMARY precedente è ancora attiva -> SECONDARY
        if (rawLine.startMs < lastPrimaryEndMs - 120L && isShortAdLibText(trimmed)) {
            val normWords = if (rawLine.hasWordTimestamps && rawLine.words.isNotEmpty()) {
                normalizeWordTimings(rawLine.words, lineEnd)
            } else {
                rawLine.words
            }
            val normEnd = maxOf(lineEnd, normWords.lastOrNull()?.endMs ?: lineEnd)
            out.add(
                rawLine.copy(
                    fullText = trimmed,
                    words = normWords,
                    vocalRole = VocalRole.SECONDARY,
                    endMs = normEnd,
                    endTimeMs = normEnd
                )
            )
            continue
        }

        val normWords = if (rawLine.hasWordTimestamps && rawLine.words.isNotEmpty()) {
            normalizeWordTimings(rawLine.words, lineEnd)
        } else {
            rawLine.words
        }
        val normEnd = maxOf(lineEnd, normWords.lastOrNull()?.endMs ?: lineEnd)
        out.add(
            rawLine.copy(
                fullText = trimmed,
                words = normWords,
                endMs = normEnd,
                endTimeMs = normEnd
            )
        )
        lastPrimaryEndMs = maxOf(lastPrimaryEndMs, normEnd)
    }

    // Assicura che le righe PRIMARY non vengano troncate prematuramente da una SECONDARY sovrapposta
    // e preserva l'ordine cronologico stabile (PRIMARY prima di SECONDARY a parità di startMs)
    return out.sortedWith(
        compareBy<LyricLine> { it.startMs }
            .thenBy {
                when (it.vocalRole) {
                    VocalRole.PRIMARY -> 0
                    VocalRole.DUET_ALT -> 1
                    VocalRole.SECONDARY -> 2
                }
            }
    )
}

/**
 * Binary search O(log N) per individuare l'indice dell'ultima riga con `startMs <= positionMs`
 * su una lista ordinata per `startMs` crescente. Ritorna `-1` se nessuna riga è ancora iniziata.
 */
internal fun findLastStartedLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.lastIndex
    var ans = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].startMs <= positionMs) {
            ans = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return ans
}

/**
 * Risolve lo stato multi-voce attivo a [positionMs] in O(log N) dando priorità immediata (0 ms di ritardo)
 * ai cambi di strofa PRIMARY: quando entra una nuova PRIMARY, eventuali voci SECONDARY/DUET_ALT
 * della strofa precedente (startMs < newPrimary.startMs) vengono troncate/scartate subito.
 */
fun resolveActiveVocalFrame(lines: List<LyricLine>, positionMs: Long): ActiveVocalFrame {
    if (lines.isEmpty()) return ActiveVocalFrame()

    val lastStartedAnyIdx = findLastStartedLineIndex(lines, positionMs)
    if (lastStartedAnyIdx < 0) {
        val nextLine = lines.firstOrNull { it.vocalRole != VocalRole.SECONDARY } ?: lines.firstOrNull()
        return ActiveVocalFrame(nextLine = nextLine)
    }

    var lastStartedPrimaryIdx = -1
    var activePrimaryIdx = -1
    var activeDuetIdx = -1
    var activeBgIdx = -1

    // Passo 1 (O(1) ammortizzato dopo binary search): individua l'ultima riga PRIMARY già iniziata
    for (i in lastStartedAnyIdx downTo 0) {
        if (lines[i].vocalRole == VocalRole.PRIMARY) {
            lastStartedPrimaryIdx = i
            break
        }
    }

    val currentPrimaryStartMs = if (lastStartedPrimaryIdx >= 0) lines[lastStartedPrimaryIdx].startMs else Long.MIN_VALUE
    if (lastStartedPrimaryIdx >= 0) {
        val pLine = lines[lastStartedPrimaryIdx]
        if (positionMs <= pLine.effectiveEndMs) {
            activePrimaryIdx = lastStartedPrimaryIdx
        }
    }

    // Passo 2 (O(1) ammortizzato): attiva solo DUET_ALT / SECONDARY appartenenti alla strofa corrente
    // (mai voci iniziate prima di currentPrimaryStartMs, che appartengono alla strofa precedente)
    var scanStart = if (lastStartedPrimaryIdx >= 0) lastStartedPrimaryIdx else 0
    if (currentPrimaryStartMs != Long.MIN_VALUE) {
        while (scanStart > 0 && lines[scanStart - 1].startMs == currentPrimaryStartMs) {
            scanStart--
        }
    }
    for (i in scanStart..lastStartedAnyIdx) {
        val line = lines[i]
        if (line.vocalRole == VocalRole.PRIMARY) continue
        if (currentPrimaryStartMs != Long.MIN_VALUE && line.startMs < currentPrimaryStartMs) continue
        if (positionMs <= line.effectiveEndMs) {
            when (line.vocalRole) {
                VocalRole.DUET_ALT -> activeDuetIdx = i
                VocalRole.SECONDARY -> activeBgIdx = i
                VocalRole.PRIMARY -> Unit
            }
        }
    }

    // Se la PRIMARY corrente è già terminata e non c'è nessuna DUET_ALT/SECONDARY attiva
    // della strofa corrente, mantieni l'ultima PRIMARY (o ultima riga) per continuità fino alla prossima.
    if (activePrimaryIdx < 0 && activeDuetIdx < 0 && activeBgIdx < 0 && lastStartedAnyIdx >= 0) {
        val fallbackIdx = if (lastStartedPrimaryIdx >= 0 &&
            (lastStartedAnyIdx == lastStartedPrimaryIdx || lines[lastStartedAnyIdx].vocalRole == VocalRole.SECONDARY)
        ) {
            lastStartedPrimaryIdx
        } else {
            lastStartedAnyIdx
        }
        when (lines[fallbackIdx].vocalRole) {
            VocalRole.PRIMARY -> activePrimaryIdx = fallbackIdx
            VocalRole.DUET_ALT -> activeDuetIdx = fallbackIdx
            VocalRole.SECONDARY -> activeBgIdx = fallbackIdx
        }
    }

    val primary = lines.getOrNull(activePrimaryIdx)
    val duet = lines.getOrNull(activeDuetIdx)
    val background = lines.getOrNull(activeBgIdx)

    val activeIndices = buildSet {
        if (activePrimaryIdx >= 0) add(activePrimaryIdx)
        if (activeDuetIdx >= 0) add(activeDuetIdx)
        if (activeBgIdx >= 0) add(activeBgIdx)
    }
    val anchorIdx = when {
        activePrimaryIdx >= 0 -> activePrimaryIdx
        activeDuetIdx >= 0 -> activeDuetIdx
        activeBgIdx >= 0 -> activeBgIdx
        else -> -1
    }

    val prevLine = if (anchorIdx > 0) {
        ((anchorIdx - 1) downTo 0)
            .firstOrNull { idx -> idx !in activeIndices && lines[idx].vocalRole != VocalRole.SECONDARY }
            ?.let { lines[it] }
            ?: ((anchorIdx - 1) downTo 0).firstOrNull { it !in activeIndices }?.let { lines[it] }
    } else {
        null
    }

    val nextLine = if (anchorIdx >= 0) {
        ((anchorIdx + 1) until lines.size)
            .firstOrNull { idx -> idx !in activeIndices && lines[idx].vocalRole != VocalRole.SECONDARY }
            ?.let { lines[it] }
            ?: ((anchorIdx + 1) until lines.size).firstOrNull { it !in activeIndices }?.let { lines[it] }
    } else {
        lines.firstOrNull { it.vocalRole != VocalRole.SECONDARY } ?: lines.firstOrNull()
    }

    return ActiveVocalFrame(
        primary = primary,
        primaryIndex = activePrimaryIdx,
        duet = duet,
        duetIndex = activeDuetIdx,
        background = background,
        backgroundIndex = activeBgIdx,
        prevLine = prevLine,
        nextLine = nextLine
    )
}
data class CoverPalette(
    val primary: Color = Color(0xFF282038),
    val secondary: Color = Color(0xFF14111C),
    val accent: Color = Color(0xFF564787),
    val voiceColorSlots: List<Int> = emptyList()
) {
    fun voicePalette(count: Int = 4, overrides: Map<Int, Int> = emptyMap()): VoiceColorPalette {
        val bgArgb = ((secondary.alpha * 255f).toInt() shl 24) or
            ((secondary.red * 255f).toInt() shl 16) or
            ((secondary.green * 255f).toInt() shl 8) or
            (secondary.blue * 255f).toInt()
        val seeds = voiceColorSlots.ifEmpty {
            val accArgb = ((accent.alpha * 255f).toInt() shl 24) or
                ((accent.red * 255f).toInt() shl 16) or
                ((accent.green * 255f).toInt() shl 8) or
                (accent.blue * 255f).toInt()
            listOf(accArgb)
        }
        return AlbumPaletteExtractor.albumVoicePalette(
            count = count,
            extractedSeeds = seeds,
            backgroundArgb = bgArgb,
            overrides = overrides
        )
    }
}

object LyricsRepository {
    private const val USER_AGENT = "DynamicCore/1.0 (https://github.com/Chris-C16/DynamicCore)"

    private val client = OkHttpClient.Builder()
        .connectTimeout(2800, TimeUnit.MILLISECONDS)
        .readTimeout(3500, TimeUnit.MILLISECONDS)
        .callTimeout(4500, TimeUnit.MILLISECONDS)
        .build()

    private val fastClient = OkHttpClient.Builder()
        .connectTimeout(2200, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .callTimeout(3600, TimeUnit.MILLISECONDS)
        .build()

    private const val L1_CACHE_CAPACITY = 128
    private const val L2_MAX_DISK_FILES = 240
    private const val L2_MAX_DISK_BYTES = 16L * 1024L * 1024L
    private const val CACHE_KEY_VERSION = 1
    private const val PHASE1_BUDGET_MS = 3_600L
    private const val RESCUE_BUDGET_MS = 2_600L
    private const val PRELIMINARY_FALLBACK_MS = 800L

    private data class CachedLyricsEntry(
        val lines: List<LyricLine>,
        val source: String,
        val isWordSynced: Boolean
    )

    private data class FetchOutcome(
        val lines: List<LyricLine>,
        val source: String,
        val isWordSynced: Boolean
    )

    private val l1Lock = Any()
    private val diskWriteLock = Any()
    private val l1Cache = object : LinkedHashMap<String, CachedLyricsEntry>(L1_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedLyricsEntry>?): Boolean =
            size > L1_CACHE_CAPACITY
    }
    private val inFlightFetches = ConcurrentHashMap<String, CompletableDeferred<FetchOutcome>>()

    private inline fun <T> runCatchingNonFatal(block: () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    @Volatile
    private var diskCacheDir: File? = null
    private val inFlightPrefetchKeys = ConcurrentHashMap.newKeySet<String>()

    fun initDiskCache(baseCacheDir: File) {
        val dir = File(baseCacheDir, "lyrics_cache_v1")
        if (!dir.exists()) dir.mkdirs()
        diskCacheDir = dir
    }

    internal fun clearAllCachesForTest() {
        synchronized(l1Lock) { l1Cache.clear() }
        inFlightFetches.clear()
        inFlightPrefetchKeys.clear()
        diskCacheDir?.listFiles()?.forEach { runCatching { it.delete() } }
    }

    fun buildNormalizedCacheKey(
        title: String,
        artist: String,
        durationSec: Long,
        provider: String = "",
        version: Int = CACHE_KEY_VERSION
    ): String {
        val normTitle = normalizeForMatch(title)
        val normArtist = normalizeForMatch(cleanArtistName(artist).ifBlank { artist })
        val durBucket = if (durationSec > 0L) (durationSec + 2L) / 4L else 0L
        val normProvider = normalizeForMatch(provider)
        val base = "$normTitle|$normArtist|$durBucket|v$version"
        return if (normProvider.isNotEmpty()) "$base|$normProvider" else base
    }

    private fun hashKeyToFileName(key: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(key.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(32)
        for (i in 0 until 16) {
            sb.append(String.format("%02x", bytes[i]))
        }
        return "$sb.json"
    }

    private fun readDiskCache(key: String): CachedLyricsEntry? {
        val dir = diskCacheDir ?: return null
        val file = File(dir, hashKeyToFileName(key))
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            java.io.DataInputStream(java.io.BufferedInputStream(file.inputStream())).use { inp ->
                val magic = inp.readInt()
                val version = inp.readInt()
                if (magic != 0x44434C59 || version != 1) return@runCatching null
                val source = inp.readUTF()
                val isWord = inp.readBoolean()
                val lineCount = inp.readInt()
                if (lineCount <= 0 || lineCount > 10_000) return@runCatching null
                val lines = ArrayList<LyricLine>(lineCount)
                for (i in 0 until lineCount) {
                    val startMs = inp.readLong()
                    val endMs = inp.readLong()
                    val endTimeMs = inp.readLong()
                    val fullText = inp.readUTF()
                    val hasWords = inp.readBoolean()
                    val trans = inp.readUTF().takeIf { it.isNotEmpty() }
                    val roleOrd = inp.readByte().toInt()
                    val role = VocalRole.values().getOrElse(roleOrd) { VocalRole.PRIMARY }
                    val subText = inp.readUTF().takeIf { it.isNotEmpty() }
                    val wordCount = inp.readInt()
                    val words = if (wordCount > 0) {
                        ArrayList<LyricWord>(wordCount).apply {
                            for (w in 0 until wordCount) {
                                val wText = inp.readUTF()
                                val wStart = inp.readLong()
                                val wEnd = inp.readLong()
                                val sylCount = inp.readInt()
                                val syls = if (sylCount > 0) {
                                    ArrayList<LyricSyllable>(sylCount).apply {
                                        for (si in 0 until sylCount) {
                                            add(
                                                LyricSyllable(
                                                    startMs = inp.readLong(),
                                                    endMs = inp.readLong(),
                                                    startChar = inp.readInt(),
                                                    endChar = inp.readInt()
                                                )
                                            )
                                        }
                                    }
                                } else {
                                    emptyList()
                                }
                                add(LyricWord(wText, wStart, wEnd, syls))
                            }
                        }
                    } else {
                        emptyList()
                    }
                    lines.add(
                        LyricLine(
                            startMs = startMs,
                            endMs = endMs,
                            fullText = fullText,
                            words = words,
                            hasWordTimestamps = hasWords,
                            translation = trans,
                            vocalRole = role,
                            subText = subText,
                            endTimeMs = endTimeMs
                        )
                    )
                }
                file.setLastModified(System.currentTimeMillis())
                CachedLyricsEntry(lines, source, isWord)
            }
        }.getOrNull()
    }

    private fun writeDiskCache(key: String, entry: CachedLyricsEntry) {
        val dir = diskCacheDir ?: return
        synchronized(diskWriteLock) {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                val fileName = hashKeyToFileName(key)
                val tmp = File(dir, "$fileName.tmp")
                val target = File(dir, fileName)
                java.io.DataOutputStream(java.io.BufferedOutputStream(tmp.outputStream())).use { out ->
                    out.writeInt(0x44434C59) // "DCLY"
                    out.writeInt(1)
                    out.writeUTF(entry.source)
                    out.writeBoolean(entry.isWordSynced)
                    out.writeInt(entry.lines.size)
                    for (l in entry.lines) {
                        out.writeLong(l.startMs)
                        out.writeLong(l.endMs)
                        out.writeLong(l.endTimeMs)
                        out.writeUTF(l.fullText)
                        out.writeBoolean(l.hasWordTimestamps)
                        out.writeUTF(l.translation.orEmpty())
                        out.writeByte(l.vocalRole.ordinal)
                        out.writeUTF(l.subText.orEmpty())
                        out.writeInt(l.words.size)
                        for (w in l.words) {
                            out.writeUTF(w.text)
                            out.writeLong(w.startMs)
                            out.writeLong(w.endMs)
                            out.writeInt(w.syllables.size)
                            for (sy in w.syllables) {
                                out.writeLong(sy.startMs)
                                out.writeLong(sy.endMs)
                                out.writeInt(sy.startChar)
                                out.writeInt(sy.endChar)
                            }
                        }
                    }
                }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                evictDiskCacheLruLocked(dir)
            }
        }
    }

    private fun evictDiskCacheLruLocked(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        var totalFiles = files.size
        var totalBytes = 0L
        for (f in files) {
            totalBytes += f.length()
        }
        if (totalFiles <= L2_MAX_DISK_FILES && totalBytes <= L2_MAX_DISK_BYTES) return

        val orderedOldestFirst = files.sortedBy { it.lastModified() }
        for (candidate in orderedOldestFirst) {
            if (totalFiles <= L2_MAX_DISK_FILES && totalBytes <= L2_MAX_DISK_BYTES) break
            val len = candidate.length()
            if (candidate.delete()) {
                totalFiles--
                totalBytes = (totalBytes - len).coerceAtLeast(0L)
            }
        }
    }

    internal fun putInCache(
        title: String,
        artist: String,
        durationSec: Long,
        lines: List<LyricLine>,
        source: String,
        isWordSynced: Boolean
    ) {
        if (lines.isEmpty()) return
        val key = buildNormalizedCacheKey(title, artist, durationSec)
        val entry = CachedLyricsEntry(lines, source, isWordSynced)
        synchronized(l1Lock) {
            l1Cache[key] = entry
            if (durationSec > 0L) {
                val noDurKey = buildNormalizedCacheKey(title, artist, 0L)
                if (!l1Cache.containsKey(noDurKey)) {
                    l1Cache[noDurKey] = entry
                }
            }
        }
        writeDiskCache(key, entry)
    }

    /**
     * Lookup sincrono velocissimo in L1 (RAM) per esposizione immediata (0 ms) al cambio traccia.
     */
    fun getCachedLyrics(title: String, artist: String, durationSec: Long): List<LyricLine>? {
        val rawTitle = stripLeadingBadges(title)
        if (rawTitle.isBlank()) return null
        val key = buildNormalizedCacheKey(rawTitle, artist, durationSec)
        synchronized(l1Lock) {
            l1Cache[key]?.let { return it.lines }
            if (durationSec > 0L) {
                val noDurKey = buildNormalizedCacheKey(rawTitle, artist, 0L)
                l1Cache[noDurKey]?.let { return it.lines }
            }
        }
        return null
    }

    internal fun getDiskCachedLyrics(title: String, artist: String, durationSec: Long): List<LyricLine>? {
        val rawTitle = stripLeadingBadges(title)
        if (rawTitle.isBlank()) return null
        val key = buildNormalizedCacheKey(rawTitle, artist, durationSec)
        val hit = readDiskCache(key)
            ?: if (durationSec > 0L) readDiskCache(buildNormalizedCacheKey(rawTitle, artist, 0L)) else null
        if (hit != null) {
            synchronized(l1Lock) { l1Cache[key] = hit }
            return hit.lines
        }
        return null
    }

    // Regex pre-compilate una sola volta
    private val leadingTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTagRegex = Regex("""<(\d{1,3}):(\d{2})[.:](\d{1,3})>([^<]*)""")
    private val regexExplicitEmoji = Regex("""^[🅴\s]+""")
    private val regexExplicitTag = Regex("""^[\[\(]E[\]\)]\s*""", RegexOption.IGNORE_CASE)
    private val regexMultiSpace = Regex("""\s+""")
    private val regexParens = Regex("""\s*[\(\[].*?[\)\]]""")
    private val regexDashSuffix = Regex("""\s+[-–—|]\s*(?:official|lyric|lyrics|audio|video|visual|visualizer|remaster|live|radio\s+edit|album\s+version|explicit).*$""", RegexOption.IGNORE_CASE)
    private val regexFeat = Regex("""\s+(?:feat\.?|ft\.?|con|with)\b.*$""", RegexOption.IGNORE_CASE)
    private val regexArtistChannelNoise = Regex("""\s*(?:-\s*topic|vevo|official)\s*$""", RegexOption.IGNORE_CASE)
    private val regexArtistSplit = Regex("""\s*(?:,|&|/|•|\bfeat\.?|\bft\.?|\bcon\b|\bwith\b|\bx\b)\s*""", RegexOption.IGNORE_CASE)
    private val LYRICSPLUS_MIRRORS = listOf(
        "https://lyricsplus.binimum.org/v2/lyrics/get",
        "https://lyricsplus-seven.vercel.app/v2/lyrics/get",
        "https://lyrics-plus-backend.vercel.app/v2/lyrics/get"
    )
    private val lastGoodLyricsPlusMirror = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private const val BINI_BASE = "https://lyrics-api.binimum.org/"
    private const val LRC_RED_BASE = "https://lrc.red/"
    private const val BETTER_LYRICS_PRIMARY = "https://api.betterlyrics.org/getLyrics"
    private const val BETTER_LYRICS_FALLBACK = "https://lyrics-api.boidu.dev/getLyrics"
    private const val BETTER_PORTATO_PRIMARY = "https://api.betterlyrics.org/qq/getLyrics"
    private const val BETTER_PORTATO_FALLBACK = "https://lyrics-api.boidu.dev/qq/getLyrics"
    private const val BETTER_KUGOU_PRIMARY = "https://api.betterlyrics.org/kugou/getLyrics"
    private const val BETTER_KUGOU_FALLBACK = "https://lyrics-api.boidu.dev/kugou/getLyrics"
    private const val UNISON_PRIMARY = "https://unison.betterlyrics.org/lyrics"
    private const val UNISON_FALLBACK = "https://unison.boidu.dev/lyrics"
    private const val DEEZER_SEARCH_BASE = "https://api.deezer.com/search"
    private const val DEEZER_TRACK_BASE = "https://api.deezer.com/track/"
    private val ISRC_REGEX = Regex("[A-Z]{2}[A-Z0-9]{3}\\d{7}")

    private fun splitMainAndTranslation(raw: String): Pair<String, String?> {
        val caretIdx = raw.indexOf('^')
        if (caretIdx < 0) return raw.trim() to null
        val main = raw.substring(0, caretIdx).trim()
        val trans = raw.substring(caretIdx + 1).trim().takeIf { it.isNotEmpty() }
        return main to trans
    }

    private val regexDiacritics = Regex("""\p{InCombiningDiacriticalMarks}+""")

    suspend fun fetchSyncedLyrics(
        title: String,
        artist: String,
        durationSec: Long,
        album: String = "",
        onPreliminaryResult: ((List<LyricLine>, String) -> Unit)? = null,
        updateStoreSource: Boolean = true
    ): List<LyricLine> =
        withContext(Dispatchers.IO) {
            val tStart = System.nanoTime()
            fun elapsedMs(): Long = (System.nanoTime() - tStart) / 1_000_000L

            val rawTitle = stripLeadingBadges(title)
            val rawArtist = artist.trim()
            if (rawTitle.isBlank()) return@withContext emptyList()

            val cacheKey = buildNormalizedCacheKey(rawTitle, rawArtist, durationSec)
            val noDurKey = if (durationSec > 0L) buildNormalizedCacheKey(rawTitle, rawArtist, 0L) else cacheKey

            // 1. L1 RAM cache hit (istantaneo, <1ms, già post-processato con withBackgroundVocals)
            val l1Hit = synchronized(l1Lock) { l1Cache[cacheKey] ?: l1Cache[noDurKey] }
            if (l1Hit != null) {
                if (updateStoreSource) {
                    LyricsPlaybackStore.lyricsSource.value = "${l1Hit.source} (${if (l1Hit.isWordSynced) "Word" else "Line"} · L1)"
                }
                runCatching {
                    android.util.Log.d("LyricsRepo", "[LYRICS_PERF] L1 HIT '${rawTitle}' in ${elapsedMs()}ms lines=${l1Hit.lines.size}")
                }
                return@withContext l1Hit.lines
            }

            // 2. L2 Disk cache hit (~2-15ms, 0 rete, già post-processato con withBackgroundVocals)
            val l2Hit = readDiskCache(cacheKey) ?: if (noDurKey != cacheKey) readDiskCache(noDurKey) else null
            if (l2Hit != null) {
                synchronized(l1Lock) { l1Cache[cacheKey] = l2Hit }
                if (updateStoreSource) {
                    LyricsPlaybackStore.lyricsSource.value = "${l2Hit.source} (${if (l2Hit.isWordSynced) "Word" else "Line"} · Disk)"
                }
                runCatching {
                    android.util.Log.d("LyricsRepo", "[LYRICS_PERF] L2 DISK HIT '${rawTitle}' in ${elapsedMs()}ms lines=${l2Hit.lines.size}")
                }
                return@withContext l2Hit.lines
            }

            // 3. Deduplicazione fetch concorrenti in-flight per evitare doppie gare parallele sullo stesso brano
            val ownDeferred = CompletableDeferred<FetchOutcome>()
            val existingInFlight = inFlightFetches.putIfAbsent(cacheKey, ownDeferred)
            if (existingInFlight != null) {
                val joined = try {
                    existingInFlight.await()
                } catch (ce: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    null
                } catch (_: Throwable) {
                    null
                }
                if (joined != null) {
                    if (updateStoreSource) {
                        LyricsPlaybackStore.lyricsSource.value = if (joined.lines.isNotEmpty()) {
                            "${joined.source} (${if (joined.isWordSynced) "Word" else "Line"})"
                        } else {
                            ""
                        }
                    }
                    runCatching {
                        android.util.Log.d(
                            "LyricsRepo",
                            "[LYRICS_PERF] IN-FLIGHT DEDUP '${rawTitle}' in ${elapsedMs()}ms lines=${joined.lines.size}"
                        )
                    }
                    return@withContext joined.lines
                }
                // Il fetch precedente è fallito/cancellato: riprova una volta in proprio
                inFlightFetches.putIfAbsent(cacheKey, ownDeferred)
            }

            try {
                val cleanTitle = cleanTrackTitle(rawTitle)
                val leetTitle = normalizeLeet(cleanTitle)
                val asciiTitle = stripAccents(leetTitle)
                val cleanedArtist = cleanArtistName(rawArtist)
                val primaryArtist = cleanedArtist

                val bestTitle = cleanTitle.ifBlank { rawTitle }
                val bestArtist = primaryArtist.ifBlank { rawArtist }
                val cleanAlbum = album.trim()

                val titleVariants = deduplicateCaseInsensitive(listOf(rawTitle, cleanTitle, leetTitle, asciiTitle))
                val artistVariants = deduplicateCaseInsensitive(
                    buildList {
                        if (rawArtist.isNotBlank()) add(rawArtist)
                        if (primaryArtist.isNotBlank()) add(primaryArtist)
                        addAll(artistAliases(bestArtist))
                    }
                )

                var preliminarySent = false
                val deliverPreliminary: (List<LyricLine>, String) -> Unit = { rawLines, src ->
                    if (!preliminarySent && onPreliminaryResult != null && rawLines.isNotEmpty()) {
                        preliminarySent = true
                        val processed = rawLines.withBackgroundVocals()
                        runCatching {
                            android.util.Log.d("LyricsRepo", "[LYRICS_PERF] PRELIM '${bestTitle}' src=$src at ${elapsedMs()}ms lines=${processed.size}")
                        }
                        onPreliminaryResult(processed, src)
                    }
                }

                val (phase1Result, resolvedIsrc, phase1Source) = runPhase1LyricsSearch(
                    bestTitle = bestTitle,
                    bestArtist = bestArtist,
                    album = cleanAlbum,
                    titleVariants = titleVariants,
                    artistVariants = artistVariants,
                    durationSec = durationSec,
                    cleanTitle = cleanTitle,
                    leetTitle = leetTitle,
                    asciiTitle = asciiTitle,
                    onPreliminary = deliverPreliminary
                )

                var result = phase1Result
                var chosenSource = phase1Source

                // Se Fase 1 ha dato un risultato non-word-synced valido, mostralo SUBITO prima del rescue!
                if (result.isNotEmpty() && !result.isStrongWordSynced(durationSec)) {
                    deliverPreliminary(result, chosenSource)
                }

                // FASE 2 — WORD-SYNCED RESCUE (gara parallela con budget stretto)
                if (!result.isStrongWordSynced(durationSec)) {
                    val rescueTitle = asciiTitle.ifBlank { bestTitle }
                    val (rescued, rescueSource) = runWordSyncedRescue(
                        rescueTitle = rescueTitle,
                        bestArtist = bestArtist,
                        durationSec = durationSec,
                        isrc = resolvedIsrc
                    )
                    if (rescued.isStrongWordSynced(durationSec) ||
                        (result.isEmpty() && isTimelineConsistent(rescued, durationSec))
                    ) {
                        result = rescued
                        chosenSource = rescueSource
                    }
                }

                // Fallback finale su LRCLIB senza durata se ancora vuoto
                if (result.isEmpty() && durationSec > 0L) {
                    val lrclibFallback = withTimeoutOrNull(2_400L) {
                        fetchFromLrclib(
                            titleVariants = titleVariants,
                            artistVariants = artistVariants,
                            durationSec = 0L,
                            expectedTitle = bestTitle,
                            expectedArtist = bestArtist,
                            cleanTitle = cleanTitle,
                            leetTitle = leetTitle,
                            asciiTitle = asciiTitle
                        )
                    }.orEmpty()
                    if (isTimelineConsistent(lrclibFallback, durationSec)) {
                        result = lrclibFallback
                        chosenSource = "LRCLIB (no-dur)"
                    }
                }

                val isStrong = result.isNotEmpty() && result.isStrongWordSynced(durationSec)
                if (result.isNotEmpty()) {
                    result = withContext(Dispatchers.Default) { result.withBackgroundVocals() }
                    putInCache(rawTitle, rawArtist, durationSec, result, chosenSource, isStrong)
                    if (updateStoreSource) {
                        LyricsPlaybackStore.lyricsSource.value = "$chosenSource (${if (isStrong) "Word" else "Line"})"
                    }
                } else if (updateStoreSource) {
                    LyricsPlaybackStore.lyricsSource.value = ""
                }
                ownDeferred.complete(FetchOutcome(result, chosenSource, isStrong))
                runCatching {
                    android.util.Log.d(
                        "LyricsRepo",
                        "[LYRICS_PERF] DONE Track='$bestTitle' source=$chosenSource lines=${result.size} wordRatio=${"%.2f".format(result.wordCoverageRatio())} total=${elapsedMs()}ms"
                    )
                }
                result
            } catch (t: Throwable) {
                ownDeferred.completeExceptionally(t)
                throw t
            } finally {
                inFlightFetches.remove(cacheKey, ownDeferred)
            }
        }

    /**
     * Prefetch silenzioso e deduplicato della traccia successiva in coda (popola L1+L2 senza toccare lo store).
     */
    suspend fun prefetchLyrics(
        title: String,
        artist: String,
        durationSec: Long,
        album: String = ""
    ) {
        val rawTitle = stripLeadingBadges(title)
        if (rawTitle.isBlank()) return
        if (getCachedLyrics(rawTitle, artist, durationSec) != null) return
        val key = buildNormalizedCacheKey(rawTitle, artist, durationSec)
        if (!inFlightPrefetchKeys.add(key)) return
        try {
            fetchSyncedLyrics(
                title = rawTitle,
                artist = artist,
                durationSec = durationSec,
                album = album,
                onPreliminaryResult = null,
                updateStoreSource = false
            )
        } finally {
            inFlightPrefetchKeys.remove(key)
        }
    }

    private fun List<LyricLine>.wordCoverageRatio(): Float {
        val nonEmpty = count { it.fullText.isNotBlank() }
        if (nonEmpty == 0) return 0f
        val wordLines = count { it.hasWordTimestamps && it.words.isNotEmpty() }
        return wordLines.toFloat() / nonEmpty.toFloat()
    }

    private fun isTimelineConsistent(lines: List<LyricLine>, durationSec: Long): Boolean {
        if (lines.size < 3) return false
        val firstStart = lines.first().startMs
        val lastEnd = lines.last().endMs
        val distinctStarts = lines.map { it.startMs / 250L }.toSet().size
        if (distinctStarts < (lines.size * 0.65f).toInt().coerceAtLeast(3)) return false
        val spanMs = lastEnd - firstStart
        if (spanMs < 15_000L) return false
        var inversions = 0
        for (i in 1 until lines.size) {
            if (lines[i].startMs + 500L < lines[i - 1].startMs) inversions++
        }
        if (inversions > (lines.size * 0.15f).toInt()) return false
        if (durationSec >= 30L) {
            val durMs = durationSec * 1000L
            // Scarta remix / live / versioni diverse che sforano la durata del brano
            if (lastEnd > durMs + 12_000L) return false
            // Scarta radio edit / traccia troncata / brano sbagliato
            if (durationSec >= 90L && lastEnd < (durMs * 0.45).toLong()) return false
            // Scarta offset completamente sballati
            if (firstStart > (durMs * 0.58).toLong()) return false
        }
        return true
    }

    private fun List<LyricLine>.hasGenuineWordProgression(): Boolean {
        val multiWordLines = filter { it.hasWordTimestamps && it.words.size >= 2 }
        if (multiWordLines.size < 2) return any { it.hasWordTimestamps && it.words.isNotEmpty() }
        val progressing = multiWordLines.count { l ->
            (l.words.last().startMs - l.words.first().startMs) >= 120L
        }
        return progressing.toFloat() / multiWordLines.size.toFloat() >= 0.60f
    }

    private fun List<LyricLine>.isStrongWordSynced(durationSec: Long): Boolean =
        isTimelineConsistent(this, durationSec) &&
            wordCoverageRatio() >= 0.50f &&
            hasGenuineWordProgression()

    private fun List<LyricLine>.hasSyllableTimestamps(): Boolean =
        any { l -> l.words.any { it.syllables.size >= 2 } }

    private suspend fun runPhase1LyricsSearch(
        bestTitle: String,
        bestArtist: String,
        album: String,
        titleVariants: List<String>,
        artistVariants: List<String>,
        durationSec: Long,
        cleanTitle: String,
        leetTitle: String,
        asciiTitle: String,
        onPreliminary: ((List<LyricLine>, String) -> Unit)? = null
    ): Triple<List<LyricLine>, String?, String> = coroutineScope {
        // Gara parallela reale (first-valid-wins): NESSUNA attesa seriale su bini/deezer/lrc.red!
        val resultsChannel = Channel<Triple<String, List<LyricLine>, String?>>(Channel.UNLIMITED)
        val totalBranches = 5
        var resolvedIsrc: String? = null
        val t0 = System.nanoTime()

        val raceJobs = listOf(
            launch {
                val lines = runCatchingNonFatal { queryBetterLyrics(bestTitle, bestArtist, album, durationSec) }.getOrDefault(emptyList())
                resultsChannel.trySend(Triple("BetterLyrics", lines, null))
            },
            launch {
                val lines = runCatchingNonFatal { queryLyricsPlus(bestTitle, bestArtist, album, durationSec) }.getOrDefault(emptyList())
                resultsChannel.trySend(Triple("LyricsPlus", lines, null))
            },
            launch {
                val lines = runCatchingNonFatal { queryBetterLyricsPortato(bestTitle, bestArtist, album, durationSec) }.getOrDefault(emptyList())
                resultsChannel.trySend(Triple("Portato QRC", lines, null))
            },
            launch {
                val lines = runCatchingNonFatal {
                    fetchFromLrclib(titleVariants, artistVariants, durationSec, bestTitle, bestArtist, cleanTitle, leetTitle, asciiTitle)
                }.getOrDefault(emptyList())
                resultsChannel.trySend(Triple("LRCLIB", lines, null))
            },
            launch {
                // Ramo indipendente Bini + Deezer -> lrc.red (non blocca mai BetterLyrics/LyricsPlus/LRCLIB!)
                val biniMeta = runCatchingNonFatal { queryBiniDirect(bestTitle, bestArtist, album, durationSec) }
                    .getOrDefault(BiniResult(null, null, null, emptyList()))
                var isrc = biniMeta.isrc
                if (biniMeta.lines.isStrongWordSynced(durationSec)) {
                    resultsChannel.trySend(Triple("BiniLyrics", biniMeta.lines, isrc))
                    return@launch
                }
                if (isrc == null && biniMeta.lyricsUrl == null) {
                    isrc = runCatchingNonFatal { resolveDeezerMeta(bestTitle, bestArtist, durationSec)?.isrc }.getOrNull()
                }
                val lrcRedLines = if (isrc != null || biniMeta.lyricsUrl != null) {
                    runCatchingNonFatal { queryLrcRed(isrc, biniMeta.lyricsUrl) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val bestBiniBranch = if (lrcRedLines.isNotEmpty()) ("lrc.red" to lrcRedLines) else ("BiniLyrics" to biniMeta.lines)
                resultsChannel.trySend(Triple(bestBiniBranch.first, bestBiniBranch.second, isrc))
            }
        )

        var bestPartialWord: Pair<List<LyricLine>, String>? = null
        var firstLineSynced: Pair<List<LyricLine>, String>? = null
        var winner: Triple<List<LyricLine>, String?, String>? = null

        withTimeoutOrNull(PHASE1_BUDGET_MS) {
            var received = 0
            while (received < totalBranches) {
                val (sourceName, lines, isrc) = resultsChannel.receive()
                received++
                if (isrc != null && resolvedIsrc == null) resolvedIsrc = isrc

                if (lines.isStrongWordSynced(durationSec)) {
                    winner = Triple(lines, resolvedIsrc, sourceName)
                    break
                }
                if (isTimelineConsistent(lines, durationSec)) {
                    if (lines.any { it.hasWordTimestamps }) {
                        if (bestPartialWord == null || lines.wordCoverageRatio() > bestPartialWord!!.first.wordCoverageRatio()) {
                            bestPartialWord = lines to sourceName
                        }
                    } else if (firstLineSynced == null) {
                        firstLineSynced = lines to sourceName
                    }
                    // Fallback immediato se >800ms e abbiamo già un testo sincronizzato pronto
                    val elapsed = (System.nanoTime() - t0) / 1_000_000L
                    if (elapsed >= PRELIMINARY_FALLBACK_MS) {
                        val prelim = bestPartialWord ?: firstLineSynced
                        if (prelim != null) {
                            onPreliminary?.invoke(prelim.first, prelim.second)
                        }
                    }
                }
            }
        }

        raceJobs.forEach { it.cancel() }
        resultsChannel.close()

        val resolvedWinner = winner
        if (resolvedWinner != null) {
            return@coroutineScope resolvedWinner
        }
        val bestFallback = bestPartialWord ?: firstLineSynced
        if (bestFallback != null) {
            Triple(bestFallback.first, resolvedIsrc, bestFallback.second)
        } else {
            Triple(emptyList(), resolvedIsrc, "none")
        }
    }

    private suspend fun runWordSyncedRescue(
        rescueTitle: String,
        bestArtist: String,
        durationSec: Long,
        isrc: String?
    ): Pair<List<LyricLine>, String> = coroutineScope {
        val resultsChannel = Channel<Pair<String, List<LyricLine>>>(Channel.UNLIMITED)
        val totalBranches = 4
        val jobs = listOf(
            launch {
                val res = runCatchingNonFatal { queryBetterLyrics(rescueTitle, bestArtist, "", 0L) }.getOrDefault(emptyList())
                resultsChannel.trySend("BetterLyrics (rescue)" to res)
            },
            launch {
                val res = runCatchingNonFatal { queryLyricsPlus(rescueTitle, bestArtist, "", 0L, isrc) }.getOrDefault(emptyList())
                resultsChannel.trySend("LyricsPlus (rescue)" to res)
            },
            launch {
                val res = runCatchingNonFatal { queryBetterLyricsPortato(rescueTitle, bestArtist, "", 0L) }.getOrDefault(emptyList())
                resultsChannel.trySend("Portato QRC (rescue)" to res)
            },
            launch {
                val res = runCatchingNonFatal { queryKugouDirect(rescueTitle, bestArtist, durationSec) }.getOrDefault(emptyList())
                resultsChannel.trySend("KuGou KRC" to res)
            }
        )
        var bestFallback: Pair<List<LyricLine>, String>? = null
        var winner: Pair<List<LyricLine>, String>? = null

        withTimeoutOrNull(RESCUE_BUDGET_MS) {
            var received = 0
            while (received < totalBranches) {
                val (sourceName, lines) = resultsChannel.receive()
                received++
                if (lines.isStrongWordSynced(durationSec)) {
                    winner = lines to sourceName
                    break
                }
                if (bestFallback == null && isTimelineConsistent(lines, durationSec)) {
                    bestFallback = lines to sourceName
                }
            }
        }

        jobs.forEach { it.cancel() }
        resultsChannel.close()
        winner ?: bestFallback ?: (emptyList<LyricLine>() to "none")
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
            .replace(regexDashSuffix, "")
            .replace(regexFeat, "")
            .replace(regexMultiSpace, " ")
            .trim()
    }

    private fun cleanArtistName(raw: String): String {
        val noNoise = raw.replace(regexArtistChannelNoise, "").trim()
        return noNoise
            .split(regexArtistSplit, limit = 2)
            .firstOrNull()
            ?.trim()
            .orEmpty()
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
        } catch (ce: CancellationException) {
            throw ce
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
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun normalizeForMatch(raw: String): String {
        if (raw.isBlank()) return ""
        return stripAccents(normalizeLeet(cleanTrackTitle(stripLeadingBadges(raw))))
            .lowercase()
            .replace(matchNonAlnumRegex, " ")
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

    private data class DeezerMeta(val isrc: String?, val album: String?)
    private data class BiniResult(val isrc: String?, val lyricsUrl: String?, val album: String?, val lines: List<LyricLine>)

    private fun optLongFlexible(obj: JSONObject, vararg keys: String, default: Long): Long {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.opt(key) ?: continue
            when (raw) {
                is Number -> return raw.toLong()
                is String -> raw.trim().toDoubleOrNull()?.toLong()?.let { return it }
            }
        }
        return default
    }

    private suspend fun resolveDeezerMeta(title: String, artist: String, durationSec: Long): DeezerMeta? {
        if (title.isBlank()) return null
        val strictQuery = URLEncoder.encode("track:\"$title\" artist:\"$artist\"", "UTF-8")
        val strictBody = httpGetStringFast("$DEEZER_SEARCH_BASE?q=$strictQuery&limit=5")?.trim().orEmpty()
        var data = runCatching { JSONObject(strictBody).optJSONArray("data") }.getOrNull()
        if (data == null || data.length() == 0) {
            val looseQuery = URLEncoder.encode("$title $artist".trim(), "UTF-8")
            val looseBody = httpGetStringFast("$DEEZER_SEARCH_BASE?q=$looseQuery&limit=5")?.trim().orEmpty()
            data = runCatching { JSONObject(looseBody).optJSONArray("data") }.getOrNull()
        }
        if (data == null || data.length() == 0) return null

        val normTitle = normalizeForMatch(title)
        val normArtist = normalizeForMatch(artist)
        var bestId = -1L
        var bestScore = Int.MIN_VALUE

        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val trackId = item.optLong("id", -1L)
            if (trackId <= 0L) continue
            val itemTitle = normalizeForMatch(item.optString("title", ""))
            val itemArtist = normalizeForMatch(item.optJSONObject("artist")?.optString("name", "").orEmpty())
            val itemDur = item.optLong("duration", 0L)

            var score = 0
            if (normTitle.isNotEmpty() && itemTitle == normTitle) score += 50
            else if (normTitle.isNotEmpty() && (itemTitle.contains(normTitle) || normTitle.contains(itemTitle))) score += 25

            if (normArtist.isNotEmpty() && itemArtist == normArtist) score += 40
            else if (normArtist.isNotEmpty() && (itemArtist.contains(normArtist) || normArtist.contains(itemArtist))) score += 20

            if (durationSec > 0L && itemDur > 0L) {
                val diff = abs(itemDur - durationSec)
                if (diff > 10L) continue
                when {
                    diff <= 6L -> score += 30
                    else -> score += 5
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestId = trackId
            }
        }
        if (bestId <= 0L || bestScore < 45) return null

        val trackBody = httpGetStringFast("$DEEZER_TRACK_BASE$bestId")?.trim().orEmpty()
        if (!trackBody.startsWith("{")) return null
        return runCatching {
            val obj = JSONObject(trackBody)
            val isrc = obj.optString("isrc", "").trim().uppercase().takeIf { ISRC_REGEX.matches(it) }
            val albumTitle = obj.optJSONObject("album")?.optString("title", "")?.trim()?.takeIf { it.isNotBlank() }
            if (isrc != null || albumTitle != null) DeezerMeta(isrc, albumTitle) else null
        }.getOrNull()
    }

    private fun parseBiniBody(
        body: String,
        expectedTitle: String = "",
        expectedArtist: String = "",
        expectedDurationSec: Long = 0L
    ): BiniResult {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return BiniResult(null, null, null, emptyList())
        if (!trimmed.startsWith("{")) {
            val lines = if (trimmed.contains("<p", ignoreCase = true)) parseTtmlLyrics(trimmed) else emptyList()
            return BiniResult(null, null, null, lines)
        }
        return runCatching {
            val obj = JSONObject(trimmed)
            val results = obj.optJSONArray("results")
            if (results != null && results.length() > 0) {
                val normTitle = normalizeForMatch(expectedTitle)
                val normArtist = normalizeForMatch(expectedArtist)
                var bestItem: JSONObject? = null
                var bestScore = Int.MIN_VALUE
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val itemTitle = normalizeForMatch(
                        item.optString("title", item.optString("track_name", item.optString("name", "")))
                    )
                    val itemArtist = normalizeForMatch(item.optString("artist_name", item.optString("artist", "")))
                    val itemDur = optLongFlexible(item, "duration", default = 0L)
                    if (expectedDurationSec > 0L && itemDur > 0L && abs(itemDur - expectedDurationSec) > 10L) {
                        continue
                    }

                    var score = 0
                    if (normTitle.isNotEmpty() && itemTitle.isNotEmpty()) {
                        if (itemTitle == normTitle) score += 50
                        else if (itemTitle.contains(normTitle) || normTitle.contains(itemTitle)) score += 25
                    }
                    if (normArtist.isNotEmpty() && itemArtist.isNotEmpty()) {
                        if (itemArtist == normArtist) score += 40
                        else if (itemArtist.contains(normArtist) || normArtist.contains(itemArtist)) score += 20
                    }
                    if (expectedDurationSec > 0L && itemDur > 0L) {
                        val diff = abs(itemDur - expectedDurationSec)
                        when {
                            diff <= 6L -> score += 30
                            diff <= 15L -> score += 5
                            else -> score -= 40
                        }
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestItem = item
                    }
                }
                val chosen = bestItem ?: results.optJSONObject(0)
                if (chosen != null) {
                    val idCand = chosen.optString("id", "").trim().uppercase().takeIf { ISRC_REGEX.matches(it) }
                    val isrcCand = chosen.optString("isrc", "").trim().uppercase().takeIf { ISRC_REGEX.matches(it) }
                    val resolvedIsrc = idCand ?: isrcCand
                    val resolvedAlbum = chosen.optString("album_name", "").trim().takeIf { it.isNotBlank() }
                    val resolvedUrl = chosen.optString("lyricsUrl", chosen.optString("url", "")).trim()
                        .takeIf { it.startsWith("http") }
                    return@runCatching BiniResult(resolvedIsrc, resolvedUrl, resolvedAlbum, emptyList())
                }
            }

            val isrc = obj.optString("isrc", "").trim().uppercase().takeIf { ISRC_REGEX.matches(it) }
            val lyricsUrl = obj.optString("lyricsUrl", obj.optString("url", "")).trim().takeIf { it.startsWith("http") }
            val albumName = obj.optString("album_name", obj.optString("album", "")).trim().takeIf { it.isNotBlank() }
            val rawTtml = obj.optString("ttml", "").ifBlank { obj.optString("lyrics", "") }
            val lines = when {
                rawTtml.contains("<p", ignoreCase = true) -> parseTtmlLyrics(rawTtml)
                rawTtml.contains("[") -> parseLrc(rawTtml)
                obj.has("lyrics") && obj.optJSONArray("lyrics") != null -> parseLyricsPlusJson(trimmed)
                else -> emptyList()
            }
            BiniResult(isrc, lyricsUrl, albumName, lines)
        }.getOrDefault(BiniResult(null, null, null, emptyList()))
    }

    private suspend fun queryBiniDirect(
        title: String,
        artist: String,
        album: String,
        durationSec: Long,
        isrc: String? = null
    ): BiniResult {
        if (!isrc.isNullOrBlank()) {
            val byIsrcBody = httpGetStringFast("${BINI_BASE}?isrc=${URLEncoder.encode(isrc, "UTF-8")}")?.trim().orEmpty()
            val byIsrc = parseBiniBody(byIsrcBody, title, artist, durationSec)
            if (byIsrc.lines.any { it.hasWordTimestamps } || byIsrc.isrc != null || byIsrc.lyricsUrl != null) return byIsrc
        }
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val albumParam = if (album.isNotBlank()) "&album=${URLEncoder.encode(album, "UTF-8")}" else ""
        val durParam = if (durationSec > 0L) "&duration=$durationSec" else ""
        val body = httpGetStringFast("${BINI_BASE}?track=$qTitle&artist=$qArtist$albumParam$durParam")?.trim().orEmpty()
        return parseBiniBody(body, title, artist, durationSec)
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

    private suspend fun queryLrcRed(isrc: String?, directUrl: String?): List<LyricLine> {
        var fallback: List<LyricLine> = emptyList()
        if (!directUrl.isNullOrBlank()) {
            val directLines = fetchTtmlFromUrl(directUrl)
            if (directLines.any { it.hasWordTimestamps }) return directLines
            if (directLines.isNotEmpty()) fallback = directLines
        }
        val validIsrc = isrc?.trim()?.uppercase()?.takeIf { ISRC_REGEX.matches(it) }
        if (validIsrc != null) {
            val isrcLines = fetchTtmlFromUrl("${LRC_RED_BASE}s/$validIsrc.ttml")
            if (isrcLines.any { it.hasWordTimestamps }) return isrcLines
            if (fallback.isEmpty() && isrcLines.isNotEmpty()) fallback = isrcLines
        }
        return fallback
    }

    private suspend fun fetchUnisonHost(url: String): List<LyricLine> {
        val body = httpGetStringFast(url)?.trim().orEmpty()
        if (!body.startsWith("{")) return emptyList()
        return runCatching {
            val root = JSONObject(body)
            if (!root.optBoolean("success", false)) return@runCatching emptyList()
            val data = root.optJSONObject("data") ?: return@runCatching emptyList()
            val raw = data.optString("lyrics", "").ifBlank { data.optString("ttml", "") }.trim()
            if (raw.isEmpty()) return@runCatching emptyList()
            val fmt = data.optString("format", "")
            when {
                fmt.equals("ttml", true) || raw.contains("<p", true) -> parseTtmlLyrics(raw)
                else -> parseLrc(raw)
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun queryUnison(
        title: String,
        artist: String,
        album: String,
        durationSec: Long,
        isrc: String? = null
    ): List<LyricLine> {
        if (title.isBlank() && isrc.isNullOrBlank()) return emptyList()
        val hosts = listOf(UNISON_PRIMARY, UNISON_FALLBACK)
        var fallback: List<LyricLine> = emptyList()
        if (!isrc.isNullOrBlank()) {
            val qIsrc = URLEncoder.encode(isrc, "UTF-8")
            for (host in hosts) {
                val res = fetchUnisonHost("$host?isrc=$qIsrc")
                if (res.any { it.hasWordTimestamps }) return res
                if (fallback.isEmpty() && res.isNotEmpty()) fallback = res
            }
        }
        if (title.isNotBlank()) {
            val qTitle = URLEncoder.encode(title, "UTF-8")
            val qArtist = URLEncoder.encode(artist, "UTF-8")
            val albumParam = if (album.isNotBlank()) "&album=${URLEncoder.encode(album, "UTF-8")}" else ""
            val durParam = if (durationSec > 0L) "&duration=$durationSec" else ""
            for (host in hosts) {
                val res = fetchUnisonHost("$host?song=$qTitle&artist=$qArtist$albumParam$durParam")
                if (res.any { it.hasWordTimestamps }) return res
                if (fallback.isEmpty() && res.isNotEmpty()) fallback = res
            }
        }
        return fallback
    }

    private suspend fun queryLyricsPlus(
        title: String,
        artist: String,
        album: String,
        durationSec: Long,
        isrc: String? = null
    ): List<LyricLine> = coroutineScope {
        if (title.isBlank()) return@coroutineScope emptyList()
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val albumParam = if (album.isNotBlank()) "&album=${URLEncoder.encode(album, "UTF-8")}" else ""
        val durParam = if (durationSec > 0L) "&duration=$durationSec" else ""
        val isrcParam = if (!isrc.isNullOrBlank()) "&isrc=${URLEncoder.encode(isrc, "UTF-8")}" else ""

        val orderedMirrors = lastGoodLyricsPlusMirror.get()
            ?.let { listOf(it) + LYRICSPLUS_MIRRORS.filterNot { m -> m == it } }
            ?: LYRICSPLUS_MIRRORS

        val jobs = orderedMirrors.map { mirror ->
            mirror to async {
                val url = "$mirror?title=$qTitle&artist=$qArtist$albumParam$durParam$isrcParam&source=apple,lyricsplus,musixmatch,spotify"
                val body = httpGetStringFast(url)?.trim().orEmpty()
                if (!body.startsWith("{")) return@async emptyList<LyricLine>()
                parseLyricsPlusJson(body, durationSec)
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

    private fun parseLyricsPlusJson(body: String, expectedDurationSec: Long = 0L): List<LyricLine> {
        return runCatching {
            val root = JSONObject(body)
            if (expectedDurationSec > 0L) {
                val metaObj = root.optJSONObject("metadata")
                val rawMetaDur = metaObj?.let { optLongFlexible(it, "duration", "durationMs", default = 0L) } ?: 0L
                if (rawMetaDur > 0L) {
                    val metaDurSec = if (rawMetaDur > 10_000L) rawMetaDur / 1000L else rawMetaDur
                    if (abs(metaDurSec - expectedDurationSec) > 10L) {
                        return@runCatching emptyList<LyricLine>()
                    }
                }
            }
            val arr = root.optJSONArray("lyrics")
                ?: root.optJSONObject("data")?.optJSONArray("lyrics")
                ?: root.optJSONArray("data")
                ?: root.optJSONArray("lines")
                ?: return@runCatching emptyList<LyricLine>()

            val lines = mutableListOf<LyricLine>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lineStart = optLongFlexible(obj, "time", "startTime", "startMs", default = -1L)
                if (lineStart < 0L) continue
                val lineDur = optLongFlexible(obj, "duration", default = 0L)
                val lineEnd = optLongFlexible(
                    obj,
                    "endTime",
                    "endMs",
                    default = if (lineDur > 0L) lineStart + lineDur else lineStart + 3000L
                )

                val rawLineText = obj.optString("text", obj.optString("words", ""))
                val (cleanLineText, inlineTranslation) = splitMainAndTranslation(rawLineText)
                val explicitTranslation = obj.optString("translation", "").trim().takeIf { it.isNotEmpty() }
                var lineTranslation = explicitTranslation ?: inlineTranslation

                val elementObj = obj.optJSONObject("element")
                val singerTag = obj.optString("singer", elementObj?.optString("singer", "").orEmpty()).trim().lowercase()
                val agentTag = obj.optString("agent", elementObj?.optString("agent", "").orEmpty()).trim().lowercase()
                val isDuetLine = obj.optBoolean("isDuet", false) ||
                    obj.optBoolean("oppositeAligned", false) ||
                    obj.optBoolean("isOppositeAligned", false) ||
                    elementObj?.optBoolean("isOppositeAligned", false) == true ||
                    singerTag == "v2" || singerTag == "duet" ||
                    agentTag == "v2" || agentTag == "duet"
                val isBgLine = obj.optBoolean("isBackground", false) ||
                    elementObj?.optBoolean("isBackground", false) == true
                val baseRole = when {
                    isBgLine -> VocalRole.SECONDARY
                    isDuetLine -> VocalRole.DUET_ALT
                    else -> VocalRole.PRIMARY
                }

                val wordArr = obj.optJSONArray("syllabus")
                    ?: obj.optJSONArray("words")
                    ?: obj.optJSONArray("syllables")

                if (wordArr != null && wordArr.length() > 0) {
                    val runs = mutableListOf<TimedRun>()
                    val bgRuns = mutableListOf<TimedRun>()
                    for (w in 0 until wordArr.length()) {
                        val wObj = wordArr.optJSONObject(w) ?: continue
                        val wordIsBg = wObj.optBoolean("isBackground", false)
                        val rawWText = wObj.optString("text", wObj.optString("word", wObj.optString("syllable", "")))
                        if (rawWText.isEmpty()) continue

                        val hasLeadingSpace = rawWText.firstOrNull()?.isWhitespace() == true
                        val hasTrailingSpace = rawWText.lastOrNull()?.isWhitespace() == true
                        val (cleanWText, wTrans) = splitMainAndTranslation(rawWText)
                        if (lineTranslation == null && wTrans != null) {
                            lineTranslation = wTrans
                        }
                        if (cleanWText.isEmpty()) continue

                        val wStart = optLongFlexible(wObj, "time", "startTime", "startMs", default = lineStart)
                        val wDur = optLongFlexible(wObj, "duration", default = 0L)
                        val nextWStart = wordArr.optJSONObject(w + 1)?.let {
                            optLongFlexible(it, "time", "startTime", "startMs", default = -1L).takeIf { t -> t >= wStart }
                        }
                        val wEnd = optLongFlexible(
                            wObj,
                            "endTime",
                            "endMs",
                            default = if (wDur > 0L) wStart + wDur else (nextWStart ?: lineEnd)
                        ).coerceAtLeast(wStart + 40L)

                        val preserved = buildString {
                            if (hasLeadingSpace) append(' ')
                            append(cleanWText)
                            if (hasTrailingSpace) append(' ')
                        }
                        if (wordIsBg) {
                            bgRuns += TimedRun(wStart, wEnd, preserved)
                        } else {
                            runs += TimedRun(wStart, wEnd, preserved)
                        }
                    }
                    val words = mergeRunsIntoWords(runs, spacingIsExplicit = true)
                    val bgWords = mergeRunsIntoWords(bgRuns, spacingIsExplicit = true)
                    val bgJoined = bgWords.joinToString(" ") { it.text }.trim()
                        .removePrefix("(").removeSuffix(")").trim()

                    if (words.isNotEmpty()) {
                        val joined = words.joinToString(" ") { it.text }.trim()
                        val effectiveEnd = lineEnd.coerceAtLeast(words.last().endMs)
                        lines += LyricLine(
                            startMs = lineStart,
                            endMs = effectiveEnd,
                            endTimeMs = effectiveEnd,
                            fullText = joined.ifBlank { cleanLineText },
                            words = words,
                            hasWordTimestamps = true,
                            translation = lineTranslation,
                            vocalRole = baseRole,
                            subText = bgJoined.takeIf { it.isNotEmpty() }
                        )
                    }
                    if (bgWords.isNotEmpty() && bgJoined.isNotEmpty()) {
                        val bgStart = bgWords.first().startMs
                        val bgEnd = bgWords.last().endMs.coerceAtLeast(bgStart + 250L)
                        lines += LyricLine(
                            startMs = bgStart,
                            endMs = bgEnd,
                            endTimeMs = bgEnd,
                            fullText = bgJoined,
                            words = bgWords,
                            hasWordTimestamps = true,
                            vocalRole = VocalRole.SECONDARY
                        )
                    }
                    if (words.isNotEmpty() || bgWords.isNotEmpty()) {
                        continue
                    }
                }

                if (cleanLineText.isNotEmpty()) {
                    lines += LyricLine(
                        startMs = lineStart,
                        endMs = lineEnd,
                        endTimeMs = lineEnd,
                        fullText = cleanLineText,
                        words = emptyList(),
                        hasWordTimestamps = false,
                        translation = lineTranslation,
                        vocalRole = baseRole
                    )
                }
            }
            lines
        }.getOrDefault(emptyList())
    }

    private suspend fun queryBetterLyrics(
        title: String,
        artist: String,
        album: String,
        durationSec: Long
    ): List<LyricLine> {
        if (title.isBlank()) return emptyList()
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val albumParam = if (album.isNotBlank()) "&al=${URLEncoder.encode(album, "UTF-8")}" else ""
        val durParam = if (durationSec > 0L) "&d=$durationSec" else ""

        suspend fun fetchPair(querySuffix: String): List<LyricLine> = coroutineScope {
            val jobs = listOf(
                async { fetchTtmlFromUrl("$BETTER_LYRICS_PRIMARY?$querySuffix") },
                async { fetchTtmlFromUrl("$BETTER_LYRICS_FALLBACK?$querySuffix") }
            )
            var fallback: List<LyricLine> = emptyList()
            for (job in jobs) {
                val res = runCatching { job.await() }.getOrDefault(emptyList())
                if (res.any { it.hasWordTimestamps }) {
                    jobs.forEach { it.cancel() }
                    return@coroutineScope res
                }
                if (fallback.isEmpty() && res.isNotEmpty()) {
                    fallback = res
                }
            }
            fallback
        }

        val withAlbum = fetchPair("s=$qTitle&a=$qArtist$albumParam$durParam")
        if (withAlbum.isStrongWordSynced(durationSec)) return withAlbum
        var best = withAlbum
        if (album.isNotBlank()) {
            val withoutAlbum = fetchPair("s=$qTitle&a=$qArtist$durParam")
            if (withoutAlbum.isStrongWordSynced(durationSec)) return withoutAlbum
            if (best.isEmpty() || withoutAlbum.wordCoverageRatio() > best.wordCoverageRatio()) {
                best = withoutAlbum
            }
        }
        if (album.isNotBlank() || durationSec > 0L) {
            val bare = fetchPair("s=$qTitle&a=$qArtist")
            if (bare.isStrongWordSynced(durationSec) && isTimelineConsistent(bare, durationSec)) return bare
            if (isTimelineConsistent(bare, durationSec) &&
                (best.isEmpty() || bare.wordCoverageRatio() > best.wordCoverageRatio())
            ) {
                best = bare
            }
        }
        return best
    }

    private fun parseQrcOrMixedLyrics(raw: String): List<LyricLine> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        var content = if (trimmed.startsWith("{")) {
            val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
            if (obj.optJSONArray("lyrics") != null || obj.optJSONObject("data")?.optJSONArray("lyrics") != null) {
                val parsed = parseLyricsPlusJson(trimmed)
                if (parsed.isNotEmpty()) return parsed
            }
            val dataObj = obj.optJSONObject("data")
            val extracted = obj.optString("ttml", "").ifBlank {
                obj.optString("lyrics", "").ifBlank {
                    dataObj?.optString("ttml", "").orEmpty().ifBlank {
                        dataObj?.optString("lyrics", "").orEmpty()
                    }
                }
            }.trim()
            if (extracted.isEmpty()) return emptyList()
            extracted
        } else {
            trimmed
        }

        if (content.contains("LyricContent", ignoreCase = true)) {
            val dqRegex = Regex("""LyricContent\s*=\s*"([^"]*)"""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val sqRegex = Regex("""LyricContent\s*=\s*'([^']*)'""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val inner = dqRegex.find(content)?.groupValues?.getOrNull(1)
                ?: sqRegex.find(content)?.groupValues?.getOrNull(1)
            if (!inner.isNullOrBlank()) {
                content = decodeXmlEntities(
                    inner
                        .replace("&#10;", "\n")
                        .replace("&#13;", "")
                )
            }
        }

        if (content.contains("<p", ignoreCase = true)) {
            return parseTtmlLyrics(content)
        }

        val qrcLineRegex = Regex("""^\[(\d+),(\d+)\](.*)$""")
        val qrcTokenRegex = Regex("""([^\(\)\[\]]+?)\((\d+),(\d+)\)""")
        val qrcLines = ArrayList<LyricLine>()
        var sawQrcLine = false
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            val match = qrcLineRegex.matchEntire(line) ?: continue
            sawQrcLine = true
            val lineStart = match.groupValues[1].toLongOrNull() ?: continue
            val lineDur = match.groupValues[2].toLongOrNull() ?: 0L
            val body = match.groupValues[3]
            val words = ArrayList<LyricWord>()
            for (tm in qrcTokenRegex.findAll(body)) {
                val tokenText = tm.groupValues[1]
                val wStart = tm.groupValues[2].toLongOrNull() ?: continue
                val wDur = tm.groupValues[3].toLongOrNull() ?: 0L
                val wEnd = (wStart + wDur).coerceAtLeast(wStart + 40L)
                if (tokenText.isNotEmpty()) {
                    words.add(LyricWord(tokenText, wStart, wEnd))
                }
            }
            if (words.isNotEmpty()) {
                val fullText = words.joinToString("") { it.text }.trim()
                val lineEnd = (if (lineDur > 0L) lineStart + lineDur else words.last().endMs)
                    .coerceAtLeast(words.last().endMs)
                if (fullText.isNotEmpty()) {
                    qrcLines.add(
                        LyricLine(
                            startMs = lineStart,
                            endMs = lineEnd,
                            fullText = fullText,
                            words = words,
                            hasWordTimestamps = true
                        )
                    )
                }
            }
        }
        if (sawQrcLine && qrcLines.isNotEmpty()) {
            return qrcLines
        }

        if (content.contains("[")) {
            return parseLrc(content)
        }
        return emptyList()
    }

    private suspend fun queryBetterLyricsPair(
        primaryBase: String,
        fallbackBase: String,
        title: String,
        artist: String,
        album: String,
        durationSec: Long
    ): List<LyricLine> = coroutineScope {
        if (title.isBlank()) return@coroutineScope emptyList()
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val albumParam = if (album.isNotBlank()) "&al=${URLEncoder.encode(album, "UTF-8")}" else ""
        val durParam = if (durationSec > 0L) "&d=$durationSec" else ""
        val query = "s=$qTitle&a=$qArtist$albumParam$durParam"

        val jobs = listOf(
            async {
                val body = httpGetStringFast("$primaryBase?$query")?.trim().orEmpty()
                if (body.isEmpty()) emptyList() else parseQrcOrMixedLyrics(body)
            },
            async {
                val body = httpGetStringFast("$fallbackBase?$query")?.trim().orEmpty()
                if (body.isEmpty()) emptyList() else parseQrcOrMixedLyrics(body)
            }
        )
        var fallback: List<LyricLine> = emptyList()
        for (job in jobs) {
            val res = runCatching { job.await() }.getOrDefault(emptyList())
            if (res.any { it.hasWordTimestamps }) {
                jobs.forEach { it.cancel() }
                return@coroutineScope res
            }
            if (fallback.isEmpty() && res.isNotEmpty()) {
                fallback = res
            }
        }
        fallback
    }

    private suspend fun queryBetterLyricsPortato(
        title: String,
        artist: String,
        album: String,
        durationSec: Long
    ): List<LyricLine> = queryBetterLyricsPair(
        primaryBase = BETTER_PORTATO_PRIMARY,
        fallbackBase = BETTER_PORTATO_FALLBACK,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec
    )

    private suspend fun queryBetterLyricsKugou(
        title: String,
        artist: String,
        album: String,
        durationSec: Long
    ): List<LyricLine> = queryBetterLyricsPair(
        primaryBase = BETTER_KUGOU_PRIMARY,
        fallbackBase = BETTER_KUGOU_FALLBACK,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec
    )

    private suspend fun queryKugouDirect(
        title: String,
        artist: String,
        durationSec: Long
    ): List<LyricLine> {
        if (title.isBlank()) return emptyList()
        return runCatching {
            val kw = URLEncoder.encode("$artist $title".trim(), "UTF-8")
            val durParam = if (durationSec > 0L) "&duration=${durationSec * 1000L}" else ""
            val searchBody = httpGetStringFast(
                "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$kw$durParam"
            )?.trim().orEmpty()
            if (!searchBody.startsWith("{")) return@runCatching emptyList<LyricLine>()

            val candidates = JSONObject(searchBody).optJSONArray("candidates")
                ?: return@runCatching emptyList<LyricLine>()
            val normTitle = normalizeForMatch(title)
            val normArtist = normalizeForMatch(artist)

            var bestId = ""
            var bestAccessKey = ""
            var bestRank = Int.MIN_VALUE
            for (i in 0 until candidates.length()) {
                val c = candidates.optJSONObject(i) ?: continue
                val id = c.optString("id", "").trim()
                val accessKey = c.optString("accesskey", "").trim()
                if (id.isEmpty() || accessKey.isEmpty()) continue

                val cDurMs = c.optLong("duration", 0L)
                if (durationSec > 0L && cDurMs > 0L && abs(cDurMs - durationSec * 1000L) > 8_000L) {
                    continue
                }
                val cSong = normalizeForMatch(c.optString("song", ""))
                val cSinger = normalizeForMatch(c.optString("singer", ""))
                val titleMatched = normTitle.isEmpty() ||
                    cSong == normTitle ||
                    cSong.contains(normTitle) ||
                    normTitle.contains(cSong)
                if (!titleMatched) continue

                var rank = c.optInt("score", 0)
                if (normTitle.isNotEmpty() && cSong.isNotEmpty()) {
                    if (cSong == normTitle) rank += 50
                    else if (cSong.contains(normTitle) || normTitle.contains(cSong)) rank += 25
                }
                if (normArtist.isNotEmpty() && cSinger.isNotEmpty()) {
                    if (cSinger == normArtist) rank += 40
                    else if (cSinger.contains(normArtist) || normArtist.contains(cSinger)) rank += 20
                }
                if (rank > bestRank) {
                    bestRank = rank
                    bestId = id
                    bestAccessKey = accessKey
                }
            }
            if (bestId.isEmpty() || bestAccessKey.isEmpty() || bestRank < 40) return@runCatching emptyList<LyricLine>()

            val dlBody = httpGetStringFast(
                "https://lyrics.kugou.com/download?ver=1&client=pc&id=$bestId&accesskey=$bestAccessKey&fmt=krc&charset=utf8"
            )?.trim().orEmpty()
            if (!dlBody.startsWith("{")) return@runCatching emptyList<LyricLine>()
            val b64 = JSONObject(dlBody).optString("content", "").trim()
            if (b64.isEmpty()) return@runCatching emptyList<LyricLine>()

            val rawBytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            if (rawBytes.size <= 4) return@runCatching emptyList<LyricLine>()
            val header = String(rawBytes, 0, 4, Charsets.US_ASCII)
            if (header != "krc1") return@runCatching emptyList<LyricLine>()

            val krcKey = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)
            val payload = rawBytes.copyOfRange(4, rawBytes.size)
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor krcKey[i % krcKey.size]).toByte()
            }

            val inflater = java.util.zip.Inflater()
            inflater.setInput(payload)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(2048)
            val maxInflatedBytes = 512 * 1024
            try {
                while (!inflater.finished()) {
                    val count = inflater.inflate(buf)
                    if (count <= 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                        continue
                    }
                    if (out.size() + count > maxInflatedBytes) return@runCatching emptyList<LyricLine>()
                    out.write(buf, 0, count)
                }
            } finally {
                inflater.end()
            }
            val krcText = out.toString("UTF-8")

            val krcLineRegex = Regex("""^\[(\d+),(\d+)\](.*)$""")
            val krcTokenRegex = Regex("""<(\d+),(\d+),\d+>([^<]*)""")
            val lines = ArrayList<LyricLine>()
            for (rawLine in krcText.lineSequence()) {
                val line = rawLine.trim()
                val m = krcLineRegex.matchEntire(line) ?: continue
                val lineStart = m.groupValues[1].toLongOrNull() ?: continue
                val lineDur = m.groupValues[2].toLongOrNull() ?: 0L
                val body = m.groupValues[3]
                val runs = ArrayList<TimedRun>()
                for (tm in krcTokenRegex.findAll(body)) {
                    val wOff = tm.groupValues[1].toLongOrNull() ?: continue
                    val wDur = tm.groupValues[2].toLongOrNull() ?: 0L
                    val txt = tm.groupValues[3]
                    if (txt.isEmpty()) continue
                    val wStart = lineStart + wOff
                    val wEnd = (wStart + wDur).coerceAtLeast(wStart + 40L)
                    runs.add(TimedRun(wStart, wEnd, txt))
                }
                val words = mergeRunsIntoWords(runs, spacingIsExplicit = true)
                if (words.isNotEmpty()) {
                    val fullText = words.joinToString(" ") { it.text }.trim()
                    val lineEnd = (if (lineDur > 0L) lineStart + lineDur else words.last().endMs)
                        .coerceAtLeast(words.last().endMs)
                    if (fullText.isNotEmpty()) {
                        lines.add(
                            LyricLine(
                                startMs = lineStart,
                                endMs = lineEnd,
                                fullText = fullText,
                                words = words,
                                hasWordTimestamps = true
                            )
                        )
                    }
                }
            }
            lines
        }.getOrDefault(emptyList())
    }

    private fun decodeXmlEntities(s: String): String {
        if (!s.contains('&')) return s
        return s
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    private fun extractAndStripTtmlSpecialSpans(pBody: String): Pair<String, List<String>> {
        if (!pBody.contains("<span", ignoreCase = true)) return pBody to emptyList()
        val tagRegex = Regex("""<(/?)span\b([^>]*)>""", RegexOption.IGNORE_CASE)
        val mainOut = StringBuilder(pBody.length)
        val bgFragments = ArrayList<String>(2)
        var currentBg: StringBuilder? = null
        var cursor = 0
        var excludedDepth = 0
        var bgDepth = 0
        for (m in tagRegex.findAll(pBody)) {
            if (excludedDepth == 0 && bgDepth == 0) {
                mainOut.append(pBody, cursor, m.range.first)
            } else if (bgDepth > 0 && excludedDepth == 0) {
                currentBg?.append(pBody, cursor, m.range.first)
            }
            val isClosing = m.groupValues[1] == "/"
            val attrs = m.groupValues[2]
            if (!isClosing) {
                val isBg = attrs.contains("x-bg", ignoreCase = true)
                val isExcluded = attrs.contains("x-translation", ignoreCase = true) ||
                    attrs.contains("x-roman", ignoreCase = true)
                val isSelfClosing = attrs.trimEnd().endsWith("/")
                if (excludedDepth > 0) {
                    if (!isSelfClosing) excludedDepth++
                } else if (isExcluded) {
                    if (!isSelfClosing) excludedDepth = 1
                } else if (bgDepth > 0) {
                    currentBg?.append(m.value)
                    if (!isSelfClosing) bgDepth++
                } else if (isBg) {
                    if (!isSelfClosing) {
                        bgDepth = 1
                        currentBg = StringBuilder().append(m.value)
                    }
                } else {
                    mainOut.append(m.value)
                }
            } else {
                if (excludedDepth > 0) {
                    excludedDepth--
                } else if (bgDepth > 0) {
                    currentBg?.append(m.value)
                    bgDepth--
                    if (bgDepth == 0) {
                        currentBg?.toString()?.takeIf { it.isNotBlank() }?.let { bgFragments.add(it) }
                        currentBg = null
                    }
                } else {
                    mainOut.append(m.value)
                }
            }
            cursor = m.range.last + 1
        }
        if (excludedDepth == 0 && bgDepth == 0 && cursor < pBody.length) {
            mainOut.append(pBody, cursor, pBody.length)
        }
        return mainOut.toString() to bgFragments
    }

    private fun parseTtmlLyrics(ttml: String): List<LyricLine> {
        val pRegex = Regex("""<p\b([^>]*)>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val attrBeginRegex = Regex("""\bbegin\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val attrEndRegex = Regex("""\bend\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val attrDurRegex = Regex("""\bdur\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val attrAgentRegex = Regex("""\b(?:ttm:)?agent\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val spanRegex = Regex("""<span\b([^>]*)>(.*?)</span>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val nestedTimedSpanRegex = Regex("""<span\b[^>]*\bbegin\s*=""", RegexOption.IGNORE_CASE)
        val tagStripRegex = Regex("""<[^>]+>""")

        fun parseTimedFragment(fragment: String, fallbackEndMs: Long): List<LyricWord> {
            val runs = mutableListOf<TimedRun>()
            var lastSpanEnd = -1
            for (sMatch in spanRegex.findAll(fragment)) {
                val sAttrs = sMatch.groupValues[1]
                val sInner = sMatch.groupValues[2]
                // Salta eventuali <span> contenitori che racchiudono altri <span> temporizzati
                if (nestedTimedSpanRegex.containsMatchIn(sInner)) continue

                val rawSpanText = decodeXmlEntities(sInner.replace(tagStripRegex, ""))
                val hasLeadingSpace = rawSpanText.firstOrNull()?.isWhitespace() == true
                val hasTrailingSpace = rawSpanText.lastOrNull()?.isWhitespace() == true
                val sText = rawSpanText.replace(Regex("""\s+"""), " ").trim()
                if (sText.isEmpty()) continue
                val sStart = parseTtmlTimestampMs(attrBeginRegex.find(sAttrs)?.groupValues?.get(1).orEmpty()) ?: continue
                val sDur = parseTtmlTimestampMs(attrDurRegex.find(sAttrs)?.groupValues?.get(1).orEmpty())
                val sEnd = (parseTtmlTimestampMs(attrEndRegex.find(sAttrs)?.groupValues?.get(1).orEmpty())
                    ?: sDur?.let { sStart + it }
                    ?: fallbackEndMs)
                    .coerceAtLeast(sStart + 40L)

                if (lastSpanEnd >= 0 && runs.isNotEmpty()) {
                    val gap = fragment.substring(lastSpanEnd, sMatch.range.first)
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
            return mergeRunsIntoWords(runs, spacingIsExplicit = true)
        }

        val lines = mutableListOf<LyricLine>()
        for (pMatch in pRegex.findAll(ttml)) {
            val pAttrs = pMatch.groupValues[1]
            val (pBody, bgFragments) = extractAndStripTtmlSpecialSpans(pMatch.groupValues[2])
            val pStart = parseTtmlTimestampMs(attrBeginRegex.find(pAttrs)?.groupValues?.get(1).orEmpty()) ?: continue
            val pDur = parseTtmlTimestampMs(attrDurRegex.find(pAttrs)?.groupValues?.get(1).orEmpty())
            val pEnd = parseTtmlTimestampMs(attrEndRegex.find(pAttrs)?.groupValues?.get(1).orEmpty())
                ?: pDur?.let { pStart + it }
                ?: (pStart + 3000L)

            val agentRaw = attrAgentRegex.find(pAttrs)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()
            val pRole = when {
                pAttrs.contains("x-bg", ignoreCase = true) -> VocalRole.SECONDARY
                agentRaw.isNotEmpty() && agentRaw != "v1" && agentRaw != "main" && agentRaw != "v1000" -> VocalRole.DUET_ALT
                else -> VocalRole.PRIMARY
            }
            val pVoiceSlot = when (pRole) {
                VocalRole.DUET_ALT -> resolveVoiceSlotFromTag(agentRaw).coerceAtLeast(1)
                else -> 0
            }

            val parsedBgLines = ArrayList<LyricLine>(bgFragments.size)
            for (bgFrag in bgFragments) {
                val bgWords = parseTimedFragment(bgFrag, pEnd)
                if (bgWords.isNotEmpty()) {
                    val bgText = decodeXmlEntities(bgWords.joinToString(" ") { it.text }.trim())
                        .removePrefix("(").removeSuffix(")").trim()
                    if (bgText.isNotEmpty()) {
                        val bgStart = bgWords.first().startMs
                        val bgEnd = bgWords.last().endMs.coerceAtLeast(bgStart + 250L)
                        parsedBgLines.add(
                            LyricLine(
                                startMs = bgStart,
                                endMs = bgEnd,
                                endTimeMs = bgEnd,
                                fullText = bgText,
                                words = bgWords,
                                hasWordTimestamps = true,
                                vocalRole = VocalRole.SECONDARY
                            )
                        )
                    }
                } else {
                    val bgPlain = decodeXmlEntities(bgFrag.replace(tagStripRegex, ""))
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                        .removePrefix("(").removeSuffix(")").trim()
                    if (bgPlain.isNotEmpty()) {
                        val bgStart = parseTtmlTimestampMs(attrBeginRegex.find(bgFrag)?.groupValues?.get(1).orEmpty()) ?: pStart
                        val bgEnd = parseTtmlTimestampMs(attrEndRegex.find(bgFrag)?.groupValues?.get(1).orEmpty()) ?: pEnd
                        parsedBgLines.add(
                            LyricLine(
                                startMs = bgStart,
                                endMs = bgEnd.coerceAtLeast(bgStart + 250L),
                                endTimeMs = bgEnd.coerceAtLeast(bgStart + 250L),
                                fullText = bgPlain,
                                words = emptyList(),
                                hasWordTimestamps = false,
                                vocalRole = VocalRole.SECONDARY
                            )
                        )
                    }
                }
            }
            val combinedSubText = parsedBgLines.joinToString(" ") { it.fullText }.trim().takeIf { it.isNotEmpty() }

            val words = parseTimedFragment(pBody, pEnd)
            if (words.isNotEmpty()) {
                val effectiveEnd = pEnd.coerceAtLeast(words.last().endMs)
                lines += LyricLine(
                    startMs = pStart,
                    endMs = effectiveEnd,
                    endTimeMs = effectiveEnd,
                    fullText = decodeXmlEntities(words.joinToString(" ") { it.text }.trim()),
                    words = words,
                    hasWordTimestamps = true,
                    vocalRole = pRole,
                    subText = combinedSubText,
                    voiceSlot = pVoiceSlot
                )
            } else {
                val plain = decodeXmlEntities(pBody.replace(tagStripRegex, "")).replace(Regex("""\s+"""), " ").trim()
                if (plain.isNotEmpty()) {
                    lines += LyricLine(
                        startMs = pStart,
                        endMs = pEnd,
                        endTimeMs = pEnd,
                        fullText = plain,
                        words = emptyList(),
                        hasWordTimestamps = false,
                        vocalRole = pRole,
                        subText = combinedSubText,
                        voiceSlot = pVoiceSlot
                    )
                }
            }
            lines.addAll(parsedBgLines)
        }
        return lines
    }

    private fun parseTtmlTimestampMs(raw: String): Long? {
        val s = raw.trim().replace(',', '.')
        if (s.isEmpty()) return null
        if (s.endsWith("ms")) {
            return s.removeSuffix("ms").toDoubleOrNull()?.roundToLong()
        }
        if (s.endsWith("s") && !s.contains(":")) {
            return s.removeSuffix("s").toDoubleOrNull()?.let { (it * 1000.0).roundToLong() }
        }
        val parts = s.split(":")
        return when (parts.size) {
            1 -> parts[0].toDoubleOrNull()?.let { (it * 1000.0).roundToLong() }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val sec = parts[1].toDoubleOrNull() ?: return null
                m * 60_000L + (sec * 1000.0).roundToLong()
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toDoubleOrNull() ?: return null
                h * 3_600_000L + m * 60_000L + (sec * 1000.0).roundToLong()
            }
            else -> null
        }
    }

    fun extractPalette(bitmap: Bitmap?): CoverPalette {
        val extracted = AlbumPaletteExtractor.extract(bitmap) ?: return CoverPalette()
        val voicePal = AlbumPaletteExtractor.albumVoicePalette(
            count = 4,
            extractedSeeds = extracted.voiceSeedColors.ifEmpty { listOf(extracted.lyricColor, extracted.bgColor1, extracted.bgColor2) },
            backgroundArgb = extracted.bgColor2
        )
        return CoverPalette(
            primary = Color(extracted.bgColor1),
            secondary = Color(extracted.bgColor2),
            accent = Color(extracted.lyricColor),
            voiceColorSlots = voicePal.slots
        )
    }
}
