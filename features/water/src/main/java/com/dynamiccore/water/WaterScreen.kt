package com.dynamiccore.water

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val WaterCardShape = LiquidGlassTokens.RegularGlass.defaultShape
private val WaterStreakBadgeShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.RegularGlass.cornerRadius, 14.dp)
private val WaterCelebrationCardShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.FrostedSheetGlass.cornerRadius, 12.dp)
private val WaterButtonTint = Color(0xFF38BDF8).copy(alpha = 0.14f)
private val WaterButtonAccent = Color(0xFF38BDF8)
private val WaterStreakTestTint = Color(0xFFF97316).copy(alpha = 0.16f)
private val WaterStreakTestAccent = Color(0xFFFB923C)
private val WaterProgressBrush = Brush.horizontalGradient(listOf(Color(0xFF1D4ED8), Color(0xFF38BDF8)))
private val WaterStreakBadgeBrush = Brush.linearGradient(listOf(Color(0xFF2563EB), Color(0xFF0EA5E9)))
private val WaterStreakFireBrush = Brush.linearGradient(listOf(Color(0xFFF97316), Color(0xFFFACC15)))
private val WaterStreakPenaltyBrush = Brush.linearGradient(listOf(Color(0xFFDC2626), Color(0xFFF97316)))
private val WaterProgressSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)
private val WaterStreakBadgeSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioMediumBouncy,
    stiffness = Spring.StiffnessMedium
)

@Composable
fun WaterScreen(
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    showTopBar: Boolean = true
) {
    val context = LocalContext.current
    val preferences = remember(context) { WaterPreferences(context) }
    val haptic = LocalHapticFeedback.current
    val persistedSnapshot by WaterPreferences.snapshots.collectAsState()
    var snapshot by remember { mutableStateOf(preferences.snapshot()) }
    var celebrationTrigger by remember { mutableIntStateOf(0) }
    var celebratedStreakDays by remember { mutableIntStateOf(snapshot.streakDays.coerceAtLeast(1)) }
    var showCelebrationOverlay by remember { mutableStateOf(false) }

    LaunchedEffect(persistedSnapshot) {
        persistedSnapshot?.let { snapshot = it }
    }

    var isResumed by remember(context) {
        mutableStateOf(
            (context as? androidx.lifecycle.LifecycleOwner)
                ?.lifecycle
                ?.currentState
                ?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ?: true
        )
    }
    DisposableEffect(context) {
        val owner = context as? androidx.lifecycle.LifecycleOwner
            ?: return@DisposableEffect onDispose { }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            isResumed = owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(context, isResumed) {
        if (!isResumed) return@LaunchedEffect
        snapshot = preferences.snapshot()
        WaterReminderScheduler.ensureScheduled(context)
        while (isResumed) {
            val now = LocalDateTime.now()
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
            delay(Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L))
            snapshot = preferences.snapshot()
        }
    }

    val addWater: (Int) -> Unit = remember(preferences, context, haptic) {
        { amount ->
            val previous = snapshot
            val updated = preferences.addIntake(amount)
            snapshot = updated
            val notifier = WaterIslandNotifier(context)
            if (notifier.hasActiveReminder()) {
                notifier.completeReminderAndAutoDismiss(updated, amount)
            } else {
                notifier.cancelReminder()
            }
            WaterReminderScheduler.reschedule(context)

            val hitGoalNow = !previous.goalReached && updated.goalReached
            val streakIncreased = updated.streakDays > previous.streakDays
            if (hitGoalNow || streakIncreased) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                celebratedStreakDays = updated.streakDays.coerceAtLeast(1)
                celebrationTrigger += 1
                showCelebrationOverlay = true
            }
        }
    }

    val topBarInset = WindowInsets.statusBars.union(WindowInsets.displayCutout)
        .asPaddingValues()
        .calculateTopPadding()

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topBarInset + 72.dp,
                bottom = 112.dp,
                start = 18.dp,
                end = 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
                item(key = "water_header") {
                    Column(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Acqua",
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.9).sp,
                            color = Color.White
                        )
                        Text(
                            text = "Un promemoria gentile, al tuo ritmo",
                            fontSize = 15.sp,
                            letterSpacing = (-0.2).sp,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                    }
                }

                item(key = "water_goal_card") {
                    WaterGlassCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "Obiettivo di oggi",
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Puoi modificare il target nelle impostazioni",
                                        fontSize = 12.5.sp,
                                        color = Color.White.copy(alpha = 0.58f)
                                    )
                                }
                                Text(
                                    text = "💧",
                                    fontSize = 24.sp
                                )
                            }

                            val animatedIntakeMl by animateIntAsState(
                                targetValue = snapshot.intakeMl,
                                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                                label = "water_intake_counter"
                            )
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "$animatedIntakeMl",
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.8).sp,
                                    color = Color.White
                                )
                                Text(
                                    text = "/ ${snapshot.goalMl} ml",
                                    modifier = Modifier.padding(bottom = 5.dp),
                                    fontSize = 14.sp,
                                    color = Color.White.copy(alpha = 0.62f)
                                )
                            }

                            val animatedProgressState = animateFloatAsState(
                                targetValue = snapshot.progress.coerceIn(0f, 1f),
                                animationSpec = WaterProgressSpring,
                                label = "water_progress"
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .drawBehind {
                                        val w = size.width * animatedProgressState.value
                                        if (w > 0.5f) {
                                            val r = size.height * 0.5f
                                            drawRoundRect(
                                                brush = WaterProgressBrush,
                                                size = Size(w, size.height),
                                                cornerRadius = CornerRadius(r, r)
                                            )
                                        }
                                    }
                            )

                            Text(
                                text = if (snapshot.goalReached) {
                                    "Obiettivo raggiunto. Ottimo lavoro."
                                } else {
                                    "Ancora ${snapshot.goalMl - snapshot.intakeMl} ml per il target."
                                },
                                fontSize = 13.sp,
                                color = Color(0xFFBAE6FD)
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                WaterActionButton(
                                    modifier = Modifier.weight(1f),
                                    text = "+250 ml",
                                    onClick = { addWater(250) }
                                )
                                WaterActionButton(
                                    modifier = Modifier.weight(1f),
                                    text = "+500 ml",
                                    onClick = { addWater(500) }
                                )
                            }
                        }
                    }
                }

                item(key = "water_streak_card") {
                    WaterGlassCard {
                        val isPenalty = snapshot.missedDayNoticePending || snapshot.lostStreakDays > 0
                        val isFlameActive = !isPenalty && (snapshot.streakDays > 0 || snapshot.goalReached)
                        val animatedStreakDays by animateIntAsState(
                            targetValue = snapshot.streakDays,
                            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                            label = "water_streak_counter"
                        )
                        val badgeScale by animateFloatAsState(
                            targetValue = if (isFlameActive) 1.06f else 1f,
                            animationSpec = WaterStreakBadgeSpring,
                            label = "water_streak_badge_scale"
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .graphicsLayer {
                                        scaleX = badgeScale
                                        scaleY = badgeScale
                                    }
                                    .clip(WaterStreakBadgeShape)
                                    .background(
                                        when {
                                            isPenalty -> WaterStreakPenaltyBrush
                                            isFlameActive -> WaterStreakFireBrush
                                            else -> WaterStreakBadgeBrush
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when {
                                        isPenalty -> "💀"
                                        isFlameActive -> "🔥"
                                        else -> "💧"
                                    },
                                    fontSize = 20.sp
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = WaterIronicCopy.streakHeadline(snapshot),
                                        modifier = Modifier.weight(1f, fill = false),
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isPenalty) Color(0xFFFCA5A5) else Color.White
                                    )
                                    if (!isPenalty && animatedStreakDays > 0) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(Color(0xFFF97316).copy(alpha = 0.22f))
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "${animatedStreakDays}gg",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFFDBA74)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = WaterIronicCopy.streakSubcopy(snapshot),
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    color = when {
                                        isPenalty -> Color(0xFFFECACA)
                                        snapshot.ignoredRemindersCount > 0 && !snapshot.goalReached -> Color(0xFFFDE68A)
                                        else -> Color.White.copy(alpha = 0.68f)
                                    }
                                )
                            }
                        }
                    }
                }

                item(key = "water_reminder_card") {
                    WaterGlassCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "Promemoria",
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = if (snapshot.remindersEnabled) {
                                    "Ogni ${snapshot.reminderIntervalMinutes} min · ${
                                        WaterPreferences.formatTime(snapshot.activeStartMinute)
                                    }–${WaterPreferences.formatTime(snapshot.activeEndMinute)}"
                                } else {
                                    "Promemoria in pausa"
                                },
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.62f)
                            )
                        }
                    }
                }
                // Aggiungi questo dentro WaterScreen, ad esempio subito sotto la card dei promemoria:
                item(key = "water_sim_card") {
                    WaterGlassCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Simulazione Promemoria",
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = "Testa l'apparizione della notifica e lo stato sulla HyperIsland.",
                                fontSize = 12.5.sp,
                                color = Color.White.copy(alpha = 0.58f)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                WaterActionButton(
                                    modifier = Modifier.weight(1f),
                                    text = "Simula promemoria ora",
                                    onClick = {
                                        val notifier = WaterIslandNotifier(context)
                                        notifier.postReminder(snapshot, missedYesterday = snapshot.missedDayNoticePending)
                                    }
                                )
                                WaterActionButton(
                                    modifier = Modifier.weight(1f),
                                    text = "Testa streak 🔥",
                                    tintColor = WaterStreakTestTint,
                                    accentTintColor = WaterStreakTestAccent,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        celebratedStreakDays = (snapshot.streakDays + 1).coerceAtLeast(1)
                                        celebrationTrigger += 1
                                        showCelebrationOverlay = true
                                    }
                                )
                            }
                        }
                    }
                }
        }

        if (showTopBar) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidGlassSurface(
                    modifier = Modifier.weight(1f).height(36.dp),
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
                                .background(if (snapshot.remindersEnabled) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.40f))
                        )
                        Text(
                            text = if (snapshot.remindersEnabled) {
                                "Obiettivo ${snapshot.goalMl} ml"
                            } else {
                                "Promemoria in pausa"
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                LiquidGlassSurface(
                    modifier = Modifier.size(40.dp),
                    token = LiquidGlassTokens.ClearGlass,
                    shape = CircleShape,
                    pressedScale = 0.97f,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenSettings()
                    }
                ) {
                    Text("⚙", fontSize = 17.sp, color = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = showCelebrationOverlay,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(240)),
            modifier = Modifier.fillMaxSize()
        ) {
            WaterStreakCelebrationOverlay(
                triggerKey = celebrationTrigger,
                streakDays = celebratedStreakDays,
                onDismiss = { showCelebrationOverlay = false }
            )
        }
    }
}

@Composable
private fun WaterGlassCard(content: @Composable BoxScope.() -> Unit) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        token = LiquidGlassTokens.RegularGlass,
        shape = WaterCardShape,
        contentAlignment = Alignment.TopStart,
        content = content
    )
}

@Composable
private fun WaterActionButton(
    modifier: Modifier = Modifier,
    text: String,
    tintColor: Color = WaterButtonTint,
    accentTintColor: Color = WaterButtonAccent,
    onClick: () -> Unit
) {
    val style = if (tintColor == WaterButtonTint || accentTintColor == WaterStreakTestAccent) {
        com.dynamiccore.core.ui.glass.LiquidButtonStyle.Accent
    } else {
        com.dynamiccore.core.ui.glass.LiquidButtonStyle.Neutral
    }
    com.dynamiccore.core.ui.glass.LiquidGlassButton(
        modifier = modifier,
        style = style,
        accentColor = accentTintColor,
        onClick = onClick
    ) {
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class WaterConfettiParticle(
    val angleRad: Float,
    val speedFactor: Float,
    val startXOffset: Float,
    val startYOffset: Float,
    val widthPx: Float,
    val heightPx: Float,
    val color: Color,
    val spinSpeed: Float
)

private val WaterConfettiColors = listOf(
    Color(0xFFF97316),
    Color(0xFFFACC15),
    Color(0xFF38BDF8),
    Color(0xFF22D3EE),
    Color(0xFFFB7185),
    Color(0xFFA78BFA)
)

@Composable
private fun WaterStreakCelebrationOverlay(
    triggerKey: Int,
    streakDays: Int,
    onDismiss: () -> Unit
) {
    val confettiProgress = remember { Animatable(0f) }
    val flameScale = remember { Animatable(0.25f) }
    val counterFlip = remember { Animatable(-88f) }
    val counterScale = remember { Animatable(0.65f) }

    val particles = remember(triggerKey) {
        val random = Random(triggerKey * 997 + streakDays * 31)
        List(44) { idx ->
            val angleDeg = -155f + (idx / 43f) * 130f + random.nextFloat() * 16f - 8f
            WaterConfettiParticle(
                angleRad = Math.toRadians(angleDeg.toDouble()).toFloat(),
                speedFactor = 0.55f + random.nextFloat() * 0.75f,
                startXOffset = (random.nextFloat() - 0.5f) * 80f,
                startYOffset = (random.nextFloat() - 0.5f) * 40f,
                widthPx = 10f + random.nextFloat() * 10f,
                heightPx = 6f + random.nextFloat() * 8f,
                color = WaterConfettiColors[idx % WaterConfettiColors.size],
                spinSpeed = (random.nextFloat() - 0.5f) * 540f
            )
        }
    }

    LaunchedEffect(triggerKey) {
        confettiProgress.snapTo(0f)
        flameScale.snapTo(0.25f)
        counterFlip.snapTo(-88f)
        counterScale.snapTo(0.65f)

        val confettiJob = launch {
            confettiProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1650, easing = LinearEasing)
            )
        }
        val flameJob = launch {
            flameScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.42f,
                    stiffness = 320f
                )
            )
        }
        val flipJob = launch {
            counterFlip.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing)
            )
        }
        val scaleJob = launch {
            counterScale.animateTo(
                targetValue = 1.08f,
                animationSpec = spring(
                    dampingRatio = 0.5f,
                    stiffness = 360f
                )
            )
            counterScale.animateTo(1f, tween(180))
        }
        confettiJob.join()
        flameJob.join()
        flipJob.join()
        scaleJob.join()
        delay(950L)
        onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidGlassTokens.ModalScrimColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val t = confettiProgress.value
            val originX = size.width * 0.5f
            val originY = size.height * 0.44f
            val maxRadius = size.minDimension * 0.72f
            val gravity = size.height * 0.48f
            val alpha = (1f - ((t - 0.68f) / 0.32f).coerceIn(0f, 1f)).coerceIn(0f, 1f)

            for (p in particles) {
                val travel = maxRadius * p.speedFactor * t
                val x = originX + p.startXOffset + cos(p.angleRad) * travel
                val y = originY + p.startYOffset + sin(p.angleRad) * travel + gravity * t * t
                val rotation = p.spinSpeed * t
                withTransform({
                    translate(left = x, top = y)
                    rotate(degrees = rotation, pivot = Offset.Zero)
                }) {
                    drawRect(
                        color = p.color.copy(alpha = alpha),
                        topLeft = Offset(-p.widthPx * 0.5f, -p.heightPx * 0.5f),
                        size = Size(p.widthPx, p.heightPx)
                    )
                }
            }
        }

        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            token = LiquidGlassTokens.FrostedSheetGlass,
            shape = WaterCelebrationCardShape,
            accentTintColor = Color(0xFFF97316),
            onClick = onDismiss
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .graphicsLayer {
                            scaleX = flameScale.value
                            scaleY = flameScale.value
                        }
                        .clip(CircleShape)
                        .background(WaterStreakFireBrush),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🔥", fontSize = 38.sp)
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.graphicsLayer {
                        rotationX = counterFlip.value
                        scaleX = counterScale.value
                        scaleY = counterScale.value
                        cameraDistance = 12f * density
                    }
                ) {
                    Text(
                        text = "$streakDays",
                        fontSize = 46.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFFFDBA74)
                    )
                    Text(
                        text = if (streakDays == 1) "GIORNO DI SERIE" else "GIORNI DI SERIE",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        color = Color(0xFFFDE68A)
                    )
                }

                Text(
                    text = WaterIronicCopy.celebrationTitle(streakDays),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = WaterIronicCopy.celebrationSubtitle(streakDays),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = Color.White.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Tocca ovunque per continuare",
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = 0.45f)
                )
            }
        }
    }
}
