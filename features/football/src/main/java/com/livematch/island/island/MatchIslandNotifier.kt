package com.livematch.island.island

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.livematch.island.AppPreferences
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.ForegroundServiceNotificationChannel
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.IslandModuleSwitchReceiver
import com.livematch.island.MainActivity
import com.livematch.island.R
import com.livematch.island.crests.Big5ClubRegistry
import com.livematch.island.crests.ClubColorResolver
import com.livematch.island.crests.CrestBitmapProcessor
import com.livematch.island.crests.LeagueLogoRepository
import com.livematch.island.crests.TeamCrestRepository
import com.livematch.island.crests.TeamGlassColors
import com.livematch.island.crests.TeamPaletteExtractor
import com.livematch.island.engine.ClockDisplay
import com.livematch.island.engine.MatchClock
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.model.EventSide
import com.livematch.island.model.LiveMatch
import com.livematch.island.model.MatchEventType
import com.livematch.island.model.MatchPeriod
import com.livematch.island.model.PillEventAlert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

class MatchIslandNotifier(context: Context) {

    companion object {
        const val ALERT_DISPLAY_DURATION_MS = 4_500L
        private const val LEGACY_CHANNEL_ID = "livematch_hyperisland_live"
        const val CHANNEL_ID = "livematch_hyperisland_v2"
        const val NOTIFICATION_ID = HyperIslandCoordinator.NOTIFICATION_ID
        private const val REQUEST_CODE_PREVIOUS_MATCH = 104
        private const val REQUEST_CODE_NEXT_MATCH = 105

        @Volatile
        private var lastStateKey: String = ""

        @Volatile
        var useNativeGoalFlipper: Boolean = true

        private val trimmedCrestCache = android.util.LruCache<String, Bitmap>(24)

        fun resetDeduplication() {
            lastStateKey = ""
        }

        fun formatCenterBadgeText(
            match: LiveMatch,
            activeAlert: PillEventAlert?,
            clock: ClockDisplay
        ): String {
            if (match.period == MatchPeriod.FULL_TIME) {
                return "FT"
            }
            if (match.period == MatchPeriod.HALF_TIME) {
                return if (activeAlert != null &&
                    activeAlert.type != MatchEventType.HALFTIME &&
                    !activeAlert.label.equals("HT", ignoreCase = true)
                ) {
                    "${activeAlert.label} • HT"
                } else {
                    "HT"
                }
            }
            if (activeAlert != null) {
                return if (activeAlert.type == MatchEventType.GOAL ||
                    activeAlert.type == MatchEventType.PENALTY_SCORED
                ) {
                    "⚽ ${activeAlert.label} ${clock.label}"
                } else if (activeAlert.label.equals(clock.label, ignoreCase = true)) {
                    clock.label
                } else {
                    "${activeAlert.label} • ${clock.label}"
                }
            }
            return clock.label
        }
    }

    private val appContext = context.applicationContext
    private val notificationManager = appContext.getSystemService(NotificationManager::class.java)
    private val transparentBlankIcon: Icon by lazy {
        Icon.createWithBitmap(
            Bitmap.createBitmap(
                CrestBitmapProcessor.ISLAND_ICON_SIZE_PX,
                CrestBitmapProcessor.ISLAND_ICON_SIZE_PX,
                Bitmap.Config.ARGB_8888
            )
        )
    }

    init {
        ensureChannel()
    }

    fun ensureChannel() {
        val nm = notificationManager ?: return
        runCatching {
            if (nm.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
                nm.deleteNotificationChannel(LEGACY_CHANNEL_ID)
            }
        }
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        // IMPORTANCE_DEFAULT (come DynamicLyrics): niente banner heads-up esterno al gol
        val channel = NotificationChannel(
            CHANNEL_ID,
            "LiveMatch HyperIsland",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Tabellone partite in tempo reale nella pillola Xiaomi HyperIsland"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
    }

    suspend fun buildMatchNotification(
        match: LiveMatch,
        totalMatchCount: Int,
        enableFloat: Boolean = false,
        isKeyEvent: Boolean = false,
        allowNetworkFetch: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        goalAnimPhase: Int = 2
    ): Pair<Notification, String> = withContext(Dispatchers.IO) {
        val homeCrest = if (allowNetworkFetch) {
            TeamCrestRepository.getOrFetchCrest(appContext, match.homeTeam)
        } else {
            TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.homeTeam)
        }
        val awayCrest = if (allowNetworkFetch) {
            TeamCrestRepository.getOrFetchCrest(appContext, match.awayTeam)
        } else {
            TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.awayTeam)
        }
        val compLogo = if (allowNetworkFetch) {
            LeagueLogoRepository.getOrFetchLogo(
                context = appContext,
                leagueSlug = match.scoreboardLeagueSlug,
                competitionName = match.competitionName,
                logoUrl = match.competitionLogoUrl
            )
        } else {
            LeagueLogoRepository.getCachedLogoInstant(
                context = appContext,
                leagueSlug = match.scoreboardLeagueSlug,
                competitionName = match.competitionName
            )
        }
        val (homeColors, awayColors) = if (allowNetworkFetch) {
            coroutineScope {
                val homeColor = async {
                    ClubColorResolver.resolve(
                        appContext,
                        match.homeTeam,
                        homeCrest.bitmap.takeUnless { homeCrest.isFallbackShield }
                    )
                }
                val awayColor = async {
                    ClubColorResolver.resolve(
                        appContext,
                        match.awayTeam,
                        awayCrest.bitmap.takeUnless { awayCrest.isFallbackShield }
                    )
                }
                homeColor.await() to awayColor.await()
            }
        } else {
            val homeColor = ClubColorResolver.resolveImmediate(
                appContext,
                match.homeTeam,
                homeCrest.bitmap.takeUnless { homeCrest.isFallbackShield }
            )
            val awayColor = ClubColorResolver.resolveImmediate(
                appContext,
                match.awayTeam,
                awayCrest.bitmap.takeUnless { awayCrest.isFallbackShield }
            )
            homeColor to awayColor
        }
        buildNotificationPairWithCrests(
            match = match,
            homeCrestBitmap = homeCrest.bitmap,
            awayCrestBitmap = awayCrest.bitmap,
            compLogoBitmap = compLogo,
            homeColors = homeColors,
            awayColors = awayColors,
            totalMatchCount = totalMatchCount,
            enableFloat = enableFloat,
            nowMs = nowMs,
            goalAnimPhase = goalAnimPhase
        )
    }

    fun buildInstantForegroundNotification(
        match: LiveMatch?,
        totalMatchCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Notification {
        if (match == null) {
            return buildInstantForegroundPlaceholder()
        }
        val homeInstant = TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.homeTeam)
        val awayInstant = TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.awayTeam)
        val compLogo = LeagueLogoRepository.getCachedLogoInstant(
            context = appContext,
            leagueSlug = match.scoreboardLeagueSlug,
            competitionName = match.competitionName
        )
        return buildNotificationPairWithCrests(
            match = match,
            homeCrestBitmap = homeInstant.bitmap,
            awayCrestBitmap = awayInstant.bitmap,
            compLogoBitmap = compLogo,
            homeColors = ClubColorResolver.resolveImmediate(
                appContext,
                match.homeTeam,
                homeInstant.bitmap.takeUnless { homeInstant.isFallbackShield }
            ),
            awayColors = ClubColorResolver.resolveImmediate(
                appContext,
                match.awayTeam,
                awayInstant.bitmap.takeUnless { awayInstant.isFallbackShield }
            ),
            totalMatchCount = totalMatchCount,
            enableFloat = false,
            nowMs = nowMs
        ).first
    }

    private fun buildNotificationPairWithCrests(
        match: LiveMatch,
        homeCrestBitmap: Bitmap,
        awayCrestBitmap: Bitmap,
        compLogoBitmap: Bitmap?,
        homeColors: TeamGlassColors,
        awayColors: TeamGlassColors,
        totalMatchCount: Int,
        enableFloat: Boolean,
        nowMs: Long,
        goalAnimPhase: Int = 2
    ): Pair<Notification, String> {
        val homeFocus96 = CrestBitmapProcessor.scaleForIslandIcon(homeCrestBitmap)
        val awayFocus96 = CrestBitmapProcessor.scaleForIslandIcon(awayCrestBitmap)
        val activeAlert = match.activeAlertAt(nowMs)
        val alertSideForSmallIsland = activeAlert?.side?.takeIf { it != EventSide.NEUTRAL }
        val smallCombined96 = CrestBitmapProcessor.buildDualSmallIslandBitmap(
            homeBitmap = homeFocus96,
            awayBitmap = awayFocus96,
            goalSide = alertSideForSmallIsland,
            highlightHex = activeAlert?.colorHex ?: match.homeColorHex
        )

        val rightFallback = AppPreferences.rightSideNoCrestFallback.value
        val pillMode = AppPreferences.pillDisplayMode.value
        val payload = MatchIslandPayloadBuilder.buildPayload(
            match = match,
            nowMs = nowMs,
            rightSideNoCrestFallback = rightFallback,
            enableFloat = enableFloat,
            totalMatchCount = totalMatchCount,
            pillDisplayMode = pillMode
        )

        AppPreferences.updateIslandJsonPreview(payload.jsonString)

        val notification = assembleNotification(
            match = match,
            homeCrest112 = homeCrestBitmap,
            awayCrest112 = awayCrestBitmap,
            homeColors = homeColors,
            awayColors = awayColors,
            compLogoBitmap = compLogoBitmap,
            homeFocus96 = homeFocus96,
            awayFocus96 = awayFocus96,
            smallCombined96 = smallCombined96,
            payload = payload,
            totalMatchCount = totalMatchCount,
            nowMs = nowMs,
            goalAnimPhase = goalAnimPhase
        )

        val isGoalAlert = activeAlert != null &&
            (activeAlert.type == MatchEventType.GOAL || activeAlert.type == MatchEventType.PENALTY_SCORED)
        val effectiveDedupKey = if (isGoalAlert) "${payload.dedupKey}|gAnim=$goalAnimPhase" else payload.dedupKey
        return notification to effectiveDedupKey
    }

    fun buildInstantForegroundPlaceholder(): Notification {
        ensureChannel()
        val openIntent = appLaunchIntent().apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val openPending = PendingIntent.getActivity(
            appContext,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_football)
            .setContentTitle("DynamicCore · Partita")
            .setContentText("In ascolto di notifiche Diretta / Flashscore")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)
            .build()
    }

    fun notifyInstantResetSync(
        match: LiveMatch?,
        totalMatchCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (match == null) {
            cancelIslandNotification()
            return
        }
        val homeInstant = TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.homeTeam)
        val awayInstant = TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.awayTeam)
        val compLogo = LeagueLogoRepository.getCachedLogoInstant(
            context = appContext,
            leagueSlug = match.scoreboardLeagueSlug,
            competitionName = match.competitionName
        )
        val (notification, dedupKey) = buildNotificationPairWithCrests(
            match = match,
            homeCrestBitmap = homeInstant.bitmap,
            awayCrestBitmap = awayInstant.bitmap,
            compLogoBitmap = compLogo,
            homeColors = ClubColorResolver.resolveImmediate(
                appContext,
                match.homeTeam,
                homeInstant.bitmap.takeUnless { homeInstant.isFallbackShield }
            ),
            awayColors = ClubColorResolver.resolveImmediate(
                appContext,
                match.awayTeam,
                awayInstant.bitmap.takeUnless { awayInstant.isFallbackShield }
            ),
            totalMatchCount = totalMatchCount,
            enableFloat = false,
            nowMs = nowMs
        )
        lastStateKey = dedupKey
        HyperIslandNotificationRouter.shared.submitBase("football", notification)
    }

    fun notifyInstantSync(
        match: LiveMatch,
        totalMatchCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val homeInstant = TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.homeTeam)
        val awayInstant = TeamCrestRepository.getBestAvailableCrestInstant(appContext, match.awayTeam)
        val compLogo = LeagueLogoRepository.getCachedLogoInstant(
            context = appContext,
            leagueSlug = match.scoreboardLeagueSlug,
            competitionName = match.competitionName
        )
        val (notification, dedupKey) = buildNotificationPairWithCrests(
            match = match,
            homeCrestBitmap = homeInstant.bitmap,
            awayCrestBitmap = awayInstant.bitmap,
            compLogoBitmap = compLogo,
            homeColors = ClubColorResolver.resolveImmediate(
                appContext,
                match.homeTeam,
                homeInstant.bitmap.takeUnless { homeInstant.isFallbackShield }
            ),
            awayColors = ClubColorResolver.resolveImmediate(
                appContext,
                match.awayTeam,
                awayInstant.bitmap.takeUnless { awayInstant.isFallbackShield }
            ),
            totalMatchCount = totalMatchCount,
            enableFloat = false,
            nowMs = nowMs
        )
        lastStateKey = dedupKey
        val activeAlert = match.activeAlertAt(nowMs)
        if (activeAlert == null) {
            HyperIslandNotificationRouter.shared.submitBase("football", notification)
        } else {
            val content = IslandContent.Alert(
                moduleId = "football",
                title = "${activeAlert.label} · ${match.homeScore}-${match.awayScore}",
                subtitle = "${match.homeTeam} – ${match.awayTeam}",
                details = listOf(
                    match.latestEventSummary(),
                    MatchClock.computeDisplay(match, nowMs).label
                ).filter(String::isNotBlank)
            )
            val alertPriority = if (
                activeAlert.type == MatchEventType.GOAL ||
                activeAlert.type == MatchEventType.PENALTY_SCORED
            ) {
                HyperIslandCoordinator.ALERT_PRIORITY_GOAL
            } else {
                HyperIslandCoordinator.ALERT_PRIORITY_MATCH
            }
            HyperIslandNotificationRouter.shared.submitBase("football", notification)
            HyperIslandNotificationRouter.shared.submitAlert(
                eventKey = "football:${activeAlert.alertId}",
                content = content,
                notification = notification,
                priority = alertPriority,
                durationMs = maxOf(
                    (activeAlert.untilMs - nowMs).coerceAtLeast(0L),
                    ALERT_DISPLAY_DURATION_MS
                )
            )
        }
    }

    suspend fun notifyIfChanged(
        match: LiveMatch,
        totalMatchCount: Int,
        enableFloat: Boolean = false,
        isKeyEvent: Boolean = false,
        allowNetworkFetch: Boolean = false,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        goalAnimPhase: Int = 2
    ): Boolean {
        val (notification, dedupKey) = buildMatchNotification(
            match = match,
            totalMatchCount = totalMatchCount,
            enableFloat = enableFloat,
            isKeyEvent = isKeyEvent,
            allowNetworkFetch = allowNetworkFetch,
            nowMs = nowMs,
            goalAnimPhase = goalAnimPhase
        )
        if (!force && dedupKey == lastStateKey) {
            return false
        }
        lastStateKey = dedupKey
        val activeAlert = match.activeAlertAt(nowMs)
        if (activeAlert == null) {
            HyperIslandNotificationRouter.shared.submitBase("football", notification)
        } else {
            val content = IslandContent.Alert(
                moduleId = "football",
                title = "${activeAlert.label} · ${match.homeScore}-${match.awayScore}",
                subtitle = "${match.homeTeam} – ${match.awayTeam}",
                details = listOf(
                    match.latestEventSummary(),
                    MatchClock.computeDisplay(match, nowMs).label
                ).filter(String::isNotBlank)
            )
            val alertPriority = if (
                activeAlert.type == MatchEventType.GOAL ||
                activeAlert.type == MatchEventType.PENALTY_SCORED
            ) {
                HyperIslandCoordinator.ALERT_PRIORITY_GOAL
            } else {
                HyperIslandCoordinator.ALERT_PRIORITY_MATCH
            }
            HyperIslandNotificationRouter.shared.submitBase("football", notification)
            HyperIslandNotificationRouter.shared.submitAlert(
                eventKey = "football:${activeAlert.alertId}",
                content = content,
                notification = notification,
                priority = alertPriority,
                durationMs = maxOf(
                    (activeAlert.untilMs - nowMs).coerceAtLeast(0L),
                    ALERT_DISPLAY_DURATION_MS
                )
            )
        }
        return true
    }

    fun cancelIslandNotification() {
        lastStateKey = ""
        HyperIslandNotificationRouter.shared.removeBase("football")
    }

    private fun assembleNotification(
        match: LiveMatch,
        homeCrest112: Bitmap,
        awayCrest112: Bitmap,
        homeColors: TeamGlassColors,
        awayColors: TeamGlassColors,
        compLogoBitmap: Bitmap?,
        homeFocus96: Bitmap,
        awayFocus96: Bitmap,
        smallCombined96: Bitmap,
        payload: IslandPayloadResult,
        totalMatchCount: Int,
        nowMs: Long,
        goalAnimPhase: Int = 2
    ): Notification {
        ensureChannel()
        val clock = MatchClock.computeDisplay(match, nowMs)
        val activeAlert = match.activeAlertAt(nowMs)

        val openAppIntent = appLaunchIntent().apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openAppPending = PendingIntent.getActivity(
            appContext,
            101,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val previousMatchPending = matchNavigationPendingIntent(
            MatchActionReceiver.ACTION_PREV_MATCH,
            REQUEST_CODE_PREVIOUS_MATCH
        )
        val nextMatchPending = matchNavigationPendingIntent(
            MatchActionReceiver.ACTION_NEXT_MATCH,
            REQUEST_CODE_NEXT_MATCH
        )

        val closeIntent = Intent(appContext, MatchActionReceiver::class.java).apply {
            action = MatchActionReceiver.ACTION_CLOSE_MATCH
            setPackage(appContext.packageName)
            putExtra(MatchActionReceiver.EXTRA_MATCH_ID, match.id)
        }
        val closePending = PendingIntent.getBroadcast(
            appContext,
            103,
            closeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissGoalIntent = Intent(appContext, MatchActionReceiver::class.java).apply {
            action = MatchActionReceiver.ACTION_DISMISS_GOAL
            setPackage(appContext.packageName)
            putExtra(MatchActionReceiver.EXTRA_MATCH_ID, match.id)
        }
        val dismissGoalPending = PendingIntent.getBroadcast(
            appContext,
            104,
            dismissGoalIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val latestEvent = match.latestEvent()
        val eventType = latestEvent?.type ?: MatchEventType.SCORE_UPDATE
        val liveDotFrames = IslandEventIcons.getLiveDotFrames()
        val compHeader = match.competitionHeaderText()
        val snapshotMatches = MatchStateRepository.getSnapshotMatches()
        val activeMatchPosition = snapshotMatches.indexOfFirst { it.id == match.id }
        val highlights = IslandMatchHighlightsFormatter.formatTeamHighlights(match)
        val dualTeamBg = TeamPaletteExtractor.getOrCreateDualTeamGlassBitmap(homeColors, awayColors)

        val expandedLayoutRes = if (activeAlert != null && (activeAlert.type == MatchEventType.GOAL || activeAlert.type == MatchEventType.PENALTY_SCORED)) {
            val scoringTeamName = if (activeAlert.side == EventSide.AWAY) match.awayTeam else match.homeTeam
            val clubId = Big5ClubRegistry.findClub(scoringTeamName)?.id ?: ""
            resolveGoalExpandedLayoutRes(clubId)
        } else {
            R.layout.island_match_expanded
        }
        val rv = runCatching {
            RemoteViews(appContext.packageName, expandedLayoutRes).apply {
            setImageViewBitmap(R.id.iv_match_bg, dualTeamBg)
            val selectorVisibility = if (totalMatchCount >= 2) View.VISIBLE else View.GONE
            setViewVisibility(R.id.btn_match_previous, selectorVisibility)
            setViewVisibility(R.id.btn_match_next, selectorVisibility)

            if (compHeader.isNotBlank()) {
                setViewVisibility(R.id.ll_competition_header, View.VISIBLE)
                if (compLogoBitmap != null && !compLogoBitmap.isRecycled) {
                    setImageViewBitmap(R.id.iv_competition_icon, compLogoBitmap)
                } else {
                    setImageViewResource(
                        R.id.iv_competition_icon,
                        CompetitionIconResolver.resolveDrawableRes(match.competitionName, match.scoreboardLeagueSlug)
                    )
                }
                val matchPositionText = if (totalMatchCount >= 2 && activeMatchPosition >= 0) {
                    " (${activeMatchPosition + 1}/$totalMatchCount)"
                } else {
                    ""
                }
                setTextViewText(R.id.tv_competition_header, compHeader + matchPositionText)
                val compTextColor = runCatching { Color.parseColor(match.competitionAccentHex) }
                    .getOrDefault(Color.parseColor("#FFE2E8F0"))
                setTextColor(R.id.tv_competition_header, compTextColor)
            } else {
                setViewVisibility(R.id.ll_competition_header, View.GONE)
            }

            setImageViewBitmap(R.id.iv_home_crest, homeCrest112)
            setImageViewBitmap(R.id.iv_away_crest, awayCrest112)
            setTextViewText(R.id.tv_home_code, match.homeCode)
            setTextColor(R.id.tv_home_code, homeColors.pastelTextColor)
            setTextViewText(R.id.tv_away_code, match.awayCode)
            setTextColor(R.id.tv_away_code, awayColors.pastelTextColor)

            if (!match.isKnockout && match.homeRank != null) {
                setViewVisibility(R.id.tv_home_rank, View.VISIBLE)
                setTextViewText(R.id.tv_home_rank, "${match.homeRank}°")
            } else {
                setViewVisibility(R.id.tv_home_rank, View.GONE)
            }

            if (!match.isKnockout && match.awayRank != null) {
                setViewVisibility(R.id.tv_away_rank, View.VISIBLE)
                setTextViewText(R.id.tv_away_rank, "${match.awayRank}°")
            } else {
                setViewVisibility(R.id.tv_away_rank, View.GONE)
            }

            val topHeaderText = match.competitionInfo?.takeIf { it.isNotBlank() }
                ?: "${match.homeTeam} - ${match.awayTeam}"
            setTextViewText(R.id.tv_match_teams, topHeaderText)
            setTextViewText(R.id.tv_score, "${match.homeScore} - ${match.awayScore}")
            val scoreColor = if (activeAlert != null) {
                runCatching { Color.parseColor(activeAlert.colorHex) }
                    .getOrDefault(Color.parseColor("#FFFDE047"))
            } else {
                Color.WHITE
            }
            setTextColor(R.id.tv_score, scoreColor)

            val centerBadgeText = formatCenterBadgeText(match, activeAlert, clock)
            when {
                match.period == MatchPeriod.FULL_TIME -> {
                    setInt(R.id.ll_minute_badge, "setBackgroundResource", R.drawable.bg_island_badge_fulltime)
                    setViewVisibility(R.id.vf_live_dot, View.GONE)
                    setTextViewText(R.id.tv_minute_badge, centerBadgeText)
                    setTextColor(R.id.tv_minute_badge, Color.parseColor("#FFE2E8F0"))
                }
                activeAlert != null && (activeAlert.type == MatchEventType.GOAL || activeAlert.type == MatchEventType.PENALTY_SCORED) -> {
                    setInt(R.id.ll_minute_badge, "setBackgroundResource", R.drawable.bg_island_badge_goal)
                    setViewVisibility(R.id.vf_live_dot, View.GONE)
                    setTextViewText(R.id.tv_minute_badge, centerBadgeText)
                    setTextColor(R.id.tv_minute_badge, Color.parseColor("#FFFDE68A"))
                }
                activeAlert != null -> {
                    setInt(R.id.ll_minute_badge, "setBackgroundResource", R.drawable.bg_island_badge)
                    setViewVisibility(R.id.vf_live_dot, View.GONE)
                    setTextViewText(R.id.tv_minute_badge, centerBadgeText)
                    val badgeColor = runCatching { Color.parseColor(activeAlert.colorHex) }
                        .getOrDefault(Color.parseColor("#FF86EFAC"))
                    setTextColor(R.id.tv_minute_badge, badgeColor)
                }
                else -> {
                    setInt(R.id.ll_minute_badge, "setBackgroundResource", R.drawable.bg_island_badge)
                    if (clock.isTicking) {
                        setViewVisibility(R.id.vf_live_dot, View.VISIBLE)
                        setImageViewBitmap(R.id.iv_live_dot_0, liveDotFrames[0])
                        setImageViewBitmap(R.id.iv_live_dot_1, liveDotFrames[1])
                        setImageViewBitmap(R.id.iv_live_dot_2, liveDotFrames[2])
                        setImageViewBitmap(R.id.iv_live_dot_3, liveDotFrames[3])
                    } else {
                        setViewVisibility(R.id.vf_live_dot, View.GONE)
                    }
                    setTextViewText(R.id.tv_minute_badge, centerBadgeText)
                    setTextColor(R.id.tv_minute_badge, Color.parseColor("#FF86EFAC"))
                }
            }

            if (match.period == MatchPeriod.FULL_TIME) {
                setViewVisibility(R.id.pb_match_progress, View.GONE)
                setViewVisibility(R.id.pb_match_progress_fulltime, View.VISIBLE)
                setProgressBar(R.id.pb_match_progress_fulltime, clock.maxProgress, clock.progress, false)
            } else {
                setViewVisibility(R.id.pb_match_progress_fulltime, View.GONE)
                setViewVisibility(R.id.pb_match_progress, View.VISIBLE)
                setProgressBar(R.id.pb_match_progress, clock.maxProgress, clock.progress, false)
            }

            val isGoalAlert = activeAlert != null &&
                (activeAlert.type == MatchEventType.GOAL || activeAlert.type == MatchEventType.PENALTY_SCORED)
            val scoringCrest = if (activeAlert?.side == EventSide.AWAY) awayCrest112 else homeCrest112
            val scoringClub = if (isGoalAlert) {
                when (activeAlert.side) {
                    EventSide.AWAY -> Big5ClubRegistry.findClub(match.awayTeam)
                        ?: Big5GoalCelebrationRenderer.buildFallbackProfile(
                            teamName = match.awayTeam,
                            shortCode = match.awayCode,
                            primaryColorHex = String.format("#%06X", 0xFFFFFF and awayColors.primary),
                            secondaryColorHex = String.format("#%06X", 0xFFFFFF and awayColors.secondary)
                        )
                    else -> Big5ClubRegistry.findClub(match.homeTeam)
                        ?: Big5GoalCelebrationRenderer.buildFallbackProfile(
                            teamName = match.homeTeam,
                            shortCode = match.homeCode,
                            primaryColorHex = String.format("#%06X", 0xFFFFFF and homeColors.primary),
                            secondaryColorHex = String.format("#%06X", 0xFFFFFF and homeColors.secondary)
                        )
                }
            } else {
                null
            }
            val goalFrames = scoringClub?.let {
                Big5GoalCelebrationRenderer.getOrRenderGoalFrames(appContext, it, scoringCrest)
            }
            if (isGoalAlert && scoringClub != null && !goalFrames.isNullOrEmpty()) {
                setViewVisibility(R.id.ll_standard_match_card, View.GONE)
                setViewVisibility(R.id.fl_goal_full_pill, View.VISIBLE)
                setViewVisibility(R.id.btn_switch_island_mode, View.INVISIBLE)
                setViewVisibility(R.id.football_switch_icon, View.INVISIBLE)
                HyperIslandNotificationRouter.shared.cancelPostGoalHold()

                val rawAccent = runCatching { Color.parseColor(scoringClub.accentColorHex) }
                    .getOrDefault(0xFFFFD54F.toInt())
                val highlightColor = if (ColorUtils.calculateLuminance(rawAccent) > 0.28) {
                    rawAccent
                } else {
                    0xFFFFD54F.toInt()
                }
                val dimmedWhite = 0xBFFFFFFF.toInt() // 75% bianco

                // Child 0: Impatto
                setImageViewBitmap(R.id.iv_goal_impact_bg, goalFrames[0])
                setImageViewBitmap(R.id.iv_goal_impact_crest, scoringCrest)
                setTextViewText(R.id.tv_goal_impact_title, "GOAL")
                setTextColor(R.id.tv_goal_impact_title, highlightColor)

                // Child 1: Hero Completo Editorial Broadcast
                val heroBg = goalFrames.getOrElse(1) { goalFrames[0] }
                setImageViewBitmap(R.id.iv_goal_bg, heroBg)
                setImageViewBitmap(R.id.iv_goal_scoring_crest, centerTrimmedCrest(scoringClub.id, scoringCrest))

                // Riga badge: GOAL + 24' · ROM
                val (minuteStr, scorerName) = Big5GoalCelebrationRenderer.formatScorerMinuteAndName(
                    match,
                    clock.label,
                    scoringClub.officialName
                )
                setTextViewText(R.id.tv_goal_badge, "GOAL")
                setTextColor(R.id.tv_goal_badge, 0xFF090B10.toInt())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val badgeBgColor = if (ColorUtils.calculateLuminance(highlightColor) < 0.35) Color.WHITE else highlightColor
                    runCatching { setColorStateList(R.id.tv_goal_badge, "setBackgroundTintList", ColorStateList.valueOf(badgeBgColor)) }
                }
                val clubCode = scoringClub.shortCode.uppercase()
                val metaText = if (minuteStr.isNotBlank()) "$minuteStr · $clubCode" else clubCode
                val metaSpan = SpannableString(metaText).apply {
                    if (minuteStr.isNotBlank()) {
                        setSpan(AbsoluteSizeSpan(11, true), 0, minuteStr.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), 0, minuteStr.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(Color.WHITE), 0, minuteStr.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(AbsoluteSizeSpan(10, true), minuteStr.length, metaText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(0xB3FFFFFF.toInt()), minuteStr.length, metaText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    } else {
                        setSpan(AbsoluteSizeSpan(11, true), 0, metaText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(0xB3FFFFFF.toInt()), 0, metaText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                setTextViewText(R.id.tv_goal_club_short, metaSpan)

                // Marcatore Hero (22sp <=9 char, 19sp 10-12 char, 17sp >12 char)
                setTextViewText(R.id.tv_goal_scorer_info, scorerName)
                setTextViewTextSize(
                    R.id.tv_goal_scorer_info,
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        scorerName.length > 12 -> 17f
                        scorerName.length >= 10 -> 19f
                        else -> 22f
                    }
                )

                // Piano 2: Barra Punteggio Liquid Glass con entrambi i mini-stemmi (16dp)
                setImageViewBitmap(R.id.iv_goal_mini_home_crest, homeCrest112)
                setImageViewBitmap(R.id.iv_goal_mini_away_crest, awayCrest112)

                // Riga 2: Tipografia Punteggio da Regia TV (SpannableString differenziato)
                val homeCodeStr = match.homeCode
                val homeScoreStr = "${match.homeScore}"
                val midDash = " – "
                val awayScoreStr = "${match.awayScore}"
                val awayCodeStr = match.awayCode
                val fullScore = "$homeCodeStr $homeScoreStr$midDash$awayScoreStr $awayCodeStr"
                val isAwayGoal = activeAlert.side == EventSide.AWAY

                val homeCodeStart = 0
                val homeCodeEnd = homeCodeStr.length
                val homeDigitStart = homeCodeEnd + 1
                val homeDigitEnd = homeDigitStart + homeScoreStr.length
                val dashStart = homeDigitEnd
                val dashEnd = dashStart + midDash.length
                val awayDigitStart = dashEnd
                val awayDigitEnd = awayDigitStart + awayScoreStr.length
                val awayCodeStart = awayDigitEnd + 1
                val awayCodeEnd = fullScore.length

                val scoreSpan = SpannableString(fullScore).apply {
                    // Separatore '–': 12sp #66FFFFFF
                    setSpan(AbsoluteSizeSpan(12, true), dashStart, dashEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(StyleSpan(Typeface.NORMAL), dashStart, dashEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(0x66FFFFFF), dashStart, dashEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                    if (isAwayGoal) {
                        // Casa (avversaria): sigla 12sp Medium #99FFFFFF, cifra 14.5sp Bold #B3FFFFFF
                        setSpan(AbsoluteSizeSpan(12, true), homeCodeStart, homeCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(0x99FFFFFF.toInt()), homeCodeStart, homeCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(AbsoluteSizeSpan(15, true), homeDigitStart, homeDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), homeDigitStart, homeDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(0xB3FFFFFF.toInt()), homeDigitStart, homeDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                        // Trasferta (segnato): cifra 16sp Black accent, sigla 12.5sp Bold #FFFFFF
                        setSpan(AbsoluteSizeSpan(16, true), awayDigitStart, awayDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), awayDigitStart, awayDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(highlightColor), awayDigitStart, awayDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(AbsoluteSizeSpan(13, true), awayCodeStart, awayCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), awayCodeStart, awayCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(Color.WHITE), awayCodeStart, awayCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    } else {
                        // Casa (segnato): sigla 12.5sp Bold #FFFFFF, cifra 16sp Black accent
                        setSpan(AbsoluteSizeSpan(13, true), homeCodeStart, homeCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), homeCodeStart, homeCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(Color.WHITE), homeCodeStart, homeCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(AbsoluteSizeSpan(16, true), homeDigitStart, homeDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), homeDigitStart, homeDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(highlightColor), homeDigitStart, homeDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                        // Trasferta (avversaria): cifra 14.5sp Bold #B3FFFFFF, sigla 12sp Medium #99FFFFFF
                        setSpan(AbsoluteSizeSpan(15, true), awayDigitStart, awayDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), awayDigitStart, awayDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(0xB3FFFFFF.toInt()), awayDigitStart, awayDigitEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(AbsoluteSizeSpan(12, true), awayCodeStart, awayCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(0x99FFFFFF.toInt()), awayCodeStart, awayCodeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                setTextViewText(R.id.tv_goal_score_line, scoreSpan)

                // Transizione Impatto (phase 0) -> Hero Completo (phase >= 1) con ProgressBar light-sweep + crest pulse 120fps
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val accentTint = ColorStateList.valueOf(highlightColor)
                    runCatching { setColorStateList(R.id.pb_goal_impact_light_sweep, "setIndeterminateTintList", accentTint) }
                    runCatching { setColorStateList(R.id.pb_goal_light_sweep, "setIndeterminateTintList", accentTint) }
                    runCatching { setColorStateList(R.id.pb_goal_crest_pulse, "setIndeterminateTintList", accentTint) }
                }
                val showImpact = goalAnimPhase == 0
                setViewVisibility(R.id.fl_goal_impact_child, if (showImpact) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.fl_goal_hero_child, if (showImpact) View.GONE else View.VISIBLE)
                if (showImpact) {
                    setViewVisibility(R.id.pb_goal_impact_light_sweep, View.VISIBLE)
                    setProgressBar(R.id.pb_goal_impact_light_sweep, 0, 0, true)
                    setViewVisibility(R.id.pb_goal_light_sweep, View.GONE)
                    setViewVisibility(R.id.pb_goal_crest_pulse, View.GONE)
                } else {
                    setViewVisibility(R.id.pb_goal_impact_light_sweep, View.GONE)
                    setViewVisibility(R.id.pb_goal_light_sweep, View.VISIBLE)
                    setProgressBar(R.id.pb_goal_light_sweep, 0, 0, true)
                    setViewVisibility(R.id.pb_goal_crest_pulse, View.VISIBLE)
                    setProgressBar(R.id.pb_goal_crest_pulse, 0, 0, true)
                }
            } else {
                setViewVisibility(R.id.fl_goal_full_pill, View.GONE)
                setViewVisibility(R.id.pb_goal_impact_light_sweep, View.GONE)
                setViewVisibility(R.id.pb_goal_light_sweep, View.GONE)
                setViewVisibility(R.id.pb_goal_crest_pulse, View.GONE)
                setViewVisibility(R.id.ll_standard_match_card, View.VISIBLE)
                setViewVisibility(R.id.btn_switch_island_mode, View.VISIBLE)
                setViewVisibility(R.id.football_switch_icon, View.VISIBLE)
            }

            if (highlights.hasAnyHighlights) {
                setViewVisibility(R.id.ll_team_highlights, View.VISIBLE)
                setViewVisibility(R.id.ll_neutral_event, View.GONE)
                setTextViewText(R.id.tv_home_events, highlights.homeText)
                setTextColor(R.id.tv_home_events, homeColors.pastelTextColor)
                setTextViewText(R.id.tv_away_events, highlights.awayText)
                setTextColor(R.id.tv_away_events, awayColors.pastelTextColor)
            } else {
                setViewVisibility(R.id.ll_team_highlights, View.GONE)
                setViewVisibility(R.id.ll_neutral_event, View.VISIBLE)
                val neutralIconType = when {
                    match.period == MatchPeriod.HALF_TIME -> MatchEventType.HALFTIME
                    match.period == MatchPeriod.FULL_TIME -> MatchEventType.FULLTIME
                    else -> eventType
                }
                setImageViewResource(R.id.iv_event_icon, resolveEventIconResId(neutralIconType))
                val scorerText = match.lastScorerText?.takeIf { it.isNotBlank() }
                val latestReal = match.latestRealEvent()
                val footerText = when {
                    latestReal != null -> match.latestEventSummary(clock.label)
                    scorerText != null && match.period == MatchPeriod.HALF_TIME -> "Intervallo · ⚽ $scorerText"
                    scorerText != null && match.period == MatchPeriod.FULL_TIME -> "Partita terminata · ⚽ $scorerText"
                    scorerText != null -> "⚽ $scorerText"
                    match.period == MatchPeriod.HALF_TIME -> "Intervallo"
                    match.period == MatchPeriod.FULL_TIME -> "Partita terminata"
                    else -> "${clock.label} · In corso"
                }
                setTextViewText(R.id.tv_last_event, footerText)
            }

            setOnClickPendingIntent(R.id.island_root, openAppPending)
            setOnClickPendingIntent(R.id.fl_goal_full_pill, openAppPending)
            setOnClickPendingIntent(R.id.btn_match_previous, previousMatchPending)
            setOnClickPendingIntent(R.id.btn_match_next, nextMatchPending)
            setOnClickPendingIntent(R.id.btn_close_island, closePending)
            val nextModuleIntent = IslandModuleSwitchReceiver.nextPendingIntent(appContext, "football")
            val canSwitch = HyperIslandNotificationRouter.shared.hasOtherAvailableModule("football")
            val hideSwitchForGoal = activeAlert != null &&
                (activeAlert.type == MatchEventType.GOAL || activeAlert.type == MatchEventType.PENALTY_SCORED)
            val switchVis = if (hideSwitchForGoal || !canSwitch) View.INVISIBLE else View.VISIBLE
            setViewVisibility(R.id.btn_switch_island_mode, switchVis)
            setViewVisibility(R.id.football_switch_icon, switchVis)
            setOnClickPendingIntent(R.id.btn_switch_island_mode, nextModuleIntent)
        }
        }.getOrNull()

        // Spec HyperOS 3 (>= 88x88 px) + chiavi identiche tra miui.focus.pics e picInfo.pic
        val safeHomeFocus = homeFocus96.takeUnless { it.isRecycled } ?: smallCombined96
        val safeAwayFocus = awayFocus96.takeUnless { it.isRecycled } ?: smallCombined96
        val safeSmallCombined = smallCombined96.takeUnless { it.isRecycled } ?: safeHomeFocus
        val picsBundle = Bundle().apply {
            putParcelable(MatchIslandPayloadBuilder.PIC_HOME_KEY, Icon.createWithBitmap(safeHomeFocus))
            putParcelable(MatchIslandPayloadBuilder.PIC_AWAY_KEY, Icon.createWithBitmap(safeAwayFocus))
            putParcelable(MatchIslandPayloadBuilder.PIC_SMALL_KEY, Icon.createWithBitmap(safeSmallCombined))
            putParcelable(MatchIslandPayloadBuilder.PIC_BLANK_KEY, transparentBlankIcon)
        }

        val accentInt = runCatching { Color.parseColor(payload.highlightColorHex) }
            .getOrDefault(Color.parseColor("#FF22C55E"))

        // Notification.Builder nativo (come DynamicLyrics): priorità su Timer/Musica su tutti i 13 alert
        val builder = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_football)
            .setLargeIcon(homeFocus96)
            .setContentTitle("${match.homeTeam} ${match.homeScore} - ${match.awayScore} ${match.awayTeam}")
            .setContentText("${clock.label} • ${match.latestEventSummary()}")
            .setColor(accentInt)
            .setColorized(false)
            .setWhen(nowMs)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(!payload.enableFloat)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openAppPending)

        if (rv != null) {
            // Struttura allineata a DynamicLyrics: miui.focus.param + miui.focus.param.custom + miui.focus.enableFloat + miui.focus.rv
            val focusExtras = Bundle().apply {
                putString(MatchIslandPayloadBuilder.EXTRA_FOCUS_PARAM, payload.jsonString)
                putString(MatchIslandPayloadBuilder.EXTRA_FOCUS_PARAM_CUSTOM, payload.customJsonString)
                putBoolean(MatchIslandPayloadBuilder.EXTRA_FOCUS_ENABLE_FLOAT, payload.enableFloat)
                putBundle(MatchIslandPayloadBuilder.EXTRA_FOCUS_PICS, picsBundle)
                putParcelable(MatchIslandPayloadBuilder.EXTRA_FOCUS_RV, rv)
                putParcelable(MatchIslandPayloadBuilder.EXTRA_FOCUS_RV_ISLAND_EXPAND, rv)
                putString("miui.focus.ticker", payload.ticker)
            }
            builder.addExtras(focusExtras)
        }

        return builder.build()
    }

    private fun matchNavigationPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(appContext, MatchActionReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("dynamiccore://football-match/$requestCode")
            setPackage(appContext.packageName)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun resolveEventIconResId(eventType: MatchEventType): Int {
        return when (eventType) {
            MatchEventType.GOAL, MatchEventType.PENALTY_SCORED -> R.drawable.ic_event_goal
            MatchEventType.VAR_CHECK -> R.drawable.ic_event_var_check
            MatchEventType.VAR_DISALLOWED -> R.drawable.ic_event_var
            MatchEventType.PENALTY_AWARDED, MatchEventType.PENALTY_MISSED -> R.drawable.ic_event_penalty
            MatchEventType.VAR_PENALTY -> R.drawable.ic_event_var_penalty
            MatchEventType.YELLOW_CARD -> R.drawable.ic_event_yellow_card
            MatchEventType.RED_CARD, MatchEventType.DOUBLE_YELLOW -> R.drawable.ic_event_red_card
            MatchEventType.SUBSTITUTION -> R.drawable.ic_event_substitution
            MatchEventType.ADDED_TIME, MatchEventType.EXTRA_TIME, MatchEventType.PENALTIES -> R.drawable.ic_event_added_time
            MatchEventType.FULLTIME -> R.drawable.ic_event_fulltime
            MatchEventType.HALFTIME -> R.drawable.ic_event_halftime
            MatchEventType.KICKOFF, MatchEventType.SECOND_HALF -> R.drawable.ic_event_kickoff
            MatchEventType.SCORE_UPDATE -> R.drawable.ic_event_goal
        }
    }

    private fun centerTrimmedCrest(clubId: String, src: Bitmap?): Bitmap? {
        if (src == null || src.isRecycled) return src
        val key = "${clubId}_${src.width}x${src.height}_${src.generationId}"
        trimmedCrestCache.get(key)?.takeUnless { it.isRecycled }?.let { return it }

        val w = src.width
        val h = src.height
        if (w <= 2 || h <= 2) return src
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        var top = 0
        var bottom = h - 1
        var left = 0
        var right = w - 1
        loopT@ while (top <= bottom) {
            val row = top * w
            for (x in 0 until w) if (((pixels[row + x] ushr 24) and 0xFF) >= 12) break@loopT
            top++
        }
        loopB@ while (bottom >= top) {
            val row = bottom * w
            for (x in 0 until w) if (((pixels[row + x] ushr 24) and 0xFF) >= 12) break@loopB
            bottom--
        }
        loopL@ while (left <= right) {
            for (y in top..bottom) if (((pixels[y * w + left] ushr 24) and 0xFF) >= 12) break@loopL
            left++
        }
        loopR@ while (right >= left) {
            for (y in top..bottom) if (((pixels[y * w + right] ushr 24) and 0xFF) >= 12) break@loopR
            right--
        }

        val trimW = (right - left + 1).coerceAtLeast(1)
        val trimH = (bottom - top + 1).coerceAtLeast(1)
        val maxDim = maxOf(trimW, trimH)
        val pad = (maxDim * 0.06f).toInt().coerceAtLeast(1)
        val outSize = maxDim + pad * 2
        val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val drawLeft = (outSize - trimW) * 0.5f
        val drawTop = (outSize - trimH) * 0.5f
        canvas.drawBitmap(
            src,
            android.graphics.Rect(left, top, left + trimW, top + trimH),
            android.graphics.RectF(drawLeft, drawTop, drawLeft + trimW, drawTop + trimH),
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        )
        trimmedCrestCache.put(key, out)
        return out
    }

    private fun resolveGoalExpandedLayoutRes(clubId: String): Int {
        val norm = clubId.lowercase()
        return when {
            norm.contains("lazio") || norm.contains("crystal") || norm.contains("frankfurt") ->
                R.layout.island_match_expanded_anim_eagle
            norm.contains("napoli") || norm.contains("roma") || norm.contains("milan") ||
                norm.contains("liverpool") || norm.contains("man_utd") || norm.contains("manutd") ||
                norm.contains("bayern") || norm.contains("leverkusen") || norm.contains("atletico") ||
                norm.contains("athletic") || norm.contains("marseille") || norm.contains("marsiglia") ->
                R.layout.island_match_expanded_anim_embers
            norm.contains("real") || norm.contains("man_city") || norm.contains("mancity") ||
                norm.contains("chelsea") || norm.contains("psg") || norm.contains("monaco") ->
                R.layout.island_match_expanded_anim_royal_stars
            norm.contains("barc") || norm.contains("villa") || norm.contains("lyon") ||
                norm.contains("lione") || norm.contains("lille") || norm.contains("west_ham") ->
                R.layout.island_match_expanded_anim_ribbons
            norm.contains("inter") || norm.contains("atalanta") ->
                R.layout.island_match_expanded_anim_serpent
            else -> R.layout.island_match_expanded_anim_stripes
        }
    }

    private fun appLaunchIntent(): Intent =
        appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?: Intent(appContext, MainActivity::class.java)
}
