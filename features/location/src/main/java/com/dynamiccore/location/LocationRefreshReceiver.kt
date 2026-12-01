package com.dynamiccore.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class LocationRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val refresh = Intent(context, LocationPollingService::class.java)
            .setAction(LocationPollingService.ACTION_REFRESH)
        ContextCompat.startForegroundService(context, refresh)
    }
}
