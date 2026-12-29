package com.bitchord.island

import android.graphics.Bitmap
import androidx.compose.ui.graphics.toArgb
import java.util.concurrent.CopyOnWriteArraySet

data class AutoLyricsState(
    val trackKey: String,
    val lineIndex: Int,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val positionMs: Long,
    val isPlaying: Boolean,
    val prev2: String,
    val prev1: String,
    val curr: String,
    val next1: String,
    val next2: String,
    val cover: Bitmap?,
    val palette: CoverPalette,
    val accentColor: Int = palette.accent.toArgb(),
    val coverUri: String? = null
) {
    val prevLine: String get() = prev1
    val currentLine: String get() = curr
    val nextLine1: String get() = next1
    val nextLine2: String get() = next2
}

object AutoLyricsBridge {

    @Volatile
    var currentState: AutoLyricsState? = null
        private set

    @Volatile
    var isAutoConnected: Boolean = false
        private set

    @Volatile
    var activeWidgetCount: Int = 0
        private set

    private val listeners = CopyOnWriteArraySet<(AutoLyricsState?) -> Unit>()

    @Volatile
    private var consumerStateListener: (() -> Unit)? = null

    fun registerListener(cb: (AutoLyricsState?) -> Unit) {
        listeners.add(cb)
        currentState?.let(cb)
    }

    fun unregisterListener(cb: (AutoLyricsState?) -> Unit) {
        listeners.remove(cb)
    }

    fun setConsumerStateListener(cb: (() -> Unit)?) {
        consumerStateListener = cb
    }

    fun setAutoConnected(connected: Boolean) {
        if (isAutoConnected == connected) return
        isAutoConnected = connected
        consumerStateListener?.invoke()
    }

    fun setActiveWidgetCount(count: Int) {
        val safeCount = count.coerceAtLeast(0)
        if (activeWidgetCount == safeCount) return
        activeWidgetCount = safeCount
        consumerStateListener?.invoke()
    }

    fun hasExternalConsumer(): Boolean = isAutoConnected || activeWidgetCount > 0

    fun shouldKeepBackgroundTickerAlive(
        isPlaying: Boolean,
        isScreenOn: Boolean,
        isCarMode: Boolean,
        autoConnected: Boolean = isAutoConnected,
        hasActiveWidgets: Boolean = activeWidgetCount > 0
    ): Boolean {
        if (!isPlaying) return false
        if (isScreenOn || isCarMode) return true
        return autoConnected || hasActiveWidgets
    }

    fun publish(state: AutoLyricsState) {
        currentState = state
        for (cb in listeners) {
            cb.invoke(state)
        }
    }

    fun clear() {
        currentState = null
        for (cb in listeners) {
            cb.invoke(null)
        }
    }

    internal fun resetForTests() {
        currentState = null
        isAutoConnected = false
        activeWidgetCount = 0
        listeners.clear()
        consumerStateListener = null
    }
}
