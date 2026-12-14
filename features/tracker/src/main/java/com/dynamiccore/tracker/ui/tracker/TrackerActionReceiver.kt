package com.dynamiccore.tracker.ui.tracker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.tracker.data.tracker.TrackerPreferences

class TrackerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        if (!DynamicCoreControlStore.isModuleEnabled(appCtx, "tracker")) return
        val itemId = intent?.getStringExtra(EXTRA_ITEM_ID)

        val updated = when (intent?.action) {
            ACTION_INCREMENT -> TrackerPreferences.increment(appCtx, itemId)
            ACTION_DECREMENT -> TrackerPreferences.decrement(appCtx, itemId)
            ACTION_RESET -> TrackerPreferences.reset(appCtx, itemId)
            else -> return
        }
        TrackerIslandNotifier(appCtx).publishTracker(updated)
    }

    companion object {
        const val ACTION_INCREMENT = "com.dynamiccore.tracker.action.INCREMENT"
        const val ACTION_DECREMENT = "com.dynamiccore.tracker.action.DECREMENT"
        const val ACTION_RESET = "com.dynamiccore.tracker.action.RESET"
        const val EXTRA_ITEM_ID = "com.dynamiccore.tracker.extra.ITEM_ID"
    }
}
