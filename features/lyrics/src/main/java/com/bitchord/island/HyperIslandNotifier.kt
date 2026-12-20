package com.bitchord.island

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.util.Log
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.ForegroundServiceNotificationChannel
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.IslandModuleSwitchReceiver
import android.util.LruCache
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.graphics.toArgb
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class OutputPillStyle { EMERALD, ACCENT_BLUE, NEUTRAL }
data class OutputPillInfo(val text: String, val style: OutputPillStyle)

class HyperIslandNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "bitchord_lyrics_live_pill"
        const val NOTIFICATION_ID = HyperIslandCoordinator.NOTIFICATION_ID

        private const val MAX_PAGE_CHARS = 10
        private const val PAUSE_SINGLE_WORD_MAX_CHARS = 13
        private const val PAUSE_WING_MAX_CHARS = 11
        private const val EXPANDED_BG_WIDTH = 320
        private const val EXPANDED_BG_HEIGHT = 120
        private const val PHASE_1_END_MS = 4_500L
        private const val PHASE_1_GIANT_STEP_MS = 2_250L
        private const val PHASE_2_STEP_MS = 2_000L
        private const val PHASE_2_SINGLE_PAGE_MS = 2_500L
        private const val PHASE_2_MEDIUM_SINGLE_SCREEN_MS = 3_000L
        private const val PHASE_3_DURATION_MS = 4_500L

        private val REGEX_REAL_SPEC = Regex("""\d+\s*(?:k|khz|bit|b)\b""", RegexOption.IGNORE_CASE)

        private const val TRAILING_JUNK_CHARS = "([{-–—/:,&+.|•"

        // Parametri rotazione 360° del vinile dentro RemoteViews (entro il limite Binder ~1MB)
        private const val SPIN_FRAME_COUNT = 16
        private const val SPIN_FRAME_SIZE = 88
        private const val SPIN_INTERVAL_MS = 125L
        private const val WING_ICON_SIZE = 96

        private const val PROGRESS_STEP_MAX = 10

        const val PIC_DISC = "miui.focus.pic_disc"
        const val PIC_ALBUM_THUMBNAIL = "miui.focus.pic_album_thumbnail"
        const val PIC_WAVE = "miui.focus.pic_wave"
        const val PIC_PAUSE = "miui.focus.pic_pause"
        const val PIC_SMALL = "miui.focus.pic_icon"

        // Regex pre-compilate una sola volta
        private val REGEX_MULTI_SPACE = Regex("\\s+")
        private val REGEX_LEADING_EXPLICIT_EMOJI = Regex("""^[🅴\s]+""")
        private val REGEX_LEADING_EXPLICIT_TAG = Regex("""^[\[\(]E[\]\)]\s*""", RegexOption.IGNORE_CASE)
        private val REGEX_PARENS = Regex("""\s*[\(\[].*?[\)\]]""")
        private val REGEX_UNCLOSED_PAREN = Regex("""\s*[\(\[][^\)\]]*$""")
        private val REGEX_FEAT = Regex("""\s+(?:feat\.?|ft\.?|featuring|prod\.?)\b.*$""", RegexOption.IGNORE_CASE)
        private val REGEX_DASH_SUFFIX = Regex("""\s+[-–—]\s+.*$""")
        private val REGEX_ARTIST_SPLIT = Regex("""(?i)\s*(?:,|&|/|\s+x\s+|\s+(?:feat\.?|ft\.?|featuring|prod\.?)\b)\s*""")
    }

    data class DualWingState(
        val leftText: String,
        val leftIconKey: String,
        val rightText: String,
        val rightIconKey: String,
        val progressStep: Int
    )

    private data class ExpandedTwoToneTheme(
        val bgStartColor: Int,
        val bgEndColor: Int,
        val activeLyricColor: Int,
        val dominantRingColor: Int,
        val accentColor: Int = Color.WHITE,
        val hasDistinctSecondColor: Boolean = false,
        val isAchromatic: Boolean = false,
        val sixColorTheme: SixColorAlbumTheme? = null
    )

    private data class PhaseBounds(
        val cleanTitle: String,
        val cleanArtist: String,
        val titlePages: List<String>,
        val artistPages: List<String>,
        val skipPhase2: Boolean,
        val singleScreenMediumPhase2: Boolean,
        val phase2PageCount: Int,
        val phase2EndMs: Long,
        val phase3EndMs: Long
    )

    private data class VinylAssets(
        val baseDisc: Bitmap,
        val icon: Icon,
        val spinFrames: Array<Bitmap>
    )

    private data class RenderFingerprint(
        val trackKey: String,
        val prevLyric: String,
        val currentLyric: String,
        val nextLyric: String,
        val isPlaying: Boolean,
        val outputPillText: String,
        val chronometerAnchorBucket: Long,
        val ringProgressStep: Int
    )

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val renderLock = Any()

    private val smallWaveIcon: Icon
    private val smallPauseIcon: Icon
    private val wingWaveIcon: Icon
    private val wingPauseIcon: Icon
    private val nextButtonBitmap: Bitmap
    private val lyricsPendingIntent: PendingIntent

    private val bitmapFilterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private var cachedCoverRef: Bitmap? = null
    private var cachedDiscAccent: Int = 0
    private var cachedVinylAssets: VinylAssets? = null
    private var cachedThumbnailCoverRef: Bitmap? = null
    private var cachedThumbnailAlbumHash: Int = 0
    private var cachedThumbnailIcon: Icon? = null

    private var cachedSixColorThemePair: Pair<String, SixColorAlbumTheme>? = null
    private var cachedMeshBitmapPair: Pair<String, Bitmap>? = null

    // Cache anelli di progresso HD indicizzati per albumArtHash + step 0..10
    private val progressRingIconCache = LruCache<String, Icon>(44)
    // Cache sfondi pillola espansa indicizzati per albumArtHash + colori
    private val expandedBgCache = LruCache<String, Bitmap>(16)

    private var lastSpinStep: Int = 0
    private var cachedPausedStep: Int = -1
    private var cachedPausedBase: Bitmap? = null
    private var cachedPausedDisc: Bitmap? = null

    // Cache pulizia titolo/artista
    private var cachedRawTitle: String? = null
    private var cachedCleanTitle: String = ""
    private var cachedRawArtist: String? = null
    private var cachedCleanArtist: String = ""

    // Cache JSON HyperIsland
    private var cachedFocusJsonKey: String = ""
    private var cachedFocusJsonPair: Pair<String, String>? = null

    // Deduplicazione notifiche
    private var lastFullStateKey: String = ""
    private var lastPublishedFingerprint: RenderFingerprint? = null
    private var lastPublishedChronoBaseMs: Long = Long.MIN_VALUE

    init {
        AppPreferences.init(context)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "HyperIsland Lyrics (Live)",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Pillola HyperIsland dedicata ai testi sincronizzati"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager?.createNotificationChannel(channel)

        smallWaveIcon = Icon.createWithBitmap(renderWaveBitmap(48))
        smallPauseIcon = Icon.createWithBitmap(renderPauseGlyphBitmap(48))
        wingWaveIcon = Icon.createWithBitmap(renderWaveBitmap(WING_ICON_SIZE))
        wingPauseIcon = Icon.createWithBitmap(renderPauseGlyphBitmap(WING_ICON_SIZE))
        nextButtonBitmap = renderNextButtonBitmap()

        val mainActivityIntent = (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).apply { setPackage(context.packageName) }).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        lyricsPendingIntent = PendingIntent.getActivity(
            context,
            10,
            mainActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildPlayPausePendingIntent(): PendingIntent {
        val intent = Intent(context, MediaActionReceiver::class.java).apply {
            action = MediaActionReceiver.ACTION_TOGGLE_PLAY_PAUSE
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            102,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNextTrackPendingIntent(): PendingIntent {
        val intent = Intent(context, MediaActionReceiver::class.java).apply {
            action = MediaActionReceiver.ACTION_NEXT_TRACK
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            103,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildPreviousTrackPendingIntent(): PendingIntent {
        val intent = Intent(context, MediaActionReceiver::class.java).apply {
            action = MediaActionReceiver.ACTION_PREVIOUS
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cleanLine(text: String): String {
        if (text.isEmpty()) return ""
        return text.replace(REGEX_MULTI_SPACE, " ").trim()
    }

    private fun sanitizeTrailingJunk(text: String): String {
        return text.trimEnd { it.isWhitespace() || it in TRAILING_JUNK_CHARS }
    }

    fun getCleanTitle(rawTitle: String): String {
        if (cachedRawTitle == rawTitle && cachedCleanTitle.isNotEmpty()) {
            return cachedCleanTitle
        }
        val clean = cleanLine(rawTitle)
            .replace(REGEX_LEADING_EXPLICIT_EMOJI, "")
            .replace(REGEX_LEADING_EXPLICIT_TAG, "")
            .trim()
        val result = if (clean.isEmpty()) {
            ""
        } else {
            val stripped = clean
                .replace(REGEX_PARENS, "")
                .replace(REGEX_UNCLOSED_PAREN, "")
                .replace(REGEX_FEAT, "")
                .replace(REGEX_DASH_SUFFIX, "")
                .trim()
            val base = if (stripped.isNotEmpty()) stripped else clean
            val trimmed = sanitizeTrailingJunk(cleanLine(base))
            if (trimmed.isNotEmpty()) trimmed else clean
        }
        cachedRawTitle = rawTitle
        cachedCleanTitle = result
        return result
    }

    fun getCleanArtist(rawArtist: String): String {
        val raw = rawArtist.trim()
        if (cachedRawArtist == raw) {
            return cachedCleanArtist
        }
        val clean = cleanLine(raw)
            .replace(REGEX_PARENS, "")
            .replace(REGEX_UNCLOSED_PAREN, "")
            .replace(REGEX_FEAT, "")
            .trim()
        val primary = clean.split(REGEX_ARTIST_SPLIT, limit = 2)
            .firstOrNull()?.trim().orEmpty()
        val finalClean = sanitizeTrailingJunk(cleanLine(primary.ifEmpty { clean }))
        cachedRawArtist = raw
        cachedCleanArtist = finalClean
        return finalClean
    }

    fun formatCompactLeftTitle(cleanTitle: String, maxChars: Int = MAX_PAGE_CHARS): String {
        val clean = cleanLine(cleanTitle)
        if (clean.isEmpty()) return ""
        if (clean.length <= maxChars) return clean

        val words = clean.split(' ').filter { it.isNotEmpty() }.map { token ->
            val trimmed = token.trimEnd(',', ';', ':')
            trimmed.ifEmpty { token }
        }
        if (words.isEmpty()) return clean.take(maxChars)

        val sb = StringBuilder()
        for (word in words) {
            if (sb.isEmpty()) {
                if (word.length <= maxChars) {
                    sb.append(word)
                } else {
                    break
                }
            } else if (sb.length + 1 + word.length <= maxChars) {
                sb.append(' ').append(word)
            } else {
                break
            }
        }

        val result = sb.toString()
        if (result.length < 4) {
            val nextCombined = if (words.size >= 2 && result.isNotEmpty()) {
                "$result ${words[1]}"
            } else {
                clean
            }
            return nextCombined.take(maxChars).trimEnd()
        }
        return result
    }

    fun splitIntoWordPages(text: String, maxChars: Int = MAX_PAGE_CHARS): List<String> {
        val normalized = cleanLine(text)
        if (normalized.isEmpty()) return emptyList()
        val limit = maxChars.coerceAtLeast(4)
        val rawWords = normalized.split(' ').filter { it.isNotEmpty() }
        val words = rawWords.map { token ->
            val trimmed = token.trimEnd(',', ';', ':')
            trimmed.ifEmpty { token }
        }

        val pages = mutableListOf<String>()
        val current = StringBuilder()

        fun flushCurrent() {
            if (current.isNotEmpty()) {
                pages += current.toString()
                current.clear()
            }
        }

        for (word in words) {
            if (word.length > limit) {
                flushCurrent()
                if (word.length <= limit * 2) {
                    val mid = (word.length + 1) / 2
                    pages += word.substring(0, mid)
                    pages += word.substring(mid)
                } else {
                    var idx = 0
                    while (idx < word.length) {
                        val end = (idx + limit).coerceAtMost(word.length)
                        pages += word.substring(idx, end)
                        idx = end
                    }
                }
                continue
            }

            if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= limit) {
                current.append(' ').append(word)
            } else {
                flushCurrent()
                current.append(word)
            }
        }
        flushCurrent()
        return pages
    }

    private fun splitMediumTitleSymmetrically(cleanTitle: String): Pair<String, String> {
        if (!cleanTitle.contains(' ')) {
            val mid = (cleanTitle.length + 1) / 2
            return cleanTitle.substring(0, mid) to cleanTitle.substring(mid)
        }
        val mid = cleanTitle.length / 2
        var bestSpace = -1
        var bestMaxWing = Int.MAX_VALUE
        var bestDist = Int.MAX_VALUE
        for (i in 1 until cleanTitle.lastIndex) {
            if (cleanTitle[i] == ' ') {
                val leftLen = i
                val rightLen = cleanTitle.length - 1 - i
                val maxWing = max(leftLen, rightLen)
                val dist = kotlin.math.abs(i - mid)
                if (maxWing < bestMaxWing || (maxWing == bestMaxWing && dist < bestDist)) {
                    bestMaxWing = maxWing
                    bestDist = dist
                    bestSpace = i
                }
            }
        }
        if (bestSpace <= 0) {
            val splitMid = (cleanTitle.length + 1) / 2
            return cleanTitle.substring(0, splitMid) to cleanTitle.substring(splitMid)
        }
        val left = cleanTitle.substring(0, bestSpace).trimEnd(',', ';', ':').trim()
        val right = cleanTitle.substring(bestSpace + 1).trim()
        return left to right
    }

    fun computeProgressStep(posMs: Long, durationMs: Long): Int {
        if (durationMs <= 0L) return 0
        val fraction = (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        return (fraction * PROGRESS_STEP_MAX).roundToInt().coerceIn(0, PROGRESS_STEP_MAX)
    }

    fun hasRealAudioSpec(audioSpecBadge: String): Boolean {
        return audioSpecBadge.isNotBlank() && REGEX_REAL_SPEC.containsMatchIn(audioSpecBadge)
    }

    private fun computePhaseBounds(
        title: String,
        artist: String,
        codecFallback: String,
        hasRealSpec: Boolean
    ): PhaseBounds {
        val cleanTitle = getCleanTitle(title).ifBlank { "Lyrics" }
        val cleanArtist = getCleanArtist(artist).ifBlank { codecFallback.ifBlank { "Music" } }
        val titlePages = splitIntoWordPages(cleanTitle, MAX_PAGE_CHARS)
        val artistPages = splitIntoWordPages(cleanArtist, MAX_PAGE_CHARS)
        val skipPhase2 = cleanTitle.length <= 9 && cleanArtist.length <= 9
        val titleShownFullAcrossBothWingsInPhase1 =
            cleanTitle.length in (MAX_PAGE_CHARS + 1)..(MAX_PAGE_CHARS * 2) ||
                (cleanTitle.length > MAX_PAGE_CHARS * 2 && titlePages.size <= 2)
        val singleScreenMediumPhase2 = !skipPhase2 &&
            titleShownFullAcrossBothWingsInPhase1 &&
            artistPages.size <= 1
        val phase2PageCount = when {
            skipPhase2 -> 0
            singleScreenMediumPhase2 -> 1
            else -> max(artistPages.size, titlePages.size).coerceAtLeast(1)
        }
        val phase2DurationMs = when {
            skipPhase2 -> 0L
            singleScreenMediumPhase2 -> PHASE_2_MEDIUM_SINGLE_SCREEN_MS
            phase2PageCount <= 1 -> PHASE_2_SINGLE_PAGE_MS
            else -> phase2PageCount * PHASE_2_STEP_MS
        }
        val phase2EndMs = PHASE_1_END_MS + phase2DurationMs
        val phase3EndMs = phase2EndMs + if (hasRealSpec) PHASE_3_DURATION_MS else 0L
        return PhaseBounds(
            cleanTitle = cleanTitle,
            cleanArtist = cleanArtist,
            titlePages = titlePages,
            artistPages = artistPages,
            skipPhase2 = skipPhase2,
            singleScreenMediumPhase2 = singleScreenMediumPhase2,
            phase2PageCount = phase2PageCount,
            phase2EndMs = phase2EndMs,
            phase3EndMs = phase3EndMs
        )
    }

    fun normalPhase3EndMs(title: String, artist: String, hasRealSpec: Boolean): Long {
        return computePhaseBounds(title, artist, "Music", hasRealSpec).phase3EndMs
    }

    fun nextPhaseTransitionPosMs(
        rawPosMs: Long,
        title: String,
        artist: String,
        hasRealSpec: Boolean
    ): Long {
        val bounds = computePhaseBounds(title, artist, "Music", hasRealSpec)
        val pos = rawPosMs.coerceAtLeast(0L)
        if (pos < PHASE_1_END_MS) {
            return if (
                bounds.cleanTitle.length > 20 &&
                bounds.titlePages.size >= 3 &&
                pos < PHASE_1_GIANT_STEP_MS
            ) {
                PHASE_1_GIANT_STEP_MS
            } else {
                PHASE_1_END_MS
            }
        }
        if (!bounds.skipPhase2 && pos < bounds.phase2EndMs) {
            if (!bounds.singleScreenMediumPhase2 && bounds.phase2PageCount > 1) {
                val nextPagePos = PHASE_1_END_MS +
                    (((pos - PHASE_1_END_MS) / PHASE_2_STEP_MS) + 1L) * PHASE_2_STEP_MS
                return min(nextPagePos, bounds.phase2EndMs)
            }
            return bounds.phase2EndMs
        }
        if (hasRealSpec && pos < bounds.phase3EndMs) {
            return bounds.phase3EndMs
        }
        return Long.MAX_VALUE
    }

    fun computeDualWingState(
        title: String,
        artist: String,
        isPlaying: Boolean,
        posMs: Long,
        durationMs: Long,
        audioCodecBadge: String,
        audioSpecBadge: String,
        forcePhase3Flash: Boolean = false,
        suppressWingBanner: Boolean = false
    ): DualWingState {
        // Keep short/single-word titles intact on one wing; balance longer titles on natural separators.
        if (!isPlaying) {
            val cleanPauseTitle = getCleanTitle(title).ifBlank { "Lyrics" }
            val (pauseLeftTitle, pauseRightTitle) = formatPausedTitleForWings(cleanPauseTitle)
            return DualWingState(
                leftText = pauseLeftTitle,
                leftIconKey = PIC_DISC,
                rightText = pauseRightTitle,
                rightIconKey = PIC_PAUSE,
                progressStep = -1
            )
        }
        if (suppressWingBanner) {
            return DualWingState(
                leftText = "",
                leftIconKey = PIC_DISC,
                rightText = "",
                rightIconKey = PIC_WAVE,
                progressStep = -1
            )
        }

        val codecLabel = audioCodecBadge.ifBlank { "Audio" }
        val realSpecLabel = audioSpecBadge.takeIf { hasRealAudioSpec(it) }.orEmpty()
        val hasRealSpec = realSpecLabel.isNotEmpty()
        val safePos = posMs.coerceAtLeast(0L)
        val step = computeProgressStep(safePos, durationMs)
        val ringKey = "miui.focus.pic_progress_$step"

        // Flash one-shot 4.5s quando AccessibilityService rileva kHz/Bit reali a brano iniziato
        if (forcePhase3Flash && hasRealSpec) {
            return DualWingState(
                leftText = codecLabel,
                leftIconKey = PIC_DISC,
                rightText = realSpecLabel,
                rightIconKey = ringKey,
                progressStep = step
            )
        }

        val bounds = computePhaseBounds(title, artist, codecLabel, hasRealSpec)

        // 2. Fase 1 — Attacco Simmetrico del Titolo a Parole Intere (0 <= posMs < 4_500)
        if (safePos < PHASE_1_END_MS) {
            val firstArtistPage = bounds.artistPages.firstOrNull().orEmpty()
            val (leftText, rightText) = when {
                bounds.cleanTitle.length <= MAX_PAGE_CHARS -> splitTitleForWings(bounds.cleanTitle)
                bounds.cleanTitle.length <= MAX_PAGE_CHARS * 2 -> {
                    splitMediumTitleSymmetrically(bounds.cleanTitle)
                }
                else -> {
                    if (bounds.titlePages.size <= 2) {
                        val p0 = bounds.titlePages.firstOrNull().orEmpty()
                        val p1 = bounds.titlePages.getOrNull(1) ?: firstArtistPage
                        p0 to p1
                    } else {
                        val slot = if (safePos < PHASE_1_GIANT_STEP_MS) 0 else 1
                        val baseIdx = slot * 2
                        val leftPage = bounds.titlePages.getOrNull(baseIdx)
                            ?: bounds.titlePages.lastOrNull().orEmpty()
                        val rightPage = bounds.titlePages.getOrNull(baseIdx + 1)
                            ?: firstArtistPage
                        leftPage to rightPage
                    }
                }
            }
            return DualWingState(
                leftText = leftText,
                leftIconKey = PIC_DISC,
                rightText = rightText,
                rightIconKey = PIC_WAVE,
                progressStep = -1
            )
        }

        // 3. Fase 2 — Artista (Sx) + Titolo (Dx) a Parole Intere
        if (!bounds.skipPhase2 && safePos < bounds.phase2EndMs) {
            if (bounds.singleScreenMediumPhase2) {
                val leftArtist = bounds.artistPages.firstOrNull() ?: bounds.cleanArtist.take(MAX_PAGE_CHARS)
                val rightCompactTitle = formatCompactLeftTitle(bounds.cleanTitle, MAX_PAGE_CHARS)
                return DualWingState(
                    leftText = leftArtist,
                    leftIconKey = PIC_DISC,
                    rightText = rightCompactTitle,
                    rightIconKey = ringKey,
                    progressStep = step
                )
            }
            val pageStep = ((safePos - PHASE_1_END_MS) / PHASE_2_STEP_MS).toInt().coerceAtLeast(0)
            val leftPage = if (bounds.artistPages.isEmpty()) {
                bounds.cleanArtist.take(MAX_PAGE_CHARS)
            } else {
                bounds.artistPages[pageStep.coerceAtMost(bounds.artistPages.lastIndex)]
            }
            val rightPage = if (bounds.titlePages.isEmpty()) {
                bounds.cleanTitle.take(MAX_PAGE_CHARS)
            } else {
                bounds.titlePages[pageStep.coerceAtMost(bounds.titlePages.lastIndex)]
            }
            return DualWingState(
                leftText = leftPage,
                leftIconKey = PIC_DISC,
                rightText = rightPage,
                rightIconKey = ringKey,
                progressStep = step
            )
        }

        // 4. Fase 3 — Doppia Ala Qualità Audio (4.5s SOLO se audioSpecBadge reale con k/Bit presente)
        if (hasRealSpec && safePos < bounds.phase3EndMs) {
            return DualWingState(
                leftText = codecLabel,
                leftIconKey = PIC_DISC,
                rightText = realSpecLabel,
                rightIconKey = ringKey,
                progressStep = step
            )
        }

        // 5. Fase 4 — Riposo Minimal con Disco + Anello Colorato dalla Copertina
        return DualWingState(
            leftText = "",
            leftIconKey = PIC_DISC,
            rightText = "",
            rightIconKey = ringKey,
            progressStep = step
        )
    }

    fun formatPausedTitleForWings(title: String): Pair<String, String> {
        val clean = cleanLine(title)
        if (clean.isEmpty()) return "" to ""

        val hasWhitespace = clean.any { it.isWhitespace() }
        // Single-word or short titles (e.g. "Snowman"): never split mid-word; keep intact on left wing.
        if (!hasWhitespace) {
            if (clean.length <= PAUSE_SINGLE_WORD_MAX_CHARS) {
                return clean to ""
            }
            // Only if a single unbroken token exceeds the wing budget, check natural separators like '-' or '/'
            val sepIdx = clean.indexOfFirst { it == '-' || it == '/' || it == '•' || it == ':' }
            if (sepIdx in 2 until (clean.length - 1)) {
                val left = clean.substring(0, sepIdx).trim().take(PAUSE_WING_MAX_CHARS)
                val right = clean.substring(sepIdx + 1).trim().take(PAUSE_WING_MAX_CHARS)
                if (left.isNotEmpty() && right.isNotEmpty()) return left to right
            }
            return clean.take(PAUSE_SINGLE_WORD_MAX_CHARS - 1).trimEnd() + "…" to ""
        }

        if (clean.length <= PAUSE_WING_MAX_CHARS) {
            return clean to ""
        }

        // Multi-word titles: find the most balanced natural split (space or separator) within per-wing budget.
        val maxWing = PAUSE_WING_MAX_CHARS
        if (clean.length <= maxWing * 2 + 1) {
            val mid = clean.length / 2
            var bestIdx = -1
            var bestMaxWing = Int.MAX_VALUE
            var bestDist = Int.MAX_VALUE
            for (i in 1 until clean.lastIndex) {
                val ch = clean[i]
                if (ch == ' ' || ch == '-' || ch == '–' || ch == '—' || ch == '/' || ch == '&' || ch == ':') {
                    val leftCandidate = clean.substring(0, i).trimEnd(' ', ',', ';', ':', '-', '–', '—')
                    val rightCandidate = clean.substring(i + 1).trimStart(' ', ',', ';', ':', '-', '–', '—')
                    if (leftCandidate.isEmpty() || rightCandidate.isEmpty()) continue
                    if (leftCandidate.length <= maxWing && rightCandidate.length <= maxWing) {
                        val candidateMax = max(leftCandidate.length, rightCandidate.length)
                        val dist = abs(leftCandidate.length - rightCandidate.length) + abs(i - mid)
                        if (candidateMax < bestMaxWing || (candidateMax == bestMaxWing && dist < bestDist)) {
                            bestMaxWing = candidateMax
                            bestDist = dist
                            bestIdx = i
                        }
                    }
                }
            }
            if (bestIdx > 0) {
                val left = clean.substring(0, bestIdx).trimEnd(' ', ',', ';', ':', '-', '–', '—')
                val right = clean.substring(bestIdx + 1).trimStart(' ', ',', ';', ':', '-', '–', '—')
                return left to right
            }
        }

        // Longer multi-word titles: pack whole words into left wing, then whole words into right wing.
        val words = clean.split(' ').filter { it.isNotEmpty() }
        val leftSb = StringBuilder()
        var wordIdx = 0
        while (wordIdx < words.size) {
            val w = words[wordIdx].trimEnd(',', ';', ':').ifEmpty { words[wordIdx] }
            if (leftSb.isEmpty()) {
                if (w.length <= maxWing) {
                    leftSb.append(w)
                    wordIdx++
                } else {
                    leftSb.append(w.take(maxWing - 1)).append('…')
                    wordIdx++
                    break
                }
            } else if (leftSb.length + 1 + w.length <= maxWing) {
                leftSb.append(' ').append(w)
                wordIdx++
            } else {
                break
            }
        }

        val rightSb = StringBuilder()
        while (wordIdx < words.size) {
            val w = words[wordIdx].trimEnd(',', ';', ':').ifEmpty { words[wordIdx] }
            if (rightSb.isEmpty()) {
                if (w.length <= maxWing) {
                    rightSb.append(w)
                    wordIdx++
                } else {
                    rightSb.append(w.take(maxWing - 1)).append('…')
                    break
                }
            } else if (rightSb.length + 1 + w.length <= maxWing) {
                rightSb.append(' ').append(w)
                wordIdx++
            } else {
                if (rightSb.length + 1 <= maxWing) {
                    rightSb.append('…')
                }
                break
            }
        }
        return leftSb.toString() to rightSb.toString()
    }

    private fun splitTitleForWings(title: String): Pair<String, String> {
        val cleanTitle = cleanLine(title)
        if (!cleanTitle.contains(' ')) {
            if (cleanTitle.length <= MAX_PAGE_CHARS) {
                return cleanTitle to ""
            }
            return splitMediumTitleSymmetrically(cleanTitle)
        }
        if (cleanTitle.length <= MAX_PAGE_CHARS * 2) {
            return splitMediumTitleSymmetrically(cleanTitle)
        }
        val pages = splitIntoWordPages(cleanTitle, MAX_PAGE_CHARS)
        return pages.getOrElse(0) { "" } to pages.getOrElse(1) { "" }
    }

    private fun formatElapsedDuration(posMs: Long, durationMs: Long): String {
        val posSec = (posMs.coerceAtLeast(0L) / 1000L)
        val pMin = posSec / 60L
        val pSec = posSec % 60L
        if (durationMs <= 0L) {
            return String.format(Locale.US, "%02d:%02d", pMin, pSec)
        }
        val durSec = (durationMs.coerceAtLeast(0L) / 1000L)
        val dMin = durSec / 60L
        val dSec = durSec % 60L
        return String.format(Locale.US, "%02d:%02d / %02d:%02d", pMin, pSec, dMin, dSec)
    }

    private fun formatCombinedQualityLabel(audioCodecBadge: String, audioSpecBadge: String): String {
        val codec = audioCodecBadge.ifBlank { "Audio" }
        val realSpec = audioSpecBadge.takeIf { hasRealAudioSpec(it) }.orEmpty()
        return if (realSpec.isNotBlank() && !realSpec.equals(codec, ignoreCase = true)) {
            "$codec • $realSpec"
        } else {
            codec
        }
    }

    private fun visibleAudioBadge(value: String): String =
        value.takeIf { AppPreferences.showAudioQualityOnPill.value }.orEmpty()

    private fun resolveDisplayLines(
        prevLyric: String,
        currentLine: LyricLine?,
        nextLyric1: String,
        title: String,
        artist: String,
        posMs: Long,
        durationMs: Long,
        audioCodecBadge: String,
        audioSpecBadge: String,
        hasSyncedLyrics: Boolean,
        isPlaying: Boolean
    ): Triple<String, String, String> {
        val showLyrics = AppPreferences.showLyricsOnPill.value
        val prev = cleanLine(prevLyric)
        val curr = cleanLine(currentLine?.fullText.orEmpty())
        val next = cleanLine(nextLyric1)

        if (showLyrics && curr.isNotBlank()) {
            return Triple(prev, curr, next)
        }

        val cleanTitle = cleanLine(title).ifBlank { "DynamicLyrics" }
        val cleanArtist = cleanLine(artist).ifBlank { "Musica attiva" }
        if (!showLyrics || !hasSyncedLyrics) {
            return Triple(cleanArtist, cleanTitle, if (isPlaying) "In riproduzione" else "In pausa")
        }
        return Triple(cleanArtist, cleanTitle, next)
    }

    private fun appendStyledLine(
        sb: SpannableStringBuilder,
        text: String,
        isPrimary: Boolean,
        color: Int,
        scale: Float = 1.0f
    ) {
        if (text.isBlank()) return
        if (sb.isNotEmpty()) sb.append("\n")
        val start = sb.length
        sb.append(text)
        val end = sb.length
        if (isPrimary) {
            sb.setSpan(TypefaceSpan("sans-serif-medium"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            sb.setSpan(TypefaceSpan("sans-serif"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sb.setSpan(ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (scale != 1.0f) {
            sb.setSpan(RelativeSizeSpan(scale), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun formatStyledExpandedLyrics(
        prev: String,
        curr: String,
        next: String,
        accentColor: Int,
        hasSyncedLyrics: Boolean
    ): CharSequence {
        val sb = SpannableStringBuilder()
        val sideBodyColor = ColorUtils.setAlphaComponent(accentColor, (255 * 0.55f).roundToInt())
        if (prev.isNotBlank()) appendStyledLine(sb, prev, isPrimary = false, color = sideBodyColor, scale = 0.88f)
        if (curr.isNotBlank()) appendStyledLine(sb, curr, isPrimary = true, color = accentColor, scale = 1.12f)
        if (next.isNotBlank()) appendStyledLine(sb, next, isPrimary = false, color = sideBodyColor, scale = 0.88f)
        return sb
    }

    private fun formatLosslessBadge(audioCodecBadge: String, audioSpecBadge: String): String? {
        val combined = "$audioCodecBadge $audioSpecBadge".uppercase()
        val losslessCodecs = listOf("FLAC", "ALAC", "WAV", "AIFF", "PCM", "DSD")
        val lossyCodecs = listOf("AAC", "MP3", "OPUS", "OGG", "VORBIS", "M4A")
        val detectedLossless = losslessCodecs.firstOrNull { Regex("\\b$it\\b").containsMatchIn(combined) }
        val isLosslessFlag = detectedLossless != null ||
            combined.contains("LOSSLESS") ||
            combined.contains("HI-RES") ||
            combined.contains("HIRES")
        val detectedLossy = if (!isLosslessFlag) {
            lossyCodecs.firstOrNull { Regex("\\b$it\\b").containsMatchIn(combined) }
        } else {
            null
        }
        if (!isLosslessFlag) {
            return null
        }

        val bitMatch = Regex("\\b(16|18|20|24|32)\\s*-?\\s*BIT\\b").find(combined)
        val bitDepth = bitMatch?.groupValues?.getOrNull(1)?.let { "$it-BIT" }

        val kbpsMatch = Regex("\\b(\\d{2,4})\\s*KBPS\\b").find(combined)
        val kbps = kbpsMatch?.groupValues?.getOrNull(1)?.let { "$it kbps" }

        val khzMatch = Regex("\\b(44\\.1|48|88\\.2|96|176\\.4|192)\\s*KHZ\\b").find(combined)
        val sampleRate = khzMatch?.groupValues?.getOrNull(1)?.let { "$it kHz" }
            ?: Regex("\\b(44100|48000|88200|96000|176400|192000)\\b").find(combined)?.groupValues?.getOrNull(1)?.let { hz ->
                when (hz) {
                    "44100" -> "44.1 kHz"
                    "48000" -> "48 kHz"
                    "88200" -> "88.2 kHz"
                    "96000" -> "96 kHz"
                    "176400" -> "176.4 kHz"
                    "192000" -> "192 kHz"
                    else -> null
                }
            }

        if (isLosslessFlag) {
            val codecLabel = detectedLossless ?: "FLAC"
            return when {
                bitDepth != null && sampleRate != null -> "$codecLabel · $bitDepth"
                bitDepth != null -> "$codecLabel · $bitDepth"
                sampleRate != null -> "$codecLabel · $sampleRate"
                else -> "$codecLabel · LOSSLESS"
            }
        }
        val lossyLabel = detectedLossy ?: return null
        return when {
            kbps != null -> "$lossyLabel · $kbps"
            sampleRate != null -> "$lossyLabel · $sampleRate"
            else -> lossyLabel
        }
    }

    private fun buildExpandedRemoteViews(
        vinyl: VinylAssets,
        albumArtHash: Int,
        theme: ExpandedTwoToneTheme,
        title: String,
        artist: String,
        posMs: Long,
        durationMs: Long,
        losslessBadgeText: String?,
        outputPillInfo: OutputPillInfo,
        prev: String,
        curr: String,
        next: String,
        hasActiveLyric: Boolean,
        isPlaying: Boolean
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.island_lyrics_expanded)
        val trackKey = "$albumArtHash|$title|$artist"
        rv.setImageViewBitmap(
            R.id.bg_five_color_mesh,
            getOrCreateExpandedBgBitmap(trackKey, theme)
        )

        val cleanTitle = getCleanTitle(title).ifBlank { "Music" }
        val cleanArtist = artist.trim()
        val headerText = if (cleanArtist.isNotEmpty()) "$cleanTitle · $cleanArtist" else cleanTitle
        rv.setTextViewText(R.id.tv_track_header, headerText)
        rv.setViewVisibility(R.id.tv_lossless_badge, View.VISIBLE)
        if (!losslessBadgeText.isNullOrBlank()) {
            rv.setTextViewText(R.id.tv_lossless_badge, losslessBadgeText)
            rv.setInt(R.id.tv_lossless_badge, "setBackgroundResource", R.drawable.bg_airy_lossless_pill)
            rv.setTextColor(R.id.tv_lossless_badge, 0xFF10B981.toInt())
        } else {
            rv.setTextViewText(R.id.tv_lossless_badge, outputPillInfo.text)
            val (bgRes, textColor) = when (outputPillInfo.style) {
                OutputPillStyle.EMERALD -> R.drawable.bg_airy_lossless_pill to 0xFF10B981.toInt()
                OutputPillStyle.ACCENT_BLUE -> R.drawable.bg_airy_bt_pill to 0xFFE0F2FE.toInt()
                OutputPillStyle.NEUTRAL -> R.drawable.bg_airy_lossy_pill to 0xFFD9FFFFFF.toInt()
            }
            rv.setInt(R.id.tv_lossless_badge, "setBackgroundResource", bgRes)
            rv.setTextColor(R.id.tv_lossless_badge, textColor)
        }

        rv.setViewVisibility(R.id.iv_disc_cover, View.VISIBLE)
        rv.setImageViewBitmap(R.id.iv_disc_cover, vinyl.baseDisc)
        rv.setViewVisibility(R.id.pb_vinyl_spin, if (isPlaying) View.VISIBLE else View.GONE)

        val progress = if (durationMs > 0L) {
            ((posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) * 1000f).toInt()
        } else {
            0
        }
        rv.setProgressBar(R.id.pb_track_progress, 1000, progress, false)

        val primaryTextColor = theme.activeLyricColor
        val sideLineColor = 0x99FFFFFF.toInt()

        val effectivePrev = prev
        val effectiveCurr = curr

        if (effectivePrev.isNotBlank()) {
            rv.setViewVisibility(R.id.tv_lyric_prev, View.VISIBLE)
            rv.setTextViewTextSize(R.id.tv_lyric_prev, TypedValue.COMPLEX_UNIT_SP, 11.5f)
            rv.setTextColor(R.id.tv_lyric_prev, sideLineColor)
            rv.setTextViewText(R.id.tv_lyric_prev, effectivePrev)
        } else {
            rv.setViewVisibility(R.id.tv_lyric_prev, View.GONE)
        }

        val styledCurrentLine = SpannableStringBuilder(effectiveCurr).apply {
            setSpan(TypefaceSpan("sans-serif-medium"), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        rv.setViewVisibility(R.id.tv_lyric_curr, View.VISIBLE)
        rv.setTextViewTextSize(R.id.tv_lyric_curr, TypedValue.COMPLEX_UNIT_SP, 16.0f)
        rv.setTextViewText(R.id.tv_lyric_curr, styledCurrentLine)
        rv.setTextColor(R.id.tv_lyric_curr, primaryTextColor)

        val effectiveNext = if (hasActiveLyric) {
            next
        } else {
            next.ifBlank { if (isPlaying) "In riproduzione" else "In pausa" }
        }
        if (effectiveNext.isNotBlank()) {
            rv.setViewVisibility(R.id.tv_lyric_next, View.VISIBLE)
            rv.setTextViewTextSize(R.id.tv_lyric_next, TypedValue.COMPLEX_UNIT_SP, 12.0f)
            rv.setTextColor(R.id.tv_lyric_next, sideLineColor)
            rv.setTextViewText(R.id.tv_lyric_next, effectiveNext)
        } else {
            rv.setViewVisibility(R.id.tv_lyric_next, View.GONE)
        }

        val togglePendingIntent = buildPlayPausePendingIntent()
        rv.setImageViewResource(
            R.id.btn_play_pause,
            if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
        rv.setColorStateList(
            R.id.btn_play_pause,
            "setBackgroundTintList",
            android.content.res.ColorStateList.valueOf(theme.accentColor)
        )
        rv.setOnClickPendingIntent(R.id.btn_play_pause, togglePendingIntent)
        rv.setImageViewResource(R.id.btn_prev, R.drawable.ic_skip_previous)
        rv.setOnClickPendingIntent(R.id.btn_prev, buildPreviousTrackPendingIntent())
        rv.setImageViewResource(R.id.btn_next, R.drawable.ic_skip_next)
        rv.setOnClickPendingIntent(R.id.btn_next, buildNextTrackPendingIntent())
        val nextModuleIntent = IslandModuleSwitchReceiver.nextPendingIntent(context, "lyrics")
        rv.setViewVisibility(R.id.btn_switch_island_mode, View.VISIBLE)
        rv.setOnClickPendingIntent(R.id.btn_switch_island_mode, nextModuleIntent)

        rv.setInt(
            R.id.iv_timer_dot,
            "setBackgroundResource",
            if (isPlaying) R.drawable.bg_airy_green_dot else R.drawable.bg_airy_gray_dot
        )
        val currentPosMs = posMs.coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
        val chronoBase = SystemClock.elapsedRealtime() - currentPosMs
        if (isPlaying) {
            rv.setViewVisibility(R.id.timer_chronometer, View.VISIBLE)
            rv.setViewVisibility(R.id.timer_paused_text, View.GONE)
            rv.setChronometer(R.id.timer_chronometer, chronoBase, null, true)
        } else {
            rv.setChronometer(R.id.timer_chronometer, chronoBase, null, false)
            rv.setViewVisibility(R.id.timer_chronometer, View.GONE)
            rv.setTextViewText(R.id.timer_paused_text, formatElapsedDuration(currentPosMs, 0L))
            rv.setViewVisibility(R.id.timer_paused_text, View.VISIBLE)
        }
        rv.setTextViewText(
            R.id.tv_track_timer_dur,
            if (durationMs > 0L) " / ${formatElapsedDuration(durationMs, 0L)}" else ""
        )

        return rv
    }

    private fun buildIslandJson(
        wingState: DualWingState,
        accentHex: String
    ): JSONObject {
        val bigIslandArea = JSONObject().apply {
            put(
                "imageTextInfoLeft",
                JSONObject().apply {
                    put("type", 1)
                    put(
                        "picInfo",
                        JSONObject().apply {
                            put("type", 1)
                            put("pic", wingState.leftIconKey)
                        }
                    )
                    put(
                        "textInfo",
                        JSONObject().apply {
                            put("title", wingState.leftText)
                            put("narrowFont", true)
                            put("showHighlightColor", false)
                        }
                    )
                }
            )
            put(
                "imageTextInfoRight",
                JSONObject().apply {
                    put("type", 2)
                    put(
                        "picInfo",
                        JSONObject().apply {
                            put("type", 1)
                            put("pic", wingState.rightIconKey)
                        }
                    )
                    put(
                        "textInfo",
                        JSONObject().apply {
                            put("title", wingState.rightText)
                            put("narrowFont", true)
                            put("showHighlightColor", false)
                        }
                    )
                }
            )
        }

        val smallIslandArea = JSONObject().apply {
            put(
                "picInfo",
                JSONObject().apply {
                    put("type", 1)
                    put("pic", PIC_ALBUM_THUMBNAIL)
                }
            )
            put(
                "combinePicInfo",
                JSONObject().apply {
                    put(
                        "picInfo",
                        JSONObject().apply {
                            put("type", 1)
                            put("pic", wingState.rightIconKey)
                        }
                    )
                }
            )
        }

        return JSONObject().apply {
            put("islandProperty", 1)
            put("dismissible", false)
            put("highlightColor", accentHex)
            put("bigIslandArea", bigIslandArea)
            put("smallIslandArea", smallIslandArea)
        }
    }

    private fun getOrBuildFocusParamJson(
        wingState: DualWingState,
        fallbackTitle: String,
        accentHex: String,
        keepStableFocusParam: Boolean = false
    ): Pair<String, String> {
        val effectiveAccentHex = if (keepStableFocusParam) "#FFFFFF" else accentHex
        val key = "${wingState.leftText}|${wingState.rightText}|${wingState.leftIconKey}|${wingState.rightIconKey}|$effectiveAccentHex|$keepStableFocusParam"
        val existing = cachedFocusJsonPair
        if (existing != null && cachedFocusJsonKey == key) {
            return existing
        }

        val islandJson = buildIslandJson(wingState, effectiveAccentHex)
        val combinedTicker = if (keepStableFocusParam) {
            "DynamicLyrics"
        } else {
            listOf(wingState.leftText, wingState.rightText)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
                .ifBlank { fallbackTitle }
        }

        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", "bitchord_lyrics")
            put("updatable", true)
            put("reopen", "reopen")
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("aodTitle", combinedTicker)
            put("aodPic", PIC_ALBUM_THUMBNAIL)
            put("ticker", combinedTicker)
            put("tickerPic", wingState.rightIconKey)
            put("param_island", islandJson)
        }

        val focusJson = JSONObject().apply {
            put("param_v2", paramV2)
        }.toString()

        val customFocusJson = JSONObject().apply {
            put("ticker", combinedTicker)
            put("tickerPic", wingState.rightIconKey)
            put("aodTitle", combinedTicker)
            put("aodPic", PIC_ALBUM_THUMBNAIL)
            put("updatable", true)
            put("reopen", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", islandJson)
        }.toString()

        val pair = focusJson to customFocusJson
        cachedFocusJsonKey = key
        cachedFocusJsonPair = pair
        return pair
    }

    private fun resolveRightWingIcon(
        wingState: DualWingState,
        albumArtHash: Int,
        dominantColor: Int
    ): Icon {
        return when {
            wingState.rightIconKey == PIC_PAUSE -> wingPauseIcon
            wingState.progressStep in 0..PROGRESS_STEP_MAX -> {
                getOrCreateProgressRingIcon(
                    albumArtHash = albumArtHash,
                    step = wingState.progressStep,
                    dominantColor = dominantColor
                )
            }
            else -> wingWaveIcon
        }
    }

    private fun buildNotificationInternal(
        cleanTitleFallback: String,
        wingState: DualWingState,
        albumArtHash: Int,
        theme: ExpandedTwoToneTheme,
        title: String,
        artist: String,
        posMs: Long,
        durationMs: Long,
        losslessBadgeText: String?,
        outputPillInfo: OutputPillInfo = OutputPillInfo("SPEAKER", OutputPillStyle.NEUTRAL),
        prevText: String,
        currText: String,
        nextText: String,
        cover: Bitmap?,
        hasSyncedLyrics: Boolean,
        hasActiveLyric: Boolean = false,
        isPlaying: Boolean,
        suppressWingBanner: Boolean = false
    ): Notification = synchronized(renderLock) {
        val accentColor = theme.activeLyricColor
        val accentHex = String.format("#%06X", 0xFFFFFF and accentColor)
        val expandedBody = formatStyledExpandedLyrics(prevText, currText, nextText, accentColor, hasSyncedLyrics)
        val vinyl = getOrCreateVinylAssets(cover, theme.dominantRingColor)
        val albumThumbnailIcon = getOrCreateAlbumThumbnailIcon(cover, albumArtHash, vinyl.icon)
        val smallIcon = if (isPlaying) smallWaveIcon else smallPauseIcon
        val rightIcon = resolveRightWingIcon(wingState, albumArtHash, theme.dominantRingColor)

        val expandedRv = runCatching {
            buildExpandedRemoteViews(
                vinyl = vinyl,
                albumArtHash = albumArtHash,
                theme = theme,
                title = title,
                artist = artist,
                posMs = posMs,
                durationMs = durationMs,
                losslessBadgeText = losslessBadgeText,
                outputPillInfo = outputPillInfo,
                prev = prevText,
                curr = currText,
                next = nextText,
                hasActiveLyric = hasActiveLyric,
                isPlaying = isPlaying
            )
        }.getOrElse { err ->
            Log.e("HyperIslandNotifier", "RemoteViews inflate failed, using standard notification: ${err.message}", err)
            null
        }
        val (focusJson, customFocusJson) = getOrBuildFocusParamJson(
            wingState = wingState,
            fallbackTitle = cleanTitleFallback,
            accentHex = accentHex,
            keepStableFocusParam = suppressWingBanner
        )

        val focusPics = Bundle().apply {
            putParcelable(PIC_DISC, vinyl.icon)
            putParcelable(PIC_ALBUM_THUMBNAIL, albumThumbnailIcon)
            putParcelable(PIC_SMALL, smallIcon)
            putParcelable(wingState.rightIconKey, rightIcon)
        }

        val subLabel = if (suppressWingBanner) {
            ""
        } else {
            listOf(wingState.leftText, wingState.rightText)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
        }

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setLargeIcon(vinyl.baseDisc)
            .setContentTitle(cleanTitleFallback.ifBlank { "DynamicLyrics" })
            .setContentText(expandedBody)
            .setColor(accentColor)
            .setColorized(false)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(lyricsPendingIntent)

        if (expandedRv != null) {
            val extras = Bundle().apply {
                putString("miui.focus.param", focusJson)
                putString("miui.focus.param.custom", customFocusJson)
                putBundle("miui.focus.pics", focusPics)
                putParcelable("miui.focus.rv", expandedRv)
                putParcelable("miui.focus.rv.island.expand", expandedRv)
            }
            builder.addExtras(extras)
        }

        if (subLabel.isNotBlank()) {
            builder.setSubText(subLabel)
        }

        return builder.build()
    }

    private fun neutralExpandedTheme(): ExpandedTwoToneTheme {
        return ExpandedTwoToneTheme(
            bgStartColor = 0xFF10141C.toInt(),
            bgEndColor = 0xFF0A0D14.toInt(),
            activeLyricColor = Color.WHITE,
            dominantRingColor = Color.WHITE,
            accentColor = Color.WHITE
        )
    }

    private fun resolveExpandedTheme(
        trackKey: String,
        cover: Bitmap?,
        palette: CoverPalette
    ): ExpandedTwoToneTheme {
        cachedSixColorThemePair?.let { (cachedKey, six) ->
            if (cachedKey == trackKey) {
                return ExpandedTwoToneTheme(
                    bgStartColor = six.bgColors[0],
                    bgEndColor = six.bgColors[4],
                    activeLyricColor = six.lyricColor,
                    dominantRingColor = six.accentColor,
                    accentColor = six.accentColor,
                    sixColorTheme = six
                )
            }
        }
        val extracted = AlbumColorEngine.extract(cover)
        if (extracted != null) {
            cachedSixColorThemePair = trackKey to extracted
            return ExpandedTwoToneTheme(
                bgStartColor = extracted.bgColors[0],
                bgEndColor = extracted.bgColors[4],
                activeLyricColor = extracted.lyricColor,
                dominantRingColor = extracted.accentColor,
                accentColor = extracted.accentColor,
                sixColorTheme = extracted
            )
        }
        val primaryColor = palette.primary.toArgb()
        val secondaryColor = palette.secondary.toArgb()
        val accentColor = palette.accent.toArgb()
        val activeLyricColor = AlbumPaletteExtractor.enforceDualContrastRatio(
            fgColor = accentColor,
            bgColor1 = primaryColor,
            bgColor2 = secondaryColor,
            minRatio = 7.2
        )
        val fallbackSix = SixColorAlbumTheme(
            bgColors = intArrayOf(primaryColor, secondaryColor, primaryColor, secondaryColor, primaryColor),
            lyricColor = activeLyricColor,
            accentColor = accentColor
        )
        cachedSixColorThemePair = trackKey to fallbackSix
        return ExpandedTwoToneTheme(
            bgStartColor = primaryColor,
            bgEndColor = secondaryColor,
            activeLyricColor = activeLyricColor,
            dominantRingColor = accentColor,
            accentColor = accentColor,
            sixColorTheme = fallbackSix
        )
    }

    private fun derivePrimaryTextColor(primaryColor: Int, isAchromatic: Boolean): Int {
        if (isAchromatic) return Color.WHITE
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(primaryColor, hsl)
        hsl[1] = if (hsl[1] < 0.08f) 0f else 0.35f
        hsl[2] = 0.94f
        return ColorUtils.HSLToColor(hsl)
    }

    private fun deriveSecondaryTextColor(theme: ExpandedTwoToneTheme): Int {
        if (theme.isAchromatic) {
            return ColorUtils.setAlphaComponent(Color.WHITE, (255 * 0.75f).roundToInt())
        }
        val hsl = FloatArray(3)
        if (theme.hasDistinctSecondColor) {
            ColorUtils.colorToHSL(theme.bgEndColor, hsl)
            hsl[1] = if (hsl[1] < 0.08f) 0f else 0.70f
            hsl[2] = 0.80f
        } else {
            // Fallback monocolore fedele: stessa Hue del Colore 1
            ColorUtils.colorToHSL(theme.bgStartColor, hsl)
            hsl[1] = 0.45f
            hsl[2] = 0.86f
        }
        return ColorUtils.setAlphaComponent(ColorUtils.HSLToColor(hsl), 0xE6)
    }

    private fun getOrCreateExpandedBgBitmap(
        trackKey: String,
        theme: ExpandedTwoToneTheme
    ): Bitmap {
        cachedMeshBitmapPair?.let { (cachedKey, bmp) ->
            if (cachedKey == trackKey && !bmp.isRecycled) return bmp
        }
        val colors = theme.sixColorTheme?.bgColors
            ?: intArrayOf(theme.bgStartColor, theme.bgStartColor, theme.bgEndColor, theme.bgStartColor, theme.bgEndColor)
        val bmp = AlbumColorEngine.renderFiveColorGlassBitmap(colors)
        cachedMeshBitmapPair = trackKey to bmp
        return bmp
    }

    fun buildNotification(
        title: String,
        artist: String,
        prevLyric: String,
        currentLine: LyricLine?,
        nextLyric1: String,
        cover: Bitmap?,
        albumArtHash: Int,
        palette: CoverPalette,
        isPlaying: Boolean,
        posMs: Long,
        durationMs: Long,
        audioCodecBadge: String,
        audioSpecBadge: String,
        hasSyncedLyrics: Boolean,
        forcePhase3Flash: Boolean = false
    ): Notification = synchronized(renderLock) {
        val safeCover = cover?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val wingState = computeDualWingState(
            title = title,
            artist = artist,
            isPlaying = isPlaying,
            posMs = posMs,
            durationMs = durationMs,
            audioCodecBadge = visibleAudioBadge(audioCodecBadge),
            audioSpecBadge = visibleAudioBadge(audioSpecBadge),
            forcePhase3Flash = forcePhase3Flash
        )
        val trackKey = "$albumArtHash|$title|$artist"
        val theme = resolveExpandedTheme(trackKey, safeCover, palette)
        val hasActiveLyric = AppPreferences.showLyricsOnPill.value && !currentLine?.fullText.isNullOrBlank()
        val (prevText, currText, nextText) = resolveDisplayLines(
            prevLyric = prevLyric,
            currentLine = currentLine,
            nextLyric1 = nextLyric1,
            title = title,
            artist = artist,
            posMs = posMs,
            durationMs = durationMs,
            audioCodecBadge = visibleAudioBadge(audioCodecBadge),
            audioSpecBadge = visibleAudioBadge(audioSpecBadge),
            hasSyncedLyrics = hasSyncedLyrics && AppPreferences.showLyricsOnPill.value,
            isPlaying = isPlaying
        )

        val losslessBadgeText = formatLosslessBadge(audioCodecBadge, audioSpecBadge)

        return@synchronized buildNotificationInternal(
            cleanTitleFallback = getCleanTitle(title),
            wingState = wingState,
            albumArtHash = albumArtHash,
            theme = theme,
            title = title,
            artist = artist,
            posMs = posMs,
            durationMs = durationMs,
            losslessBadgeText = losslessBadgeText,
            prevText = prevText,
            currText = currText,
            nextText = nextText,
            cover = safeCover,
            hasSyncedLyrics = hasSyncedLyrics && AppPreferences.showLyricsOnPill.value,
            hasActiveLyric = hasActiveLyric,
            isPlaying = isPlaying
        )
    }

    fun markForegroundPosted(
        title: String,
        artist: String,
        prevLyric: String,
        currentLine: LyricLine?,
        nextLyric1: String,
        cover: Bitmap?,
        albumArtHash: Int,
        palette: CoverPalette,
        isPlaying: Boolean,
        posMs: Long,
        durationMs: Long,
        audioCodecBadge: String,
        audioSpecBadge: String,
        hasSyncedLyrics: Boolean,
        forcePhase3Flash: Boolean = false
    ) = synchronized(renderLock) {
        val safeCover = cover?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val wingState = computeDualWingState(
            title = title,
            artist = artist,
            isPlaying = isPlaying,
            posMs = posMs,
            durationMs = durationMs,
            audioCodecBadge = visibleAudioBadge(audioCodecBadge),
            audioSpecBadge = visibleAudioBadge(audioSpecBadge),
            forcePhase3Flash = forcePhase3Flash
        )
        val trackKey = "$albumArtHash|$title|$artist"
        val theme = resolveExpandedTheme(trackKey, safeCover, palette)
        val (prevText, currText, nextText) = resolveDisplayLines(
            prevLyric = prevLyric,
            currentLine = currentLine,
            nextLyric1 = nextLyric1,
            title = title,
            artist = artist,
            posMs = posMs,
            durationMs = durationMs,
            audioCodecBadge = visibleAudioBadge(audioCodecBadge),
            audioSpecBadge = visibleAudioBadge(audioSpecBadge),
            hasSyncedLyrics = hasSyncedLyrics && AppPreferences.showLyricsOnPill.value,
            isPlaying = isPlaying
        )
        lastFullStateKey =
            "$title|$artist|$isPlaying|${theme.bgStartColor}|${theme.bgEndColor}|${theme.activeLyricColor}|" +
            "${theme.dominantRingColor}|$albumArtHash|$hasSyncedLyrics|$audioCodecBadge|" +
            "$audioSpecBadge|${AppPreferences.showLyricsOnPill.value}|${AppPreferences.showAudioQualityOnPill.value}|" +
            "$forcePhase3Flash|$prevText|$currText|$nextText"
    }

    fun resetCache() = synchronized(renderLock) {
        lastFullStateKey = ""
        lastPublishedFingerprint = null
        lastPublishedChronoBaseMs = Long.MIN_VALUE
    }

    fun update(
        title: String,
        artist: String,
        prevLyric: String,
        currentLine: LyricLine?,
        nextLyric1: String,
        cover: Bitmap?,
        albumArtHash: Int,
        palette: CoverPalette,
        isPlaying: Boolean,
        posMs: Long,
        durationMs: Long,
        audioCodecBadge: String,
        audioSpecBadge: String,
        hasSyncedLyrics: Boolean,
        forcePhase3Flash: Boolean = false,
        outputPillInfo: OutputPillInfo = OutputPillInfo("SPEAKER", OutputPillStyle.NEUTRAL),
        suppressWingBanner: Boolean = false
    ) {
        val isScreenOn = powerManager?.isInteractive ?: true
        if (!isScreenOn) return

        val safeCover = cover?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val wingState: DualWingState
        val theme: ExpandedTwoToneTheme
        val prevText: String
        val currText: String
        val nextText: String
        val hasActiveLyric = AppPreferences.showLyricsOnPill.value && !currentLine?.fullText.isNullOrBlank()
        synchronized(renderLock) {
            wingState = computeDualWingState(
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                posMs = posMs,
                durationMs = durationMs,
                audioCodecBadge = visibleAudioBadge(audioCodecBadge),
                audioSpecBadge = visibleAudioBadge(audioSpecBadge),
                forcePhase3Flash = forcePhase3Flash
            )
            theme = resolveExpandedTheme("$albumArtHash|$title|$artist", safeCover, palette)
            val linesTriple = resolveDisplayLines(
                prevLyric = prevLyric,
                currentLine = currentLine,
                nextLyric1 = nextLyric1,
                title = title,
                artist = artist,
                posMs = posMs,
                durationMs = durationMs,
                audioCodecBadge = visibleAudioBadge(audioCodecBadge),
                audioSpecBadge = visibleAudioBadge(audioSpecBadge),
                hasSyncedLyrics = hasSyncedLyrics && AppPreferences.showLyricsOnPill.value,
                isPlaying = isPlaying
            )
            prevText = linesTriple.first
            currText = linesTriple.second
            nextText = linesTriple.third

            val ringProgress = if (durationMs > 0L) {
                ((posMs.coerceAtLeast(0L) * 1000L) / durationMs).toInt().coerceIn(0, 1000)
            } else {
                0
            }
            val trackKey = "$albumArtHash|$title|$artist"
            val currentPosMs = posMs.coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
            val anchorBaseMs = SystemClock.elapsedRealtime() - currentPosMs
            val chronoChanged = lastPublishedChronoBaseMs == Long.MIN_VALUE ||
                abs(anchorBaseMs - lastPublishedChronoBaseMs) > 1200L ||
                lastPublishedFingerprint?.trackKey != trackKey ||
                lastPublishedFingerprint?.isPlaying != isPlaying
            val stableChronoBucket = if (chronoChanged) {
                anchorBaseMs / 1000L
            } else {
                lastPublishedFingerprint?.chronometerAnchorBucket ?: (anchorBaseMs / 1000L)
            }
            val fingerprint = RenderFingerprint(
                trackKey = trackKey,
                prevLyric = prevText,
                currentLyric = currText,
                nextLyric = nextText,
                isPlaying = isPlaying,
                outputPillText = outputPillInfo.text,
                chronometerAnchorBucket = stableChronoBucket,
                ringProgressStep = ringProgress / 15
            )
            if (fingerprint == lastPublishedFingerprint) return
            lastPublishedFingerprint = fingerprint
            if (chronoChanged) {
                lastPublishedChronoBaseMs = anchorBaseMs
            }
        }

        try {
            val cleanTitle = getCleanTitle(title).ifBlank { "DynamicLyrics" }
            val coordState = HyperIslandCoordinator.shared.state.value
            val selectedNow = coordState.selectedModuleId
            val hasLiveMatch = coordState.moduleContent.containsKey("football")
            HyperIslandCoordinator.shared.updateBase(
                IslandContent.Music(
                    title = cleanTitle,
                    subtitle = artist,
                    isPlaying = isPlaying,
                    details = listOfNotNull(currText.takeIf { it.isNotBlank() })
                ),
                markAvailable = true
            )
            val losslessBadgeText = formatLosslessBadge(audioCodecBadge, audioSpecBadge)
            HyperIslandNotificationRouter.shared.submitBase(
                moduleId = "lyrics",
                notification = buildNotificationInternal(
                    cleanTitleFallback = cleanTitle,
                    wingState = wingState,
                    albumArtHash = albumArtHash,
                    theme = theme,
                    title = title,
                    artist = artist,
                    posMs = posMs,
                    durationMs = durationMs,
                    losslessBadgeText = losslessBadgeText,
                    outputPillInfo = outputPillInfo,
                    prevText = prevText,
                    currText = currText,
                    nextText = nextText,
                    cover = safeCover,
                    hasSyncedLyrics = hasSyncedLyrics,
                    hasActiveLyric = hasActiveLyric,
                    isPlaying = isPlaying,
                    suppressWingBanner = suppressWingBanner
                ),
                deferUntilSelected = !isPlaying && hasLiveMatch && selectedNow == "football"
            )
        } catch (t: Throwable) {
            Log.e("HyperIslandNotifier", "Notification update failed: ${t.message}", t)
        }
    }

    fun cancel() {
        lastFullStateKey = ""
        lastPublishedFingerprint = null
        lastPublishedChronoBaseMs = Long.MIN_VALUE
        HyperIslandNotificationRouter.shared.removeBase("lyrics")
        HyperIslandCoordinator.shared.clearModuleContent("lyrics")
    }

    private fun getOrCreateProgressRingIcon(
        albumArtHash: Int,
        step: Int,
        dominantColor: Int
    ): Icon {
        val safeStep = step.coerceIn(0, PROGRESS_STEP_MAX)
        val cacheKey = "${albumArtHash}_${dominantColor}_$safeStep"
        progressRingIconCache.get(cacheKey)?.let { return it }

        val fraction = safeStep / PROGRESS_STEP_MAX.toFloat()
        val icon = Icon.createWithBitmap(
            renderProgressRingBitmap(
                size = WING_ICON_SIZE,
                progressFraction = fraction,
                dominantColor = dominantColor
            )
        )
        progressRingIconCache.put(cacheKey, icon)
        return icon
    }

    private fun renderProgressRingBitmap(size: Int, progressFraction: Float, dominantColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val strokeW = 13f
        val pad = 12f
        val oval = RectF(pad, pad, size - pad, size - pad)

        // Colore dominante della copertina potenziato in HSV (S >= 0.78, V >= 0.90) con alpha 255
        val activeHsv = FloatArray(3)
        Color.colorToHSV(dominantColor, activeHsv)
        if (activeHsv[1] > 0.08f) {
            activeHsv[1] = activeHsv[1].coerceAtLeast(0.78f)
        }
        activeHsv[2] = activeHsv[2].coerceAtLeast(0.90f)
        val activeArcColor = Color.HSVToColor(255, activeHsv)

        // Traccia di sfondo dello stesso colore dominante scuro e discreto (alpha = 70)
        val trackHsv = floatArrayOf(
            activeHsv[0],
            activeHsv[1] * 0.75f,
            (activeHsv[2] * 0.42f).coerceIn(0.20f, 0.38f)
        )
        val trackBase = Color.HSVToColor(255, trackHsv)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(70, Color.red(trackBase), Color.green(trackBase), Color.blue(trackBase))
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawOval(oval, trackPaint)

        val sweepDeg = (progressFraction.coerceIn(0f, 1f) * 360f).coerceAtLeast(38f)

        // Arco principale visibile e luminoso ad alto contrasto sul nero della pillola
        val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activeArcColor
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawArc(oval, -90f, sweepDeg, false, arcPaint)

        return bmp
    }

    private fun getOrCreateAlbumThumbnailIcon(
        cover: Bitmap?,
        albumArtHash: Int,
        fallbackIcon: Icon
    ): Icon {
        if (cover == null || cover.isRecycled || cover.width <= 0 || cover.height <= 0) {
            return fallbackIcon
        }
        if (cachedThumbnailCoverRef === cover && cachedThumbnailAlbumHash == albumArtHash) {
            cachedThumbnailIcon?.let { return it }
        }

        val size = 96
        val scale = max(size.toFloat() / cover.width, size.toFloat() / cover.height)
        val dx = (size - cover.width * scale) / 2f
        val dy = (size - cover.height * scale) / 2f
        val shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            })
        }
        val thumbnail = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }
        val radius = size * 0.18f
        Canvas(thumbnail).drawRoundRect(
            RectF(0f, 0f, size.toFloat(), size.toFloat()),
            radius,
            radius,
            paint
        )
        return Icon.createWithBitmap(thumbnail).also {
            cachedThumbnailCoverRef = cover
            cachedThumbnailAlbumHash = albumArtHash
            cachedThumbnailIcon = it
        }
    }

    private fun getOrCreateVinylAssets(cover: Bitmap?, accentColor: Int): VinylAssets {
        val existing = cachedVinylAssets
        if (existing != null && cachedCoverRef === cover && cachedDiscAccent == accentColor) {
            return existing
        }

        val baseDisc = renderVinylDiscBitmap(cover, accentColor)
        val discIcon = Icon.createWithBitmap(baseDisc)
        val stepDeg = 360f / SPIN_FRAME_COUNT
        val frames = Array(SPIN_FRAME_COUNT) { index ->
            renderRotatedDisc(baseDisc, SPIN_FRAME_SIZE, index * stepDeg)
        }

        val assets = VinylAssets(baseDisc = baseDisc, icon = discIcon, spinFrames = frames)
        cachedCoverRef = cover
        cachedDiscAccent = accentColor
        cachedVinylAssets = assets
        cachedPausedBase = null
        cachedPausedDisc = null
        cachedPausedStep = -1
        return assets
    }

    private fun getPausedDiscBitmap(baseDisc: Bitmap, step: Int): Bitmap {
        val normalizedStep = ((step % SPIN_FRAME_COUNT) + SPIN_FRAME_COUNT) % SPIN_FRAME_COUNT
        val existing = cachedPausedDisc
        if (existing != null && cachedPausedBase === baseDisc && cachedPausedStep == normalizedStep) {
            return existing
        }

        val angle = normalizedStep * (360f / SPIN_FRAME_COUNT)
        val rotated = if (normalizedStep == 0) {
            baseDisc
        } else {
            renderRotatedDisc(baseDisc, SPIN_FRAME_SIZE, angle)
        }
        cachedPausedBase = baseDisc
        cachedPausedStep = normalizedStep
        cachedPausedDisc = rotated
        return rotated
    }

    private fun renderRotatedDisc(baseDisc: Bitmap, targetSize: Int, degrees: Float): Bitmap {
        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = targetSize.toFloat() / baseDisc.width.toFloat()
        val localMatrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(degrees, targetSize / 2f, targetSize / 2f)
        }
        canvas.drawBitmap(baseDisc, localMatrix, bitmapFilterPaint)
        return out
    }

    private fun renderVinylDiscBitmap(cover: Bitmap?, accentColor: Int): Bitmap {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f
        val outerRadius = size / 2f - 2f

        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(22, 22, 28)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, outerRadius, basePaint)

        if (cover != null && !cover.isRecycled && cover.width > 0 && cover.height > 0) {
            val scale = max(size.toFloat() / cover.width, size.toFloat() / cover.height)
            val dx = (size - cover.width * scale) / 2f
            val dy = (size - cover.height * scale) / 2f
            val shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            })
            val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.shader = shader
            }
            canvas.drawCircle(cx, cy, outerRadius - 3f, artPaint)
        } else {
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, cy, outerRadius * 0.48f, labelPaint)
        }

        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawCircle(cx, cy, outerRadius * 0.84f, groovePaint)
        canvas.drawCircle(cx, cy, outerRadius * 0.68f, groovePaint)

        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            style = Paint.Style.STROKE
            strokeWidth = 2.6f
        }
        canvas.drawCircle(cx, cy, outerRadius - 1.5f, rimPaint)

        val centerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 20, 20, 24)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, size * 0.125f, centerRingPaint)

        val holeRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
        }
        canvas.drawCircle(cx, cy, size * 0.125f, holeRimPaint)

        return bmp
    }

    private fun renderNextButtonBitmap(): Bitmap {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            moveTo(size * 0.12f, size * 0.22f)
            lineTo(size * 0.49f, size * 0.50f)
            lineTo(size * 0.12f, size * 0.78f)
            close()
            moveTo(size * 0.43f, size * 0.22f)
            lineTo(size * 0.80f, size * 0.50f)
            lineTo(size * 0.43f, size * 0.78f)
            close()
        }
        canvas.drawPath(path, paint)
        canvas.drawRoundRect(
            RectF(size * 0.82f, size * 0.22f, size * 0.91f, size * 0.78f),
            size * 0.045f,
            size * 0.045f,
            paint
        )
        return bmp
    }

    private fun renderWaveBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val heights = floatArrayOf(0.42f, 0.92f, 0.56f)
        val pad = size * 0.18f
        val usableW = size - pad * 2f
        val usableH = size - pad * 2f
        val gap = usableW * 0.16f
        val barW = (usableW - gap * (heights.size - 1)) / heights.size
        val centerY = size / 2f

        for (i in heights.indices) {
            val h = (usableH * heights[i]).coerceAtLeast(barW)
            val left = pad + i * (barW + gap)
            val top = centerY - h / 2f
            canvas.drawRoundRect(RectF(left, top, left + barW, top + h), barW / 2f, barW / 2f, paint)
        }
        return bmp
    }

    private fun renderPauseGlyphBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val barW = size * 0.18f
        val barH = size * 0.54f
        val gap = size * 0.18f
        val cy = size / 2f
        val leftX = size / 2f - gap / 2f - barW
        val rightX = size / 2f + gap / 2f
        val radius = barW / 2f
        canvas.drawRoundRect(RectF(leftX, cy - barH / 2f, leftX + barW, cy + barH / 2f), radius, radius, paint)
        canvas.drawRoundRect(RectF(rightX, cy - barH / 2f, rightX + barW, cy + barH / 2f), radius, radius, paint)
        return bmp
    }
}
