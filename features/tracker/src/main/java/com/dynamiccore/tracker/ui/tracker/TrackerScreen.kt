package com.dynamiccore.tracker.ui.tracker

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.ui.glass.LiquidButtonStyle
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.tracker.data.tracker.TrackerCatalog
import com.dynamiccore.tracker.data.tracker.TrackerPreferences
import kotlinx.coroutines.delay

private val TrackerCard22Shape = RoundedCornerShape(22.dp)
private val TrackerCard26Shape = RoundedCornerShape(26.dp)
private val TrackerChip12Shape = RoundedCornerShape(12.dp)
private val TrackerProgressSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackerScreen(
    contentPadding: PaddingValues = PaddingValues(),
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    remember(context) { TrackerPreferences.init(context) }
    val state by TrackerPreferences.state.collectAsState()

    var labelDraft by remember(state.activeItemId, state.label) { mutableStateOf(state.label) }
    var targetDraft by remember(state.activeItemId, state.target) { mutableStateOf(state.target?.toString().orEmpty()) }
    var confirmResetPending by remember(state.activeItemId) { mutableStateOf(false) }

    LaunchedEffect(confirmResetPending) {
        if (confirmResetPending) {
            delay(2500L)
            confirmResetPending = false
        }
    }

    val accentColor = remember(state.accentColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(state.accentColorHex)) }
            .getOrDefault(Color(0xFF38BDF8))
    }
    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = accentColor,
        unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
        focusedLabelColor = accentColor,
        unfocusedLabelColor = Color.White.copy(alpha = 0.65f)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = maxOf(contentPadding.calculateTopPadding(), 116.dp),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "tracker_header") {
            Column(
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Tracker",
                    color = Color.White,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.9).sp
                )
                Text(
                    text = "Contatori rapidi sulla HyperIsland",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 15.sp
                )
            }
        }

        // Multi-counter selector (max 2 pinned to pill)
        item(key = "tracker_selector") {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                token = LiquidGlassTokens.ClearGlass,
                shape = TrackerCard22Shape
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Contatori (${state.items.size}) · Pillola max 2",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        LiquidGlassSurface(
                            token = LiquidGlassTokens.ClearGlass,
                            tintColor = accentColor.copy(alpha = 0.25f),
                            shape = CircleShape,
                            onClick = {
                                val updated = TrackerPreferences.addItem(
                                    context = context,
                                    label = "Contatore ${state.items.size + 1}"
                                )
                                TrackerIslandNotifier(context).publishTracker(updated)
                            }
                        ) {
                            Text(
                                text = "+ Nuovo",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.items.forEach { item ->
                            key(item.id) {
                                val isSelected = item.id == state.activeItemId
                                val itemColor = remember(item.accentColorHex, accentColor) {
                                    runCatching {
                                        Color(android.graphics.Color.parseColor(item.accentColorHex))
                                    }.getOrDefault(accentColor)
                                }
                                LiquidGlassSurface(
                                    token = LiquidGlassTokens.ClearGlass,
                                    tintColor = if (isSelected) itemColor.copy(alpha = 0.28f) else Color.Transparent,
                                    shape = CircleShape,
                                    onClick = {
                                        TrackerPreferences.selectActiveItem(context, item.id)
                                    }
                                ) {
                                    Text(
                                        text = buildString {
                                            append(TrackerCatalog.glyphFor(item.iconKey))
                                            append(" ")
                                            append(item.label)
                                            append(" · ")
                                            append(item.compactValueText)
                                            if (item.pinnedToPill) append(" 📌")
                                        },
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val activePinned = state.activeItem.pinnedToPill
                        LiquidGlassSurface(
                            modifier = Modifier.weight(1f),
                            token = LiquidGlassTokens.ClearGlass,
                            tintColor = if (activePinned) Color(0x3334C759) else Color.Transparent,
                            shape = TrackerChip12Shape,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val updated = TrackerPreferences.setPinnedToPill(
                                    context = context,
                                    itemId = state.activeItemId,
                                    pinned = !activePinned
                                )
                                TrackerIslandNotifier(context).publishTracker(updated)
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (activePinned) "Sulla pillola (attivo)" else "Mostra su pillola (max 2)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }

                        if (state.items.size > 1) {
                            LiquidGlassSurface(
                                token = LiquidGlassTokens.ClearGlass,
                                tintColor = Color(0x33EF4444),
                                shape = TrackerChip12Shape,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val updated = TrackerPreferences.deleteItem(context, state.activeItemId)
                                    TrackerIslandNotifier(context).publishTracker(updated)
                                }
                            ) {
                                Text(
                                    text = "Elimina",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFFCA5A5),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Main counter card
        item(key = "tracker_main_card") {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                token = LiquidGlassTokens.ClearGlass,
                shape = TrackerCard26Shape
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = TrackerCatalog.glyphFor(state.iconKey),
                                fontSize = 20.sp,
                                color = accentColor
                            )
                            Text(
                                text = state.label,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state.isGoalReached) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0x3334D399))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Obiettivo raggiunto",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF86EFAC)
                                )
                            }
                        }
                    }

                    Text(
                        text = state.expandedValueText,
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )

                    if (state.hasTarget) {
                        val target = (state.target ?: 1).coerceAtLeast(1)
                        val progress = (state.count.toFloat() / target.toFloat()).coerceIn(0f, 1f)
                        val animatedProgressState = animateFloatAsState(
                            targetValue = progress,
                            animationSpec = TrackerProgressSpring,
                            label = "tracker_progress"
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .drawBehind {
                                    val w = size.width * animatedProgressState.value
                                    if (w > 0.5f) {
                                        val r = size.height * 0.5f
                                        drawRoundRect(
                                            color = accentColor,
                                            size = Size(w, size.height),
                                            cornerRadius = CornerRadius(r, r)
                                        )
                                    }
                                }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassButton(
                            modifier = Modifier.weight(1f),
                            style = LiquidButtonStyle.Neutral,
                            onClick = {
                                val updated = TrackerPreferences.decrement(context)
                                TrackerIslandNotifier(context).publishTracker(updated)
                            }
                        ) {
                            Text(
                                text = "-${state.step}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        LiquidGlassButton(
                            modifier = Modifier.weight(1.4f),
                            style = LiquidButtonStyle.Accent,
                            accentColor = accentColor,
                            onClick = {
                                val updated = TrackerPreferences.increment(context)
                                TrackerIslandNotifier(context).publishTracker(updated)
                            }
                        ) {
                            Text(
                                text = "+${state.step}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassButton(
                            modifier = Modifier.weight(1f),
                            style = if (confirmResetPending) LiquidButtonStyle.Destructive else LiquidButtonStyle.Neutral,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (confirmResetPending) {
                                    confirmResetPending = false
                                    val updated = TrackerPreferences.reset(context)
                                    TrackerIslandNotifier(context).publishTracker(updated)
                                } else {
                                    confirmResetPending = true
                                }
                            }
                        ) {
                            Text(
                                text = if (confirmResetPending) "Conferma Reset" else "Reset",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }

                        LiquidGlassButton(
                            modifier = Modifier.weight(1.4f),
                            style = LiquidButtonStyle.Accent,
                            accentColor = accentColor,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val current = TrackerPreferences.init(context)
                                TrackerIslandNotifier(context).publishTracker(current, forceSelect = true)
                                HyperIslandNotificationRouter.shared.switchToModule("tracker")
                            }
                        ) {
                            Text(
                                text = "Mostra su pillola",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Quick presets
        item(key = "tracker_presets") {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                token = LiquidGlassTokens.ClearGlass,
                shape = TrackerCard22Shape
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Preset rapidi",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TrackerCatalog.presets.forEach { preset ->
                            key(preset.name) {
                                val selected = state.label == preset.label && state.iconKey == preset.iconKey
                                LiquidGlassSurface(
                                    token = LiquidGlassTokens.ClearGlass,
                                    tintColor = if (selected) accentColor.copy(alpha = 0.25f) else Color.Transparent,
                                    shape = CircleShape,
                                    onClick = {
                                        val updated = TrackerPreferences.applyPreset(context, preset)
                                        labelDraft = updated.label
                                        targetDraft = updated.target?.toString().orEmpty()
                                        TrackerIslandNotifier(context).publishTracker(updated)
                                    }
                                ) {
                                    Text(
                                        text = "${TrackerCatalog.glyphFor(preset.iconKey)} ${preset.name}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Custom label, step, target, icon, accent
        item(key = "tracker_customization") {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                token = LiquidGlassTokens.ClearGlass,
                shape = TrackerCard22Shape
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Personalizzazione",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )

                    OutlinedTextField(
                        value = labelDraft,
                        onValueChange = { next ->
                            labelDraft = next
                            val updated = TrackerPreferences.updateConfig(context, label = next)
                            TrackerIslandNotifier(context).publishTracker(updated)
                        },
                        label = { Text("Nome / Etichetta") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = textFieldColors
                    )

                    Text(
                        text = "Passo per tap",
                        fontSize = 12.5.sp,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrackerCatalog.stepOptions.forEach { stepOption ->
                            val selected = state.step == stepOption
                            LiquidGlassSurface(
                                modifier = Modifier.weight(1f),
                                token = LiquidGlassTokens.ClearGlass,
                                tintColor = if (selected) accentColor.copy(alpha = 0.28f) else Color.Transparent,
                                shape = TrackerChip12Shape,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val updated = TrackerPreferences.updateConfig(context, step = stepOption)
                                    TrackerIslandNotifier(context).publishTracker(updated)
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "+$stepOption",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = targetDraft,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit)
                            targetDraft = digits
                            val parsed = digits.toIntOrNull()
                            val updated = TrackerPreferences.updateConfig(
                                context = context,
                                target = parsed,
                                clearTarget = digits.isEmpty() || parsed == null || parsed <= 0
                            )
                            TrackerIslandNotifier(context).publishTracker(updated)
                        },
                        label = { Text("Target opzionale (lascia vuoto per libero)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        colors = textFieldColors
                    )

                    Text(
                        text = "Icona",
                        fontSize = 12.5.sp,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TrackerCatalog.icons.forEach { iconOpt ->
                            key(iconOpt.key) {
                                val selected = state.iconKey == iconOpt.key
                                LiquidGlassSurface(
                                    token = LiquidGlassTokens.ClearGlass,
                                    tintColor = if (selected) accentColor.copy(alpha = 0.28f) else Color.Transparent,
                                    shape = CircleShape,
                                    onClick = {
                                        val updated = TrackerPreferences.updateConfig(context, iconKey = iconOpt.key)
                                        TrackerIslandNotifier(context).publishTracker(updated)
                                    }
                                ) {
                                    Text(
                                        text = "${iconOpt.glyph} ${iconOpt.title}",
                                        fontSize = 12.5.sp,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "Colore accento",
                        fontSize = 12.5.sp,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TrackerCatalog.accents.forEach { accent ->
                            key(accent.hex) {
                                val color = remember(accent.hex) { Color(android.graphics.Color.parseColor(accent.hex)) }
                                val selected = state.accentColorHex.equals(accent.hex, ignoreCase = true)
                                LiquidGlassSurface(
                                    modifier = Modifier.size(34.dp),
                                    token = LiquidGlassTokens.ClearGlass,
                                    tintColor = color.copy(alpha = 0.85f),
                                    shape = CircleShape,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val updated = TrackerPreferences.updateConfig(context, accentColorHex = accent.hex)
                                        TrackerIslandNotifier(context).publishTracker(updated)
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (selected) Modifier.border(2.dp, Color.White, CircleShape)
                                                else Modifier
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "tracker_bottom_spacer") {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
