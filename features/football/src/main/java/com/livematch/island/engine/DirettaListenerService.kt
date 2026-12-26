package com.livematch.island.engine

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.util.Log
import com.livematch.island.AppPreferences
import com.livematch.island.crests.MatchAutoEnricher
import com.livematch.island.crests.MatchDetailsEnricher
import com.livematch.island.crests.TeamCrestRepository
import com.livematch.island.island.MatchIslandForegroundService
import com.livematch.island.island.MatchIslandNotifier
import com.livematch.island.model.RawNotificationLogEntry
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class FootballNotificationHandler {

    companion object {
        private const val HARD_REBIND_COOLDOWN_MS = 2500L
        private const val STALE_ACTIVE_NOTIFICATION_AGE_MS = 2L * 60L * 60L * 1000L
        private const val CENTRAL_LISTENER_SERVICE = "com.dynamiccore.app.DynamicCoreNotificationListenerService"
        private val NON_GOAL_MARKERS = listOf(
            "giallo", "ammonizione", "ammonito", "ammonita", "yellow card",
            "rosso", "espulsione", "espulso", "espulsa", "red card",
            "annullato", "annullata", "var", "rigore sbagliato", "missed penalty"
        )
        private val REGEX_MINUTE_SCORER = Regex("""(\d{1,3}(?:\+\d+)?['’]\s*[A-ZÀ-ÿ][A-Za-zÀ-ÿ.'\- ]{1,24})""")
        private val REGEX_GOL_DI_SCORER = Regex("""\bGol\s+di\s+([A-ZÀ-ÿ][A-Za-zÀ-ÿ.'\- ]{1,24})""", RegexOption.IGNORE_CASE)

        @Volatile
        private var instance: FootballNotificationHandler? = null

        @Volatile
        private var lastHardRebindMs = 0L

        val isServiceConnected = MutableStateFlow(false)
        private val companionHandler = Handler(Looper.getMainLooper())

        fun isRunning(): Boolean = instance != null && isServiceConnected.value

        fun rescanActiveNotifications(context: Context? = null) {
            val inst = instance
            if (inst != null && isServiceConnected.value) {
                inst.importActiveNotifications()
                if (MatchStateRepository.getSnapshotMatches().isNotEmpty() && context != null) {
                    MatchIslandForegroundService.syncNow(context, forceFloat = false, isCriticalEvent = false)
                }

            } else if (context != null) {
                ensureConnected(context)
            }

        }

        fun isNotificationAccessGranted(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            val expected = android.content.ComponentName(context.packageName, CENTRAL_LISTENER_SERVICE)
            return enabled.split(':').any { android.content.ComponentName.unflattenFromString(it) == expected }
        }

        fun areNotificationsEnabled(context: Context): Boolean {
            val nm = context.getSystemService(NotificationManager::class.java)
            val enabled = nm?.areNotificationsEnabled() ?: true
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                enabled && granted
            } else {
                enabled
            }
        }

        fun isIgnoringBatteryOptimizations(context: Context): Boolean {
            return try {
                val pm = context.getSystemService(PowerManager::class.java)
                pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
            } catch (_: Throwable) {
                false
            }
        }

        fun ensureConnected(context: Context) {
            val appCtx = context.applicationContext
            AppPreferences.init(appCtx)
            if (!isNotificationAccessGranted(appCtx)) return

            val component = android.content.ComponentName(appCtx.packageName, CENTRAL_LISTENER_SERVICE)
            val pm = appCtx.packageManager
            runCatching {
                if (pm.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }

            if (isRunning()) {
                instance?.importActiveNotifications()
                if (MatchStateRepository.getSnapshotMatches().isNotEmpty()) {
                    MatchIslandForegroundService.syncNow(appCtx, forceFloat = false, isCriticalEvent = true)
                }
            } else {
                runCatching { android.service.notification.NotificationListenerService.requestRebind(component) }
                companionHandler.postDelayed({
                    if (!isRunning()) {
                        forceHardRebind(appCtx)
                    }
                }, 450L)
            }
        }

        fun forceHardRebind(context: Context) {
            val appCtx = context.applicationContext
            if (!isNotificationAccessGranted(appCtx)) return
            val now = SystemClock.elapsedRealtime()
            if (lastHardRebindMs != 0L && now - lastHardRebindMs < HARD_REBIND_COOLDOWN_MS) return
            lastHardRebindMs = now

            val component = android.content.ComponentName(appCtx.packageName, CENTRAL_LISTENER_SERVICE)
            val pm = appCtx.packageManager
            runCatching {
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            companionHandler.postDelayed({
                runCatching {
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
                runCatching { android.service.notification.NotificationListenerService.requestRebind(component) }
            }, 180L)
        }
    }

    private val scope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Default +
            CoroutineExceptionHandler { _, t ->
                Log.e("FootballNotifHandler", "Eccezione non gestita in FootballNotificationHandler", t)
            }
    )
    @Volatile
    private var serviceContext: Context? = null
    @Volatile
    private var activeNotificationSnapshot: Array<StatusBarNotification>? = null
    @Volatile
    private var cancelNotificationAction: ((String) -> Unit)? = null

    fun onServiceCreated(context: Context) {
        serviceContext = context.applicationContext
        AppPreferences.init(context)
        MatchStateRepository.init(context)
    }

    fun onListenerConnected(
        context: Context,
        activeNotifications: Array<StatusBarNotification>?,
        cancelNotification: (String) -> Unit
    ) {
        serviceContext = context.applicationContext
        activeNotificationSnapshot = activeNotifications
        cancelNotificationAction = cancelNotification
        instance = this
        isServiceConnected.value = true
        importActiveNotifications()
        if (MatchStateRepository.getSnapshotMatches().isNotEmpty()) {
            MatchIslandForegroundService.syncNow(context.applicationContext, forceFloat = false, isCriticalEvent = true)
        }
    }

    private fun importActiveNotifications() {
        val context = serviceContext ?: return
        val activeList = activeNotificationSnapshot ?: return
        if (activeList.isEmpty()) return
        val pkgFilter = AppPreferences.sourcePackageFilter.value
        val candidates = activeList
            .filterNotNull()
            .filter { sbn ->
                val notif = sbn.notification ?: return@filter false
                val pkg = sbn.packageName.orEmpty()
                val extracted = NotificationTextExtractor.extractFromNotification(notif)
                !NotificationTextExtractor.shouldIgnoreNotification(
                    notificationFlags = notif.flags,
                    packageName = pkg,
                    ownPackageName = context.packageName,
                    hasTextLines = extracted.textLines.isNotEmpty()
                ) && SourceAppMatcher.isSupportedSourcePackage(pkg, pkgFilter)
            }
            .sortedBy { it.postTime }

        val nowMs = System.currentTimeMillis()
        val (staleCandidates, recentCandidates) = candidates.partition {
            nowMs - it.postTime > STALE_ACTIVE_NOTIFICATION_AGE_MS
        }
        for (sbn in recentCandidates) {
            processIncomingStatusBarNotification(sbn, fromActiveScan = true, context = context)
        }
        if (staleCandidates.isNotEmpty()) {
            importStaleNotificationsOnlyWhenEspnConfirmsLive(staleCandidates, context)
        }
    }

    private fun importStaleNotificationsOnlyWhenEspnConfirmsLive(
        staleNotifications: List<StatusBarNotification>,
        context: Context
    ) {
        scope.launch(Dispatchers.IO) {
            val liveCandidates = com.livematch.island.crests.LeagueStandingsRepository.fetchLiveScoreboardMatches()
            if (liveCandidates.isEmpty()) return@launch

            var importedAny = false
            for (sbn in staleNotifications) {
                val notification = sbn.notification ?: continue
                val extracted = NotificationTextExtractor.extractFromNotification(notification)
                val isGroupSummary = (notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0
                val notificationMatches = NotificationSplitter.split(
                    extracted,
                    isGroupSummary = isGroupSummary
                ).mapNotNull { it.parsedTitleTeams }

                val candidate = liveCandidates.firstOrNull { live ->
                    notificationMatches.any { teams ->
                        MatchAutoEnricher.teamsMatchFuzzy(teams.homeTeam, live.homeTeam) &&
                            MatchAutoEnricher.teamsMatchFuzzy(teams.awayTeam, live.awayTeam)
                    }
                } ?: continue

                MatchStateRepository.ingestEspnLiveCandidate(candidate, System.currentTimeMillis())
                importedAny = true
            }

            if (importedAny) {
                MatchIslandForegroundService.syncNow(
                    context = context.applicationContext,
                    forceFloat = false,
                    isCriticalEvent = false,
                    forceNotify = true
                )
            }
        }
    }

    fun onListenerDisconnected() {
        isServiceConnected.value = false
        activeNotificationSnapshot = null
        cancelNotificationAction = null
        if (instance === this) instance = null
    }

    fun onNotificationRemoved(
        context: Context,
        activeNotifications: Array<StatusBarNotification>?
    ) {
        serviceContext = context.applicationContext
        activeNotificationSnapshot = activeNotifications
    }

    fun onNotificationPosted(context: Context, sbn: StatusBarNotification?) {
        serviceContext = context.applicationContext
        sbn ?: return
        processIncomingStatusBarNotification(sbn, fromActiveScan = false, context = context.applicationContext)
    }

    fun onDestroy() {
        isServiceConnected.value = false
        if (instance === this) {
            instance = null
        }
        companionHandler.removeCallbacksAndMessages(null)
        activeNotificationSnapshot = null
        cancelNotificationAction = null
        serviceContext = null
        scope.cancel()
    }

    private fun processIncomingStatusBarNotification(
        sbn: StatusBarNotification,
        fromActiveScan: Boolean,
        context: Context
    ) {
        val notif = sbn.notification ?: return
        val pkg = sbn.packageName.orEmpty()
        val extracted = NotificationTextExtractor.extractFromNotification(notif)

        if (NotificationTextExtractor.shouldIgnoreNotification(
                notificationFlags = notif.flags,
                packageName = pkg,
                ownPackageName = context.packageName,
                hasTextLines = extracted.textLines.isNotEmpty()
            )
        ) {
            return
        }

        if (!SourceAppMatcher.isSupportedSourcePackage(pkg, AppPreferences.sourcePackageFilter.value)) {
            return
        }

        val nowMs = System.currentTimeMillis()
        val isGroupSummary = (notif.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0
        val parseReport = DirettaNotificationParser.parseNotificationWithReport(
            title = extracted.title,
            bigText = extracted.bigText,
            text = extracted.text,
            subText = extracted.subText,
            textLines = extracted.textLines,
            existingMatches = MatchStateRepository.getSnapshotMatches().filter { !it.isDemo },
            isGroupSummary = isGroupSummary
        )
        val parsedUpdates = parseReport.updates
        val primaryUpdates = parsedUpdates.filter { !it.isTimelineOnly }
        val nonDedupPrimary = if (fromActiveScan) {
            primaryUpdates
        } else {
            primaryUpdates.filter { u ->
                RecentNotificationDeduplicator.shouldProcessLine(u.rawSummary, nowMs)
            }
        }
        val activeMatchPairs = nonDedupPrimary.map { "${it.homeTeam}__${it.awayTeam}" }.toSet()
        val deduplicatedUpdates = if (fromActiveScan) {
            parsedUpdates
        } else {
            parsedUpdates.filter { u ->
                if (!u.isTimelineOnly) u in nonDedupPrimary else "${u.homeTeam}__${u.awayTeam}" in activeMatchPairs
            }
        }

        val lineupPairs = parseReport.lineupPairsForKickoff

        val lineTrace = if (parseReport.lineOutcomes.isNotEmpty()) {
            " | Righe=[${parseReport.lineOutcomes.joinToString(" ; ")}]"
        } else {
            ""
        }
        val primaryRaw = (listOf(extracted.title) + extracted.orderedPrimaryBodyCandidates())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val outcomeSummary = when {
            lineupPairs.isNotEmpty() && deduplicatedUpdates.isEmpty() -> {
                val scheduledLabel = lineupPairs.joinToString(", ") { "${it.first} vs ${it.second}" }
                "Accodata da Formazioni ($scheduledLabel)$lineTrace"
            }
            parsedUpdates.isEmpty() -> {
                val detail = DirettaNotificationParser.classifyDiscardDetail(primaryRaw, parseReport.ignoreReason)
                "Scartata ($detail)$lineTrace"
            }
            deduplicatedUpdates.isEmpty() -> "Duplicato 15s$lineTrace"
            else -> deduplicatedUpdates.filter { !it.isTimelineOnly }.joinToString(" | ") { u ->
                val minStr = u.minute?.let { m ->
                    if (u.addedMinute > 0) "$m+${u.addedMinute}'" else "$m'"
                } ?: if (u.period == com.livematch.island.model.MatchPeriod.HALF_TIME) "HT" else if (u.period == com.livematch.island.model.MatchPeriod.FULL_TIME) "FT" else "LIVE"
                "${u.eventType.name} [${u.eventSide.name}] ${u.homeTeam} ${u.homeScore}-${u.awayScore} ${u.awayTeam} $minStr (${u.scorerOrDetail})"
            } + (if (lineupPairs.isNotEmpty()) " + Formazioni accodate (${lineupPairs.size})" else "") + lineTrace
        }

        MatchStateRepository.recordRawNotificationLog(
            RawNotificationLogEntry(
                timestampMs = nowMs,
                packageName = if (fromActiveScan) "$pkg (Tendina)" else pkg,
                title = extracted.title,
                text = extracted.orderedPrimaryBodyCandidates().firstOrNull().orEmpty(),
                details = "flags=${notif.flags}; ${extracted.compactSummaryForLog()}",
                parseOutcome = outcomeSummary
            )
        )

        var lineupScheduled = false
        if (lineupPairs.isNotEmpty()) {
            for ((homeTeam, awayTeam) in lineupPairs) {
                PendingKickoffScheduler.schedulePendingKickoff(
                    context = context.applicationContext,
                    homeTeam = homeTeam,
                    awayTeam = awayTeam
                )
            }
            lineupScheduled = true
        }

        if (deduplicatedUpdates.isEmpty()) {
            if (!fromActiveScan && lineupScheduled && AppPreferences.silenceDuplicate.value) {
                runCatching { cancelNotificationAction?.invoke(sbn.key) }
            }
            return
        }

        val fullText = extracted.fullCombinedText()
        val fullTextLower = fullText.lowercase(java.util.Locale.ROOT)
        val hasNonGoalMarkerInFullText = fullText.contains("🟨") || fullText.contains("🟥") ||
            NON_GOAL_MARKERS.any { fullTextLower.contains(it) }
        val parsedScorerFromText = if (!hasNonGoalMarkerInFullText) {
            REGEX_MINUTE_SCORER.find(fullText)?.groupValues?.getOrNull(1)?.trim()
                ?: REGEX_GOL_DI_SCORER.find(fullText)?.groupValues?.getOrNull(1)?.trim()
        } else {
            null
        }

        val highlightDurationMs = AppPreferences.goalHighlightSeconds.value * 1000L
        var anyChanged = false
        var anyCritical = false
        var anyAlertTriggered = false

        for (update in deduplicatedUpdates) {
            val prevMatchSnapshot = MatchStateRepository.findMatchingExistingMatch(
                update.homeTeam,
                update.awayTeam,
                nowMs = nowMs
            )
            val result = MatchStateRepository.ingestParsedUpdate(
                parsed = update,
                nowMs = nowMs,
                goalHighlightDurationMs = highlightDurationMs,
                isDemo = false
            )
            val isGoalUpdate = update.eventType == com.livematch.island.model.MatchEventType.GOAL ||
                update.eventType == com.livematch.island.model.MatchEventType.PENALTY_SCORED
            if (parsedScorerFromText != null && isGoalUpdate && result.goalHighlightTriggered) {
                if (MatchStateRepository.applyDetailsEnrichment(
                        matchId = result.match.id,
                        competitionInfo = null,
                        lastScorerText = parsedScorerFromText,
                        lastGoalAtMs = if (result.goalHighlightTriggered) nowMs else 0L
                    )
                ) {
                    anyChanged = true
                }
            }
            if (result.changed) anyChanged = true
            if (result.isCriticalEvent) anyCritical = true
            if (result.goalHighlightTriggered || (!fromActiveScan && result.changed && result.match.isAnyAlertActive(nowMs))) {
                anyAlertTriggered = true
            }

            val scoreChanged = prevMatchSnapshot == null ||
                prevMatchSnapshot.homeScore != result.match.homeScore ||
                prevMatchSnapshot.awayScore != result.match.awayScore
            val needsDetailsEnrich = prevMatchSnapshot == null ||
                scoreChanged ||
                result.match.competitionInfo.isNullOrBlank() ||
                ((result.match.homeScore + result.match.awayScore) > 0 && result.match.lastScorerText.isNullOrBlank())

            if (needsDetailsEnrich) {
                val targetMatch = result.match
                scope.launch(Dispatchers.IO) {
                    val info = MatchDetailsEnricher.enrich(
                        homeTeam = targetMatch.homeTeam,
                        awayTeam = targetMatch.awayTeam,
                        forceRefresh = scoreChanged
                    )
                    if (info != null) {
                        val updated = MatchStateRepository.applyDetailsEnrichment(
                            matchId = targetMatch.id,
                            competitionInfo = info.competitionLabel,
                            lastScorerText = info.recentGoalsLabel ?: info.lastGoalLabel,
                            lastGoalAtMs = if (scoreChanged) System.currentTimeMillis() else 0L
                        )
                        if (updated) {
                            MatchIslandForegroundService.syncNow(
                                context = context.applicationContext,
                                forceFloat = false,
                                isCriticalEvent = false,
                                forceNotify = true
                            )
                        }
                    }
                }
            }

            if (result.changed && result.match.scoreboardEventId.isNullOrBlank()) {
                scope.launch(Dispatchers.IO) {
                    val enriched = MatchAutoEnricher.enrichLiveMatchIfNeeded(
                        context = context.applicationContext,
                        matchId = result.match.id,
                        homeTeam = result.match.homeTeam,
                        awayTeam = result.match.awayTeam,
                        force = false
                    )
                    if (enriched) {
                        MatchIslandForegroundService.syncNow(
                            context = context.applicationContext,
                            forceFloat = false,
                            isCriticalEvent = false,
                            forceNotify = true
                        )
                    }
                }
            }
        }

        if (anyChanged) {
            if (MatchIslandForegroundService.isRunning) {
                val activeMatch = MatchStateRepository.getActiveMatch()
                val totalCount = MatchStateRepository.getSnapshotMatches().size
                if (activeMatch != null) {
                    val appCtx = context.applicationContext
                    scope.launch(Dispatchers.IO) {
                        MatchIslandNotifier(appCtx).notifyInstantSync(
                            match = activeMatch,
                            totalMatchCount = totalCount,
                            nowMs = System.currentTimeMillis()
                        )
                    }
                }
            }
            MatchIslandForegroundService.syncNow(
                context = context.applicationContext,
                forceFloat = false,
                isCriticalEvent = anyCritical || anyAlertTriggered || fromActiveScan,
                forceNotify = anyAlertTriggered || anyCritical || fromActiveScan
            )
        }

        if (!fromActiveScan && (anyChanged || lineupScheduled) && AppPreferences.silenceDuplicate.value) {
            runCatching { cancelNotificationAction?.invoke(sbn.key) }
        }
    }
}

typealias DirettaListenerService = FootballNotificationHandler
