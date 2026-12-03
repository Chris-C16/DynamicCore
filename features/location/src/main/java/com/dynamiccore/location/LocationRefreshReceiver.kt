package com.dynamiccore.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class LocationRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        LocationPollingService.refreshNow(context)
    }
}
