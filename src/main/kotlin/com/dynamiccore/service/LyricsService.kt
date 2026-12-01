package com.dynamiccore.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log

class LyricsService : Service() {

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Implementazione del servizio LyricsService
        Log.d("LyricsService", "Service started")
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d("LyricsService", "Service destroyed")
    }
}
