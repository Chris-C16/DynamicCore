package com.bitchord.island

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import kotlin.math.min

/**
 * Live Lyrics Widget 1:1 usable both in Android Auto 18.3+ Dashboard Widgets
 * and on the phone Home Screen.
 */
class AutoLyricsWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val TAG = "AutoLyrics"
        const val ACTION_WIDGET_PLAY_PAUSE = "com.bitchord.island.ACTION_WIDGET_PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "com.bitchord.island.ACTION_WIDGET_NEXT"
        const val ACTION_WIDGET_PREVIOUS = "com.bitchord.island.ACTION_WIDGET_PREVIOUS"

        private const val REQUEST_CODE_PREV = 4101
        private const val REQUEST_CODE_PLAY_PAUSE = 4102
        private const val REQUEST_CODE_NEXT = 4103

        private const val PROGRESS_TICK_MS = 1000L
        private const val BG_WIDTH_PX = 400
        private const val BG_HEIGHT_PX = 300
        private const val BG_CORNER_RADIUS_PX = 36f
        private const val COVER_SIZE_PX = 156
        private const val COVER_CORNER_RADIUS_PX = 24f

        private val mainHandler = Handler(Looper.getMainLooper())
        private val renderLock = Any()

        @Volatile
        private var appContextRef: Context? = null

        @Volatile
        private var isProgressTickerRunning = false

        @Volatile
        private var lastRenderedRenderKey: String = ""

        private var cachedBgCoverId: Int = 0
        private var cachedBgAccent: Int = 0
        private var cachedBgBitmap: Bitmap? = null

        private var cachedCoverId: Int = 0
        private var cachedCoverBitmap: Bitmap? = null

        private val progressTickRunnable = object : Runnable {
            override fun run() {
                val ctx = appContextRef
                if (ctx == null || !isProgressTickerRunning) return
                val state = AutoLyricsBridge.currentState
                if (state == null || !state.isPlaying || !hasActiveWidgets(ctx)) {
                    isProgressTickerRunning = false
                    return
                }
                val livePosMs = LyricsPlaybackStore.rawPositionMs().coerceAtLeast(state.positionMs)
                pushUpdateInternal(ctx, state.copy(positionMs = livePosMs), force = false)
                mainHandler.postDelayed(this, PROGRESS_TICK_MS)
            }
        }

        fun activeWidgetIds(context: Context): IntArray {
            val appCtx = context.applicationContext
            return runCatching {
                val manager = AppWidgetManager.getInstance(appCtx)
                manager.getAppWidgetIds(ComponentName(appCtx, AutoLyricsWidgetProvider::class.java))
            }.getOrDefault(IntArray(0))
        }

        fun activeWidgetCount(context: Context): Int {
            val count = activeWidgetIds(context).size
            AutoLyricsBridge.setActiveWidgetCount(count)
            return count
        }

        fun hasActiveWidgets(context: Context): Boolean = activeWidgetCount(context) > 0

        fun onLyricsStateUpdated(context: Context, state: AutoLyricsState?) {
            val appCtx = context.applicationContext
            appContextRef = appCtx
            val count = activeWidgetCount(appCtx)
            if (count <= 0) {
                stopProgressTicker()
                return
            }
            pushUpdateInternal(appCtx, state, force = true)
            if (state != null && state.isPlaying) {
                startProgressTicker(appCtx)
            } else {
                stopProgressTicker()
            }
        }

        private fun startProgressTicker(context: Context) {
            appContextRef = context.applicationContext
            if (isProgressTickerRunning) return
            isProgressTickerRunning = true
            mainHandler.removeCallbacks(progressTickRunnable)
            mainHandler.postDelayed(progressTickRunnable, PROGRESS_TICK_MS)
        }

        private fun stopProgressTicker() {
            isProgressTickerRunning = false
            mainHandler.removeCallbacks(progressTickRunnable)
        }

        private fun pushUpdateInternal(
            context: Context,
            state: AutoLyricsState?,
            force: Boolean
        ) {
            val ids = activeWidgetIds(context)
            AutoLyricsBridge.setActiveWidgetCount(ids.size)
            if (ids.isEmpty()) {
                stopProgressTicker()
                return
            }

            val secBucket = (state?.positionMs ?: 0L) / 1000L
            val coverId = System.identityHashCode(state?.cover)
            val renderKey = if (state == null) {
                "IDLE"
            } else {
                "${state.trackKey}|${state.lineIndex}|${state.isPlaying}|$secBucket|" +
                    "${state.prev1}|${state.curr}|${state.next1}|${state.next2}|$coverId|${state.accentColor}"
            }
            if (!force && renderKey == lastRenderedRenderKey) return
            lastRenderedRenderKey = renderKey

            val manager = AppWidgetManager.getInstance(context)
            var fullViews: RemoteViews? = null
            var compactViews: RemoteViews? = null
            for (widgetId in ids) {
                val options = runCatching { manager.getAppWidgetOptions(widgetId) }.getOrNull()
                val mode = resolveWidgetLayoutMode(options)
                val views = when (mode) {
                    AutoLyricsAutoPolicy.WidgetLayoutMode.FULL -> {
                        fullViews ?: buildRemoteViews(context, state, mode).also { fullViews = it }
                    }
                    AutoLyricsAutoPolicy.WidgetLayoutMode.COMPACT -> {
                        compactViews ?: buildRemoteViews(context, state, mode).also { compactViews = it }
                    }
                }
                runCatching {
                    manager.updateAppWidget(widgetId, views)
                }
            }
            if (force) {
                Log.d(
                    TAG,
                    "widgetPush lineIndex=${state?.lineIndex ?: -1} playing=${state?.isPlaying ?: false} " +
                        "autoConnected=${AutoLyricsBridge.isAutoConnected} widgetCount=${ids.size}"
                )
            }
        }

        private fun resolveWidgetLayoutMode(options: Bundle?): AutoLyricsAutoPolicy.WidgetLayoutMode {
            if (options == null) return AutoLyricsAutoPolicy.WidgetLayoutMode.FULL
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            return AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp, minHeightDp)
        }

        private fun buildRemoteViews(
            context: Context,
            state: AutoLyricsState?,
            layoutMode: AutoLyricsAutoPolicy.WidgetLayoutMode = AutoLyricsAutoPolicy.WidgetLayoutMode.FULL
        ): RemoteViews {
            val layoutRes = when (layoutMode) {
                AutoLyricsAutoPolicy.WidgetLayoutMode.FULL -> R.layout.widget_auto_lyrics
                AutoLyricsAutoPolicy.WidgetLayoutMode.COMPACT -> R.layout.widget_auto_lyrics_compact
            }
            val views = RemoteViews(context.packageName, layoutRes)

            // Dynamic cover-derived soft radial/linear rounded background
            val bgBitmap = getOrCreateBackgroundBitmap(state?.cover, state?.accentColor ?: 0xFF8C52FF.toInt())
            views.setImageViewBitmap(R.id.widget_bg_gradient, bgBitmap)

            // Album cover (rounded square)
            val roundedCover = getOrCreateRoundedCoverBitmap(state?.cover)
            if (roundedCover != null) {
                views.setImageViewBitmap(R.id.widget_cover, roundedCover)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.widget_auto_lyrics_cover_placeholder)
            }

            // Header metadata
            val titleText = state?.title?.trim().takeUnless { it.isNullOrEmpty() } ?: "BitChord Live Lyrics"
            val artistText = state?.artist?.trim().takeUnless { it.isNullOrEmpty() }
                ?: AutoLyricsAutoPolicy.WIDGET_IDLE_SUBTITLE
            views.setTextViewText(R.id.widget_title, titleText)
            views.setTextViewText(R.id.widget_artist, artistText)

            // Lyrics block (flat vector play icon instead of emoji ▶)
            val lines = AutoLyricsAutoPolicy.formatWidgetLines(state)
            views.setViewVisibility(
                R.id.widget_lyric_active_icon,
                if (lines.showActiveIndicator) View.VISIBLE else View.GONE
            )
            views.setTextViewText(R.id.widget_lyric_active, lines.activeLine)

            views.setTextViewText(R.id.widget_lyric_next1, lines.nextLine1)
            views.setViewVisibility(
                R.id.widget_lyric_next1,
                if (lines.nextLine1.isNotEmpty()) View.VISIBLE else View.GONE
            )

            if (layoutMode == AutoLyricsAutoPolicy.WidgetLayoutMode.FULL) {
                views.setTextViewText(R.id.widget_lyric_prev, lines.prevLine)
                views.setViewVisibility(
                    R.id.widget_lyric_prev,
                    if (lines.prevLine.isNotEmpty()) View.VISIBLE else View.GONE
                )

                views.setTextViewText(R.id.widget_lyric_next2, lines.nextLine2)
                views.setViewVisibility(
                    R.id.widget_lyric_next2,
                    if (lines.nextLine2.isNotEmpty()) View.VISIBLE else View.GONE
                )
            }

            // Playback controls
            val isPlaying = state?.isPlaying == true
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                buildActionPendingIntent(context, ACTION_WIDGET_PREVIOUS, REQUEST_CODE_PREV)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                buildActionPendingIntent(context, ACTION_WIDGET_PLAY_PAUSE, REQUEST_CODE_PLAY_PAUSE)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                buildActionPendingIntent(context, ACTION_WIDGET_NEXT, REQUEST_CODE_NEXT)
            )

            // Progress bar & elapsed / total labels
            val posMs = state?.positionMs ?: 0L
            val durMs = state?.durationMs ?: 0L
            val progressPermille = AutoLyricsAutoPolicy.computeProgressPermille(posMs, durMs)
            views.setProgressBar(R.id.widget_progress, 1000, progressPermille, false)
            views.setTextViewText(R.id.widget_time_elapsed, AutoLyricsAutoPolicy.formatTimeMs(posMs))
            views.setTextViewText(
                R.id.widget_time_total,
                AutoLyricsAutoPolicy.formatWidgetProgressRight(posMs, durMs)
            )

            return views
        }

        private fun buildActionPendingIntent(
            context: Context,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, AutoLyricsWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun getOrCreateBackgroundBitmap(cover: Bitmap?, accentColor: Int): Bitmap {
            val coverId = System.identityHashCode(cover)
            synchronized(renderLock) {
                val existing = cachedBgBitmap
                if (existing != null && cachedBgCoverId == coverId && cachedBgAccent == accentColor) {
                    return existing
                }

                val extracted = AlbumPaletteExtractor.extract(cover)
                val primaryColor = extracted?.bgColor1 ?: darkenWarm(accentColor, 0.34f)
                val secondaryColor = extracted?.bgColor2 ?: darkenWarm(accentColor, 0.16f)

                val bmp = LyricsBitmapPool.shared.acquireFreshOrPooled(
                    BG_WIDTH_PX,
                    BG_HEIGHT_PX,
                    allowPoolReuse = false
                )
                val canvas = Canvas(bmp)
                val w = BG_WIDTH_PX.toFloat()
                val h = BG_HEIGHT_PX.toFloat()
                val bounds = RectF(0f, 0f, w, h)

                val clipPath = Path().apply {
                    addRoundRect(bounds, BG_CORNER_RADIUS_PX, BG_CORNER_RADIUS_PX, Path.Direction.CW)
                }
                canvas.save()
                canvas.clipPath(clipPath)

                // Base rich dark gradient
                val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        w,
                        h,
                        intArrayOf(
                            blendTowardsDark(primaryColor, 0.38f),
                            blendTowardsDark(secondaryColor, 0.56f),
                            Color.rgb(12, 12, 18)
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(bounds, basePaint)

                // Soft warm radial bloom near top-left (behind album cover)
                val radialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.22f,
                        h * 0.20f,
                        w * 0.85f,
                        intArrayOf(
                            Color.argb(145, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                            Color.argb(56, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(bounds, radialPaint)

                // Contrast-guarantee subtle bottom scrim
                val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        0f,
                        h,
                        intArrayOf(
                            Color.argb(38, 0, 0, 0),
                            Color.argb(64, 0, 0, 0),
                            Color.argb(122, 0, 0, 0)
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(bounds, scrimPaint)
                canvas.restore()

                cachedBgCoverId = coverId
                cachedBgAccent = accentColor
                cachedBgBitmap = bmp
                return bmp
            }
        }

        private fun getOrCreateRoundedCoverBitmap(cover: Bitmap?): Bitmap? {
            if (cover == null || cover.isRecycled || cover.width <= 0 || cover.height <= 0) {
                return null
            }
            val coverId = System.identityHashCode(cover)
            synchronized(renderLock) {
                val existing = cachedCoverBitmap
                if (existing != null && cachedCoverId == coverId) {
                    return existing
                }

                val out = LyricsBitmapPool.shared.acquireFreshOrPooled(
                    COVER_SIZE_PX,
                    COVER_SIZE_PX,
                    allowPoolReuse = false
                )
                val canvas = Canvas(out)
                val dst = RectF(0f, 0f, COVER_SIZE_PX.toFloat(), COVER_SIZE_PX.toFloat())
                val path = Path().apply {
                    addRoundRect(dst, COVER_CORNER_RADIUS_PX, COVER_CORNER_RADIUS_PX, Path.Direction.CW)
                }
                canvas.save()
                canvas.clipPath(path)

                val minDim = min(cover.width, cover.height)
                val left = (cover.width - minDim) / 2
                val top = (cover.height - minDim) / 2
                val src = Rect(left, top, left + minDim, top + minDim)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(cover, src, dst, paint)
                canvas.restore()

                cachedCoverId = coverId
                cachedCoverBitmap = out
                return out
            }
        }

        private fun darkenWarm(color: Int, factor: Float): Int {
            val r = (Color.red(color) * factor).toInt().coerceIn(18, 128)
            val g = (Color.green(color) * factor).toInt().coerceIn(14, 112)
            val b = (Color.blue(color) * factor).toInt().coerceIn(20, 128)
            return Color.rgb(r, g, b)
        }

        private fun blendTowardsDark(color: Int, darkWeight: Float): Int {
            val keep = (1f - darkWeight).coerceIn(0f, 1f)
            val r = (Color.red(color) * keep + 12f * darkWeight).toInt().coerceIn(0, 255)
            val g = (Color.green(color) * keep + 12f * darkWeight).toInt().coerceIn(0, 255)
            val b = (Color.blue(color) * keep + 18f * darkWeight).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        onLyricsStateUpdated(context, AutoLyricsBridge.currentState)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val layoutMode = resolveWidgetLayoutMode(newOptions)
        val views = buildRemoteViews(context, AutoLyricsBridge.currentState, layoutMode)
        runCatching {
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
        Log.d(
            TAG,
            "widgetOptionsChanged id=$appWidgetId mode=$layoutMode " +
                "minW=${newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)} " +
                "minH=${newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)}"
        )
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        activeWidgetCount(context)
        onLyricsStateUpdated(context, AutoLyricsBridge.currentState)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        AutoLyricsBridge.setActiveWidgetCount(0)
        stopProgressTicker()
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        if (!hasActiveWidgets(context)) {
            stopProgressTicker()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        when (action) {
            ACTION_WIDGET_PLAY_PAUSE -> {
                Log.d(TAG, "widgetTap action=PLAY_PAUSE")
                AppPreferences.init(context)
                BitChordListenerService.dispatchPlayPause(context, pendingResult = goAsync())
                return
            }
            ACTION_WIDGET_NEXT -> {
                Log.d(TAG, "widgetTap action=NEXT")
                AppPreferences.init(context)
                BitChordListenerService.dispatchNext(context, pendingResult = goAsync())
                return
            }
            ACTION_WIDGET_PREVIOUS -> {
                Log.d(TAG, "widgetTap action=PREVIOUS")
                AppPreferences.init(context)
                BitChordListenerService.dispatchPrevious(context, pendingResult = goAsync())
                return
            }
        }
        super.onReceive(context, intent)
    }
}
