package com.bitchord.island

import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

class LyricsPlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            AppPreferences.installCrashLogger(this)
        } catch (_: Throwable) {
        }
        try {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            )
        } catch (_: Throwable) {
        }
        super.onCreate(savedInstanceState)
        try {
            window.setBackgroundDrawable(ColorDrawable(0xFF07070C.toInt()))
        } catch (_: Throwable) {
        }
        try {
            AppPreferences.init(this)
        } catch (_: Throwable) {
        }
        applyWindowFrameRate(this, AppPreferences.targetFps.value.fps)

        setContent {
            MaterialTheme {
                val font = rememberDynamicFont()
                val targetFps by AppPreferences.targetFps.collectAsState()

                BindFrameRateLock(targetFps)

                LiquidGlassLyricsPlayerScreen(
                    font = font,
                    showCloseButton = true,
                    onClose = { finish() },
                    onPlayPause = { BitChordListenerService.dispatchPlayPause(this@LyricsPlayerActivity) },
                    onNext = { BitChordListenerService.dispatchNext(this@LyricsPlayerActivity) },
                    onPrevious = { BitChordListenerService.dispatchPrevious(this@LyricsPlayerActivity) },
                    onSeekTo = { posMs -> BitChordListenerService.dispatchSeekTo(this@LyricsPlayerActivity, posMs) },
                    onSyncMinus = {
                        val next = (AppPreferences.defaultSyncOffsetMs.value - 500L).coerceIn(-5000L, 5000L)
                        AppPreferences.setDefaultSyncOffsetMs(this@LyricsPlayerActivity, next)
                        LyricsPlaybackStore.syncOffsetMs.value = next
                        BitChordListenerService.forceRepublishIfConnected(this@LyricsPlayerActivity)
                    },
                    onSyncPlus = {
                        val next = (AppPreferences.defaultSyncOffsetMs.value + 500L).coerceIn(-5000L, 5000L)
                        AppPreferences.setDefaultSyncOffsetMs(this@LyricsPlayerActivity, next)
                        LyricsPlaybackStore.syncOffsetMs.value = next
                        BitChordListenerService.forceRepublishIfConnected(this@LyricsPlayerActivity)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyWindowFrameRate(this, AppPreferences.targetFps.value.fps)
        BitChordListenerService.ensureConnected(this, forceRepublish = false)
    }
}
