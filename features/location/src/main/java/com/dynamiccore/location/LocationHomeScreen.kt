package com.dynamiccore.location

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dynamiccore.core.DynamicGlassCard
import com.dynamiccore.core.ui.DynamicCoreHeader
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationHomeScreen(
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val repository = remember { Life360Repository.create(context.applicationContext) }
    var snapshot by remember { mutableStateOf<LocationSnapshot?>(null) }
    var places by remember { mutableStateOf<List<TrackedPlace>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var showConfiguration by remember { mutableStateOf(false) }
    var showAddPlaceDialog by remember { mutableStateOf(false) }
    var placeName by remember { mutableStateOf("") }
    var placeLatitude by remember { mutableStateOf("") }
    var placeLongitude by remember { mutableStateOf("") }
    var placeRadius by remember { mutableStateOf("150") }
    var addPlaceError by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            error = null
            try {
                snapshot = repository.latestSnapshot()
                places = repository.places()
            } catch (exception: Exception) {
                error = exception.message ?: "Impossibile leggere i dati locali."
            } finally {
                loading = false
            }
        }
    }

    fun savePlace() {
        val latitude = placeLatitude.replace(',', '.').toDoubleOrNull()
        val longitude = placeLongitude.replace(',', '.').toDoubleOrNull()
        val radius = placeRadius.replace(',', '.').toDoubleOrNull()
        if (placeName.isBlank() || latitude == null || longitude == null || radius == null) {
            addPlaceError = "Inserisci nome, coordinate e raggio numerici validi."
            return
        }
        scope.launch {
            try {
                repository.addPlace(placeName, latitude, longitude, radius)
                places = repository.places()
                placeName = ""
                placeLatitude = ""
                placeLongitude = ""
                placeRadius = "150"
                addPlaceError = null
                showAddPlaceDialog = false
            } catch (exception: Exception) {
                addPlaceError = exception.message ?: "Impossibile salvare il luogo."
            }
        }
    }

    LaunchedEffect(refreshKey) { refresh() }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 18.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            DynamicCoreHeader(
                title = "Luoghi",
                subtitle = "La tua cerchia, a colpo d'occhio",
                onOpenSettings = onOpenSettings,
                status = if (LocationPollingService.isRunning) {
                    "Monitoraggio attivo"
                } else {
                    "Monitoraggio in pausa"
                },
                statusColor = if (LocationPollingService.isRunning) {
                    LiquidGlassPalette.Success
                } else {
                    LiquidGlassPalette.MutedText
                }
            )
        }
        item {
            LocationHomeSectionLabel("AZIONI")
        }
        item {
            DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Modalità Test / Mock", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Prova l'avviso HyperIsland senza configurare Life360.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = CircleShape,
                        onClick = { LocationIslandNotifier(context).publishTestAlert() }
                    ) {
                        Text("Simula arrivo a Casa sulla Pillola", color = Color.White)
                    }
                }
            }
        }
        item {
            LocationHomeSectionLabel("STATO ATTUALE")
        }
        item {
            DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(9.dp).clip(CircleShape).background(
                            if (LocationPollingService.isRunning) {
                                LiquidGlassPalette.Success
                            } else {
                                LiquidGlassPalette.MutedText
                            }
                        )
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (LocationPollingService.isRunning) "Monitoraggio attivo" else "Monitoraggio in pausa",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "${snapshot?.members?.size ?: 0} persone · ${places.size} luoghi salvati",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LiquidGlassSurface(
                        modifier = Modifier
                            .size(38.dp),
                        shape = CircleShape,
                        onClick = { if (!loading) refreshKey++ }
                    ) {
                        Text(if (loading) "…" else "↻", color = Color.White)
                    }
                }
            }
        }
        if (error != null) {
            item { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error) }
        }
        val members = snapshot?.members.orEmpty()
        item {
            LocationHomeSectionLabel("CERCHIA")
        }
        if (members.isEmpty()) {
            item {
                DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Nessuna posizione disponibile", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Configura il token e la cerchia, oppure usa Mock per verificare gli avvisi.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(members, key = { it.id }) { member ->
                LocationMemberCard(member, places)
            }
        }
        item {
            LocationHomeSectionLabel("LUOGHI SALVATI")
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Luoghi salvati",
                    style = MaterialTheme.typography.titleLarge,
                    color = LiquidGlassPalette.PrimaryText,
                    modifier = Modifier.weight(1f)
                )
                LiquidGlassSurface(
                    modifier = Modifier
                        .size(42.dp),
                    shape = CircleShape,
                    onClick = {
                            addPlaceError = null
                            showAddPlaceDialog = true
                        }
                ) {
                    Text("+", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        if (places.isEmpty()) {
            item {
                Text(
                "Aggiungi Casa, lavoro o un altro luogo per attivare i geofence locali.",
                color = LiquidGlassPalette.SecondaryText
                )
            }
        } else {
            items(places, key = { it.id }) { place ->
                DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(place.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text("${place.radiusMeters.roundToInt()} m", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (showAddPlaceDialog) {
        Dialog(onDismissRequest = { showAddPlaceDialog = false }) {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                contentAlignment = Alignment.TopStart
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Aggiungi luogo", style = MaterialTheme.typography.titleLarge)
                    Column(
                        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = placeName,
                            onValueChange = { placeName = it },
                            label = { Text("Nome") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = placeLatitude,
                            onValueChange = { placeLatitude = it },
                            label = { Text("Latitudine") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = placeLongitude,
                            onValueChange = { placeLongitude = it },
                            label = { Text("Longitudine") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = placeRadius,
                            onValueChange = { placeRadius = it },
                            label = { Text("Raggio (m)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        addPlaceError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        LiquidGlassButton(onClick = { showAddPlaceDialog = false }) { Text("Annulla") }
                        LiquidGlassButton(onClick = ::savePlace) { Text("Salva") }
                    }
                }
            }
        }
    }

    if (showConfiguration) {
        ModalBottomSheet(onDismissRequest = {
            showConfiguration = false
            refreshKey++
        }, containerColor = Color.Transparent) {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                contentAlignment = Alignment.TopStart
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Configura Life360",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    LocationScreen(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LocationHomeSectionLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = LiquidGlassPalette.SecondaryText.copy(alpha = 0.62f),
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
private fun LocationMemberCard(member: CircleMember, places: List<TrackedPlace>) {
    val nearest = if (member.latitude != null && member.longitude != null) {
        places.map { place ->
            place to Haversine.distanceMeters(
                member.latitude,
                member.longitude,
                place.latitude,
                place.longitude
            )
        }.minByOrNull { it.second }
    } else {
        null
    }
    val location = when {
        member.latitude == null || member.longitude == null -> "Posizione non disponibile"
        nearest == null -> "Posizione condivisa"
        nearest.second <= nearest.first.radiusMeters -> "A ${nearest.first.name}"
        else -> "${nearest.second.roundToInt()} m da ${nearest.first.name}"
    }
    val initials = member.name.trim().split(Regex("\\s+"))
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("")
        .ifBlank { "?" }

    DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassSurface(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                tintColor = LiquidGlassPalette.Accent.copy(alpha = 0.12f)
            ) {
                Text(initials, color = LiquidGlassPalette.PrimaryText, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(member.name, style = MaterialTheme.typography.titleMedium)
                Text(location, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Batteria ${member.batteryPercent?.let { "$it%" } ?: "n/d"} · " +
                        "${member.charging?.let { if (it) "in carica" else "non in carica" } ?: "ricarica n/d"} · " +
                        "${member.moving?.let { if (it) "in movimento" else "fermo" } ?: "movimento n/d"} · " +
                        (member.lastUpdatedMs?.let { "agg. ${java.text.DateFormat.getTimeInstance().format(java.util.Date(it))}" }
                            ?: "orario n/d"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
