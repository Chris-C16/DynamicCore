package com.livematch.island.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.livematch.island.engine.MatchStateRepository

class MatchActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PREV_MATCH = "com.livematch.island.action.PREV_MATCH"
        const val ACTION_NEXT_MATCH = "com.livematch.island.action.NEXT_MATCH"
        const val ACTION_CLOSE_MATCH = "com.livematch.island.action.CLOSE_MATCH"
        const val ACTION_DISMISS_GOAL = "com.livematch.island.action.DISMISS_GOAL"
        const val EXTRA_MATCH_ID = "extra_match_id"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        MatchStateRepository.init(context)
        when (action) {
            ACTION_PREV_MATCH -> {
                MatchStateRepository.cycleActiveMatch(step = -1)
                publishCurrentMatch(context)
            }
            ACTION_NEXT_MATCH -> {
                MatchStateRepository.cycleActiveMatch(step = 1)
                publishCurrentMatch(context)
            }
            ACTION_DISMISS_GOAL -> {
                val matchId = intent.getStringExtra(EXTRA_MATCH_ID)
                if (MatchStateRepository.dismissActiveAlert(matchId)) {
                    publishCurrentMatch(context)
                }
            }
            ACTION_CLOSE_MATCH -> {
                val matchId = intent.getStringExtra(EXTRA_MATCH_ID)
                if (!matchId.isNullOrBlank()) {
                    MatchStateRepository.removeMatch(matchId)
                } else {
                    MatchStateRepository.clearAllMatches()
                }
                MatchIslandForegroundService.syncNow(context, forceFloat = false)
            }
        }
    }

    private fun publishCurrentMatch(context: Context) {
        val matches = MatchStateRepository.getSnapshotMatches()
        val activeMatch = MatchStateRepository.getActiveMatch() ?: return
        MatchIslandNotifier(context).notifyInstantResetSync(
            match = activeMatch,
            totalMatchCount = matches.size
        )
        MatchIslandForegroundService.syncNow(
            context = context,
            forceFloat = false,
            forceNotify = true
        )
    }
}
