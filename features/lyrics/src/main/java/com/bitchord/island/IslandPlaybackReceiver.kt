package com.bitchord.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class IslandPlaybackReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TOGGLE_PLAYBACK = "com.bitchord.island.ACTION_TOGGLE_PLAYBACK"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TOGGLE_PLAYBACK) return
        Log.d("MediaAction", "Legacy IslandPlaybackReceiver onReceive -> forwarding to 3-level dispatcher")
        AppPreferences.init(context)
        BitChordListenerService.dispatchPlayPause(context, pendingResult = goAsync())
    }
}
