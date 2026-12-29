package com.bitchord.island

import android.graphics.Bitmap
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    const val POSITION_DEDUP_BUCKET_MS: Long = 250L

    private val publishLock = Any()

    @Volatile
    var currentState: AutoLyricsState? = null
        private set

    private val _stateFlow = MutableStateFlow<AutoLyricsState?>(null)
    val stateFlow: StateFlow<AutoLyricsState?> = _stateFlow.asStateFlow()

    @Volatile
    var isAutoConnected: Boolean = false
        private set

    @Volatile
    var activeWidgetCount: Int = 0
        private set

    val hasActiveWidgets: Boolean
        get() = activeWidgetCount > 0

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

    fun hasExternalConsumer(): Boolean = isAutoConnected || hasActiveWidgets

    fun shouldKeepBackgroundTickerAlive(
        isPlaying: Boolean,
        isScreenOn: Boolean,
        isCarMode: Boolean,
        autoConnected: Boolean = isAutoConnected,
        hasActiveWidgets: Boolean = this.hasActiveWidgets
    ): Boolean {
        if (!isPlaying) return false
        if (isScreenOn || isCarMode) return true
        return autoConnected || hasActiveWidgets
    }

    internal fun shouldEmitSnapshot(previous: AutoLyricsState?, incoming: AutoLyricsState): Boolean {
        if (previous == null) return true
        if (previous.trackKey != incoming.trackKey) return true
        if (previous.lineIndex != incoming.lineIndex) return true
        if (previous.isPlaying != incoming.isPlaying) return true
        if (previous.curr != incoming.curr) return true
        if (previous.prev1 != incoming.prev1 || previous.prev2 != incoming.prev2) return true
        if (previous.next1 != incoming.next1 || previous.next2 != incoming.next2) return true
        if (previous.title != incoming.title || previous.artist != incoming.artist) return true
        if (previous.durationMs != incoming.durationMs) return true
        if (previous.accentColor != incoming.accentColor) return true
        if (previous.coverUri != incoming.coverUri) return true
        if (previous.cover !== incoming.cover) return true
        val prevBucket = previous.positionMs.coerceAtLeast(0L) / POSITION_DEDUP_BUCKET_MS
        val nextBucket = incoming.positionMs.coerceAtLeast(0L) / POSITION_DEDUP_BUCKET_MS
        return prevBucket != nextBucket
    }

    fun publish(state: AutoLyricsState) {
        publish(state, force = false)
    }

    fun publish(state: AutoLyricsState, force: Boolean) {
        val shouldNotify = synchronized(publishLock) {
            if (!force && !shouldEmitSnapshot(currentState, state)) {
                false
            } else {
                currentState = state
                _stateFlow.value = state
                true
            }
        }
        if (!shouldNotify) return
        for (cb in listeners) {
            cb.invoke(state)
        }
    }

    fun clear() {
        val hadState = synchronized(publishLock) {
            val prev = currentState
            currentState = null
            _stateFlow.value = null
            prev != null
        }
        if (!hadState) return
        for (cb in listeners) {
            cb.invoke(null)
        }
    }

    internal fun resetForTests() {
        synchronized(publishLock) {
            currentState = null
            _stateFlow.value = null
        }
        isAutoConnected = false
        activeWidgetCount = 0
        listeners.clear()
        consumerStateListener = null
    }
}
