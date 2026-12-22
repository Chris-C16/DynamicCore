package com.bitchord.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

class MediaActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.bitchord.island.ACTION_TOGGLE_PLAY_PAUSE"
        const val ACTION_NEXT = "com.bitchord.island.ACTION_NEXT"
        const val ACTION_NEXT_TRACK = "com.bitchord.island.ACTION_NEXT_TRACK"
        const val ACTION_PREVIOUS = "com.bitchord.island.ACTION_PREVIOUS"
        const val REQUEST_CODE_PLAY_PAUSE = 2001
        const val REQUEST_CODE_NEXT_TRACK = 2002

        fun dispatchMediaKey(context: Context, keyCode: Int, source: String) {
            val audioManager = context.getSystemService(AudioManager::class.java)
            if (audioManager == null) {
                Log.w("MediaAction", "Level 3 AudioManager unavailable ($source)")
                return
            }
            val now = SystemClock.uptimeMillis()
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
            Log.d("MediaAction", "Level 3 AudioManager.dispatchMediaKeyEvent keyCode=$keyCode ($source)")
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        com.dynamiccore.core.PillDiagnosticLog.log("TAP", "action=$action")
        Log.d("MediaAction", "MediaActionReceiver onReceive action=$action")
        AppPreferences.init(context)

        when (action) {
            ACTION_TOGGLE_PLAY_PAUSE,
            IslandPlaybackReceiver.ACTION_TOGGLE_PLAYBACK -> {
                BitChordListenerService.dispatchPlayPause(context, pendingResult = goAsync())
            }
            ACTION_NEXT,
            ACTION_NEXT_TRACK -> {
                BitChordListenerService.dispatchNext(context, pendingResult = goAsync())
            }
            ACTION_PREVIOUS -> {
                BitChordListenerService.dispatchPrevious(context, pendingResult = goAsync())
            }
        }
    }
}
