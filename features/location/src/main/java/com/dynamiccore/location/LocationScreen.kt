package com.dynamiccore.location

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.ui.glass.LiquidGlassSwitch
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.liquidPressEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val LocationCardShape = LiquidGlassTokens.RegularGlass.defaultShape
private val LocationFieldShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.RegularGlass.cornerRadius, 14.dp)
private val LocationChip10Shape = RoundedCornerShape(10.dp)
private val LocationFieldBorderBrush = LiquidGlassTokens.specularBorderBrush(
    LiquidGlassTokens.RegularGlass.specularAlpha * 0.75f
)
private val LocationCursorBrush = SolidColor(Color(0xFF60A5FA))
private val LocationFieldTextStyle = TextStyle(
    color = Color.White,
    fontSize = 13.5.sp,
    fontWeight = FontWeight.Normal
)
private val LocationMemberCheckBorderBrush = LiquidGlassTokens.specularBorderBrush(
    LiquidGlassTokens.ClearGlass.specularAlpha * 0.8f
)
private val LocationWelcomeBadgeBrush = Brush.linearGradient(
    listOf(Color(0xFF5E5CE6), Color(0xFF38BDF8))
)
private val LocationPillTimedOptions = listOf(
    com.dynamiccore.core.IslandPillDuration.SEC_1,
    com.dynamiccore.core.IslandPillDuration.SEC_2,
    com.dynamiccore.core.IslandPillDuration.SEC_3,
    com.dynamiccore.core.IslandPillDuration.SEC_5,
    com.dynamiccore.core.IslandPillDuration.SEC_10
)
private val LocationPillModeOptions = listOf(
    com.dynamiccore.core.IslandPillDuration.AUTO,
    com.dynamiccore.core.IslandPillDuration.NEVER
)

@Composable
fun LocationScreen(
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    onDisableModule: (() -> Unit)? = null,
    showTopBar: Boolean = true,
    topContentPadding: Dp = 116.dp
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val automations by DynamicCoreControlStore.automations.collectAsState()
    val repository = remember { Life360Repository.create(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var tokenDraft by remember { mutableStateOf("") }
    var circles by remember { mutableStateOf<List<Life360Circle>>(emptyList()) }
    var selectedCircle by remember { mutableStateOf<String?>(null) }
    var members by remember { mutableStateOf<List<CircleMember>>(emptyList()) }
    var selectedMemberIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var places by remember { mutableStateOf<List<TrackedPlace>>(emptyList()) }
    var snapshot by remember { mutableStateOf<LocationSnapshot?>(null) }
    var interval by remember { mutableStateOf(LocationSettingsStore.DEFAULT_POLL_INTERVAL_MINUTES.toString()) }
    var tokenConfigured by remember { mutableStateOf(false) }
    var configLoaded by remember { mutableStateOf(false) }
    var showSetupFields by remember { mutableStateOf(false) }
    var showManualPlaceForm by remember { mutableStateOf(false) }
    var placeName by remember { mutableStateOf("") }
    var latitude by remember { mutableStateOf("") }
    var longitude by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf("150") }
    var editingPlaceId by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun execute(block: suspend () -> Unit) {
        scope.launch {
            isBusy = true
            error = null
            message = null
            try {
                block()
            } catch (exception: Exception) {
                error = exception.message ?: "Operazione non riuscita"
            } finally {
                isBusy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        execute {
            places = repository.places()
            selectedCircle = repository.selectedCircleId()
            selectedMemberIds = repository.selectedMemberIds()
            interval = repository.pollIntervalMinutes().toString()
            tokenConfigured = repository.hasBearerToken()
            snapshot = repository.latestSnapshot()
            configLoaded = true
        }
    }

    val isRunning = LocationPollingService.isRunning
    val statusText = if (isRunning) "Geofencing attivo · Cerchia Life360" else "Monitoraggio in pausa"
    val statusColor = if (isRunning) Color(0xFF34C759) else Color.White.copy(alpha = 0.45f)

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topContentPadding,
                bottom = if (showTopBar) 112.dp else 36.dp,
                start = 18.dp,
                end = 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
                item(key = "loc_header") {
                    Column(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Luoghi",
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.9).sp,
                            color = Color.White
                        )
                        Text(
                            text = "Life360 · Geofencing locale in tempo reale",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            letterSpacing = (-0.2).sp,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                    }
                }

                if (!showTopBar) {
                    item(key = "loc_settings_status") {
                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = LocationCardShape,
                            contentAlignment = Alignment.TopStart
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.size(9.dp).clip(CircleShape).background(statusColor)
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Stato connessione", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                        Text(
                                            when {
                                                !tokenConfigured -> "Life360 non configurato"
                                                selectedCircle == null -> "Nessuna cerchia selezionata"
                                                isRunning -> "Cerchia connessa · monitoraggio attivo"
                                                else -> "Cerchia configurata · monitoraggio in pausa"
                                            },
                                            fontSize = 12.5.sp,
                                            color = Color.White.copy(alpha = 0.62f)
                                        )
                                    }
                                }
                                LocationInsetDivider(startPadding = 0.dp)
                                val pillDurations by DynamicCoreControlStore.pillDurations.collectAsState()
                                val selectedDuration = pillDurations["location"] ?: com.dynamiccore.core.IslandPillDuration.AUTO
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Durata sulla pillola",
                                        fontSize = 14.5.sp,
                                        color = Color.White
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        LocationPillTimedOptions.forEach { opt ->
                                            val active = selectedDuration == opt
                                            LiquidGlassSurface(
                                                modifier = Modifier.weight(1f),
                                                token = LiquidGlassTokens.ClearGlass,
                                                tintColor = if (active) Color(0x4438BDF8) else Color.White.copy(alpha = 0.06f),
                                                shape = LocationChip10Shape,
                                                backdropEffectsEnabled = false,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    DynamicCoreControlStore.setPillDuration(context, "location", opt)
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(opt.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                                }
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        LocationPillModeOptions.forEach { opt ->
                                            val active = selectedDuration == opt
                                            LiquidGlassSurface(
                                                modifier = Modifier.weight(1f),
                                                token = LiquidGlassTokens.ClearGlass,
                                                tintColor = if (active) Color(0x4434C759) else Color.White.copy(alpha = 0.06f),
                                                shape = LocationChip10Shape,
                                                backdropEffectsEnabled = false,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    DynamicCoreControlStore.setPillDuration(context, "location", opt)
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(opt.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                                }
                                            }
                                        }
                                    }
                                }
                                LocationInsetDivider(startPadding = 0.dp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Modalità discreta fuori casa", fontSize = 14.5.sp, color = Color.White)
                                        Text(
                                            "Dirada i promemoria Acqua quando non sei a Casa",
                                            fontSize = 12.sp,
                                            color = Color.White.copy(alpha = 0.56f)
                                        )
                                    }
                                    LiquidGlassSwitch(
                                        checked = automations.quietWaterOutsideHome,
                                        checkedTrackColor = Color(0xFF34C759),
                                        uncheckedTrackColor = Color(0xFF253149),
                                        containerColor = Color(0xFF1C1C1E),
                                        onCheckedChange = {
                                            DynamicCoreControlStore.setQuietWaterOutsideHome(context, it)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (message != null || error != null) {
                    item(key = "loc_feedback") {
                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = LocationCardShape,
                            contentAlignment = Alignment.TopStart
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                message?.let {
                                    Text(text = it, fontSize = 13.5.sp, color = Color(0xFF86EFAC), fontWeight = FontWeight.Medium)
                                }
                                error?.let {
                                    Text(text = it, fontSize = 13.5.sp, color = Color(0xFFFF453A), fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }

                if (configLoaded && !tokenConfigured && !showSetupFields) {
                    item(key = "loc_welcome_onboarding") {
                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = LocationCardShape,
                            contentAlignment = Alignment.TopStart
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(LocationFieldShape)
                                            .background(LocationWelcomeBadgeBrush),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("⌖", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Connetti Life360",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "Configurazione guidata opzionale",
                                            fontSize = 12.5.sp,
                                            color = Color(0xFF93C5FD)
                                        )
                                    }
                                }

                                Text(
                                    text = "Collega la tua cerchia Life360 per mostrare arrivi e partenze sulla HyperIsland e attivare la modalità discreta fuori casa.",
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    color = Color.White.copy(alpha = 0.74f)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    LocationActionButton(
                                        modifier = Modifier.weight(1f),
                                        accentColor = Color(0xFF38BDF8),
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            showSetupFields = true
                                        }
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "Configura Life360",
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White
                                            )
                                        }
                                    }

                                    LocationActionButton(
                                        modifier = Modifier.weight(1f),
                                        accentColor = Color(0xFFFF453A),
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onDisableModule?.invoke()
                                        }
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "Disattiva modulo",
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFFFCA5A5)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (tokenConfigured || showSetupFields) {
                // Autenticazione Life360
                item(key = "loc_auth") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "AUTORIZZAZIONE LIFE360",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.padding(start = 16.dp)
                        )

                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = LocationCardShape,
                            contentAlignment = Alignment.TopStart
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = "Bearer Token", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                    Text(
                                        text = if (tokenConfigured) "Salvato ✓" else "Non configurato",
                                        fontSize = 13.5.sp,
                                        color = if (tokenConfigured) Color(0xFF86EFAC) else Color(0xFFFCD34D)
                                    )
                                }

                                IOSStyledTextField(
                                    value = tokenDraft,
                                    onValueChange = { tokenDraft = it },
                                    placeholder = "Incolla Bearer Token Life360...",
                                    isPassword = true
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    LocationActionButton(
                                        modifier = Modifier.weight(1f),
                                        accentColor = Color(0xFF38BDF8),
                                        onClick = {
                                            if (tokenDraft.isNotBlank()) {
                                                execute {
                                                    repository.saveBearerToken(tokenDraft)
                                                    tokenDraft = ""
                                                    tokenConfigured = true
                                                    message = "Token cifrato e salvato sul dispositivo."
                                                }
                                            }
                                        }
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(text = "Salva token", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                        }
                                    }

                                    LocationActionButton(
                                        modifier = Modifier.weight(1f),
                                        accentColor = Color(0xFF64748B),
                                        enabled = !isBusy,
                                        onClick = {
                                            execute { circles = repository.fetchCircles() }
                                        }
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (isBusy) "Caricamento…" else "Carica cerchie",
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (circles.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(text = "CERCHIE DISPONIBILI", fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp, color = Color.White.copy(alpha = 0.48f))
                                    circles.forEachIndexed { idx, circle ->
                                        if (idx > 0) LocationInsetDivider(startPadding = 0.dp)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .liquidPressEffect(
                                                    pressedScale = 0.985f,
                                                    onClick = {
                                                        execute {
                                                            repository.selectCircle(circle.id)
                                                            selectedCircle = circle.id
                                                            members = repository.fetchMembersForSelectedCircle()
                                                            val previouslySelected = repository.selectedMemberIds()
                                                            selectedMemberIds = if (previouslySelected.isEmpty()) {
                                                                members.map { it.id }.toSet()
                                                            } else {
                                                                previouslySelected.intersect(members.map { it.id }.toSet())
                                                            }
                                                            repository.selectMembers(selectedMemberIds)
                                                        }
                                                    }
                                                )
                                                .padding(vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(text = circle.name, fontSize = 14.5.sp, color = Color.White)
                                            if (selectedCircle == circle.id) {
                                                Text(text = "Selezionata ✓", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF60A5FA))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Membri della cerchia
                if (selectedCircle != null) {
                    item(key = "loc_members") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = "MEMBRI DELLA CERCHIA", fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp, color = Color.White.copy(alpha = 0.56f))
                                LocationActionButton(
                                    accentColor = Color(0xFF60A5FA),
                                    onClick = { execute { members = repository.fetchMembersForSelectedCircle() } }
                                ) {
                                    Text(
                                        text = "Aggiorna",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF60A5FA),
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            LiquidGlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                token = LiquidGlassTokens.RegularGlass,
                                shape = LocationCardShape,
                                contentAlignment = Alignment.TopStart
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    if (members.isEmpty()) {
                                        Box(modifier = Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                                            Text(text = "Nessun membro caricato. Tocca Aggiorna.", fontSize = 13.5.sp, color = Color.White.copy(alpha = 0.52f))
                                        }
                                    } else {
                                        members.forEachIndexed { idx, member ->
                                            if (idx > 0) LocationInsetDivider()
                                            val isSelected = member.id in selectedMemberIds
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .liquidPressEffect(
                                                        pressedScale = 0.985f,
                                                        onClick = {
                                                            val updated = if (isSelected) selectedMemberIds - member.id else selectedMemberIds + member.id
                                                            selectedMemberIds = updated
                                                            execute { repository.selectMembers(updated) }
                                                        }
                                                    )
                                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(text = member.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.weight(1f))
                                                Box(
                                                    modifier = Modifier
                                                        .size(24.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isSelected) Color(0xFF34C759).copy(alpha = 0.18f)
                                                            else Color.White.copy(alpha = 0.05f)
                                                        )
                                                        .border(
                                                            LiquidGlassTokens.ClearGlass.borderWidth * 0.75f,
                                                            LocationMemberCheckBorderBrush,
                                                            CircleShape
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (isSelected) {
                                                        Text(
                                                            text = "✓",
                                                            fontSize = 13.sp,
                                                            color = Color.White,
                                                            fontWeight = FontWeight.Bold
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

                // Luoghi & Geofence
                item(key = "loc_places") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "LUOGHI & GEOFENCE",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.padding(start = 16.dp)
                        )

                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = LocationCardShape,
                            contentAlignment = Alignment.TopStart
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (editingPlaceId != null) "Modifica luogo" else "Geofence salvati (${places.size})",
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    LocationActionButton(
                                        accentColor = Color(0xFF38BDF8),
                                        onClick = {
                                            if (showManualPlaceForm && editingPlaceId != null) {
                                                editingPlaceId = null
                                            }
                                            showManualPlaceForm = !showManualPlaceForm
                                        }
                                    ) {
                                        Text(
                                            text = if (showManualPlaceForm) "Chiudi" else "+ Nuovo luogo",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                        )
                                    }
                                }

                                if (showManualPlaceForm || editingPlaceId != null) {
                                    IOSStyledTextField(placeName, { placeName = it }, "Nome (es. Casa, Lavoro)")
                                    IOSStyledTextField(latitude, { latitude = it }, "Latitudine (es. 41.9028)")
                                    IOSStyledTextField(longitude, { longitude = it }, "Longitudine (es. 12.4964)")
                                    IOSStyledTextField(radius, { radius = it }, "Raggio in metri (es. 150)")

                                    LocationActionButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        accentColor = Color(0xFF38BDF8),
                                        onClick = {
                                            execute {
                                                val parsedLatitude = latitude.toDoubleOrNull() ?: throw IllegalArgumentException("Latitudine non valida")
                                                val parsedLongitude = longitude.toDoubleOrNull() ?: throw IllegalArgumentException("Longitudine non valida")
                                                val parsedRadius = radius.toDoubleOrNull() ?: throw IllegalArgumentException("Raggio non valido")
                                                val place = TrackedPlace(
                                                    id = editingPlaceId ?: UUID.randomUUID().toString(),
                                                    name = placeName.trim(),
                                                    latitude = parsedLatitude,
                                                    longitude = parsedLongitude,
                                                    radiusMeters = parsedRadius
                                                )
                                                repository.savePlace(place)
                                                places = repository.places()
                                                placeName = ""
                                                latitude = ""
                                                longitude = ""
                                                radius = "150"
                                                editingPlaceId = null
                                                showManualPlaceForm = false
                                                message = "Luogo salvato correttamente."
                                            }
                                        }
                                    ) {
                                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                            Text(text = if (editingPlaceId == null) "Aggiungi luogo" else "Salva modifiche", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                        }
                                    }
                                } else if (places.isEmpty()) {
                                    Text(
                                        text = "Nessun luogo impostato. Tocca \"+ Nuovo luogo\" per configurare un geofence (es. Casa).",
                                        fontSize = 12.5.sp,
                                        color = Color.White.copy(alpha = 0.56f)
                                    )
                                }

                                if (places.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(text = "LUOGHI REGISTRATI", fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp, color = Color.White.copy(alpha = 0.48f))
                                    places.forEachIndexed { idx, place ->
                                        if (idx > 0) LocationInsetDivider(startPadding = 0.dp)
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(text = place.name, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Color.White)
                                                Text(text = "Raggio: ${place.radiusMeters.roundToInt()} m", fontSize = 12.sp, color = Color.White.copy(alpha = 0.52f))
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                LocationActionButton(
                                                    accentColor = Color(0xFF60A5FA),
                                                    onClick = {
                                                        placeName = place.name
                                                        latitude = place.latitude.toString()
                                                        longitude = place.longitude.toString()
                                                        radius = place.radiusMeters.toString()
                                                        editingPlaceId = place.id
                                                        showManualPlaceForm = true
                                                    }
                                                ) {
                                                    Text(
                                                        text = "Modifica",
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color(0xFF60A5FA),
                                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                                                    )
                                                }
                                                LocationActionButton(
                                                    accentColor = Color(0xFFFF453A),
                                                    onClick = {
                                                        execute {
                                                            repository.deletePlace(place.id)
                                                            places = repository.places()
                                                        }
                                                    }
                                                ) {
                                                    Text(
                                                        text = "Elimina",
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color(0xFFFF453A),
                                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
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

                // Controlli Background
                item(key = "loc_background") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "AGGIORNAMENTO & BACKGROUND",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.padding(start = 16.dp)
                        )

                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = LocationCardShape,
                            contentAlignment = Alignment.TopStart
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(text = "Intervallo polling (2–60 min)", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Color.White)

                                IOSStyledTextField(
                                    value = interval,
                                    onValueChange = { interval = it.filter(Char::isDigit).take(2) },
                                    placeholder = "Minuti"
                                )

                                LocationActionButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    accentColor = Color(0xFF64748B),
                                    onClick = {
                                        execute {
                                            repository.setPollIntervalMinutes(interval.toIntOrNull() ?: throw IllegalArgumentException("Intervallo non valido"))
                                            message = "Intervallo salvato."
                                        }
                                    }
                                ) {
                                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                        Text(text = "Salva intervallo", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                    }
                                }

                                Spacer(Modifier.height(4.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    LocationActionButton(
                                        modifier = Modifier.weight(1f),
                                        accentColor = Color(0xFF38BDF8),
                                        onClick = {
                                            if (!tokenConfigured) {
                                                error = "Inserisci prima il Bearer Token Life360."
                                                message = null
                                            } else if (selectedCircle == null) {
                                                error = "Seleziona prima una cerchia Life360."
                                                message = null
                                            } else {
                                                LocationPollingService.start(context)
                                                error = null
                                                message = "Monitoraggio avviato in background."
                                            }
                                        }
                                    ) {
                                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                            Text(text = "Avvia servizio", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                        }
                                    }

                                    LocationActionButton(
                                        modifier = Modifier.weight(1f),
                                        accentColor = Color(0xFFFF453A),
                                        onClick = {
                                            LocationPollingService.stop(context)
                                            message = "Monitoraggio arrestato."
                                        }
                                    ) {
                                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                            Text(text = "Arresta", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                snapshot?.let { current ->
                    item(key = "loc_status_header") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(text = "STATO ATTUALE", fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp, color = Color.White.copy(alpha = 0.56f), modifier = Modifier.padding(start = 16.dp))
                        }
                    }
                    items(current.members, key = { it.id }) { member ->
                        MemberGlassCard(member = member, places = places)
                    }
                }

                    if (onDisableModule != null && (tokenConfigured || showSetupFields)) {
                        item(key = "loc_disable_module") {
                            LocationActionButton(
                                modifier = Modifier.fillMaxWidth(),
                                accentColor = Color(0xFFFF453A),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDisableModule()
                                }
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Disattiva modulo",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFFCA5A5)
                                    )
                                }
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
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
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                        Text(
                            text = statusText,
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
                    pressedScale = 0.90f,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenSettings()
                    }
                ) {
                    LocationGearGlyph()
                }
            }
        }
    }
}

@Composable
private fun LocationInsetDivider(startPadding: Dp = 0.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startPadding)
            .height(0.5.dp)
            .background(Color.White.copy(alpha = 0.12f))
    )
}

@Composable
private fun IOSStyledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isPassword: Boolean = false
) {
    val visualTransformation = remember(isPassword) {
        if (isPassword) PasswordVisualTransformation() else VisualTransformation.None
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LocationFieldShape)
            .background(LiquidGlassTokens.InnerFieldTintColor)
            .border(
                LiquidGlassTokens.RegularGlass.borderWidth * 0.7f,
                LocationFieldBorderBrush,
                LocationFieldShape
            )
            .heightIn(min = 52.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                fontSize = 13.5.sp,
                color = Color.White.copy(alpha = 0.38f),
                modifier = Modifier.align(Alignment.CenterStart)
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            cursorBrush = LocationCursorBrush,
            visualTransformation = visualTransformation,
            textStyle = LocationFieldTextStyle,
            modifier = Modifier.fillMaxWidth().align(Alignment.CenterStart)
        )
    }
}

@Composable
private fun LocationActionButton(
    modifier: Modifier = Modifier,
    accentColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val style = when (accentColor) {
        Color(0xFFFF453A) -> com.dynamiccore.core.ui.glass.LiquidButtonStyle.Destructive
        else -> com.dynamiccore.core.ui.glass.LiquidButtonStyle.Accent
    }
    com.dynamiccore.core.ui.glass.LiquidGlassButton(
        modifier = modifier,
        enabled = enabled,
        style = style,
        accentColor = accentColor,
        onClick = onClick
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

@Composable
private fun MemberGlassCard(member: CircleMember, places: List<TrackedPlace>) {
    val lat = member.latitude
    val lon = member.longitude
    val placeStatus = remember(lat, lon, places) {
        if (lat == null || lon == null) {
            "Posizione non disponibile"
        } else {
            val nearest = places.map { place ->
                place to Haversine.distanceMeters(lat, lon, place.latitude, place.longitude)
            }.minByOrNull { it.second }
            when {
                nearest == null -> "Posizione"
                nearest.second <= nearest.first.radiusMeters -> "A ${nearest.first.name}"
                else -> "${nearest.second.roundToInt()} m da ${nearest.first.name}"
            }
        }
    }

    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        token = LiquidGlassTokens.RegularGlass,
        shape = LocationCardShape,
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text = member.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(text = placeStatus, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFF60A5FA))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = "Batteria: ${member.batteryPercent?.let { "$it%" } ?: "n/d"}", fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.65f))
                Text(text = "Movimento: ${member.moving?.let { if (it) "in movimento" else "fermo" } ?: "n/d"}", fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.65f))
            }
        }
    }
}

@Composable
private fun LocationGearGlyph() {
    Box(
        modifier = Modifier
            .size(18.dp)
            .drawWithCache {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.44f
                val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                val spokes = Array(8) { i ->
                    val angle = i * (PI / 4.0)
                    Offset(cx + (outerR * 0.70f * cos(angle)).toFloat(), cy + (outerR * 0.70f * sin(angle)).toFloat()) to
                        Offset(cx + (outerR * cos(angle)).toFloat(), cy + (outerR * sin(angle)).toFloat())
                }
                onDrawBehind {
                    spokes.forEach { (start, end) ->
                        drawLine(Color.White, start, end, stroke.width, StrokeCap.Round)
                    }
                    drawCircle(Color.White, radius = outerR * 0.66f, style = stroke)
                }
            }
    )
}