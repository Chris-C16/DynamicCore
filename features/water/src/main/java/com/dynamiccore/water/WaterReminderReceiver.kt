package com.dynamiccore.water

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dynamiccore.core.DynamicCoreControlStore

class WaterReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        DynamicCoreControlStore.init(appCtx)
        if (!DynamicCoreControlStore.isModuleEnabled(appCtx, "water")) {
            WaterIslandNotifier(appCtx).cancelReminder()
            WaterReminderScheduler.cancel(appCtx)
            return
        }
        when (intent?.action) {
            ACTION_ADD_WATER -> {
                val amountMl = intent.getIntExtra(EXTRA_AMOUNT_ML, DEFAULT_ACTION_AMOUNT_ML)
                if (amountMl !in 1..WaterPreferences.MAX_SINGLE_INTAKE_ML) return
                val preferences = WaterPreferences(appCtx)
                val snapshot = preferences.addIntake(amountMl)
                WaterIslandNotifier(appCtx).completeReminderAndAutoDismiss(snapshot, amountMl)
                WaterReminderScheduler.reschedule(appCtx)
            }

            ACTION_SNOOZE -> {
                WaterIslandNotifier(appCtx).cancelReminder()
                WaterReminderScheduler.snooze(appCtx)
            }

            ACTION_DISMISS -> {
                WaterIslandNotifier(appCtx).cancelReminder()
            }
        }
    }

    companion object {
        const val ACTION_ADD_WATER = "com.dynamiccore.water.action.ADD_WATER"
        const val ACTION_SNOOZE = "com.dynamiccore.water.action.SNOOZE"
        const val ACTION_DISMISS = "com.dynamiccore.water.action.DISMISS"
        const val EXTRA_AMOUNT_ML = "com.dynamiccore.water.extra.AMOUNT_ML"
        const val DEFAULT_ACTION_AMOUNT_ML = 250
    }
}