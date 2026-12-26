package com.dynamiccore.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.IslandModuleSwitchReceiver
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

class LocationIslandNotifier(context: Context) {
    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(NotificationManager::class.java)
    private val focusIcon: android.graphics.drawable.Icon
        get() = cachedFocusIcon ?: synchronized(FOCUS_ICON_LOCK) {
            cachedFocusIcon ?: buildFocusIcon().also { cachedFocusIcon = it }
        }

    fun publishInitialSnapshot() {
        publishSnapshot(
            snapshot = LocationSnapshot(
                members = emptyList(),
                transitions = emptyList(),
                updatedAtMs = System.currentTimeMillis()
            ),
            places = emptyList()
        )
    }

    fun publishSnapshot(snapshot: LocationSnapshot, places: List<TrackedPlace>) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "location")) {
            clearAll()
            return
        }
        val coordinator = HyperIslandCoordinator.shared
        val currentState = coordinator.state.value
        val shouldDefer = snapshot.members.isEmpty() && currentState.selectedModuleId != "location"
        val canSwitch = HyperIslandNotificationRouter.shared.hasOtherAvailableModule("location")
        val updatedLabel = formatUpdatedAt(snapshot.updatedAtMs)

        val signature = buildString {
            append(places.size).append('|')
            places.forEach { append(it.id).append(':').append(it.name).append(',') }
            append('|')
            snapshot.members.forEach { member ->
                append(member.id).append(':')
                append(member.name).append(':')
                append(locationLabel(member, places)).append(':')
                append(member.batteryPercent).append(':')
                append(member.charging).append(':')
                append(member.moving).append(',')
            }
            append('|').append(updatedLabel).append('|').append(canSwitch).append('|').append(shouldDefer)
        }
        if (signature == lastBaseSignature) return
        lastBaseSignature = signature

        val content = IslandContent.Location(
            title = if (snapshot.members.isEmpty()) "Cerchia · In attesa" else "${snapshot.members.size} persone",
            subtitle = "${places.size} luoghi monitorati",
            details = if (snapshot.members.isEmpty()) listOf("Nessun membro attivo") else snapshot.members.map { it.name }
        )
        val notification = buildSnapshotNotification(snapshot, places, canSwitch)
        coordinator.updateBase(content, markAvailable = true)
        HyperIslandNotificationRouter.shared.submitBase(
            moduleId = "location",
            notification = notification,
            deferUntilSelected = shouldDefer
        )
    }

    fun publishTransition(
        snapshot: LocationSnapshot,
        places: List<TrackedPlace>,
        transition: GeofenceTransition
    ) {
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "location")) return
        val arrived = transition.type == GeofenceTransitionType.ARRIVED
        val notification = buildNotification(
            title = "${transition.member.name} ${if (arrived) "arrivato" else "partito"}",
            summary = if (arrived) "Arrivato a ${transition.place.name}" else "Partito da ${transition.place.name}",
            members = snapshot.members,
            places = places,
            ongoing = true,
            leftCompact = compactArrivalTicker(transition.place.name, arrived),
            rightCompact = transition.member.name.take(10),
            highlightColorHex = if (arrived) "#22C55E" else "#F59E0B",
            highlightAlert = true,
            meshPrimary = if (arrived) 0xFF10B981.toInt() else 0xFFF59E0B.toInt(),
            meshSecondary = if (arrived) 0xFF3B82F6.toInt() else 0xFF5E5CE6.toInt(),
            updatedAtMs = snapshot.updatedAtMs
        )
        HyperIslandNotificationRouter.shared.submitAlert(
            eventKey = "location:${transition.member.id}:${transition.place.id}:${transition.type}:${snapshot.updatedAtMs}",
            content = com.dynamiccore.core.IslandContent.Alert(
                moduleId = "location",
                title = "${transition.member.name} ${if (arrived) "arrivato" else "partito"}",
                subtitle = transition.place.name,
                details = listOf(notificationText(transition, arrived))
            ),
            notification = notification,
            priority = HyperIslandCoordinator.ALERT_PRIORITY_LOCATION,
            durationMs = LOCATION_ALERT_DURATION_MS
        )
    }

    fun clearAll() {
        lastBaseSignature = null
        HyperIslandNotificationRouter.shared.cancelActiveAlertFor("location", userAction = false)
        HyperIslandNotificationRouter.shared.removeBase("location")
        HyperIslandCoordinator.shared.clearModuleContent("location")
    }

    fun publishTestAlert() {
        val notification = buildNotification(
            title = "Persona di test arrivata",
            summary = "Arrivato a Casa",
            members = emptyList(),
            places = emptyList(),
            ongoing = true,
            leftCompact = "Casa • Arrivo",
            rightCompact = "Test",
            highlightColorHex = "#22C55E",
            highlightAlert = true,
            meshPrimary = 0xFF10B981.toInt(),
            meshSecondary = 0xFF3B82F6.toInt()
        )
        HyperIslandNotificationRouter.shared.submitAlert(
            eventKey = "location:test:${System.currentTimeMillis()}",
            content = com.dynamiccore.core.IslandContent.Alert(
                moduleId = "location",
                title = "Persona di test arrivata",
                subtitle = "Casa",
                details = listOf("Arrivato a Casa", "Evento simulato · nessuna richiesta API")
            ),
            notification = notification,
            priority = HyperIslandCoordinator.ALERT_PRIORITY_ALERT,
            durationMs = 8_000L
        )
    }

    private fun buildSnapshotNotification(
        snapshot: LocationSnapshot,
        places: List<TrackedPlace>,
        canSwitch: Boolean
    ): Notification {
        val memberCount = snapshot.members.size
        val summary = when {
            memberCount == 0 && places.isEmpty() -> "Configura cerchia e luoghi"
            memberCount == 0 -> "${places.size} ${if (places.size == 1) "luogo monitorato" else "luoghi monitorati"}"
            else -> "$memberCount ${if (memberCount == 1) "persona attiva" else "persone attive"} · ${places.size} luoghi"
        }
        val leftCompact = when (memberCount) {
            0 -> "Cerchia"
            1 -> "1 persona"
            else -> "$memberCount persone"
        }
        val rightCompact = snapshot.members.firstOrNull()
            ?.let { compactPlaceChip(it, places) }
            ?: if (places.size == 1) "1 luogo" else "${places.size} luoghi"
        return buildNotification(
            title = "Cerchia · Persone",
            summary = summary,
            members = snapshot.members,
            places = places,
            ongoing = true,
            leftCompact = leftCompact,
            rightCompact = rightCompact,
            canSwitch = canSwitch,
            updatedAtMs = snapshot.updatedAtMs
        )
    }

    private fun buildNotification(
        title: String,
        summary: String,
        members: List<CircleMember>,
        places: List<TrackedPlace>,
        ongoing: Boolean,
        leftCompact: String = "Cerchia",
        rightCompact: String = "Luoghi",
        highlightColorHex: String = "#38BDF8",
        highlightAlert: Boolean = false,
        meshPrimary: Int = 0xFF3B82F6.toInt(),
        meshSecondary: Int = 0xFF5E5CE6.toInt(),
        canSwitch: Boolean = HyperIslandNotificationRouter.shared.hasOtherAvailableModule("location"),
        updatedAtMs: Long = System.currentTimeMillis()
    ): Notification {
        ensureChannel()
        val expanded = runCatching {
            buildExpandedRemoteViews(
                title = title,
                summary = summary,
                members = members,
                places = places,
                updatedAtMs = updatedAtMs,
                meshPrimary = meshPrimary,
                meshSecondary = meshSecondary
            ).apply {
                setViewVisibility(R.id.btn_switch_island_mode, if (canSwitch) View.VISIBLE else View.GONE)
                setOnClickPendingIntent(
                    R.id.btn_switch_island_mode,
                    IslandModuleSwitchReceiver.nextPendingIntent(appContext, "location")
                )
            }
        }.getOrNull()
        val aodTitle = "$title · $summary"
        val (focusParam, customFocusParam) = buildIslandPayload(
            leftText = leftCompact,
            rightText = rightCompact,
            aodTitle = aodTitle,
            highlightColorHex = highlightColorHex,
            highlightRight = highlightAlert
        )
        val focusPictures = Bundle().apply {
            putParcelable(PIC_LOCATION, focusIcon)
        }
        val openIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val builder = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_location_island)
            .setLargeIcon(focusIconBitmap())
            .setContentTitle(title)
            .setContentText(summary)
            .setColor(meshPrimary)
            .setColorized(false)
            .setShowWhen(false)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (expanded != null) {
            val focusExtras = Bundle().apply {
                putString(EXTRA_FOCUS_PARAM, focusParam)
                putString(EXTRA_FOCUS_PARAM_CUSTOM, customFocusParam)
                putBundle(EXTRA_FOCUS_PICS, focusPictures)
                putParcelable(EXTRA_FOCUS_RV, expanded)
                putParcelable(EXTRA_FOCUS_RV_ISLAND_EXPAND, expanded)
            }
            builder.addExtras(focusExtras)
        }
        if (openIntent != null) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    appContext,
                    OPEN_REQUEST_CODE,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
        return builder.build()
    }

    private fun buildExpandedRemoteViews(
        title: String,
        summary: String,
        members: List<CircleMember>,
        places: List<TrackedPlace>,
        updatedAtMs: Long,
        meshPrimary: Int,
        meshSecondary: Int
    ): RemoteViews {
        val views = RemoteViews(appContext.packageName, R.layout.island_location_expanded)
        views.setImageViewBitmap(
            R.id.iv_location_bg,
            com.dynamiccore.core.ui.glass.LiquidGlassIslandBitmapRenderer.getOrCreateMeshGlowBitmap(
                meshPrimary,
                meshSecondary
            )
        )
        views.setTextViewText(R.id.tv_location_title, title)
        views.setTextViewText(R.id.tv_location_summary, summary)
        val badgeText = when {
            members.size > MAX_VISIBLE_MEMBERS -> "${members.size} attivi"
            members.size == 1 -> "1 attivo"
            else -> "${members.size} attivi"
        }
        views.setTextViewText(R.id.tv_location_badge, badgeText)
        views.setTextViewText(
            R.id.tv_location_places_chip,
            if (places.size == 1) "1 luogo" else "${places.size} luoghi"
        )
        val radarActive = members.isNotEmpty() || places.isNotEmpty()
        views.setViewVisibility(R.id.pb_location_radar, if (radarActive) View.VISIBLE else View.GONE)
        if (radarActive) {
            views.setProgressBar(R.id.pb_location_radar, 0, 0, true)
        }
        views.setTextViewText(R.id.tv_location_updated, formatUpdatedAt(updatedAtMs))
        views.setTextViewText(
            R.id.tv_location_empty,
            if (places.isEmpty()) {
                "Nessun luogo salvato. Configura la tua cerchia e i luoghi nell'app."
            } else {
                "${places.size} luoghi salvati · in attesa di dati cerchia attiva."
            }
        )
        views.setOnClickPendingIntent(
            R.id.btn_location_refresh,
            PendingIntent.getBroadcast(
                appContext,
                REFRESH_REQUEST_CODE,
                Intent(appContext, LocationRefreshReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        if (members.isEmpty()) {
            views.setViewVisibility(R.id.tv_location_empty, View.VISIBLE)
            views.setViewVisibility(R.id.ll_location_members, View.GONE)
            return views
        }
        views.setViewVisibility(R.id.tv_location_empty, View.GONE)
        views.setViewVisibility(R.id.ll_location_members, View.VISIBLE)
        views.removeAllViews(R.id.ll_location_members)
        members.take(MAX_VISIBLE_MEMBERS).forEach { member ->
            val row = RemoteViews(appContext.packageName, R.layout.island_location_member)
            row.setTextViewText(R.id.tv_member_name, member.name)
            row.setTextViewText(R.id.tv_member_status, locationLabel(member, places))
            row.setTextViewText(R.id.tv_member_details, memberDetails(member))
            views.addView(R.id.ll_location_members, row)
        }
        return views
    }

    private fun buildIslandPayload(
        leftText: String,
        rightText: String,
        aodTitle: String,
        highlightColorHex: String,
        highlightRight: Boolean
    ): Pair<String, String> {
        val compactLeft = leftText.take(14)
        val compactRight = rightText.take(12)
        val ticker = "$compactLeft • $compactRight"
        val left = JSONObject().apply {
            put("type", 1)
            put("picInfo", JSONObject().put("type", 1).put("pic", PIC_LOCATION))
            put(
                "textInfo",
                JSONObject()
                    .put("title", compactLeft)
                    .put("narrowFont", true)
                    .put("showHighlightColor", false)
            )
        }
        val right = JSONObject().apply {
            put("type", 2)
            put(
                "textInfo",
                JSONObject()
                    .put("title", compactRight)
                    .put("narrowFont", true)
                    .put("showHighlightColor", highlightRight)
            )
        }
        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("dismissible", false)
            put("highlightColor", highlightColorHex)
            put("bigIslandArea", JSONObject().apply {
                put("imageTextInfoLeft", left)
                put("imageTextInfoRight", right)
            })
            put("smallIslandArea", JSONObject().apply {
                put("picInfo", JSONObject().put("type", 1).put("pic", PIC_LOCATION))
                put("combinePicInfo", JSONObject().put(
                    "picInfo",
                    JSONObject().put("type", 1).put("pic", PIC_LOCATION)
                ))
            })
        }

        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("business", "dynamiccore_location")
            put("updatable", true)
            put("reopen", "reopen")
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("aodTitle", aodTitle)
            put("aodPic", PIC_LOCATION)
            put("ticker", ticker)
            put("tickerPic", PIC_LOCATION)
            put("param_island", paramIsland)
        }
        val focusParam = JSONObject().put("param_v2", paramV2).toString()
        val customFocusParam = JSONObject().apply {
            put("business", "dynamiccore_location")
            put("ticker", ticker)
            put("tickerPic", PIC_LOCATION)
            put("aodTitle", aodTitle)
            put("aodPic", PIC_LOCATION)
            put("updatable", true)
            put("reopen", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", paramIsland)
        }.toString()
        return focusParam to customFocusParam
    }

    private fun compactPlaceChip(member: CircleMember, places: List<TrackedPlace>): String {
        val label = locationLabel(member, places)
        return if (label.length <= 12) label else if (places.size == 1) "1 luogo" else "${places.size} luoghi"
    }

    private fun compactArrivalTicker(placeName: String, arrived: Boolean): String {
        val action = if (arrived) "Arrivo" else "Part."
        val candidate = "$placeName • $action"
        if (candidate.length <= 14) return candidate
        return if (arrived) "Luoghi Arrivo" else "Luoghi Part."
    }

    private fun ensureChannel() {
        if (notificationManager?.getNotificationChannel(CHANNEL_ID) != null) return
        notificationManager?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "DynamicCore HyperIsland",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Stato e avvisi del modulo Life360"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    private fun buildFocusIcon(): android.graphics.drawable.Icon =
        android.graphics.drawable.Icon.createWithBitmap(focusIconBitmap())

    private fun focusIconBitmap(): Bitmap {
        cachedFocusBitmap?.takeIf { !it.isRecycled }?.let { return it }
        return synchronized(FOCUS_ICON_LOCK) {
            cachedFocusBitmap?.takeIf { !it.isRecycled }?.let { return@synchronized it }
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val drawable = appContext.getDrawable(R.drawable.ic_location_island)
                ?: error("Icona Life360 non disponibile")
            drawable.setBounds(0, 0, 96, 96)
            drawable.draw(Canvas(bitmap))
            cachedFocusBitmap = bitmap
            bitmap
        }
    }

    private fun formatUpdatedAt(updatedAtMs: Long): String {
        val ageMs = (System.currentTimeMillis() - updatedAtMs).coerceAtLeast(0L)
        return if (ageMs < 30_000L) {
            "Aggiornato pochi istanti fa"
        } else {
            "Aggiornato alle ${DateFormat.getTimeInstance().format(Date(updatedAtMs))}"
        }
    }

    private fun notificationText(
        transition: GeofenceTransition,
        arrived: Boolean
    ): String = if (arrived) {
        "${transition.member.name} è arrivato a ${transition.place.name}"
    } else {
        "${transition.member.name} è partito da ${transition.place.name}"
    }

    private fun locationLabel(member: CircleMember, places: List<TrackedPlace>): String {
        val latitude = member.latitude ?: return "Posizione non disponibile"
        val longitude = member.longitude ?: return "Posizione non disponibile"
        val nearest = places.map { place ->
            place to Haversine.distanceMeters(latitude, longitude, place.latitude, place.longitude)
        }.minByOrNull { it.second } ?: return "Coordinate: $latitude, $longitude"
        return if (nearest.second <= nearest.first.radiusMeters) {
            "A ${nearest.first.name}"
        } else {
            "${nearest.second.toInt()} m da ${nearest.first.name}"
        }
    }

    private fun memberDetails(member: CircleMember): String {
        val battery = member.batteryPercent?.let {
            if (member.charging == true) "⚡$it%" else "$it%"
        }
        val movement = member.moving?.let { if (it) "In movimento" else "Fermo" }
        return listOfNotNull(battery, movement).joinToString(" · ").ifBlank { "Stato attivo" }
    }

    companion object {
        private const val CHANNEL_ID = "dynamiccore_hyperisland"
        private const val PIC_LOCATION = "dynamiccore_location_icon"
        private const val EXTRA_FOCUS_PARAM = "miui.focus.param"
        private const val EXTRA_FOCUS_PARAM_CUSTOM = "miui.focus.param.custom"
        private const val EXTRA_FOCUS_PICS = "miui.focus.pics"
        private const val EXTRA_FOCUS_RV = "miui.focus.rv"
        private const val EXTRA_FOCUS_RV_ISLAND_EXPAND = "miui.focus.rv.island.expand"
        private const val LOCATION_ALERT_DURATION_MS = 6_000L
        private const val MAX_VISIBLE_MEMBERS = 2
        private const val OPEN_REQUEST_CODE = 7610
        private const val REFRESH_REQUEST_CODE = 7611
        private val FOCUS_ICON_LOCK = Any()

        @Volatile
        private var lastBaseSignature: String? = null

        @Volatile
        private var cachedFocusIcon: android.graphics.drawable.Icon? = null

        @Volatile
        private var cachedFocusBitmap: Bitmap? = null
    }
}
