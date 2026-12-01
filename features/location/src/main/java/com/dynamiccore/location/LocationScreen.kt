package com.dynamiccore.location

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.dynamiccore.core.DynamicGlassCard
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun LocationScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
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
    var placeName by remember { mutableStateOf("") }
    var latitude by remember { mutableStateOf("") }
    var longitude by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf("150") }
    var editingPlaceId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun execute(block: suspend () -> Unit) {
        scope.launch {
            error = null
            message = null
            try {
                block()
            } catch (exception: Exception) {
                error = exception.message ?: "Operazione non riuscita"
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
        }
    }

    LazyColumn(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Luoghi",
                    style = MaterialTheme.typography.headlineLarge,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = LiquidGlassPalette.PrimaryText
                )
                Text(
                    "Life360 · Geofencing locale",
                    style = MaterialTheme.typography.titleMedium,
                    color = LiquidGlassPalette.SecondaryText
                )
                Text(
                    "Usa solo dati accessibili con il tuo token autorizzato. La disponibilità degli endpoint dipende da Life360; la modalità Test funziona senza token.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LiquidGlassPalette.SecondaryText.copy(alpha = 0.72f)
                )
            }
        }
        item {
            LocationSectionHeading("CONFIGURAZIONE")
        }
        item {
            DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Autenticazione", style = MaterialTheme.typography.titleMedium)
                    Text(if (tokenConfigured) "Bearer Token salvato e cifrato" else "Token non configurato")
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Bearer Token Life360") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    LiquidGlassButton(onClick = {
                        execute {
                            repository.saveBearerToken(tokenDraft)
                            tokenDraft = ""
                            tokenConfigured = true
                            message = "Token cifrato e salvato sul dispositivo."
                        }
                    }) { Text("Salva token in modo sicuro") }
                    LiquidGlassButton(onClick = {
                        execute { circles = repository.fetchCircles() }
                    }) { Text("Carica cerchie") }
                    circles.forEach { circle ->
                        LiquidGlassButton(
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
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (selectedCircle == circle.id) "✓ ${circle.name}" else circle.name
                            )
                        }
                    }
                }
            }
        }
        if (selectedCircle != null) {
            item {
                LocationSectionHeading("MEMBRI DELLA CERCHIA")
            }
            item {
                DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Persone da monitorare", style = MaterialTheme.typography.titleMedium)
                        LiquidGlassButton(onClick = {
                            execute { members = repository.fetchMembersForSelectedCircle() }
                        }) { Text("Aggiorna elenco persone") }
                        members.forEach { member ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = member.id in selectedMemberIds,
                                    onCheckedChange = { checked ->
                                        val updated = if (checked) {
                                            selectedMemberIds + member.id
                                        } else {
                                            selectedMemberIds - member.id
                                        }
                                        selectedMemberIds = updated
                                        execute { repository.selectMembers(updated) }
                                    }
                                )
                                Text(
                                    member.name,
                                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                                    color = LiquidGlassPalette.SecondaryText
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            LocationSectionHeading("LUOGHI SALVATI")
        }
        item {
            DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (editingPlaceId == null) "Aggiungi luogo" else "Modifica luogo",
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedTextField(placeName, { placeName = it }, Modifier.fillMaxWidth(), label = { Text("Nome") })
                    OutlinedTextField(latitude, { latitude = it }, Modifier.fillMaxWidth(), label = { Text("Latitudine") })
                    OutlinedTextField(longitude, { longitude = it }, Modifier.fillMaxWidth(), label = { Text("Longitudine") })
                    OutlinedTextField(radius, { radius = it }, Modifier.fillMaxWidth(), label = { Text("Raggio (metri)") })
                    LiquidGlassButton(onClick = {
                        execute {
                            val parsedLatitude = latitude.toDoubleOrNull()
                                ?: throw IllegalArgumentException("Latitudine non valida")
                            val parsedLongitude = longitude.toDoubleOrNull()
                                ?: throw IllegalArgumentException("Longitudine non valida")
                            val parsedRadius = radius.toDoubleOrNull()
                                ?: throw IllegalArgumentException("Raggio non valido")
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
                            message = "Luogo salvato."
                        }
                    }) { Text(if (editingPlaceId == null) "Aggiungi luogo" else "Salva modifiche") }
                    places.forEach { place ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "${place.name} · ${place.radiusMeters.roundToInt()} m",
                                modifier = Modifier.weight(1f)
                            )
                            LiquidGlassButton(onClick = {
                                placeName = place.name
                                latitude = place.latitude.toString()
                                longitude = place.longitude.toString()
                                radius = place.radiusMeters.toString()
                                editingPlaceId = place.id
                            }) { Text("Modifica") }
                            LiquidGlassButton(onClick = {
                                execute {
                                    repository.deletePlace(place.id)
                                    places = repository.places()
                                }
                            }) { Text("Elimina") }
                        }
                    }
                }
            }
        }
        item {
            LocationSectionHeading("AGGIORNAMENTO E SERVIZIO")
        }
        item {
            DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Aggiornamento", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = interval,
                        onValueChange = { interval = it.filter(Char::isDigit).take(2) },
                        label = { Text("Intervallo (2–60 minuti)") }
                    )
                    LiquidGlassButton(onClick = {
                        execute {
                            repository.setPollIntervalMinutes(
                                interval.toIntOrNull()
                                    ?: throw IllegalArgumentException("Intervallo non valido")
                            )
                            message = "Intervallo salvato."
                        }
                    }) { Text("Salva intervallo") }
                    LiquidGlassButton(onClick = {
                        execute {
                            val refreshed = repository.refresh()
                            snapshot = refreshed
                            val notifier = LocationIslandNotifier(context)
                            val currentPlaces = repository.places()
                            places = currentPlaces
                            notifier.publishSnapshot(refreshed, currentPlaces)
                            refreshed.transitions.forEach { notifier.publishTransition(refreshed, currentPlaces, it) }
                        }
                    }) {
                        Text("Aggiorna ora")
                    }
                    LiquidGlassButton(onClick = {
                        execute {
                            LocationPollingService.start(context)
                            message = "Monitoraggio avviato; il servizio resta visibile nelle notifiche."
                        }
                    }) { Text("Avvia monitoraggio in background") }
                    LiquidGlassButton(onClick = {
                        LocationPollingService.stop(context)
                        message = "Monitoraggio arrestato."
                    }) { Text("Arresta monitoraggio") }
                    LiquidGlassButton(onClick = { LocationIslandNotifier(context).publishTestAlert() }) {
                        Text("Test HyperIsland: simula arrivo")
                    }
                }
            }
        }
        message?.let { text -> item { Text(text, color = MaterialTheme.colorScheme.primary) } }
        error?.let { text -> item { Text(text, color = MaterialTheme.colorScheme.error) } }
        snapshot?.let { current ->
            item {
                LocationSectionHeading("STATO ATTUALE")
            }
            item {
                Text(
                    "Ultimo aggiornamento: ${DateFormat.getDateTimeInstance().format(Date(current.updatedAtMs))}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LiquidGlassPalette.SecondaryText
                )
            }
            items(current.members, key = { it.id }) { member ->
                MemberCard(member, places)
            }
            if (current.transitions.isNotEmpty()) {
                item { Text("Transizioni: ${current.transitions.size}") }
            }
        }
    }
}

@Composable
private fun LocationSectionHeading(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = Color.White.copy(alpha = 0.52f),
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun MemberCard(member: CircleMember, places: List<TrackedPlace>) {
    val lat = member.latitude
    val lon = member.longitude
    val placeStatus = if (lat == null || lon == null) {
        "Posizione non disponibile"
    } else {
        val nearest = places.map { place ->
            place to Haversine.distanceMeters(lat, lon, place.latitude, place.longitude)
        }.minByOrNull { it.second }
        when {
            nearest == null -> "Posizione ${"%.5f".format(lat)}, ${"%.5f".format(lon)}"
            nearest.second <= nearest.first.radiusMeters -> "A ${nearest.first.name}"
            else -> "${nearest.second.roundToInt()} m da ${nearest.first.name}"
        }
    }
    val lastSeen = member.lastUpdatedMs?.let {
        DateFormat.getDateTimeInstance().format(Date(it))
    } ?: "Orario non disponibile"
    DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(member.name, style = MaterialTheme.typography.titleMedium)
            Text(placeStatus, color = LiquidGlassPalette.SecondaryText)
            Text("Batteria: ${member.batteryPercent?.let { "$it%" } ?: "n/d"}", color = LiquidGlassPalette.SecondaryText)
            Text("Ricarica: ${member.charging?.let { if (it) "sì" else "no" } ?: "n/d"}", color = LiquidGlassPalette.SecondaryText)
            Text("Movimento: ${member.moving?.let { if (it) "in movimento" else "fermo" } ?: "n/d"}", color = LiquidGlassPalette.SecondaryText)
            Text("Ultimo aggiornamento: $lastSeen", color = LiquidGlassPalette.MutedText)
        }
    }
}

