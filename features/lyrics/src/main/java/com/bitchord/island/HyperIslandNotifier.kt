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
import kotlin.math.roundToLong

enum class OutputPillStyle { EMERALD, ACCENT_BLUE, NEUTRAL }
data class OutputPillInfo(val text: String, val style: OutputPillStyle)

class HyperIslandNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "bitchord_lyrics_live_pill"
        const val NOTIFICATION_ID = HyperIslandCoordinator.NOTIFICATION_ID

        private const val MAX_PAGE_CHARS = 10
        private const val PAUSE_SINGLE_WORD_MAX_CHARS = 13
        private const val PAUSE_WING_MAX_CHARS = 9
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

        private const val PROGRESS_STEP_MAX = 60
        private val TIMER_FLIP_IDS = intArrayOf(
            R.id.tv_timer_f0, R.id.tv_timer_f1, R.id.tv_timer_f2, R.id.tv_timer_f3,
            R.id.tv_timer_f4, R.id.tv_timer_f5, R.id.tv_timer_f6, R.id.tv_timer_f7,
            R.id.tv_timer_f8, R.id.tv_timer_f9, R.id.tv_timer_f10, R.id.tv_timer_f11,
            R.id.tv_timer_f12, R.id.tv_timer_f13, R.id.tv_timer_f14, R.id.tv_timer_f15,
            R.id.tv_timer_f16, R.id.tv_timer_f17, R.id.tv_timer_f18, R.id.tv_timer_f19,
            R.id.tv_timer_f20, R.id.tv_timer_f21, R.id.tv_timer_f22, R.id.tv_timer_f23,
            R.id.tv_timer_f24, R.id.tv_timer_f25, R.id.tv_timer_f26, R.id.tv_timer_f27,
            R.id.tv_timer_f28, R.id.tv_timer_f29, R.id.tv_timer_f30, R.id.tv_timer_f31
        )

        const val PIC_DISC = "miui.focus.pic_disc"
        const val PIC_ALBUM_THUMBNAIL = "miui.focus.pic_album_thumbnail"
        const val PIC_WAVE = "miui.focus.pic_wave"
        const val PIC_PAUSE = "miui.focus.pic_pause"
        const val PIC_SMALL = "miui.focus.pic_icon"
        // Pre-scheduling window wide enough to cover most lines in ~1 notify().
        internal const val PRE_SCHEDULE_WINDOW_MS = 4_500L
        // Anticipo refill finestra slice (overlap 450 ms prima della fine dell'ultima slice schedulata: zero micro-stalli).
        internal const val SLICE_REFILL_LEAD_MS = 450L
        // Cooldown minimo tra refill consecutivi della stessa strofa per evitare throttling HyperOS 3/4.
        internal const val MIN_NOTIFY_INTERVAL_MS = 1_800L
        // Cooldown ridotto di sicurezza per refill reali che sbloccano slice in dim (evita blocchi 2-3s).
        internal const val SLICE_REFILL_COOLDOWN_MS = 600L
        // Modalità Compatibilità HyperOS 3: cadenza controllata frame-stepped per parole/vinile
        // quando SystemUI congela ViewFlipper.inAnimation, con tetto anti-throttling su finestra 60s.
        internal const val HYPEROS3_COMPAT_STEP_INTERVAL_MS = 1_100L
        internal const val HYPEROS3_COMPAT_IDLE_DISC_STEP_MS = MIN_NOTIFY_INTERVAL_MS
        internal const val HYPEROS3_COMPAT_MAX_NOTIFIES_PER_MIN = 48
        internal const val CLEAN_REINFLATE_INTERVAL_MS = 20L * 60_000L

        internal fun resolveEffectiveNotifyCooldownMs(
            hyperOs3CompatActive: Boolean,
            notifyCountLastMin: Int
        ): Long = when {
            !hyperOs3CompatActive -> MIN_NOTIFY_INTERVAL_MS
            notifyCountLastMin >= HYPEROS3_COMPAT_MAX_NOTIFIES_PER_MIN -> MIN_NOTIFY_INTERVAL_MS
            else -> HYPEROS3_COMPAT_STEP_INTERVAL_MS
        }

        internal fun resolveCooldownForPublish(
            effectiveCooldownMs: Long,
            isSliceRefill: Boolean,
            bypassCooldown: Boolean
        ): Long = when {
            bypassCooldown -> 0L
            isSliceRefill -> minOf(effectiveCooldownMs, SLICE_REFILL_COOLDOWN_MS)
            else -> effectiveCooldownMs
        }

        internal fun computeEarlyRefillWakeupFromStage(
            effectiveLyricPosMs: Long,
            firstDimSliceStartMs: Long,
            lastScheduledSliceEndMs: Long
        ): Long {
            if (firstDimSliceStartMs == Long.MAX_VALUE) return Long.MAX_VALUE
            val refillAnchorMs = if (lastScheduledSliceEndMs > effectiveLyricPosMs) {
                minOf(firstDimSliceStartMs, lastScheduledSliceEndMs)
            } else {
                firstDimSliceStartMs
            }
            val leadTargetMs = minOf(
                refillAnchorMs - SLICE_REFILL_LEAD_MS,
                firstDimSliceStartMs - 150L
            )
            return leadTargetMs.coerceAtLeast(effectiveLyricPosMs + SLICE_REFILL_COOLDOWN_MS)
        }
        internal const val DISC_SETTLE_DURATION_MS = 650L
        // 32 child x 250 ms = 8_000 ms in vf_timer_live: refill entro 7_500 ms evita il wrap-around a child 0.
        internal const val TIMER_WINDOW_MS = 7_500L
        private const val SLICE_CROP_POOL_CAPACITY = 24
        private const val ROTATED_DISC_POOL_SIZE = 3

        private val REGEX_LOSSLESS_CODEC = Regex("""\b(FLAC|ALAC|WAV|AIFF|PCM|DSD)\b""")
        private val REGEX_LOSSY_CODEC = Regex("""\b(AAC|MP3|OPUS|OGG|VORBIS|M4A)\b""")
        private val REGEX_LOSSLESS_BIT_DEPTH = Regex("""\b(16|18|20|24|32)\s*-?\s*BIT\b""")
        private val REGEX_LOSSLESS_KBPS = Regex("""\b(\d{2,4})\s*KBPS\b""")
        private val REGEX_LOSSLESS_KHZ = Regex("""\b(44\.1|48|88\.2|96|176\.4|192)\s*KHZ\b""")
        private val REGEX_LOSSLESS_HZ = Regex("""\b(44100|48000|88200|96000|176400|192000)\b""")

        internal fun shouldTriggerPeriodicReinflate(
            lastCleanInflateMs: Long,
            nowElapsedMs: Long
        ): Boolean = lastCleanInflateMs > 0L && (nowElapsedMs - lastCleanInflateMs) >= CLEAN_REINFLATE_INTERVAL_MS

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
        val icon: Icon
    )

    internal data class RenderFingerprint(
        val trackKey: String,
        val prevLyric: String,
        val currentLyric: String,
        val nextLyric: String,
        val isPlaying: Boolean,
        val outputPillText: String,
        val chronometerAnchorBucket: Long,
        val ringProgressStep: Int,
        val blurIntensity: Int = 100,
        val sliceStageEpoch: Int = 0,
        val visibleTimerText: String = "",
        val deferDiscSpin: Boolean = false,
        val canSpinDisc: Boolean = false,
        val adaptiveVocalKey: String = "",
        val themeColorKey: Int = 0,
        val hyperOs3CompatActive: Boolean = false,
        val compatStepBucket: Long = 0L,
        val currentLineStartMs: Long = Long.MIN_VALUE
    )

    @Volatile
    var nextSliceWakeupPosMs: Long = Long.MAX_VALUE

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val renderLock = Any()

    private val smallWaveIcon: Icon
    private val smallPauseIcon: Icon
    private val wingWaveIcon: Icon
    private val wingPauseIcon: Icon
    private val nextButtonBitmap: Bitmap
    private val lyricsPendingIntent: PendingIntent
    private val playPausePendingIntent: PendingIntent
    private val previousTrackPendingIntent: PendingIntent
    private val nextTrackPendingIntent: PendingIntent

    private val bitmapFilterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val discRotateCanvas = Canvas()
    private var cachedVoicePaletteKey: Int = 0
    private var cachedVoicePalette: VoiceColorPalette? = null
    private var cachedAccentTintColor: Int = Int.MIN_VALUE
    private var cachedAccentTintList: android.content.res.ColorStateList? = null

    private var cachedCoverRef: Bitmap? = null
    private var cachedDiscAccent: Int = 0
    private var cachedVinylAssets: VinylAssets? = null
    private var cachedThumbnailCoverRef: Bitmap? = null
    private var cachedThumbnailAlbumHash: Int = 0
    private var cachedThumbnailIcon: Icon? = null

    private var cachedSixColorThemePair: Pair<String, SixColorAlbumTheme>? = null
    private var cachedMeshBitmapPair: Pair<String, Bitmap>? = null

    private data class SweepRenderSnapshot(
        val cleanTitleFallback: String,
        val wingState: DualWingState,
        val albumArtHash: Int,
        val theme: ExpandedTwoToneTheme,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val losslessBadgeText: String?,
        val outputPillInfo: OutputPillInfo,
        val prevText: String,
        val currText: String,
        val nextText: String,
        val currentLine: LyricLine?,
        val cover: Bitmap?,
        val hasSyncedLyrics: Boolean,
        val hasActiveLyric: Boolean,
        val isPlaying: Boolean,
        val suppressWingBanner: Boolean,
        val anchorBaseMs: Long,
        val prevBmp: Bitmap,
        val nextBmp: Bitmap
    )

    private var lastLyricSignature: String = ""
    private var activeFlipperSlot: Int = 0
    private var compatDiscFlipperChild: Int = 1
    private var lastFlipElapsedMs: Long = 0L
    private var lastSweepCursorX: Float = -1f
    private var lastSweepProgress: Float = -1f
    @Volatile
    private var lastSubmitElapsedMs: Long = 0L
    private val sliceCropPoolLock = Any()
    private val sliceCropPool = ArrayList<Bitmap>(SLICE_CROP_POOL_CAPACITY)
    private val lastPassSliceCropBitmaps = ArrayList<Bitmap>(6)
    private val sliceCropCanvas = Canvas()
    private val sliceCropSrcRect = android.graphics.Rect()
    private val sliceCropDstRect = android.graphics.Rect()

    fun effectiveNotifyCooldownMs(): Long {
        val compatActive = AppPreferences.isHyperOs3CompatActive(context)
        return resolveEffectiveNotifyCooldownMs(
            hyperOs3CompatActive = compatActive,
            notifyCountLastMin = Pill7901Diagnostics.state.value.notifyCountLastMin
        )
    }

    fun remainingNotifyCooldownMs(
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        isSliceRefill: Boolean = false
    ): Long {
        val last = lastSubmitElapsedMs
        if (last <= 0L) return 0L
        val elapsed = nowElapsedMs - last
        val baseInterval = effectiveNotifyCooldownMs()
        val minInterval = if (isSliceRefill) minOf(baseInterval, SLICE_REFILL_COOLDOWN_MS) else baseInterval
        return if (elapsed in 0L until minInterval) {
            minInterval - elapsed
        } else {
            0L
        }
    }

    private fun obtainCroppedSliceBitmap(
        src: Bitmap,
        srcX: Int,
        width: Int,
        height: Int,
        usedInCurrentPass: MutableList<Bitmap>
    ): Bitmap {
        synchronized(sliceCropPoolLock) {
            var reusedIdx = -1
            for (i in sliceCropPool.indices) {
                val candidate = sliceCropPool[i]
                if (
                    !candidate.isRecycled &&
                    candidate.width == width &&
                    candidate.height == height &&
                    usedInCurrentPass.none { it === candidate } &&
                    lastPassSliceCropBitmaps.none { it === candidate }
                ) {
                    reusedIdx = i
                    break
                }
            }
            val target = if (reusedIdx >= 0) {
                sliceCropPool.removeAt(reusedIdx).apply {
                    density = src.density
                    eraseColor(Color.TRANSPARENT)
                }
            } else {
                if (sliceCropPool.size >= SLICE_CROP_POOL_CAPACITY) {
                    val evictIdx = sliceCropPool.indexOfFirst { cand ->
                        usedInCurrentPass.none { it === cand } &&
                            lastPassSliceCropBitmaps.none { it === cand }
                    }.takeIf { it >= 0 } ?: 0
                    sliceCropPool.removeAt(evictIdx)
                }
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                    density = src.density
                }
            }
            sliceCropSrcRect.set(srcX, 0, srcX + width, height)
            sliceCropDstRect.set(0, 0, width, height)
            sliceCropCanvas.setBitmap(target)
            sliceCropCanvas.drawBitmap(src, sliceCropSrcRect, sliceCropDstRect, null)
            sliceCropCanvas.setBitmap(null)
            sliceCropPool.add(target)
            usedInCurrentPass.add(target)
            return target
        }
    }
    private var cachedLineSliceKey: String = ""
    private var cachedLineMultiResult: LyricIslandBitmapRenderer.MultiSliceActiveResult? = null
    private var lastStageLineSig: String = ""
    private var lastStageIdxForLine: Int = -1
    private var lastStageStartElapsedMs: Long = 0L
    private var lastStageTargetDurMs: Long = 0L
    private var lastDiscPlaying: Boolean = false
    private var lastDiscTrackKey: String = ""
    private var lastTrackKeyForDisc: String = ""
    @Volatile
    private var trackDiscSettleUntilMs: Long = 0L
    private var lastDiscAngleDeg: Float = 0f
    private var lastDiscAngleUpdateMs: Long = 0L
    private var wasDiscSpinning: Boolean = false

    private fun onTrackDiscCheckLocked(trackKey: String, nowMs: Long) {
        if (trackKey != lastTrackKeyForDisc) {
            lastTrackKeyForDisc = trackKey
            trackDiscSettleUntilMs = nowMs + DISC_SETTLE_DURATION_MS
            lastDiscAngleDeg = 0f
            lastDiscAngleUpdateMs = 0L
            wasDiscSpinning = false
        }
    }
    @Volatile
    var lastCleanInflateElapsedMs: Long = 0L
        private set
    @Volatile
    private var pendingCleanReinflateReason: String? = null
    private val rotatedDiscPool = arrayOfNulls<Bitmap>(ROTATED_DISC_POOL_SIZE)
    private var rotatedDiscPoolCursor: Int = 0

    fun isDiscSettlePending(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        return trackDiscSettleUntilMs > nowElapsedMs
    }

    fun remainingDiscSettleDelayMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val until = trackDiscSettleUntilMs
        return if (until > nowElapsedMs) {
            (until - nowElapsedMs + 20L).coerceAtLeast(40L)
        } else {
            Long.MAX_VALUE
        }
    }

    fun shouldSchedulePeriodicReinflate(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        return shouldTriggerPeriodicReinflate(lastCleanInflateElapsedMs, nowElapsedMs)
    }

    fun requestCleanReinflate(reason: String) {
        synchronized(renderLock) {
            pendingCleanReinflateReason = reason
        }
    }

    /**
     * Azzera lo stato di avanzamento slice della riga corrente su seek esplicito / seek indietro
     * confermato, così il word-sweep riparte dal timestamp cercato senza restare bloccato sullo stage precedente.
     */
    fun resetLineStageForSeek() {
        synchronized(renderLock) {
            lastStageLineSig = ""
            lastStageIdxForLine = -1
            lastStageStartElapsedMs = 0L
            lastStageTargetDurMs = 0L
            lastSweepCursorX = -1f
            lastSweepProgress = -1f
            nextSliceWakeupPosMs = Long.MAX_VALUE
        }
    }

    private fun prepareForCleanReinflateLocked() {
        lastLyricSignature = ""
        activeFlipperSlot = 0
        lastPublishedFingerprint = null
        lastFullStateKey = ""
        lastSubmitElapsedMs = 0L
        lastPublishedChronoBaseMs = Long.MIN_VALUE
        lastPublishedTimerPosMs = 0L
        lastPublishedTimerElapsedMs = 0L
        lastSweepCursorX = -1f
        lastSweepProgress = -1f
        lastStageLineSig = ""
        lastStageIdxForLine = -1
        compatDiscFlipperChild = 1
        lastStageStartElapsedMs = 0L
        lastStageTargetDurMs = 0L
        cachedLineSliceKey = ""
        cachedLineMultiResult = null
        nextSliceWakeupPosMs = Long.MAX_VALUE
        prevSlotPrevBmp = null
        prevSlotNextBmp = null
        prevSlotActiveStaticBmp = null
    }
    private var prevSlotPrevBmp: Bitmap? = null
    private var prevSlotNextBmp: Bitmap? = null
    private var prevSlotActiveStaticBmp: Bitmap? = null
    private var lastRenderSnapshot: SweepRenderSnapshot? = null
    private val sweepHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var isSweepLoopScheduled: Boolean = false
    private val sweepRunnable: Runnable = object : Runnable {
        override fun run() {
            isSweepLoopScheduled = false
            onSweepTick()
        }
    }

    // Cache anelli di progresso HD indicizzati per albumArtHash + step 0..10
    private val progressRingIconCache = LruCache<String, Icon>(68)
    @Volatile
    private var lastLoggedFocusJson: String? = null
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
    private var cachedFocusAodTitle: String = ""
    private var cachedFocusJsonPair: Pair<String, String>? = null
    private var cachedFocusSubLabel: String = ""
    private var cachedFocusRightIconKey: String = PIC_WAVE
    private var cachedFocusRightIcon: Icon? = null

    // Deduplicazione notifiche
    private var lastFullStateKey: String = ""
    private var lastPublishedFingerprint: RenderFingerprint? = null
    private var lastPublishedChronoBaseMs: Long = Long.MIN_VALUE
    private var lastPublishedTimerPosMs: Long = 0L
    private var lastPublishedTimerElapsedMs: Long = 0L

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
        playPausePendingIntent = buildPlayPausePendingIntent()
        previousTrackPendingIntent = buildPreviousTrackPendingIntent()
        nextTrackPendingIntent = buildNextTrackPendingIntent()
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

        return DualWingState(
            leftText = "",
            leftIconKey = PIC_DISC,
            rightText = "",
            rightIconKey = PIC_WAVE,
            progressStep = -1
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
            val sepIdx = clean.indexOfFirst { it == '-' || it == '–' || it == '—' || it == '/' || it == '•' || it == ':' }
            if (sepIdx in 3 until (clean.length - 3)) {
                val left = clean.substring(0, sepIdx).trim().take(PAUSE_WING_MAX_CHARS)
                val right = clean.substring(sepIdx + 1).trim().take(PAUSE_WING_MAX_CHARS)
                if (left.length >= 3 && right.length >= 3) return left to right
            }
            return clean.take(PAUSE_SINGLE_WORD_MAX_CHARS - 1).trimEnd() + "…" to ""
        }

        // Multi-word titles: maximize symmetry between left and right wings within per-wing budget.
        val maxWing = PAUSE_WING_MAX_CHARS
        fun findBestSymmetricSplit(text: String, limit: Int): Pair<String, String>? {
            var bestIdx = -1
            var bestDiff = Int.MAX_VALUE
            var bestMaxWing = Int.MAX_VALUE
            for (i in 1 until text.lastIndex) {
                val ch = text[i]
                if (ch == ' ' || ch == '-' || ch == '–' || ch == '—' || ch == '/' || ch == '&' || ch == ':') {
                    val leftCandidate = text.substring(0, i).trimEnd(' ', ',', ';', ':', '-', '–', '—')
                    val rightCandidate = text.substring(i + 1).trimStart(' ', ',', ';', ':', '-', '–', '—')
                    if (leftCandidate.isEmpty() || rightCandidate.isEmpty()) continue
                    val isPunctSeparator = ch == '-' || ch == '–' || ch == '—' || ch == '/' || ch == ':'
                    if (isPunctSeparator && (leftCandidate.length < 3 || rightCandidate.length < 3)) continue
                    if (leftCandidate.length <= limit && rightCandidate.length <= limit) {
                        val diff = abs(leftCandidate.length - rightCandidate.length)
                        val candidateMax = max(leftCandidate.length, rightCandidate.length)
                        if (diff < bestDiff || (diff == bestDiff && candidateMax < bestMaxWing)) {
                            bestDiff = diff
                            bestMaxWing = candidateMax
                            bestIdx = i
                        }
                    }
                }
            }
            if (bestIdx <= 0) return null
            val left = text.substring(0, bestIdx).trimEnd(' ', ',', ';', ':', '-', '–', '—')
            val right = text.substring(bestIdx + 1).trimStart(' ', ',', ';', ':', '-', '–', '—')
            return left to right
        }

        findBestSymmetricSplit(clean, maxWing)?.let { return it }

        if (clean.length <= PAUSE_SINGLE_WORD_MAX_CHARS) {
            return clean to ""
        }

        // Title longer than 2 * maxWing: fit the longest word prefix inside (maxWing * 2 - 1), add '…', split symmetrically.
        val maxTotal = maxWing * 2 - 1
        val words = clean.split(' ').filter { it.isNotEmpty() }
        val prefixSb = StringBuilder()
        for (word in words) {
            val w = word.trimEnd(',', ';', ':').ifEmpty { word }
            if (prefixSb.isEmpty()) {
                if (w.length <= maxTotal) {
                    prefixSb.append(w)
                } else {
                    prefixSb.append(w.take(maxTotal))
                    break
                }
            } else if (prefixSb.length + 1 + w.length <= maxTotal) {
                prefixSb.append(' ').append(w)
            } else {
                break
            }
        }
        val fittedBase = if (prefixSb.length >= maxWing + 1) {
            prefixSb.toString().trimEnd()
        } else {
            clean.take(maxTotal).trimEnd()
        }
        val fitted = "$fittedBase…"
        findBestSymmetricSplit(fitted, maxWing)?.let { return it }

        val leftFallback = clean.take(maxWing).trimEnd()
        val rightFallback = clean.drop(leftFallback.length).trimStart().take(maxWing - 1).trimEnd() + "…"
        return leftFallback to rightFallback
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
        if (showLyrics && hasSyncedLyrics && prev.isNotBlank()) {
            return Triple(prev, "•  •  •", next)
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
        if (audioCodecBadge.isBlank() && audioSpecBadge.isBlank()) return null
        val combined = "$audioCodecBadge $audioSpecBadge".uppercase()
        val detectedLossless = REGEX_LOSSLESS_CODEC.find(combined)?.groupValues?.getOrNull(1)
        val isLosslessFlag = detectedLossless != null ||
            combined.contains("LOSSLESS") ||
            combined.contains("HI-RES") ||
            combined.contains("HIRES")
        val detectedLossy = if (!isLosslessFlag) {
            REGEX_LOSSY_CODEC.find(combined)?.groupValues?.getOrNull(1)
        } else {
            null
        }
        if (!isLosslessFlag) {
            return null
        }

        val bitDepth = REGEX_LOSSLESS_BIT_DEPTH.find(combined)?.groupValues?.getOrNull(1)?.let { "$it-BIT" }
        val kbps = REGEX_LOSSLESS_KBPS.find(combined)?.groupValues?.getOrNull(1)?.let { "$it kbps" }
        val sampleRate = REGEX_LOSSLESS_KHZ.find(combined)?.groupValues?.getOrNull(1)?.let { "$it kHz" }
            ?: REGEX_LOSSLESS_HZ.find(combined)?.groupValues?.getOrNull(1)?.let { hz ->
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
        currentLine: LyricLine?,
        hasActiveLyric: Boolean,
        isPlaying: Boolean,
        cachedPrevBmp: Bitmap? = null,
        cachedNextBmp: Bitmap? = null,
        precomputedSweep: LyricIslandBitmapRenderer.ActiveSweepResult? = null,
        forceNoFlip: Boolean = false,
        lyricPosMs: Long = posMs,
        deferDiscSpin: Boolean = false,
        activeVocalFrame: ActiveVocalFrame? = null
    ): Triple<RemoteViews, Bitmap, Bitmap> {
        val rv = RemoteViews(context.packageName, R.layout.island_lyrics_expanded)
        val hyperOs3CompatActive = AppPreferences.isHyperOs3CompatActive(context)
        val compatStepMs = resolveEffectiveNotifyCooldownMs(
            hyperOs3CompatActive = hyperOs3CompatActive,
            notifyCountLastMin = Pill7901Diagnostics.state.value.notifyCountLastMin
        )
        val trackKey = "$albumArtHash|$title|$artist"
        rv.setImageViewBitmap(
            R.id.bg_five_color_mesh,
            getOrCreateExpandedBgBitmap(trackKey, theme)
        )

        val cleanTitle = getCleanTitle(title).ifBlank { "Music" }
        val cleanArtist = artist.trim()
        rv.setTextViewText(R.id.tv_track_header, cleanTitle)
        if (cleanArtist.isNotEmpty()) {
            rv.setViewVisibility(R.id.tv_track_artist, View.VISIBLE)
            rv.setTextViewText(R.id.tv_track_artist, cleanArtist)
        } else {
            rv.setViewVisibility(R.id.tv_track_artist, View.GONE)
        }

        val nowDiscMs = SystemClock.elapsedRealtime()
        onTrackDiscCheckLocked(trackKey, nowDiscMs)
        if (wasDiscSpinning && lastDiscAngleUpdateMs > 0L) {
            val dtMs = (nowDiscMs - lastDiscAngleUpdateMs).coerceAtLeast(0L)
            lastDiscAngleDeg = (lastDiscAngleDeg + (dtMs.toFloat() / 12000f) * 360f) % 360f
        }
        val canSpinDisc = isPlaying && !deferDiscSpin && nowDiscMs >= trackDiscSettleUntilMs
        if (canSpinDisc) {
            lastDiscAngleUpdateMs = nowDiscMs
            wasDiscSpinning = true
        } else {
            lastDiscAngleUpdateMs = 0L
            wasDiscSpinning = false
        }
        val discBmp = rotateDiscBitmap(vinyl.baseDisc, lastDiscAngleDeg)
        rv.setViewVisibility(R.id.iv_disc_cover, View.GONE)
        rv.setViewVisibility(R.id.pb_vinyl_spin, View.GONE)
        rv.setViewVisibility(R.id.vf_disc_rotator, View.VISIBLE)
        rv.setImageViewBitmap(R.id.iv_disc_cover_idle, discBmp)
        rv.setImageViewBitmap(R.id.iv_disc_cover_spin, discBmp)
        val targetDiscChild = if (!canSpinDisc) {
            0
        } else if (hyperOs3CompatActive) {
            compatDiscFlipperChild = if (compatDiscFlipperChild == 1) 0 else 1
            compatDiscFlipperChild
        } else {
            1
        }
        rv.setDisplayedChild(R.id.vf_disc_rotator, targetDiscChild)
        lastDiscPlaying = isPlaying
        lastDiscTrackKey = trackKey

        val progress = if (durationMs > 0L) {
            ((posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) * 1000f).toInt()
        } else {
            0
        }
        rv.setProgressBar(R.id.pb_track_progress, 1000, progress, false)

        val effectivePrev = prev
        val effectiveCurr = curr
        val effectiveNext = if (hasActiveLyric) {
            next
        } else {
            next.ifBlank { if (isPlaying) "In riproduzione" else "In pausa" }
        }

        val anchorLineForSig = activeVocalFrame?.primary ?: activeVocalFrame?.secondaryOrDuet ?: currentLine
        val lyricSignature = "$trackKey|${anchorLineForSig?.startMs ?: -1L}|${anchorLineForSig?.fullText ?: effectiveCurr}"
        val isFirstPublish = lastLyricSignature.isEmpty()
        val lineChanged = !forceNoFlip && !isFirstPublish && (lyricSignature != lastLyricSignature)

        val useAdaptiveMultiVocal = activeVocalFrame != null &&
            hasActiveLyric &&
            (activeVocalFrame.hasOverlap || activeVocalFrame.isOnlySecondaryOrDuet)
        val density = context.resources.displayMetrics.density
        val adaptiveSig = if (useAdaptiveMultiVocal && activeVocalFrame != null) {
            "|p=${activeVocalFrame.primary?.startMs ?: -1L}|s=${activeVocalFrame.secondaryOrDuet?.startMs ?: -1L}|r=${activeVocalFrame.secondaryOrDuet?.vocalRole}"
        } else {
            ""
        }
        val sliceCacheKey = "$trackKey|$lyricSignature$adaptiveSig|${theme.activeLyricColor}|${currentLine?.startMs}|${currentLine?.endMs}|${currentLine?.words?.size ?: 0}|${currentLine?.words?.firstOrNull()?.startMs ?: -1L}|${currentLine?.words?.lastOrNull()?.endMs ?: -1L}"
        val isWordSyncedLine = currentLine != null &&
            currentLine.hasWordTimestamps &&
            currentLine.words.isNotEmpty()
        val voicePaletteKey = theme.activeLyricColor * 31 +
            theme.accentColor * 17 +
            theme.dominantRingColor * 7 +
            theme.bgStartColor
        val voicePalette = cachedVoicePalette?.takeIf { cachedVoicePaletteKey == voicePaletteKey }
            ?: AlbumPaletteExtractor.albumVoicePalette(
                count = 6,
                extractedSeeds = listOf(theme.activeLyricColor, theme.accentColor, theme.dominantRingColor),
                backgroundArgb = theme.bgStartColor
            ).also {
                cachedVoicePaletteKey = voicePaletteKey
                cachedVoicePalette = it
            }
        val multiResult = if (isPlaying && hasActiveLyric && (isWordSyncedLine || useAdaptiveMultiVocal)) {
            if (cachedLineSliceKey == sliceCacheKey && cachedLineMultiResult != null) {
                cachedLineMultiResult
            } else {
                LyricIslandBitmapRenderer.renderMultiSliceVocalFrame(
                    frame = if (useAdaptiveMultiVocal) activeVocalFrame else ActiveVocalFrame(primary = currentLine),
                    fallbackText = effectiveCurr,
                    lyricPosMs = lyricPosMs,
                    activeColor = theme.activeLyricColor,
                    voicePalette = voicePalette
                ).also {
                    cachedLineSliceKey = sliceCacheKey
                    cachedLineMultiResult = it
                }
            }
        } else {
            null
        }
        val useCompactBlurred = (multiResult?.lineCount ?: 1) >= 2 || (activeVocalFrame?.hasOverlap == true)
        val blurPercent = AppPreferences.pillBlurIntensity.value
        val prevBmp = cachedPrevBmp ?: LyricIslandBitmapRenderer.renderBlurredLine(
            text = effectivePrev,
            widthPx = LyricIslandBitmapRenderer.CONTENT_WIDTH_PX,
            density = density,
            isPrev = true,
            cacheKey = trackKey,
            compactMode = useCompactBlurred,
            blurIntensityPercent = blurPercent,
            tintColor = theme.activeLyricColor
        )
        val nextBmp = cachedNextBmp ?: LyricIslandBitmapRenderer.renderBlurredLine(
            text = effectiveNext,
            widthPx = LyricIslandBitmapRenderer.CONTENT_WIDTH_PX,
            density = density,
            isPrev = false,
            cacheKey = trackKey,
            compactMode = useCompactBlurred,
            blurIntensityPercent = blurPercent,
            tintColor = theme.activeLyricColor
        )

        fun populateRowSlices(
            rowContainerId: Int,
            slices: List<LyricIslandBitmapRenderer.TimedSlice>,
            scheduledSlices: List<LyricSweepLayoutRegistry.ScheduledSlice>
        ) {
            rv.removeAllViews(rowContainerId)
            rv.setViewVisibility(rowContainerId, View.VISIBLE)
            for (i in slices.indices) {
                val slice = slices[i]
                val sel = scheduledSlices[i]
                val sliceRv = if (sel.isInstantLit) {
                    RemoteViews(context.packageName, R.layout.island_sweep_slice_instant_lit).apply {
                        setImageViewBitmap(R.id.iv_sweep_instant_lit, slice.lit)
                    }
                } else {
                    RemoteViews(context.packageName, sel.layoutId).apply {
                        setImageViewBitmap(R.id.iv_sweep_dim, slice.dim)
                        // Reuse the exact same Bitmap reference for all 3 feather layers (RemoteViews BitmapCache dedup)
                        setImageViewBitmap(R.id.iv_sweep_lit, slice.lit)
                        setImageViewBitmap(R.id.iv_sweep_lit_f2, slice.lit)
                        setImageViewBitmap(R.id.iv_sweep_lit_f3, slice.lit)
                        if (sel.isHeldLayout) {
                            setDisplayedChild(R.id.vf_slice_grow, 1)
                        }
                        setDisplayedChild(R.id.vf_sweep_mask, 1)
                        setDisplayedChild(R.id.vf_sweep_counter, 1)
                        setDisplayedChild(R.id.vf_sweep_mask_f2, 1)
                        setDisplayedChild(R.id.vf_sweep_counter_f2, 1)
                        setDisplayedChild(R.id.vf_sweep_mask_f3, 1)
                        setDisplayedChild(R.id.vf_sweep_counter_f3, 1)
                    }
                }
                rv.addView(rowContainerId, sliceRv)
            }
        }

        val stageAllRaw: List<LyricIslandBitmapRenderer.TimedSlice>
        val stageR0Raw: List<LyricIslandBitmapRenderer.TimedSlice>
        val stageR1Raw: List<LyricIslandBitmapRenderer.TimedSlice>
        val stageActiveGlobalIdx: Int
        val stageEffectiveFrac: Float
        val stageTargetEndMs: Long
        val stageNowElapsed = SystemClock.elapsedRealtime()

        val effectiveLyricPosMs = SharedMonotonicTrackLatch.latchTrackMs(trackKey, lyricPosMs)

        fun computeEarlyRefillWakeupMs(
            slices: List<LyricIslandBitmapRenderer.TimedSlice>,
            fromIndex: Int = 0
        ): Long {
            if (hyperOs3CompatActive) {
                if (!isPlaying) return Long.MAX_VALUE
                val hasRemainingVocal = slices.any { it.endMs > effectiveLyricPosMs + 150L }
                return if (hasRemainingVocal) effectiveLyricPosMs + compatStepMs else Long.MAX_VALUE
            }
            val tail = if (fromIndex > 0) slices.drop(fromIndex) else slices
            val maxReachable = minOf(PRE_SCHEDULE_WINDOW_MS, LyricSweepLayoutRegistry.MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS)
            val firstUnscheduledStart = tail
                .filter { (it.startMs - effectiveLyricPosMs) > maxReachable }
                .minOfOrNull { it.startMs } ?: return Long.MAX_VALUE
            val lastScheduledEnd = tail
                .filter { (it.startMs - effectiveLyricPosMs) <= maxReachable }
                .maxOfOrNull { it.endMs } ?: Long.MIN_VALUE
            return computeEarlyRefillWakeupFromStage(
                effectiveLyricPosMs = effectiveLyricPosMs,
                firstDimSliceStartMs = firstUnscheduledStart,
                lastScheduledSliceEndMs = lastScheduledEnd
            )
        }

        if (multiResult != null && currentLine != null) {
            val stageLineKey = "$trackKey|$lyricSignature$adaptiveSig|${currentLine.startMs}|${currentLine.endMs}|${currentLine.words.size}"
            if (stageLineKey != lastStageLineSig) {
                lastStageLineSig = stageLineKey
                lastStageIdxForLine = -1
                lastStageStartElapsedMs = 0L
                lastStageTargetDurMs = 0L
                lastSweepCursorX = -1f
                lastSweepProgress = -1f
                nextSliceWakeupPosMs = Long.MAX_VALUE
            }
            val rawLineEnd = currentLine.effectiveEndMs.takeIf { it > effectiveLyricPosMs }
            val nextPrimaryBound = activeVocalFrame?.nextLine
                ?.takeIf { it.vocalRole == VocalRole.PRIMARY && it.startMs > effectiveLyricPosMs + 150L }
                ?.startMs
            val safeVocalEnd = multiResult.vocalEndMs.coerceAtLeast(effectiveLyricPosMs + 260L)
            stageR0Raw = multiResult.row0Slices
            stageR1Raw = multiResult.row1Slices.orEmpty()
            stageAllRaw = stageR0Raw + stageR1Raw
            val lastSliceEnd = stageAllRaw.maxOfOrNull { it.endMs } ?: safeVocalEnd
            val rawStageEnd = if (rawLineEnd != null && !useAdaptiveMultiVocal) {
                minOf(rawLineEnd, maxOf(lastSliceEnd, multiResult.vocalEndMs))
            } else {
                maxOf(lastSliceEnd, safeVocalEnd)
            }
            stageTargetEndMs = if (nextPrimaryBound != null && !useAdaptiveMultiVocal) {
                minOf(rawStageEnd, nextPrimaryBound)
            } else {
                rawStageEnd
            }

            if (stageAllRaw.isEmpty()) {
                stageActiveGlobalIdx = -1
                stageEffectiveFrac = 0f
                nextSliceWakeupPosMs = Long.MAX_VALUE
            } else if (useAdaptiveMultiVocal) {
                // Multi-voce unificato: refill anticipato di SLICE_REFILL_LEAD_MS (450 ms) prima della fine finestra.
                stageActiveGlobalIdx = -1
                stageEffectiveFrac = 0f
                nextSliceWakeupPosMs = computeEarlyRefillWakeupMs(stageAllRaw, fromIndex = 0)
            } else {
                if (effectiveLyricPosMs < stageAllRaw[0].startMs - 350L && lastStageIdxForLine < 0) {
                    stageActiveGlobalIdx = -1
                    stageEffectiveFrac = 0f
                    nextSliceWakeupPosMs = computeEarlyRefillWakeupMs(stageAllRaw, fromIndex = 0)
                } else {
                    val rawIdx = stageAllRaw.indexOfLast { effectiveLyricPosMs >= it.startMs }.coerceAtLeast(0)
                    // Blocco monotono assoluto sullo stage slice della stessa riga: mai arretrare
                    stageActiveGlobalIdx = maxOf(rawIdx, lastStageIdxForLine).coerceAtMost(stageAllRaw.lastIndex)
                    nextSliceWakeupPosMs = computeEarlyRefillWakeupMs(stageAllRaw, fromIndex = stageActiveGlobalIdx + 1)

                    val activeSlice = stageAllRaw[stageActiveGlobalIdx]
                    val isSameRunningStage = !lineChanged &&
                        stageActiveGlobalIdx >= 0 &&
                        stageActiveGlobalIdx == lastStageIdxForLine &&
                        lastStageStartElapsedMs > 0L &&
                        lastStageTargetDurMs > 0L
                    val rawClockFrac = computeWordVisualState(
                        trackMs = effectiveLyricPosMs,
                        startMs = activeSlice.startMs,
                        endMs = activeSlice.endMs,
                        offsetMs = PRE_ROLL_OFFSET_MS,
                        density = density
                    ).fillProgress
                    val clockFrac = SharedMonotonicTrackLatch.latchWordProgress(
                        trackKey = trackKey,
                        lineKey = stageLineKey,
                        sliceKey = "s$stageActiveGlobalIdx",
                        rawFillProgress = rawClockFrac
                    )
                    val wallFrac = if (isSameRunningStage) {
                        ((stageNowElapsed - lastStageStartElapsedMs).toFloat() / lastStageTargetDurMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    stageEffectiveFrac = maxOf(clockFrac, wallFrac)
                    val nextStartBound = if (stageActiveGlobalIdx + 1 < stageAllRaw.size) {
                        stageAllRaw[stageActiveGlobalIdx + 1].startMs
                    } else {
                        stageTargetEndMs
                    }
                    if (!isSameRunningStage) {
                        val isLastActive = stageActiveGlobalIdx == stageAllRaw.lastIndex
                        val previewDur = if (stageEffectiveFrac >= 0.05f) {
                            ((activeSlice.endMs - activeSlice.startMs) * (1f - stageEffectiveFrac)).roundToLong().coerceAtLeast(150L)
                        } else {
                            (activeSlice.endMs - maxOf(effectiveLyricPosMs, activeSlice.startMs)).coerceAtLeast(150L)
                        }
                        val previewSel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                            delayMs = 0L,
                            durMs = previewDur,
                            minDelayMs = 0L,
                            rawTargetEndOffsetMs = nextStartBound - effectiveLyricPosMs,
                            rawLineEndOffsetMs = stageTargetEndMs - effectiveLyricPosMs,
                            isHeld = activeSlice.isHeld && stageEffectiveFrac < 0.35f,
                            isLastSlice = isLastActive
                        )
                        lastStageIdxForLine = stageActiveGlobalIdx
                        lastStageStartElapsedMs = stageNowElapsed
                        lastStageTargetDurMs = previewSel.chosenDurMs
                    }
                }
            }
        } else {
            stageAllRaw = emptyList()
            stageR0Raw = emptyList()
            stageR1Raw = emptyList()
            stageActiveGlobalIdx = -1
            stageEffectiveFrac = 0f
            stageTargetEndMs = lyricPosMs + 320L
            nextSliceWakeupPosMs = if (useAdaptiveMultiVocal && isPlaying && activeVocalFrame != null) {
                LyricIslandBitmapRenderer.computeNextAdaptiveWakeupMs(
                    frame = activeVocalFrame,
                    trackMs = lyricPosMs,
                    maxWindowMs = PRE_SCHEDULE_WINDOW_MS
                )
            } else {
                Long.MAX_VALUE
            }
        }

        fun populateActiveSlot(r0Id: Int, r1Id: Int) {
            if (multiResult != null && currentLine != null) {
                fun addLitSlice(rowContainerId: Int, bmp: Bitmap) {
                    val litRv = RemoteViews(context.packageName, R.layout.island_sweep_slice_instant_lit).apply {
                        setImageViewBitmap(R.id.iv_sweep_instant_lit, bmp)
                    }
                    rv.addView(rowContainerId, litRv)
                }

                fun addDimSlice(rowContainerId: Int, bmp: Bitmap) {
                    val dimRv = RemoteViews(context.packageName, R.layout.island_sweep_slice_dim).apply {
                        setImageViewBitmap(R.id.iv_sweep_dim_only, bmp)
                    }
                    rv.addView(rowContainerId, dimRv)
                }

                val currentPassCropBitmaps = ArrayList<Bitmap>(6)

                fun addSteppedSplitSlice(
                    rowContainerId: Int,
                    slice: LyricIslandBitmapRenderer.TimedSlice,
                    frac: Float
                ) {
                    val w = slice.dim.width
                    val h = slice.dim.height
                    val splitPx = ((w * frac).roundToInt() and 3.inv()).coerceIn(0, w)
                    val remW = w - splitPx
                    when {
                        frac >= 0.88f || remW < 6 -> addLitSlice(rowContainerId, slice.lit)
                        frac >= 0.05f && splitPx >= 4 -> {
                            val leftLit = obtainCroppedSliceBitmap(
                                src = slice.lit,
                                srcX = 0,
                                width = splitPx,
                                height = h,
                                usedInCurrentPass = currentPassCropBitmaps
                            )
                            val rightDim = obtainCroppedSliceBitmap(
                                src = slice.dim,
                                srcX = splitPx,
                                width = remW,
                                height = h,
                                usedInCurrentPass = currentPassCropBitmaps
                            )
                            addLitSlice(rowContainerId, leftLit)
                            addDimSlice(rowContainerId, rightDim)
                        }
                        else -> addDimSlice(rowContainerId, slice.dim)
                    }
                }

                val maxReachableDelayMs = LyricSweepLayoutRegistry.MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS

                fun addAnimatedSlice(
                    rowContainerId: Int,
                    dimBmp: Bitmap,
                    litBmp: Bitmap,
                    durMs: Long,
                    rawTargetEndOffsetMs: Long,
                    rawLineEndOffsetMs: Long,
                    isHeld: Boolean,
                    delayMs: Long = 0L,
                    minDelayMs: Long = 0L,
                    isLastSlice: Boolean = false
                ): LyricSweepLayoutRegistry.ScheduledSlice {
                    val sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                        delayMs = delayMs,
                        durMs = durMs,
                        minDelayMs = minDelayMs,
                        rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                        rawLineEndOffsetMs = rawLineEndOffsetMs,
                        isHeld = isHeld,
                        maxDelayMs = maxReachableDelayMs,
                        isLastSlice = isLastSlice
                    )
                    if (!sel.isSchedulable) {
                        addDimSlice(rowContainerId, dimBmp)
                        return sel
                    }
                    val animRv = RemoteViews(context.packageName, sel.layoutId).apply {
                        setImageViewBitmap(R.id.iv_sweep_dim, dimBmp)
                        // Reuse the exact same Bitmap reference for all 3 feather layers (RemoteViews BitmapCache dedup)
                        setImageViewBitmap(R.id.iv_sweep_lit, litBmp)
                        setImageViewBitmap(R.id.iv_sweep_lit_f2, litBmp)
                        setImageViewBitmap(R.id.iv_sweep_lit_f3, litBmp)
                        if (sel.isHeldLayout) {
                            setDisplayedChild(R.id.vf_slice_grow, 1)
                        }
                        setDisplayedChild(R.id.vf_sweep_mask, 1)
                        setDisplayedChild(R.id.vf_sweep_counter, 1)
                        setDisplayedChild(R.id.vf_sweep_mask_f2, 1)
                        setDisplayedChild(R.id.vf_sweep_counter_f2, 1)
                        setDisplayedChild(R.id.vf_sweep_mask_f3, 1)
                        setDisplayedChild(R.id.vf_sweep_counter_f3, 1)
                    }
                    rv.addView(rowContainerId, animRv)
                    return sel
                }

                var lastScheduledEndOffsetMs = 0L
                var stageScheduledBarrierReached = false
                var firstDimSliceStartMs = Long.MAX_VALUE
                var lastScheduledSliceEndMs = Long.MIN_VALUE

                fun populateStageRow(
                    rowContainerId: Int,
                    rowSlices: List<LyricIslandBitmapRenderer.TimedSlice>,
                    globalOffset: Int
                ) {
                    rv.removeAllViews(rowContainerId)
                    rv.setViewVisibility(rowContainerId, View.VISIBLE)
                    if (hyperOs3CompatActive) {
                        // Modalità Compatibilità HyperOS 3: path frame-stepped senza ViewFlipper.inAnimation
                        // per parola (evita congelamento 5s quando SystemUI sopprime le animazioni legacy).
                        for (localIdx in rowSlices.indices) {
                            val slice = rowSlices[localIdx]
                            val gIdx = globalOffset + localIdx
                            if (useAdaptiveMultiVocal) {
                                when {
                                    effectiveLyricPosMs >= slice.endMs -> addLitSlice(rowContainerId, slice.lit)
                                    effectiveLyricPosMs >= slice.startMs -> {
                                        val rawFrac = computeWordVisualState(
                                            trackMs = effectiveLyricPosMs,
                                            startMs = slice.startMs,
                                            endMs = slice.endMs,
                                            offsetMs = PRE_ROLL_OFFSET_MS,
                                            density = density
                                        ).fillProgress
                                        val frac = SharedMonotonicTrackLatch.latchWordProgress(
                                            trackKey = trackKey,
                                            lineKey = lastStageLineSig,
                                            sliceKey = "mv_${slice.startMs}_${slice.endMs}",
                                            rawFillProgress = rawFrac
                                        )
                                        addSteppedSplitSlice(rowContainerId, slice, frac)
                                    }
                                    else -> addDimSlice(rowContainerId, slice.dim)
                                }
                            } else {
                                when {
                                    stageActiveGlobalIdx >= 0 && gIdx < stageActiveGlobalIdx -> {
                                        addLitSlice(rowContainerId, slice.lit)
                                    }
                                    gIdx == stageActiveGlobalIdx -> {
                                        addSteppedSplitSlice(rowContainerId, slice, stageEffectiveFrac)
                                    }
                                    else -> addDimSlice(rowContainerId, slice.dim)
                                }
                            }
                        }
                        return
                    }
                    if (useAdaptiveMultiVocal) {
                        // Ogni slice è valutata in modo monotono e contiguo sul proprio [startMs, endMs] rispetto a effectiveLyricPosMs:
                        // - già finita (effectiveLyricPosMs >= endMs): ferma al 100% (addLitSlice)
                        // - in corso (startMs <= effectiveLyricPosMs < endMs): split esatto leftLit + rightDim/rightLit
                        // - futura (effectiveLyricPosMs < startMs): pre-schedulata con monotonicità stretta + barriera dim.
                        val rowEndBoundMs = rowSlices.maxOfOrNull { it.endMs } ?: stageTargetEndMs
                        val rawRowEndOffsetMs = rowEndBoundMs - effectiveLyricPosMs
                        var rowLastEndOffsetMs = 0L
                        var rowBarrierReached = false
                        for (rowIdx in rowSlices.indices) {
                            val slice = rowSlices[rowIdx]
                            val isLastRowSlice = rowIdx == rowSlices.lastIndex
                            val sliceNextBoundMs = if (!isLastRowSlice) rowSlices[rowIdx + 1].startMs else rowEndBoundMs
                            val rawTargetEndOffsetMs = maxOf(slice.endMs, sliceNextBoundMs) - effectiveLyricPosMs
                            when {
                                effectiveLyricPosMs >= slice.endMs -> {
                                    addLitSlice(rowContainerId, slice.lit)
                                }
                                effectiveLyricPosMs >= slice.startMs -> {
                                    val rawFrac = computeWordVisualState(
                                        trackMs = effectiveLyricPosMs,
                                        startMs = slice.startMs,
                                        endMs = slice.endMs,
                                        offsetMs = PRE_ROLL_OFFSET_MS,
                                        density = density
                                    ).fillProgress
                                    val frac = SharedMonotonicTrackLatch.latchWordProgress(
                                        trackKey = trackKey,
                                        lineKey = lastStageLineSig,
                                        sliceKey = "mv_${slice.startMs}_${slice.endMs}",
                                        rawFillProgress = rawFrac
                                    )
                                    val remDur = (slice.endMs - effectiveLyricPosMs).coerceAtLeast(150L)
                                    val w = slice.dim.width
                                    val h = slice.dim.height
                                    val splitPx = ((w * frac).roundToInt() and 3.inv()).coerceIn(0, w)
                                    val remW = w - splitPx
                                    when {
                                        frac >= 0.92f || remW < 6 -> {
                                            addLitSlice(rowContainerId, slice.lit)
                                        }
                                        frac >= 0.05f && splitPx >= 4 -> {
                                            val leftLit = obtainCroppedSliceBitmap(
                                                src = slice.lit,
                                                srcX = 0,
                                                width = splitPx,
                                                height = h,
                                                usedInCurrentPass = currentPassCropBitmaps
                                            )
                                            val rightDim = obtainCroppedSliceBitmap(
                                                src = slice.dim,
                                                srcX = splitPx,
                                                width = remW,
                                                height = h,
                                                usedInCurrentPass = currentPassCropBitmaps
                                            )
                                            val rightLit = obtainCroppedSliceBitmap(
                                                src = slice.lit,
                                                srcX = splitPx,
                                                width = remW,
                                                height = h,
                                                usedInCurrentPass = currentPassCropBitmaps
                                            )
                                            addLitSlice(rowContainerId, leftLit)
                                            val sel = addAnimatedSlice(
                                                rowContainerId = rowContainerId,
                                                dimBmp = rightDim,
                                                litBmp = rightLit,
                                                durMs = remDur,
                                                rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                                                rawLineEndOffsetMs = rawRowEndOffsetMs,
                                                isHeld = false,
                                                delayMs = 0L,
                                                isLastSlice = isLastRowSlice
                                            )
                                            if (sel.isSchedulable) {
                                                val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                                                rowLastEndOffsetMs = maxOf(rowLastEndOffsetMs, endOffset)
                                                lastScheduledSliceEndMs = maxOf(lastScheduledSliceEndMs, effectiveLyricPosMs + endOffset)
                                            } else {
                                                rowBarrierReached = true
                                                firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                            }
                                        }
                                        else -> {
                                            val sel = addAnimatedSlice(
                                                rowContainerId = rowContainerId,
                                                dimBmp = slice.dim,
                                                litBmp = slice.lit,
                                                durMs = remDur,
                                                rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                                                rawLineEndOffsetMs = rawRowEndOffsetMs,
                                                isHeld = false,
                                                delayMs = 0L,
                                                isLastSlice = isLastRowSlice
                                            )
                                            if (sel.isSchedulable) {
                                                val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                                                rowLastEndOffsetMs = maxOf(rowLastEndOffsetMs, endOffset)
                                                lastScheduledSliceEndMs = maxOf(lastScheduledSliceEndMs, effectiveLyricPosMs + endOffset)
                                            } else {
                                                rowBarrierReached = true
                                                firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    val futureDelay = (slice.startMs - effectiveLyricPosMs).coerceAtLeast(0L)
                                    val canSchedule = !rowBarrierReached &&
                                        futureDelay <= maxReachableDelayMs &&
                                        LyricSweepLayoutRegistry.canScheduleAfter(futureDelay, rowLastEndOffsetMs, maxReachableDelayMs)
                                    if (canSchedule) {
                                        val targetDur = (slice.endMs - slice.startMs).coerceAtLeast(150L)
                                        val sel = addAnimatedSlice(
                                            rowContainerId = rowContainerId,
                                            dimBmp = slice.dim,
                                            litBmp = slice.lit,
                                            durMs = targetDur,
                                            rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                                            rawLineEndOffsetMs = rawRowEndOffsetMs,
                                            isHeld = false,
                                            delayMs = futureDelay,
                                            minDelayMs = rowLastEndOffsetMs,
                                            isLastSlice = isLastRowSlice
                                        )
                                        if (sel.isSchedulable) {
                                            val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                                            rowLastEndOffsetMs = maxOf(rowLastEndOffsetMs, endOffset)
                                            lastScheduledSliceEndMs = maxOf(lastScheduledSliceEndMs, effectiveLyricPosMs + endOffset)
                                        } else {
                                            rowBarrierReached = true
                                            firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                        }
                                    } else {
                                        rowBarrierReached = true
                                        firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                        addDimSlice(rowContainerId, slice.dim)
                                    }
                                }
                            }
                        }
                        return
                    }
                    val rawLineEndOffsetMs = stageTargetEndMs - effectiveLyricPosMs
                    for (localIdx in rowSlices.indices) {
                        val slice = rowSlices[localIdx]
                        val gIdx = globalOffset + localIdx
                        val isLastStageSlice = gIdx == stageAllRaw.lastIndex
                        val nextStartBound = if (gIdx + 1 < stageAllRaw.size) {
                            stageAllRaw[gIdx + 1].startMs
                        } else {
                            stageTargetEndMs
                        }
                        val rawTargetEndOffsetMs = nextStartBound - effectiveLyricPosMs
                        when {
                            stageActiveGlobalIdx >= 0 && gIdx < stageActiveGlobalIdx -> {
                                addLitSlice(rowContainerId, slice.lit)
                            }
                            gIdx == stageActiveGlobalIdx -> {
                                val rawSliceEnd = if (
                                    gIdx + 1 < stageAllRaw.size &&
                                    (stageAllRaw[gIdx + 1].startMs - slice.endMs) in 1L..WORD_GAP_CLOSE_THRESHOLD_MS
                                ) {
                                    stageAllRaw[gIdx + 1].startMs
                                } else {
                                    slice.endMs
                                }
                                if (stageEffectiveFrac >= 0.05f && !(slice.isHeld && stageEffectiveFrac < 0.25f)) {
                                    val w = slice.dim.width
                                    val h = slice.dim.height
                                    val splitPx = ((w * stageEffectiveFrac).roundToInt() and 3.inv()).coerceIn(0, w)
                                    val remW = w - splitPx
                                    when {
                                        remW < 6 -> addLitSlice(rowContainerId, slice.lit)
                                        splitPx >= 4 -> {
                                            val leftLit = obtainCroppedSliceBitmap(
                                                src = slice.lit,
                                                srcX = 0,
                                                width = splitPx,
                                                height = h,
                                                usedInCurrentPass = currentPassCropBitmaps
                                            )
                                            val rightDim = obtainCroppedSliceBitmap(
                                                src = slice.dim,
                                                srcX = splitPx,
                                                width = remW,
                                                height = h,
                                                usedInCurrentPass = currentPassCropBitmaps
                                            )
                                            val rightLit = obtainCroppedSliceBitmap(
                                                src = slice.lit,
                                                srcX = splitPx,
                                                width = remW,
                                                height = h,
                                                usedInCurrentPass = currentPassCropBitmaps
                                            )
                                            val remDur = ((rawSliceEnd - slice.startMs) * (1f - stageEffectiveFrac))
                                                .roundToLong().coerceAtLeast(150L)
                                            addLitSlice(rowContainerId, leftLit)
                                            val sel = addAnimatedSlice(
                                                rowContainerId = rowContainerId,
                                                dimBmp = rightDim,
                                                litBmp = rightLit,
                                                durMs = remDur,
                                                rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                                                rawLineEndOffsetMs = rawLineEndOffsetMs,
                                                isHeld = false,
                                                isLastSlice = isLastStageSlice
                                            )
                                            if (sel.isSchedulable) {
                                                val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                                                lastScheduledEndOffsetMs = endOffset
                                                lastScheduledSliceEndMs = maxOf(lastScheduledSliceEndMs, effectiveLyricPosMs + endOffset)
                                            } else {
                                                stageScheduledBarrierReached = true
                                                firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                            }
                                        }
                                        else -> {
                                            val targetDur = (rawSliceEnd - effectiveLyricPosMs).coerceAtLeast(150L)
                                            val sel = addAnimatedSlice(
                                                rowContainerId = rowContainerId,
                                                dimBmp = slice.dim,
                                                litBmp = slice.lit,
                                                durMs = targetDur,
                                                rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                                                rawLineEndOffsetMs = rawLineEndOffsetMs,
                                                isHeld = slice.isHeld,
                                                isLastSlice = isLastStageSlice
                                            )
                                            if (sel.isSchedulable) {
                                                val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                                                lastScheduledEndOffsetMs = endOffset
                                                lastScheduledSliceEndMs = maxOf(lastScheduledSliceEndMs, effectiveLyricPosMs + endOffset)
                                            } else {
                                                stageScheduledBarrierReached = true
                                                firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                            }
                                        }
                                    }
                                } else {
                                    val preScrollDelay = (slice.startMs - effectiveLyricPosMs).coerceAtLeast(0L)
                                    val targetDur = if (slice.isHeld && stageEffectiveFrac >= 0.05f) {
                                        ((rawSliceEnd - slice.startMs) * (1f - stageEffectiveFrac)).roundToLong().coerceAtLeast(150L)
                                    } else {
                                        (rawSliceEnd - maxOf(effectiveLyricPosMs, slice.startMs)).coerceAtLeast(150L)
                                    }
                                    val sel = addAnimatedSlice(
                                        rowContainerId = rowContainerId,
                                        dimBmp = slice.dim,
                                        litBmp = slice.lit,
                                        durMs = targetDur,
                                        rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                                        rawLineEndOffsetMs = rawLineEndOffsetMs,
                                        isHeld = slice.isHeld,
                                        delayMs = preScrollDelay,
                                        isLastSlice = isLastStageSlice
                                    )
                                    if (sel.isSchedulable) {
                                        val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                                        lastScheduledEndOffsetMs = endOffset
                                        lastScheduledSliceEndMs = maxOf(lastScheduledSliceEndMs, effectiveLyricPosMs + endOffset)
                                    } else {
                                        stageScheduledBarrierReached = true
                                        firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                    }
                                }
                            }
                            else -> {
                                val futureDelay = (slice.startMs - effectiveLyricPosMs).coerceAtLeast(0L)
                                val canSchedule = !stageScheduledBarrierReached &&
                                    futureDelay <= maxReachableDelayMs &&
                                    LyricSweepLayoutRegistry.canScheduleAfter(futureDelay, lastScheduledEndOffsetMs, maxReachableDelayMs)
                                if (canSchedule) {
                                    val rawFutureEnd = if (
                                        gIdx + 1 < stageAllRaw.size &&
                                        (stageAllRaw[gIdx + 1].startMs - slice.endMs) in 1L..WORD_GAP_CLOSE_THRESHOLD_MS
                                    ) {
                                        stageAllRaw[gIdx + 1].startMs
                                    } else {
                                        slice.endMs
                                    }
                                    val targetDur = (rawFutureEnd - slice.startMs).coerceAtLeast(150L)
                                    val sel = addAnimatedSlice(
                                        rowContainerId = rowContainerId,
                                        dimBmp = slice.dim,
                                        litBmp = slice.lit,
                                        durMs = targetDur,
                                        rawTargetEndOffsetMs = rawTargetEndOffsetMs,
                                        rawLineEndOffsetMs = rawLineEndOffsetMs,
                                        isHeld = slice.isHeld,
                                        delayMs = futureDelay,
                                        minDelayMs = lastScheduledEndOffsetMs,
                                        isLastSlice = isLastStageSlice
                                    )
                                    if (sel.isSchedulable) {
                                        val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                                        lastScheduledEndOffsetMs = maxOf(lastScheduledEndOffsetMs, endOffset)
                                        lastScheduledSliceEndMs = maxOf(lastScheduledSliceEndMs, effectiveLyricPosMs + endOffset)
                                    } else {
                                        stageScheduledBarrierReached = true
                                        firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                    }
                                } else {
                                    stageScheduledBarrierReached = true
                                    firstDimSliceStartMs = minOf(firstDimSliceStartMs, slice.startMs)
                                    addDimSlice(rowContainerId, slice.dim)
                                }
                            }
                        }
                    }
                }

                populateStageRow(r0Id, stageR0Raw, 0)
                if (stageR1Raw.isNotEmpty()) {
                    populateStageRow(r1Id, stageR1Raw, stageR0Raw.size)
                } else {
                    rv.removeAllViews(r1Id)
                    rv.setViewVisibility(r1Id, View.GONE)
                }
                if (!hyperOs3CompatActive) {
                    nextSliceWakeupPosMs = computeEarlyRefillWakeupFromStage(
                        effectiveLyricPosMs = effectiveLyricPosMs,
                        firstDimSliceStartMs = firstDimSliceStartMs,
                        lastScheduledSliceEndMs = lastScheduledSliceEndMs
                    )
                }
                synchronized(sliceCropPoolLock) {
                    lastPassSliceCropBitmaps.clear()
                    lastPassSliceCropBitmaps.addAll(currentPassCropBitmaps)
                }
            } else {
                rv.removeAllViews(r0Id)
                rv.setViewVisibility(r0Id, View.VISIBLE)
                val staticSweep = if (useAdaptiveMultiVocal && activeVocalFrame != null) {
                    LyricIslandBitmapRenderer.renderAdaptiveVocalFrame(
                        frame = activeVocalFrame,
                        fallbackText = effectiveCurr,
                        trackMs = lyricPosMs,
                        activeColor = theme.activeLyricColor,
                        voicePalette = voicePalette
                    )
                } else {
                    precomputedSweep ?: LyricIslandBitmapRenderer.renderActiveSweepLine(
                        line = currentLine,
                        fallbackText = effectiveCurr,
                        positionMs = if (!isWordSyncedLine) (currentLine?.endMs ?: lyricPosMs) else lyricPosMs,
                        widthPx = LyricIslandBitmapRenderer.CONTENT_WIDTH_PX,
                        density = density,
                        activeColor = theme.activeLyricColor
                    )
                }
                val staticRv = RemoteViews(context.packageName, R.layout.island_sweep_row_static)
                staticRv.setImageViewBitmap(R.id.iv_sweep_static, staticSweep.bitmap)
                rv.addView(r0Id, staticRv)
                rv.removeAllViews(r1Id)
                rv.setViewVisibility(r1Id, View.GONE)
            }
        }

        if (isFirstPublish) {
            activeFlipperSlot = 0
            lastSweepProgress = -1f
            rv.setImageViewBitmap(R.id.iv_lyric_prev_a, prevBmp)
            rv.setImageViewBitmap(R.id.iv_lyric_next_a, nextBmp)
            populateActiveSlot(R.id.ll_lyric_active_a_r0, R.id.ll_lyric_active_a_r1)
            rv.removeAllViews(R.id.ll_lyric_active_b_r0)
            rv.removeAllViews(R.id.ll_lyric_active_b_r1)
            rv.setViewVisibility(R.id.ll_lyric_active_b_r1, View.GONE)
            rv.setDisplayedChild(R.id.vf_lyric_prev, 0)
            rv.setDisplayedChild(R.id.vf_lyric_active, 0)
            rv.setDisplayedChild(R.id.vf_lyric_next, 0)
        } else if (lineChanged) {
            val oldSlot = activeFlipperSlot
            activeFlipperSlot = (activeFlipperSlot + 1) % 2
            lastFlipElapsedMs = SystemClock.elapsedRealtime()
            lastSweepProgress = -1f

            val oldPrevSlotId = if (oldSlot == 0) R.id.iv_lyric_prev_a else R.id.iv_lyric_prev_b
            val oldR0SlotId = if (oldSlot == 0) R.id.ll_lyric_active_a_r0 else R.id.ll_lyric_active_b_r0
            val oldR1SlotId = if (oldSlot == 0) R.id.ll_lyric_active_a_r1 else R.id.ll_lyric_active_b_r1
            val oldNextSlotId = if (oldSlot == 0) R.id.iv_lyric_next_a else R.id.iv_lyric_next_b
            rv.setImageViewBitmap(oldPrevSlotId, prevSlotPrevBmp ?: prevBmp)
            rv.setImageViewBitmap(oldNextSlotId, prevSlotNextBmp ?: nextBmp)
            val oldActiveStatic = prevSlotActiveStaticBmp
            if (oldActiveStatic != null && !oldActiveStatic.isRecycled) {
                rv.removeAllViews(oldR0SlotId)
                rv.setViewVisibility(oldR0SlotId, View.VISIBLE)
                val outRv = RemoteViews(context.packageName, R.layout.island_sweep_row_static)
                outRv.setImageViewBitmap(R.id.iv_sweep_static, oldActiveStatic)
                rv.addView(oldR0SlotId, outRv)
                rv.removeAllViews(oldR1SlotId)
                rv.setViewVisibility(oldR1SlotId, View.GONE)
            } else {
                populateActiveSlot(oldR0SlotId, oldR1SlotId)
            }

            val prevSlotId = if (activeFlipperSlot == 0) R.id.iv_lyric_prev_a else R.id.iv_lyric_prev_b
            val activeR0SlotId = if (activeFlipperSlot == 0) R.id.ll_lyric_active_a_r0 else R.id.ll_lyric_active_b_r0
            val activeR1SlotId = if (activeFlipperSlot == 0) R.id.ll_lyric_active_a_r1 else R.id.ll_lyric_active_b_r1
            val nextSlotId = if (activeFlipperSlot == 0) R.id.iv_lyric_next_a else R.id.iv_lyric_next_b
            rv.setImageViewBitmap(prevSlotId, prevBmp)
            populateActiveSlot(activeR0SlotId, activeR1SlotId)
            rv.setImageViewBitmap(nextSlotId, nextBmp)
            rv.setDisplayedChild(R.id.vf_lyric_prev, activeFlipperSlot)
            rv.setDisplayedChild(R.id.vf_lyric_active, activeFlipperSlot)
            rv.setDisplayedChild(R.id.vf_lyric_next, activeFlipperSlot)
        } else {
            // Stessa strofa (pausa, ripresa, cambio BT/timer, avanzamento slice): MAI chiamare setDisplayedChild.
            if (activeFlipperSlot == 0) {
                rv.setImageViewBitmap(R.id.iv_lyric_prev_a, prevBmp)
                rv.setImageViewBitmap(R.id.iv_lyric_next_a, nextBmp)
                populateActiveSlot(R.id.ll_lyric_active_a_r0, R.id.ll_lyric_active_a_r1)
                rv.removeAllViews(R.id.ll_lyric_active_b_r0)
                rv.removeAllViews(R.id.ll_lyric_active_b_r1)
                rv.setViewVisibility(R.id.ll_lyric_active_b_r1, View.GONE)
            } else {
                // Re-inflate su HyperOS inizializza i ViewFlipper su child 0:
                // mirror su Slot A + Slot B con le stesse istanze Bitmap (dedup RemoteViews.BitmapCache, 0 KB extra).
                rv.setImageViewBitmap(R.id.iv_lyric_prev_b, prevBmp)
                rv.setImageViewBitmap(R.id.iv_lyric_next_b, nextBmp)
                populateActiveSlot(R.id.ll_lyric_active_b_r0, R.id.ll_lyric_active_b_r1)
                rv.setImageViewBitmap(R.id.iv_lyric_prev_a, prevBmp)
                rv.setImageViewBitmap(R.id.iv_lyric_next_a, nextBmp)
                populateActiveSlot(R.id.ll_lyric_active_a_r0, R.id.ll_lyric_active_a_r1)
            }
        }
        lastLyricSignature = lyricSignature
        prevSlotPrevBmp = prevBmp
        prevSlotNextBmp = nextBmp
        if (isFirstPublish || lineChanged) {
            prevSlotActiveStaticBmp = if (effectiveCurr.isNotBlank()) {
                val staticEndMs = (currentLine?.effectiveEndMs ?: lyricPosMs) + 400L
                if (useAdaptiveMultiVocal && activeVocalFrame != null) {
                    LyricIslandBitmapRenderer.renderAdaptiveVocalFrame(
                        frame = activeVocalFrame,
                        fallbackText = effectiveCurr,
                        trackMs = staticEndMs,
                        activeColor = theme.activeLyricColor,
                        voicePalette = voicePalette
                    ).bitmap
                } else {
                    LyricIslandBitmapRenderer.renderActiveSweepLine(
                        line = currentLine,
                        fallbackText = effectiveCurr,
                        positionMs = staticEndMs,
                        widthPx = LyricIslandBitmapRenderer.CONTENT_WIDTH_PX,
                        density = density,
                        activeColor = theme.activeLyricColor
                    ).bitmap
                }
            } else {
                null
            }
        }

        val accentTintList = cachedAccentTintList?.takeIf { cachedAccentTintColor == theme.accentColor }
            ?: android.content.res.ColorStateList.valueOf(theme.accentColor).also {
                cachedAccentTintColor = theme.accentColor
                cachedAccentTintList = it
            }
        rv.setImageViewResource(
            R.id.btn_play_pause,
            if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
        rv.setColorStateList(
            R.id.btn_play_pause,
            "setBackgroundTintList",
            accentTintList
        )
        rv.setOnClickPendingIntent(R.id.btn_play_pause, playPausePendingIntent)
        rv.setImageViewResource(R.id.btn_prev, R.drawable.ic_skip_previous)
        rv.setOnClickPendingIntent(R.id.btn_prev, previousTrackPendingIntent)
        rv.setImageViewResource(R.id.btn_next, R.drawable.ic_skip_next)
        rv.setOnClickPendingIntent(R.id.btn_next, nextTrackPendingIntent)
        val nextModuleIntent = IslandModuleSwitchReceiver.nextPendingIntent(context, "lyrics")
        rv.setViewVisibility(R.id.btn_switch_island_mode, View.VISIBLE)
        rv.setOnClickPendingIntent(R.id.btn_switch_island_mode, nextModuleIntent)

        rv.setInt(
            R.id.iv_timer_dot,
            "setBackgroundResource",
            if (isPlaying) R.drawable.bg_airy_green_dot else R.drawable.bg_airy_gray_dot
        )
        val currentPosMs = posMs.coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
        val durationSec = if (durationMs > 0L) (durationMs / 1000L).toInt() else Int.MAX_VALUE
        if (isPlaying) {
            val adjPosMs = (currentPosMs + 45L).coerceAtLeast(0L)
            val baseSec = (adjPosMs / 1000L).toInt()
            val subQuarter = ((adjPosMs % 1000L) / 250L).toInt().coerceIn(0, 3)
            val remainingQuarters = 4 - subQuarter
            var lastFormattedSec = Int.MIN_VALUE
            var lastFormattedTimerText = ""
            for (i in TIMER_FLIP_IDS.indices) {
                val secOffset = if (i < remainingQuarters) 0 else 1 + (i - remainingQuarters) / 4
                val displaySec = (baseSec + secOffset).coerceAtMost(durationSec)
                if (displaySec != lastFormattedSec) {
                    lastFormattedSec = displaySec
                    lastFormattedTimerText = formatElapsedDuration(displaySec.toLong() * 1000L, 0L)
                }
                rv.setTextViewText(TIMER_FLIP_IDS[i], lastFormattedTimerText)
            }
            rv.setViewVisibility(R.id.timer_paused_text, View.GONE)
            rv.setViewVisibility(R.id.vf_timer_live, View.VISIBLE)
            rv.setDisplayedChild(R.id.vf_timer_live, 0)
        } else {
            val pausedSec = (currentPosMs / 1000L).toInt().coerceAtMost(durationSec)
            val pausedText = formatElapsedDuration(pausedSec.toLong() * 1000L, 0L)
            for (i in TIMER_FLIP_IDS.indices) {
                rv.setTextViewText(TIMER_FLIP_IDS[i], pausedText)
            }
            rv.setViewVisibility(R.id.timer_paused_text, View.GONE)
            rv.setViewVisibility(R.id.vf_timer_live, View.VISIBLE)
            rv.setDisplayedChild(R.id.vf_timer_live, 0)
        }
        rv.setTextViewText(
            R.id.tv_track_timer_dur,
            if (durationMs > 0L) " / ${formatElapsedDuration(durationMs, 0L)}" else ""
        )

        return Triple(rv, prevBmp, nextBmp)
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
        val songAodTitle = fallbackTitle.ifBlank { "DynamicLyrics" }
        if (keepStableFocusParam && cachedFocusAodTitle == songAodTitle) {
            cachedFocusJsonPair?.let { return it }
        }
        val effectiveAccentHex = "#FFFFFF"
        val key = "$songAodTitle|${wingState.leftText}|${wingState.rightText}|${wingState.leftIconKey}|${wingState.rightIconKey}|$effectiveAccentHex|$keepStableFocusParam"
        val existing = cachedFocusJsonPair
        if (existing != null && cachedFocusJsonKey == key) {
            return existing
        }

        val islandJson = buildIslandJson(wingState, effectiveAccentHex)
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", "bitchord_lyrics")
            put("updatable", true)
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("aodTitle", songAodTitle)
            put("aodPic", PIC_ALBUM_THUMBNAIL)
            put("ticker", songAodTitle)
            put("tickerPic", PIC_WAVE)
            put("param_island", islandJson)
        }

        val focusJson = JSONObject().apply {
            put("param_v2", paramV2)
        }.toString()

        val customFocusJson = JSONObject().apply {
            put("ticker", songAodTitle)
            put("tickerPic", PIC_WAVE)
            put("aodTitle", songAodTitle)
            put("aodPic", PIC_ALBUM_THUMBNAIL)
            put("updatable", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", islandJson)
        }.toString()

        val pair = focusJson to customFocusJson
        cachedFocusJsonKey = key
        cachedFocusAodTitle = songAodTitle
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
        suppressWingBanner: Boolean = false,
        currentLine: LyricLine? = null,
        cachedPrevBmp: Bitmap? = null,
        cachedNextBmp: Bitmap? = null,
        precomputedSweep: LyricIslandBitmapRenderer.ActiveSweepResult? = null,
        forceNoFlip: Boolean = false,
        anchorBaseMs: Long? = null,
        lyricPosMs: Long = posMs,
        deferDiscSpin: Boolean = false,
        activeVocalFrame: ActiveVocalFrame? = null
    ): Notification = synchronized(renderLock) {
        val accentColor = theme.activeLyricColor
        val accentHex = String.format("#%06X", 0xFFFFFF and accentColor)
        val expandedBody = formatStyledExpandedLyrics(prevText, currText, nextText, accentColor, hasSyncedLyrics)
        val vinyl = getOrCreateVinylAssets(cover, theme.dominantRingColor)
        val albumThumbnailIcon = getOrCreateAlbumThumbnailIcon(cover, albumArtHash, vinyl.icon)
        val smallIcon = smallWaveIcon
        val rightIcon = resolveRightWingIcon(wingState, albumArtHash, theme.dominantRingColor)

        val expandedTriple = runCatching {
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
                currentLine = currentLine,
                hasActiveLyric = hasActiveLyric,
                isPlaying = isPlaying,
                cachedPrevBmp = cachedPrevBmp,
                cachedNextBmp = cachedNextBmp,
                precomputedSweep = precomputedSweep,
                forceNoFlip = forceNoFlip,
                lyricPosMs = lyricPosMs,
                deferDiscSpin = deferDiscSpin,
                activeVocalFrame = activeVocalFrame
            )
        }.getOrElse { err ->
            Log.e("HyperIslandNotifier", "RemoteViews inflate failed, using standard notification: ${err.message}", err)
            null
        }
        val expandedRv = expandedTriple?.first
        if (expandedTriple != null && anchorBaseMs != null) {
            lastRenderSnapshot = SweepRenderSnapshot(
                cleanTitleFallback = cleanTitleFallback,
                wingState = wingState,
                albumArtHash = albumArtHash,
                theme = theme,
                title = title,
                artist = artist,
                durationMs = durationMs,
                losslessBadgeText = losslessBadgeText,
                outputPillInfo = outputPillInfo,
                prevText = prevText,
                currText = currText,
                nextText = nextText,
                currentLine = currentLine,
                cover = cover,
                hasSyncedLyrics = hasSyncedLyrics,
                hasActiveLyric = hasActiveLyric,
                isPlaying = isPlaying,
                suppressWingBanner = suppressWingBanner,
                anchorBaseMs = anchorBaseMs,
                prevBmp = expandedTriple.second,
                nextBmp = expandedTriple.third
            )
        }
        val songAodTitle = cleanTitleFallback.ifBlank { "DynamicLyrics" }
        val useFrozenFocus = isPlaying && suppressWingBanner &&
            cachedFocusJsonPair != null && cachedFocusAodTitle == songAodTitle
        val (focusJson, customFocusJson) = getOrBuildFocusParamJson(
            wingState = wingState,
            fallbackTitle = cleanTitleFallback,
            accentHex = accentHex,
            keepStableFocusParam = isPlaying && suppressWingBanner
        )
        val focusChanged = focusJson != lastLoggedFocusJson
        lastLoggedFocusJson = focusJson
        com.dynamiccore.core.PillDiagnosticLog.log(
            "BUILD",
            "track=$cleanTitleFallback playing=$isPlaying frozen=$useFrozenFocus focusChanged=$focusChanged hasExpand=${expandedRv != null} pos=$posMs"
        )

        val focusPics = Bundle().apply {
            putParcelable(PIC_DISC, vinyl.icon)
            putParcelable(PIC_ALBUM_THUMBNAIL, albumThumbnailIcon)
            putParcelable(PIC_SMALL, smallIcon)
            putParcelable(PIC_WAVE, wingWaveIcon)
            if (useFrozenFocus) {
                putParcelable(cachedFocusRightIconKey, cachedFocusRightIcon ?: rightIcon)
            } else {
                putParcelable(wingState.rightIconKey, rightIcon)
            }
        }

        val subLabel = if (useFrozenFocus) {
            cachedFocusSubLabel
        } else {
            val computed = if (suppressWingBanner) {
                ""
            } else {
                listOf(wingState.leftText, wingState.rightText)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
            }
            cachedFocusSubLabel = computed
            cachedFocusRightIconKey = wingState.rightIconKey
            cachedFocusRightIcon = rightIcon
            computed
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
        } else if (subLabel.isNotBlank()) {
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
        val weights = theme.sixColorTheme?.bgWeights
            ?: floatArrayOf(0.40f, 0.25f, 0.15f, 0.12f, 0.08f)
        val bmp = AlbumColorEngine.renderFiveColorGlassBitmap(
            bgColors = colors,
            bgWeights = weights,
            seed = trackKey.hashCode().toLong()
        )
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

        val losslessBadgeText = formatLosslessBadge(visibleAudioBadge(audioCodecBadge), visibleAudioBadge(audioSpecBadge))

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
        com.dynamiccore.core.PillDiagnosticLog.log("RESET", "notifier.resetCache called")
        stopSweepLoop()
        lastFullStateKey = ""
        lastPublishedFingerprint = null
        lastSubmitElapsedMs = 0L
        lastPublishedChronoBaseMs = Long.MIN_VALUE
        lastPublishedTimerPosMs = 0L
        lastPublishedTimerElapsedMs = 0L
        lastLyricSignature = ""
        lastSweepCursorX = -1f
        lastSweepProgress = -1f
        lastDiscPlaying = false
        lastDiscTrackKey = ""
        lastTrackKeyForDisc = ""
        trackDiscSettleUntilMs = 0L
        lastDiscAngleDeg = 0f
        lastDiscAngleUpdateMs = 0L
        wasDiscSpinning = false
        cachedFocusJsonKey = ""
        cachedFocusAodTitle = ""
        cachedFocusJsonPair = null
        cachedFocusSubLabel = ""
        cachedFocusRightIconKey = PIC_WAVE
        cachedFocusRightIcon = null
        prevSlotPrevBmp = null
        prevSlotNextBmp = null
        prevSlotActiveStaticBmp = null
        lastRenderSnapshot = null
        nextSliceWakeupPosMs = Long.MAX_VALUE
        cachedLineSliceKey = ""
        cachedLineMultiResult = null
        lastStageLineSig = ""
        lastStageIdxForLine = -1
        compatDiscFlipperChild = 1
        lastStageStartElapsedMs = 0L
        lastStageTargetDurMs = 0L
        synchronized(sliceCropPoolLock) {
            sliceCropPool.clear()
            lastPassSliceCropBitmaps.clear()
        }
        LyricIslandBitmapRenderer.clearCache()
    }

    private fun scheduleSweepLoop(@Suppress("UNUSED_PARAMETER") delayMs: Long = 220L) {
        // M3.6: sweep 120fps nativo sul RenderThread (1 solo notify() per strofa, zero loop periodico)
        stopSweepLoop()
    }

    private fun stopSweepLoop() {
        isSweepLoopScheduled = false
        sweepHandler.removeCallbacks(sweepRunnable)
    }

    private fun onSweepTick() {
        stopSweepLoop()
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
        suppressWingBanner: Boolean = false,
        lyricPosMs: Long = posMs,
        sliceStageEpoch: Int = 0,
        deferDiscSpin: Boolean = false,
        activeVocalFrame: ActiveVocalFrame? = null,
        isSliceRefill: Boolean = false
    ): Boolean {
        val isScreenOn = powerManager?.isInteractive ?: true
        if (!isScreenOn) return false

        val safeCover = cover?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val wingState: DualWingState
        val theme: ExpandedTwoToneTheme
        val prevText: String
        val currText: String
        val nextText: String
        val fingerprint: RenderFingerprint
        val anchorBaseMs: Long
        val chronoChanged: Boolean
        val canSpinDisc: Boolean
        val cleanReinflateReason: String?
        val isInitialCleanInflate: Boolean
        val trackChangedForNotify: Boolean
        val playingChangedForNotify: Boolean
        val lyricLineChangedForNotify: Boolean
        val discSpinChangedForNotify: Boolean
        val hasActiveLyric = AppPreferences.showLyricsOnPill.value && !currentLine?.fullText.isNullOrBlank()
        try {
            synchronized(renderLock) {
                cleanReinflateReason = pendingCleanReinflateReason.also { pendingCleanReinflateReason = null }
                if (cleanReinflateReason != null) {
                    prepareForCleanReinflateLocked()
                }
                isInitialCleanInflate = lastCleanInflateElapsedMs <= 0L && lastPublishedFingerprint == null
                wingState = computeDualWingState(
                    title = title,
                    artist = artist,
                    isPlaying = isPlaying,
                    posMs = posMs,
                    durationMs = durationMs,
                    audioCodecBadge = visibleAudioBadge(audioCodecBadge),
                    audioSpecBadge = visibleAudioBadge(audioSpecBadge),
                    forcePhase3Flash = forcePhase3Flash,
                    suppressWingBanner = suppressWingBanner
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
                if (lastPublishedFingerprint?.trackKey != trackKey) {
                    lastPublishedChronoBaseMs = Long.MIN_VALUE
                    lastPublishedTimerPosMs = 0L
                    lastPublishedTimerElapsedMs = 0L
                }
                val nowElapsed = SystemClock.elapsedRealtime()
                onTrackDiscCheckLocked(trackKey, nowElapsed)
                canSpinDisc = isPlaying && !deferDiscSpin && nowElapsed >= trackDiscSettleUntilMs
                val currentPosMs = posMs.coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
                anchorBaseMs = nowElapsed - currentPosMs
                chronoChanged = lastPublishedFingerprint?.trackKey != trackKey ||
                    lastPublishedFingerprint?.isPlaying != isPlaying ||
                    (lastPublishedChronoBaseMs != Long.MIN_VALUE && abs(anchorBaseMs - lastPublishedChronoBaseMs) > 950L)
                val inActiveLyricSweep = isPlaying && hasSyncedLyrics && currentLine != null && currText != "•  •  •"
                val expectedPosMs = if (lastPublishedFingerprint?.isPlaying == true && lastPublishedTimerElapsedMs > 0L) {
                    lastPublishedTimerPosMs + (nowElapsed - lastPublishedTimerElapsedMs)
                } else {
                    lastPublishedTimerPosMs
                }
                val timerDriftedOrSeeked = lastPublishedTimerElapsedMs <= 0L || abs(currentPosMs - expectedPosMs) > 1500L
                val visibleTimerText = if (isPlaying) {
                    val win = currentPosMs / TIMER_WINDOW_MS
                    if (timerDriftedOrSeeked) "S_${currentPosMs / 1000L}" else "W_$win"
                } else {
                    "P_${formatElapsedDuration(currentPosMs, 0L)}"
                }
                val adaptiveKey = if (activeVocalFrame != null && (activeVocalFrame.hasOverlap || activeVocalFrame.isOnlySecondaryOrDuet)) {
                    "${activeVocalFrame.primaryIndex}|${activeVocalFrame.duetIndex}|${activeVocalFrame.backgroundIndex}"
                } else {
                    ""
                }
                val hyperOs3CompatActive = AppPreferences.isHyperOs3CompatActive(context)
                val effectiveCooldownMs = resolveEffectiveNotifyCooldownMs(
                    hyperOs3CompatActive = hyperOs3CompatActive,
                    notifyCountLastMin = Pill7901Diagnostics.state.value.notifyCountLastMin
                )
                val compatStepBucket = if (hyperOs3CompatActive && isPlaying) {
                    nowElapsed / effectiveCooldownMs
                } else {
                    0L
                }
                val anchorLineForFingerprint = activeVocalFrame?.primary ?: activeVocalFrame?.secondaryOrDuet ?: currentLine
                fingerprint = RenderFingerprint(
                    trackKey = trackKey,
                    prevLyric = prevText,
                    currentLyric = currText,
                    nextLyric = nextText,
                    isPlaying = isPlaying,
                    outputPillText = outputPillInfo.text,
                    chronometerAnchorBucket = 0L,
                    ringProgressStep = if (inActiveLyricSweep) 0 else ringProgress / 10,
                    blurIntensity = AppPreferences.pillBlurIntensity.value,
                    sliceStageEpoch = sliceStageEpoch,
                    visibleTimerText = visibleTimerText,
                    deferDiscSpin = deferDiscSpin,
                    canSpinDisc = canSpinDisc,
                    adaptiveVocalKey = adaptiveKey,
                    themeColorKey = theme.activeLyricColor xor theme.accentColor,
                    hyperOs3CompatActive = hyperOs3CompatActive,
                    compatStepBucket = compatStepBucket,
                    currentLineStartMs = anchorLineForFingerprint?.startMs ?: Long.MIN_VALUE
                )
                if (cleanReinflateReason == null && fingerprint == lastPublishedFingerprint) return false

                trackChangedForNotify = lastPublishedFingerprint?.trackKey != fingerprint.trackKey
                playingChangedForNotify = lastPublishedFingerprint?.isPlaying != fingerprint.isPlaying
                lyricLineChangedForNotify = lastPublishedFingerprint?.currentLyric != fingerprint.currentLyric ||
                    lastPublishedFingerprint?.currentLineStartMs != fingerprint.currentLineStartMs ||
                    lastPublishedFingerprint?.adaptiveVocalKey != fingerprint.adaptiveVocalKey
                discSpinChangedForNotify = lastPublishedFingerprint?.canSpinDisc != fingerprint.canSpinDisc
                val bypassCooldown = cleanReinflateReason != null ||
                    trackChangedForNotify ||
                    playingChangedForNotify ||
                    lyricLineChangedForNotify ||
                    discSpinChangedForNotify ||
                    suppressWingBanner
                val requiredCooldownMs = resolveCooldownForPublish(
                    effectiveCooldownMs = effectiveCooldownMs,
                    isSliceRefill = isSliceRefill,
                    bypassCooldown = bypassCooldown
                )
                if (requiredCooldownMs > 0L && lastSubmitElapsedMs > 0L && (nowElapsed - lastSubmitElapsedMs) < requiredCooldownMs) {
                    Pill7901Diagnostics.recordSkippedByCooldown(nowElapsed)
                    return false
                }
            }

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

            val losslessBadgeText = formatLosslessBadge(visibleAudioBadge(audioCodecBadge), visibleAudioBadge(audioSpecBadge))
            val forceCleanReinflate = cleanReinflateReason != null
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
                    suppressWingBanner = suppressWingBanner,
                    currentLine = currentLine,
                    anchorBaseMs = anchorBaseMs,
                    lyricPosMs = lyricPosMs,
                    deferDiscSpin = deferDiscSpin,
                    activeVocalFrame = activeVocalFrame
                ),
                deferUntilSelected = !isPlaying && hasLiveMatch && selectedNow == "football",
                immediate = forceCleanReinflate || trackChangedForNotify || playingChangedForNotify || lyricLineChangedForNotify || discSpinChangedForNotify,
                forceCleanReinflate = forceCleanReinflate
            )
            synchronized(renderLock) {
                val submittedAt = SystemClock.elapsedRealtime()
                lastPublishedFingerprint = fingerprint
                lastSubmitElapsedMs = submittedAt
                lastPublishedChronoBaseMs = anchorBaseMs
                lastPublishedTimerPosMs = posMs.coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
                lastPublishedTimerElapsedMs = submittedAt
                if (forceCleanReinflate || isInitialCleanInflate) {
                    lastCleanInflateElapsedMs = submittedAt
                    Pill7901Diagnostics.recordCleanReinflate(
                        nowElapsedMs = submittedAt,
                        reason = cleanReinflateReason ?: "initial"
                    )
                }
                Pill7901Diagnostics.recordNotifySubmitted(
                    nowElapsedMs = submittedAt,
                    canSpinDisc = canSpinDisc,
                    trackTitle = cleanTitle
                )
            }
            stopSweepLoop()
            return true
        } catch (t: Throwable) {
            Log.e("HyperIslandNotifier", "Notification update failed: ${t.message}", t)
            return false
        }
    }

    fun cancel() {
        synchronized(renderLock) {
            stopSweepLoop()
            lastFullStateKey = ""
            lastPublishedFingerprint = null
            lastSubmitElapsedMs = 0L
            lastPublishedChronoBaseMs = Long.MIN_VALUE
            lastPublishedTimerPosMs = 0L
            lastPublishedTimerElapsedMs = 0L
            lastLyricSignature = ""
            lastSweepCursorX = -1f
            lastSweepProgress = -1f
            lastStageLineSig = ""
            lastStageIdxForLine = -1
            lastStageStartElapsedMs = 0L
            lastStageTargetDurMs = 0L
            cachedLineSliceKey = ""
            cachedLineMultiResult = null
            lastDiscPlaying = false
            lastDiscTrackKey = ""
            lastTrackKeyForDisc = ""
            trackDiscSettleUntilMs = 0L
            lastDiscAngleDeg = 0f
            lastDiscAngleUpdateMs = 0L
            wasDiscSpinning = false
            lastCleanInflateElapsedMs = 0L
            pendingCleanReinflateReason = null
            nextSliceWakeupPosMs = Long.MAX_VALUE
            lastRenderSnapshot = null
            synchronized(sliceCropPoolLock) {
                sliceCropPool.clear()
                lastPassSliceCropBitmaps.clear()
            }
        }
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
        val strokeW = 15f
        val pad = 10f
        val oval = RectF(pad, pad, size - pad, size - pad)

        // Colore dominante della copertina potenziato in HSV (S >= 0.78, V >= 0.90) con alpha 255
        val activeHsv = FloatArray(3)
        Color.colorToHSV(dominantColor, activeHsv)
        if (activeHsv[1] > 0.08f) {
            activeHsv[1] = activeHsv[1].coerceAtLeast(0.78f)
        }
        activeHsv[2] = activeHsv[2].coerceAtLeast(0.90f)
        val activeArcColor = Color.HSVToColor(255, activeHsv)

        // Traccia di sfondo dello stesso colore dominante ben leggibile (alpha = 110)
        val trackHsv = floatArrayOf(
            activeHsv[0],
            activeHsv[1] * 0.75f,
            (activeHsv[2] * 0.52f).coerceIn(0.36f, 0.52f)
        )
        val trackBase = Color.HSVToColor(255, trackHsv)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, Color.red(trackBase), Color.green(trackBase), Color.blue(trackBase))
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawOval(oval, trackPaint)

        val clampedFrac = progressFraction.coerceIn(0f, 1f)
        val sweepDeg = if (clampedFrac <= 0f) 10f else (clampedFrac * 360f).coerceIn(14f, 360f)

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
        val assets = VinylAssets(baseDisc = baseDisc, icon = discIcon)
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

    private fun rotateDiscBitmap(source: Bitmap, angleDeg: Float): Bitmap {
        if (angleDeg % 360f == 0f) return source
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val slot = rotatedDiscPoolCursor
        rotatedDiscPoolCursor = (rotatedDiscPoolCursor + 1) % ROTATED_DISC_POOL_SIZE
        val existing = rotatedDiscPool[slot]
        val out = if (existing != null && !existing.isRecycled && existing.width == w && existing.height == h) {
            existing.eraseColor(Color.TRANSPARENT)
            existing
        } else {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                rotatedDiscPool[slot] = it
            }
        }
        discRotateCanvas.setBitmap(out)
        discRotateCanvas.save()
        discRotateCanvas.rotate(angleDeg, w / 2f, h / 2f)
        discRotateCanvas.drawBitmap(source, 0f, 0f, bitmapFilterPaint)
        discRotateCanvas.restore()
        discRotateCanvas.setBitmap(null)
        return out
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
        val size = 96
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
