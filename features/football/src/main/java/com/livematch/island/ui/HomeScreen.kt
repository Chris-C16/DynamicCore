package com.livematch.island.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dynamiccore.core.ui.glass.LiquidButtonStyle
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.liquidPressEffect
import com.livematch.island.crests.ClubColorResolver
import com.livematch.island.crests.EspnLiveMatchCandidate
import com.livematch.island.crests.LeagueLogoRepository
import com.livematch.island.crests.LeagueStandingsRepository
import com.livematch.island.crests.MatchAutoEnricher
import com.livematch.island.crests.TeamCrestRepository
import com.livematch.island.engine.ClockDisplay
import com.livematch.island.engine.DirettaListenerService
import com.livematch.island.engine.MatchClock
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.island.CompetitionIconResolver
import com.livematch.island.island.IslandEventIcons
import com.livematch.island.island.MatchIslandForegroundService
import com.livematch.island.island.MatchIslandNotifier
import com.livematch.island.model.EventSide
import com.livematch.island.model.LiveMatch
import com.livematch.island.model.MatchEvent
import com.livematch.island.model.MatchEventType
import com.livematch.island.model.MatchPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val FootballCardShape = LiquidGlassTokens.RegularGlass.defaultShape
private val FootballInnerCardShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.RegularGlass.cornerRadius, 10.dp)
private val FootballSearchBarShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.RegularGlass.cornerRadius, 14.dp)
private val FootballBadgeShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.RegularGlass.cornerRadius, 14.dp)
private val FootballRankShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.RegularGlass.cornerRadius, 16.dp)
private val FootballWaitBadgeBrush = Brush.linearGradient(listOf(Color(0xFF0A84FF), Color(0xFF2563EB)))
private val FootballSimBadgeBrush = Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF059669)))
private val FootballProgressFullTimeBrush = Brush.horizontalGradient(
    listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.75f))
)
private val FootballProgressLiveBrush = Brush.horizontalGradient(
    listOf(Color(0xFF38BDF8), Color(0xFF34C759))
)
private val FootballProgressSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)
private val FootballInnerBorderBrush = LiquidGlassTokens.specularBorderBrush(
    LiquidGlassTokens.RegularGlass.specularAlpha * 0.7f
)

@Composable
private fun rememberMatchNowMs(match: LiveMatch?): Long {
    var nowMs by remember(match?.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(match?.id, match?.updatedAtMs, match?.period) {
        if (match == null || match.period == MatchPeriod.FULL_TIME) {
            nowMs = System.currentTimeMillis()
            return@LaunchedEffect
        }
        while (isActive) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }
    return nowMs
}

@Composable
fun HomeScreen(
    font: FontFamily,
    onOpenSettings: () -> Unit = {},
    showTopBar: Boolean = true
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()
    val activeMatch = remember(matches, activeMatchId) {
        matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull()
    }

    var showSimulatorSheet by remember { mutableStateOf(false) }
    var liveEspnCandidates by remember { mutableStateOf<List<EspnLiveMatchCandidate>?>(null) }
    var isLoadingLiveEspn by remember { mutableStateOf(false) }
    var liveEspnError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        DirettaListenerService.rescanActiveNotifications(context)
        val current = MatchStateRepository.getActiveMatch()
        if (current != null &&
            System.currentTimeMillis() - current.updatedAtMs > 30_000L
        ) {
            MatchIslandForegroundService.refreshScoreboardNow(context)
        }
    }

    fun triggerOnDemandLiveSearch() {
        DirettaListenerService.rescanActiveNotifications(context)
        if (isLoadingLiveEspn) return
        isLoadingLiveEspn = true
        liveEspnError = null
        scope.launch {
            val found = runCatching { LeagueStandingsRepository.fetchLiveScoreboardMatches() }
            found.onSuccess { list ->
                liveEspnCandidates = list
                if (list.isEmpty()) {
                    liveEspnError = "Nessuna partita attualmente in corso nei campionati principali."
                }
            }.onFailure {
                liveEspnError = "Errore di rete durante il recupero delle partite live."
            }
            isLoadingLiveEspn = false
        }
    }

    fun attachEspnLiveCandidate(candidate: EspnLiveMatchCandidate) {
        scope.launch(Dispatchers.IO) {
            val nowAttach = System.currentTimeMillis()
            val liveMatch = MatchStateRepository.ingestEspnLiveCandidate(
                candidate = candidate,
                nowMs = nowAttach
            )
            MatchIslandForegroundService.syncNow(
                context = context.applicationContext,
                forceFloat = false,
                isCriticalEvent = true,
                forceNotify = true
            )
            val enrichedCandidate = runCatching {
                withTimeoutOrNull(5_000L) {
                    MatchAutoEnricher.enrichCandidateMetadata(
                        context.applicationContext,
                        candidate
                    )
                }
            }.getOrNull()
            if (enrichedCandidate != null) {
                MatchStateRepository.applyAutoEnrichment(
                    matchId = liveMatch.id,
                    candidate = enrichedCandidate,
                    nowMs = System.currentTimeMillis()
                )
                MatchIslandForegroundService.syncNow(
                    context = context.applicationContext,
                    forceFloat = false,
                    isCriticalEvent = false,
                    forceNotify = true
                )
            }
        }
    }

    val activeKeyId = activeMatch?.id ?: "__empty__"
    val homeTeamName = activeMatch?.homeTeam.orEmpty()
    val awayTeamName = activeMatch?.awayTeam.orEmpty()

    val homeCrestBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = activeKeyId,
        key2 = homeTeamName
    ) {
        if (activeMatch == null || homeTeamName.isBlank()) {
            value = null
            return@produceState
        }
        val appCtx = context.applicationContext
        value = withContext(Dispatchers.IO) {
            TeamCrestRepository.getBestAvailableCrestInstant(appCtx, homeTeamName).bitmap
        }
        withTimeoutOrNull(4_500L) {
            TeamCrestRepository.getOrFetchCrest(appCtx, homeTeamName).bitmap
        }?.let { value = it }
    }
    val awayCrestBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = activeKeyId,
        key2 = awayTeamName
    ) {
        if (activeMatch == null || awayTeamName.isBlank()) {
            value = null
            return@produceState
        }
        val appCtx = context.applicationContext
        value = withContext(Dispatchers.IO) {
            TeamCrestRepository.getBestAvailableCrestInstant(appCtx, awayTeamName).bitmap
        }
        withTimeoutOrNull(4_500L) {
            TeamCrestRepository.getOrFetchCrest(appCtx, awayTeamName).bitmap
        }?.let { value = it }
    }
    val compLogoBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = activeKeyId,
        key2 = activeMatch?.competitionLogoUrl,
        key3 = activeMatch?.competitionName
    ) {
        val current = activeMatch
        if (current == null) {
            value = null
            return@produceState
        }
        val appCtx = context.applicationContext
        value = withContext(Dispatchers.IO) {
            LeagueLogoRepository.getCachedLogoInstant(
                context = appCtx,
                leagueSlug = current.scoreboardLeagueSlug,
                competitionName = current.competitionName
            )
        }
        withTimeoutOrNull(3_500L) {
            LeagueLogoRepository.getOrFetchLogo(
                context = appCtx,
                leagueSlug = current.scoreboardLeagueSlug,
                competitionName = current.competitionName,
                logoUrl = current.competitionLogoUrl
            )
        }?.let { value = it }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                top = 116.dp,
                bottom = 104.dp,
                start = 18.dp,
                end = 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
                    // iOS Large Title
                    item(key = "football_title") {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Partita",
                                fontFamily = font,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.9).sp,
                                color = Color.White
                            )
                            Text(
                                text = activeMatch?.let {
                                    "${it.homeTeam} ${it.homeScore} – ${it.awayScore} ${it.awayTeam}"
                                } ?: "Aggancia una partita live",
                                fontFamily = font,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = (-0.2).sp,
                                color = Color.White.copy(alpha = 0.62f)
                            )
                        }
                    }

                    // Selettore rapido Multi-Partita stile iOS
                    if (matches.isNotEmpty()) {
                        item(key = "football_match_selector") {
                            MatchSelectorChipsRow(
                                matches = matches,
                                activeMatch = activeMatch,
                                font = font,
                                onSelectMatch = { m ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch(Dispatchers.IO) {
                                        MatchStateRepository.switchActiveMatch(m.id)
                                        MatchIslandForegroundService.syncNow(
                                            context = context.applicationContext,
                                            forceFloat = false,
                                            isCriticalEvent = true,
                                            forceNotify = true
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // Hero Scoreboard Card stile iOS Sports Live Activity
                    item(key = "football_hero_card") {
                        ActiveMatchHeroCard(
                            match = activeMatch,
                            homeCrest = homeCrestBitmap,
                            awayCrest = awayCrestBitmap,
                            compLogo = compLogoBitmap,
                            font = font,
                            onCloseMatch = { matchId ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch(Dispatchers.IO) {
                                    MatchStateRepository.removeMatch(matchId)
                                    MatchIslandForegroundService.syncNow(context.applicationContext, forceFloat = false)
                                }
                            }
                        )
                    }

                    // Ricerca On-Demand Partite Live Ora (ESPN Scoreboard)
                    item(key = "football_espn_finder") {
                        LiveEspnFinderCard(
                            candidates = liveEspnCandidates,
                            attachedMatches = matches,
                            isLoading = isLoadingLiveEspn,
                            errorMessage = liveEspnError,
                            font = font,
                            onSearchClick = { triggerOnDemandLiveSearch() },
                            onSelectCandidate = { candidate -> attachEspnLiveCandidate(candidate) },
                            onClearResults = {
                                liveEspnCandidates = null
                                liveEspnError = null
                            }
                        )
                    }

                    // Sezione Strumenti / Simulatore stile iOS Inset Grouped
                    item(key = "football_tools") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "STRUMENTI & TEST",
                                fontFamily = font,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.6.sp,
                                color = Color.White.copy(alpha = 0.56f),
                                modifier = Modifier.padding(start = 16.dp)
                            )

                            FootballGlassGroup {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .liquidPressEffect(
                                            pressedScale = 0.985f,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                showSimulatorSheet = true
                                            }
                                        )
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    FootballSquircleBadge(FootballSimBadgeBrush) {
                                        Text("⚽", fontSize = 16.sp)
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Simulatore & Test Alert",
                                            fontFamily = font,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = (-0.25).sp,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "13 eventi · anteprima HyperIsland",
                                            fontFamily = font,
                                            fontSize = 13.sp,
                                            color = Color.White.copy(alpha = 0.58f)
                                        )
                                    }

                                    Text(
                                        text = "›",
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White.copy(alpha = 0.36f),
                                        modifier = Modifier.offset(y = (-1).dp)
                                    )
                                }
                            }
                        }
                    }
        }

        if (showTopBar) {
            // Top bar flottante iOS 26 (usata solo nella build standalone)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FootballTopStatusPill(activeMatch = activeMatch, font = font)

                LiquidGlassSurface(
                    modifier = Modifier.size(40.dp),
                    token = LiquidGlassTokens.ClearGlass,
                    shape = CircleShape,
                    pressedScale = 0.90f,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenSettings()
                    }
                ) {
                    FootballGearGlyph()
                }
            }
        }

        // Sheet in-window Liquid Glass per il Simulatore (zero Material 3 ModalBottomSheet)
        if (showSimulatorSheet) {
            BackHandler { showSimulatorSheet = false }
        }

        AnimatedVisibility(
            visible = showSimulatorSheet,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(170))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LiquidGlassTokens.ModalScrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showSimulatorSheet = false }
                    )
            )
        }

        AnimatedVisibility(
            visible = showSimulatorSheet,
            enter = slideInVertically(
                initialOffsetY = { it / 3 },
                animationSpec = spring(
                    dampingRatio = 0.80f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                targetOffsetY = { it / 3 },
                animationSpec = tween(170)
            ) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 12.dp)
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.90f)
                    .padding(horizontal = 8.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
                token = LiquidGlassTokens.FrostedSheetGlass,
                shape = LiquidGlassTokens.FrostedSheetGlass.defaultShape,
                contentAlignment = Alignment.TopStart
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.34f))
                    )

                    Spacer(Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .padding(horizontal = 16.dp)
                    ) {
                        Text(
                            text = "Simulatore Live",
                            fontFamily = font,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.35).sp,
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center)
                        )

                        LiquidGlassSurface(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .height(34.dp),
                            token = LiquidGlassTokens.ClearGlass,
                            shape = CircleShape,
                            pressedScale = 0.94f,
                            onClick = { showSimulatorSheet = false }
                        ) {
                            Text(
                                text = "Fine",
                                fontFamily = font,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.2).sp,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp)
                    ) {
                        LiveSimulatorPanelCard(
                            font = font,
                            scope = scope
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FootballTopStatusPill(activeMatch: LiveMatch?, font: FontFamily) {
    val nowMs = rememberMatchNowMs(activeMatch)
    val statusText = if (activeMatch == null) {
        "In attesa di una partita live"
    } else {
        "${activeMatch.competitionName} · ${MatchClock.computeDisplay(activeMatch, nowMs).label}"
    }
    val statusColor = if (activeMatch == null) Color.White.copy(alpha = 0.45f) else Color(0xFF34C759)

    LiquidGlassSurface(
        modifier = Modifier.height(36.dp),
        token = LiquidGlassTokens.ClearGlass,
        shape = CircleShape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )
            Text(
                text = statusText,
                fontFamily = font,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.15).sp,
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MatchSelectorChipsRow(
    matches: List<LiveMatch>,
    activeMatch: LiveMatch?,
    font: FontFamily,
    onSelectMatch: (LiveMatch) -> Unit
) {
    val nowMs = rememberMatchNowMs(activeMatch)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        matches.forEach { m ->
            key(m.id) {
                val selected = m.id == activeMatch?.id
                val clk = MatchClock.computeDisplay(m, nowMs)
                LiquidGlassSurface(
                    token = LiquidGlassTokens.ClearGlass,
                    shape = CircleShape,
                    pressedScale = 0.97f,
                    onClick = { onSelectMatch(m) }
                ) {
                    Text(
                        text = "${m.homeCode} ${m.homeScore}–${m.awayScore} ${m.awayCode} · ${clk.label}",
                        fontFamily = font,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 12.5.sp,
                        letterSpacing = (-0.15).sp,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveMatchHeroCard(
    match: LiveMatch?,
    homeCrest: Bitmap?,
    awayCrest: Bitmap?,
    compLogo: Bitmap?,
    font: FontFamily,
    onCloseMatch: (String) -> Unit
) {
    if (match == null) {
        FootballGlassGroup {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                FootballSquircleBadge(FootballWaitBadgeBrush) {
                    Text("⚽", fontSize = 17.sp)
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "In attesa di una partita live",
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp,
                        letterSpacing = (-0.3).sp,
                        color = Color.White
                    )
                    Text(
                        text = "Ricevi una notifica da Diretta / Flashscore, cerca una gara già iniziata qui sotto oppure usa il Simulatore.",
                        fontFamily = font,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
            }
        }
        return
    }

    val nowMs = rememberMatchNowMs(match)
    val clock: ClockDisplay = MatchClock.computeDisplay(match, nowMs)
    val activeAlert = match.activeAlertAt(nowMs)
    val isGoalAlert = activeAlert != null &&
        (activeAlert.type == MatchEventType.GOAL || activeAlert.type == MatchEventType.PENALTY_SCORED)

    FootballGlassGroup {
        AnimatedContent(
            targetState = isGoalAlert,
            transitionSpec = {
                fadeIn(tween(240)) togetherWith fadeOut(tween(240))
            },
            label = "activeMatchGoalTransition"
        ) { showGoalScene ->
            if (showGoalScene && activeAlert != null) {
                val isAwayGoal = activeAlert.side == com.livematch.island.model.EventSide.AWAY
                val scoringTeamName = if (isAwayGoal) match.awayTeam else match.homeTeam
                val scoringCode = if (isAwayGoal) match.awayCode else match.homeCode
                val scoringColorHex = if (isAwayGoal) match.awayColorHex else match.homeColorHex
                val scoringClub = remember(scoringTeamName, scoringCode, scoringColorHex) {
                    com.livematch.island.crests.Big5ClubRegistry.findClub(scoringTeamName)
                        ?: com.livematch.island.island.Big5GoalCelebrationRenderer.buildFallbackProfile(
                            teamName = scoringTeamName,
                            shortCode = scoringCode,
                            primaryColorHex = scoringColorHex,
                            secondaryColorHex = "#FF0F172A"
                        )
                }
                BroadcastGoalOverlay(
                    match = match,
                    scoringClub = scoringClub,
                    scoringCrest = if (isAwayGoal) awayCrest else homeCrest,
                    clockLabel = clock.label,
                    font = font,
                    onDismiss = { MatchStateRepository.dismissActiveAlert(match.id) }
                )
            } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            val progressFraction = (clock.progress.toFloat() / clock.maxProgress.coerceAtLeast(1).toFloat())
                .coerceIn(0f, 1f)
            val compHeader = match.competitionHeaderText()
            val compAccent = remember(match.competitionAccentHex) {
                runCatching { Color(android.graphics.Color.parseColor(match.competitionAccentHex)) }
                    .getOrDefault(Color(0xFF60A5FA))
            }

            if (compHeader.isNotBlank()) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .border(0.6.dp, compAccent.copy(alpha = 0.45f), CircleShape),
                    token = LiquidGlassTokens.ClearGlass,
                    shape = CircleShape,
                    tintColor = Color(0xFF0A0F1A).copy(alpha = 0.30f),
                    accentTintColor = compAccent.copy(alpha = 0.18f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.5.dp)
                    ) {
                        CompetitionLogoImage(
                            bitmap = compLogo,
                            competitionName = match.competitionName,
                            leagueSlug = match.scoreboardLeagueSlug,
                            size = 15.dp
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = compHeader,
                            fontFamily = font,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                            letterSpacing = (-0.1).sp,
                            color = Color.White
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Casa
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    CrestImage(bitmap = homeCrest, size = 56.dp, teamName = match.homeTeam)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = match.homeTeam,
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        letterSpacing = (-0.2).sp,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = match.homeCode,
                            fontFamily = font,
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.52f)
                        )
                        if (!match.isKnockout && match.homeRank != null) {
                            Spacer(Modifier.width(5.dp))
                            LiquidGlassSurface(
                                token = LiquidGlassTokens.ClearGlass,
                                shape = FootballRankShape
                            ) {
                                Text(
                                    text = "${match.homeRank}°",
                                    fontFamily = font,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 10.sp,
                                    color = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }

                // Risultato centrale
                val heroAlert = match.activeAlertAt(nowMs)
                val heroAlertColor = remember(heroAlert?.colorHex) {
                    heroAlert?.colorHex?.let { hex ->
                        runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()
                    } ?: Color(0xFF34C759)
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = "${match.homeScore} – ${match.awayScore}",
                        fontFamily = font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 36.sp,
                        letterSpacing = (-0.8).sp,
                        color = if (heroAlert != null) heroAlertColor else Color.White
                    )
                    Spacer(Modifier.height(6.dp))
                    val isFullTime = match.period == MatchPeriod.FULL_TIME
                    val badgeAccent = when {
                        isFullTime -> Color.White
                        heroAlert != null -> heroAlertColor
                        else -> Color(0xFF34C759)
                    }
                    val badgeText = MatchIslandNotifier.formatCenterBadgeText(match, heroAlert, clock)
                    LiquidGlassSurface(
                        modifier = Modifier.border(0.6.dp, badgeAccent.copy(alpha = 0.45f), CircleShape),
                        token = LiquidGlassTokens.ClearGlass,
                        shape = CircleShape,
                        tintColor = Color(0xFF0A0F1A).copy(alpha = 0.30f),
                        accentTintColor = badgeAccent.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = badgeText,
                            fontFamily = font,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = when {
                                isFullTime -> Color.White.copy(alpha = 0.85f)
                                heroAlert != null -> Color.White
                                else -> Color(0xFF86EFAC)
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                // Trasferta
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    CrestImage(bitmap = awayCrest, size = 56.dp, teamName = match.awayTeam)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = match.awayTeam,
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        letterSpacing = (-0.2).sp,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = match.awayCode,
                            fontFamily = font,
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.52f)
                        )
                        if (!match.isKnockout && match.awayRank != null) {
                            Spacer(Modifier.width(5.dp))
                            LiquidGlassSurface(
                                token = LiquidGlassTokens.ClearGlass,
                                shape = FootballRankShape
                            ) {
                                Text(
                                    text = "${match.awayRank}°",
                                    fontFamily = font,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 10.sp,
                                    color = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Barra avanzamento partita sottile stile iOS (animazione spring senza relayout)
            val progressBrush = if (match.period == MatchPeriod.FULL_TIME) {
                FootballProgressFullTimeBrush
            } else {
                FootballProgressLiveBrush
            }
            val animatedProgressState = animateFloatAsState(
                targetValue = progressFraction,
                animationSpec = FootballProgressSpring,
                label = "football_progress"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .drawBehind {
                        val w = size.width * animatedProgressState.value
                        if (w > 0.5f) {
                            val r = size.height * 0.5f
                            drawRoundRect(
                                brush = progressBrush,
                                size = Size(w, size.height),
                                cornerRadius = CornerRadius(r, r)
                            )
                        }
                    }
            )

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CRONOLOGIA EVENTI",
                    fontFamily = font,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.5.sp,
                    letterSpacing = 0.6.sp,
                    color = Color.White.copy(alpha = 0.54f)
                )
                LiquidGlassButton(
                    style = LiquidButtonStyle.Destructive,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                    onClick = { onCloseMatch(match.id) }
                ) {
                    Text(
                        text = "Chiudi",
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                }
            }

            if (match.timeline.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(FootballInnerCardShape)
                        .background(LiquidGlassTokens.InnerFieldTintColor)
                        .border(
                            LiquidGlassTokens.RegularGlass.borderWidth * 0.65f,
                            FootballInnerBorderBrush,
                            FootballInnerCardShape
                        )
                ) {
                    val shownEvents = match.timeline.take(8)
                    shownEvents.forEachIndexed { index, ev ->
                        key("${ev.timestampMs}_${ev.minuteDisplay}_${ev.type}_${ev.side}_$index") {
                            if (index > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 52.dp)
                                        .height(0.5.dp)
                                        .background(Color.White.copy(alpha = 0.10f))
                                )
                            }
                            TimelineEventRow(event = ev, match = match, font = font)
                        }
                    }
                }
            }
        }
            }
        }
    }
}

@Composable
private fun TimelineEventRow(
    event: MatchEvent,
    match: LiveMatch,
    font: FontFamily
) {
    val sideTag = when (event.side) {
        EventSide.HOME -> match.homeCode
        EventSide.AWAY -> match.awayCode
        EventSide.NEUTRAL -> "LIVE"
    }
    val accent = when (event.type) {
        MatchEventType.GOAL, MatchEventType.PENALTY_SCORED -> Color(0xFF4ADE80)
        MatchEventType.PENALTY_MISSED -> Color(0xFFFB7185)
        MatchEventType.VAR_CHECK -> Color(0xFFC084FC)
        MatchEventType.VAR_DISALLOWED -> Color(0xFFF97316)
        MatchEventType.PENALTY_AWARDED -> Color(0xFFF59E0B)
        MatchEventType.VAR_PENALTY -> Color(0xFFEC4899)
        MatchEventType.YELLOW_CARD -> Color(0xFFFACC15)
        MatchEventType.RED_CARD, MatchEventType.DOUBLE_YELLOW -> Color(0xFFF87171)
        MatchEventType.SUBSTITUTION -> Color(0xFF38BDF8)
        MatchEventType.ADDED_TIME -> Color(0xFF14B8A6)
        else -> Color(0xFF93C5FD)
    }
    val eventIconBitmap = remember(event.type) {
        IslandEventIcons.getEventFrames6(event.type, isGoalHighlight = false).first().asImageBitmap()
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = event.minuteDisplay.ifBlank { "•" },
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = accent,
            modifier = Modifier.width(40.dp)
        )
        Image(
            bitmap = eventIconBitmap,
            contentDescription = null,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = event.description,
            fontFamily = font,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            color = Color.White,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = sideTag,
            fontFamily = font,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.56f)
        )
    }
}

@Composable
private fun CrestImage(bitmap: Bitmap?, size: Dp, teamName: String = "") {
    val context = LocalContext.current
    val imageBitmap = remember(bitmap) {
        bitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }?.asImageBitmap()
    }
    val borderColor = remember(imageBitmap, teamName, context) {
        if (imageBitmap == null && teamName.isNotBlank()) {
            Color(ClubColorResolver.resolveImmediate(context, teamName).primary)
        } else {
            Color.White.copy(alpha = 0.22f)
        }
    }
    val containerBrush = remember(imageBitmap) {
        if (imageBitmap == null) {
            Brush.verticalGradient(
                listOf(Color(0xFF162033), Color(0xFF0A0F1A))
            )
        } else {
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.09f))
            )
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size + 8.dp)
            .clip(CircleShape)
            .background(containerBrush)
            .border(if (imageBitmap == null) 1.5.dp else 0.65.dp, borderColor, CircleShape)
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                modifier = Modifier.size(size)
            )
        } else if (teamName.isNotBlank()) {
            val code = remember(teamName) {
                com.livematch.island.model.TeamIdentityHelper.generateTeamCode(teamName)
            }
            Text(
                text = code,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.27f).coerceIn(11f, 16f).sp,
                letterSpacing = 0.6.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CompetitionLogoImage(
    bitmap: Bitmap?,
    competitionName: String,
    leagueSlug: String? = null,
    size: Dp
) {
    val imageBitmap = remember(bitmap) {
        bitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }?.asImageBitmap()
    }
    if (imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = Modifier.size(size)
        )
    } else {
        Image(
            painter = painterResource(id = CompetitionIconResolver.resolveDrawableRes(competitionName, leagueSlug)),
            contentDescription = null,
            modifier = Modifier.size(size)
        )
    }
}

@Composable
private fun LiveEspnFinderCard(
    candidates: List<EspnLiveMatchCandidate>?,
    attachedMatches: List<LiveMatch>,
    isLoading: Boolean,
    errorMessage: String?,
    font: FontFamily,
    onSearchClick: () -> Unit,
    onSelectCandidate: (EspnLiveMatchCandidate) -> Unit,
    onClearResults: () -> Unit
) {
    val context = LocalContext.current
    var filterQuery by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "PARTITE LIVE ORA",
            fontFamily = font,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.6.sp,
            color = Color.White.copy(alpha = 0.56f),
            modifier = Modifier.padding(start = 16.dp)
        )

        FootballGlassGroup {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Ricerca On-Demand",
                            fontFamily = font,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            letterSpacing = (-0.25).sp,
                            color = Color.White
                        )
                        Text(
                            text = "Aggancia gare già iniziate senza consumare batteria",
                            fontFamily = font,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            color = Color.White.copy(alpha = 0.58f)
                        )
                    }

                    LiquidGlassButton(
                        style = LiquidButtonStyle.Accent,
                        accentColor = Color(0xFF38BDF8),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        enabled = !isLoading,
                        onClick = onSearchClick
                    ) {
                        Text(
                            text = when {
                                isLoading -> "Ricerca…"
                                candidates == null -> "Cerca ora"
                                else -> "↻ Aggiorna"
                            },
                            fontFamily = font,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            letterSpacing = (-0.15).sp
                        )
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = errorMessage,
                        fontFamily = font,
                        fontSize = 12.5.sp,
                        color = Color(0xFFFCD34D)
                    )
                }

                if (!candidates.isNullOrEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    val trimmedFilter = filterQuery.trim()
                    val filtered by remember(candidates) {
                        derivedStateOf {
                            val q = filterQuery.trim()
                            if (q.isBlank()) candidates
                            else candidates.filter { c ->
                                c.homeTeam.contains(q, ignoreCase = true) ||
                                    c.awayTeam.contains(q, ignoreCase = true) ||
                                    c.competitionName.contains(q, ignoreCase = true) ||
                                    c.matchdayOrRound.contains(q, ignoreCase = true)
                            }
                        }
                    }

                    // Campo di ricerca iOS Search Bar
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(FootballSearchBarShape)
                            .background(LiquidGlassTokens.InnerFieldTintColor)
                            .border(
                                LiquidGlassTokens.RegularGlass.borderWidth * 0.7f,
                                FootballInnerBorderBrush,
                                FootballSearchBarShape
                            )
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = "⌕",
                            fontSize = 15.sp,
                            color = Color.White.copy(alpha = 0.48f),
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (filterQuery.isEmpty()) {
                                Text(
                                    text = "Squadra, campionato o coppa",
                                    fontFamily = font,
                                    fontSize = 13.sp,
                                    color = Color.White.copy(alpha = 0.45f)
                                )
                            }
                            BasicTextField(
                                value = filterQuery,
                                onValueChange = { filterQuery = it },
                                singleLine = true,
                                cursorBrush = SolidColor(Color(0xFF60A5FA)),
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 13.5.sp,
                                    fontFamily = font,
                                    fontWeight = FontWeight.Normal
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (filterQuery.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .clickable { filterQuery = "" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "✕",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${filtered.size} partite live · tocca per agganciare",
                            fontFamily = font,
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.52f)
                        )
                        Text(
                            text = "Chiudi",
                            fontFamily = font,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = Color(0xFF60A5FA),
                            modifier = Modifier.liquidPressEffect(
                                onClick = onClearResults,
                                pressedScale = 0.90f
                            )
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    if (filtered.isEmpty()) {
                        Text(
                            text = "Nessuna partita corrispondente a \"$trimmedFilter\".",
                            fontFamily = font,
                            fontSize = 12.5.sp,
                            color = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(FootballInnerCardShape)
                                .background(LiquidGlassTokens.InnerFieldTintColor)
                                .border(
                                    LiquidGlassTokens.RegularGlass.borderWidth * 0.65f,
                                    FootballInnerBorderBrush,
                                    FootballInnerCardShape
                                )
                        ) {
                            filtered.forEachIndexed { index, c ->
                                key(c.espnEventId) {
                                    if (index > 0) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 44.dp)
                                                .height(0.5.dp)
                                                .background(Color.White.copy(alpha = 0.10f))
                                        )
                                    }

                                    val rowCompBitmap by produceState<Bitmap?>(
                                        initialValue = null,
                                        key1 = c.espnEventId,
                                        key2 = c.competitionLogoUrl
                                    ) {
                                        val appCtx = context.applicationContext
                                        val cached = withContext(Dispatchers.IO) {
                                            LeagueLogoRepository.getCachedLogoInstant(
                                                appCtx,
                                                c.leagueCode,
                                                c.competitionName
                                            )
                                        }
                                        if (cached != null) value = cached
                                        val fetched = withTimeoutOrNull(3_000L) {
                                            LeagueLogoRepository.getOrFetchLogo(
                                                context = appCtx,
                                                leagueSlug = c.leagueCode,
                                                competitionName = c.competitionName,
                                                logoUrl = c.competitionLogoUrl
                                            )
                                        }
                                        if (fetched != null) value = fetched
                                    }
                                    val scorersSummary = remember(c.events) {
                                        c.events.joinToString(" · ") { ev ->
                                            val icon = when {
                                                ev.isRedCard -> "🟥"
                                                ev.isYellowCard -> "🟨"
                                                else -> "⚽"
                                            }
                                            "$icon ${ev.minuteDisplay} ${ev.description}"
                                        }
                                    }
                                    val isInPill = remember(attachedMatches, c.espnEventId, c.homeTeam, c.awayTeam) {
                                        attachedMatches.any { m ->
                                            m.scoreboardEventId == c.espnEventId ||
                                                (MatchAutoEnricher.teamsMatchFuzzy(m.homeTeam, c.homeTeam) &&
                                                    MatchAutoEnricher.teamsMatchFuzzy(m.awayTeam, c.awayTeam))
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (isInPill) Color(0xFF34C759).copy(alpha = 0.12f)
                                                else Color.Transparent
                                            )
                                            .liquidPressEffect(
                                                pressedScale = 0.985f,
                                                onClick = { onSelectCandidate(c) }
                                            )
                                            .padding(horizontal = 12.dp, vertical = 11.dp)
                                    ) {
                                        CompetitionLogoImage(
                                            bitmap = rowCompBitmap,
                                            competitionName = c.competitionName,
                                            leagueSlug = c.leagueCode,
                                            size = 22.dp
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = listOf(c.competitionName, c.matchdayOrRound)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" · "),
                                                fontFamily = font,
                                                fontSize = 11.sp,
                                                color = Color.White.copy(alpha = 0.52f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${c.homeTeam} ${c.homeScore} – ${c.awayScore} ${c.awayTeam}",
                                                fontFamily = font,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.5.sp,
                                                letterSpacing = (-0.25).sp,
                                                color = Color.White,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (scorersSummary.isNotBlank()) {
                                                Text(
                                                    text = scorersSummary,
                                                    fontFamily = font,
                                                    fontSize = 11.sp,
                                                    color = Color.White.copy(alpha = 0.65f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = c.minuteDisplay,
                                                fontFamily = font,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                color = Color(0xFF4ADE80)
                                            )
                                            Spacer(Modifier.height(3.dp))
                                            if (isInPill) {
                                                Text(
                                                    text = "In Pillola ✓",
                                                    fontFamily = font,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 10.5.sp,
                                                    color = Color(0xFF86EFAC),
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(Color(0xFF16A34A).copy(alpha = 0.28f))
                                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            } else {
                                                Text(
                                                    text = "Aggancia",
                                                    fontFamily = font,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 11.sp,
                                                    color = Color(0xFF60A5FA)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FootballGlassGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        token = LiquidGlassTokens.RegularGlass,
        shape = FootballCardShape,
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun FootballSquircleBadge(
    brush: Brush,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(FootballBadgeShape)
            .background(brush)
            .border(0.5.dp, Color.White.copy(alpha = 0.30f), FootballBadgeShape),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun FootballGearGlyph() {
    Box(
        modifier = Modifier
            .size(18.dp)
            .drawWithCache {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.44f
                val innerR = size.minDimension * 0.18f
                val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                val innerStroke = Stroke(width = 1.62.dp.toPx(), cap = StrokeCap.Round)
                val spokes = Array(8) { i ->
                    val angle = i * (PI / 4.0)
                    Offset(cx + (outerR * 0.70f * cos(angle)).toFloat(), cy + (outerR * 0.70f * sin(angle)).toFloat()) to
                        Offset(cx + (outerR * cos(angle)).toFloat(), cy + (outerR * sin(angle)).toFloat())
                }
                onDrawBehind {
                    spokes.forEach { (start, end) ->
                        drawLine(Color.White, start, end, strokeWidth = stroke.width, cap = StrokeCap.Round)
                    }
                    drawCircle(Color.White, radius = outerR * 0.66f, style = stroke)
                    drawCircle(Color.White, radius = innerR, style = innerStroke)
                }
            }
    )
}