package com.dynamiccore.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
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
        val content = IslandContent.Location(
            title = if (snapshot.members.isEmpty()) "Cerchia · In attesa" else "${snapshot.members.size} persone",
            subtitle = "${places.size} luoghi monitorati",
            details = if (snapshot.members.isEmpty()) listOf("Nessun membro attivo") else snapshot.members.map { it.name }
        )
        val coordinator = HyperIslandCoordinator.shared
        val currentState = coordinator.state.value
        val notification = buildSnapshotNotification(snapshot, places)
        coordinator.updateBase(content, markAvailable = true)
        HyperIslandNotificationRouter.shared.submitBase(
            moduleId = "location",
            notification = notification,
            deferUntilSelected = snapshot.members.isEmpty() &&
                currentState.selectedModuleId != "location"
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
            ticker = compactArrivalTicker(transition.place.name, arrived),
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
            ticker = "Casa • Arrivo"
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
        places: List<TrackedPlace>
    ): Notification {
        val summary = "${snapshot.members.size} persone · aggiornato ${DateFormat.getTimeInstance().format(Date(snapshot.updatedAtMs))}"
        return buildNotification(
            title = "Cerchia · Persone",
            summary = summary,
            members = snapshot.members,
            places = places,
            ongoing = true,
            updatedAtMs = snapshot.updatedAtMs
        )
    }

    private fun buildNotification(
        title: String,
        summary: String,
        members: List<CircleMember>,
        places: List<TrackedPlace>,
        ongoing: Boolean,
        ticker: String = "$title · $summary",
        updatedAtMs: Long = System.currentTimeMillis()
    ): Notification {
        ensureChannel()
        val expanded = runCatching {
            buildExpandedRemoteViews(title, summary, members, places, updatedAtMs).apply {
                setViewVisibility(R.id.btn_switch_island_mode, View.VISIBLE)
                setOnClickPendingIntent(
                    R.id.btn_switch_island_mode,
                    IslandModuleSwitchReceiver.nextPendingIntent(appContext, "location")
                )
            }
        }.getOrNull()
        val (focusParam, customFocusParam) = buildIslandPayload(ticker)
        val focusPictures = Bundle().apply {
            putParcelable(PIC_LOCATION, focusIcon)
        }
        val openIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val builder = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_location_island)
            .setContentTitle(title)
            .setContentText(summary)
            .setColor(0xFF3B82F6.toInt())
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
        updatedAtMs: Long
    ): RemoteViews {
        val views = RemoteViews(appContext.packageName, R.layout.island_location_expanded)
        views.setImageViewBitmap(
            R.id.iv_location_bg,
            com.dynamiccore.core.ui.glass.LiquidGlassIslandBitmapRenderer.getOrCreateMeshGlowBitmap(
                0xFF3B82F6.toInt(),
                0xFF5E5CE6.toInt()
            )
        )
        views.setTextViewText(R.id.tv_location_title, title)
        views.setTextViewText(R.id.tv_location_summary, summary)
        views.setTextViewText(
            R.id.tv_location_badge,
            "${members.size} attivi"
        )
        views.setTextViewText(
            R.id.tv_location_places_chip,
            if (places.size == 1) "1 luogo" else "${places.size} luoghi"
        )
        views.setProgressBar(R.id.pb_location_radar, 0, 0, true)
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
        members.forEach { member ->
            val row = RemoteViews(appContext.packageName, R.layout.island_location_member)
            row.setTextViewText(R.id.tv_member_name, member.name)
            row.setTextViewText(R.id.tv_member_status, locationLabel(member, places))
            row.setTextViewText(R.id.tv_member_details, memberDetails(member))
            views.addView(R.id.ll_location_members, row)
        }
        return views
    }

    private fun buildIslandPayload(ticker: String): Pair<String, String> {
        val islandTicker = ticker.takeIf { it.length <= 14 } ?: "Luoghi"
        val left = JSONObject().apply {
            put("type", 1)
            put("picInfo", JSONObject().put("type", 1).put("pic", PIC_LOCATION))
            put(
                "textInfo",
                JSONObject()
                    .put("title", islandTicker)
                    .put("narrowFont", true)
                    .put("showHighlightColor", false)
            )
        }
        val right = JSONObject().apply {
            put("type", 2)
            put("picInfo", JSONObject().put("type", 1).put("pic", PIC_LOCATION))
            put(
                "textInfo",
                JSONObject()
                    .put("title", "Luoghi")
                    .put("narrowFont", true)
                    .put("showHighlightColor", false)
            )
        }
        val paramIsland = JSONObject().apply {
            put("islandProperty", 1)
            put("dismissible", false)
            put("highlightColor", "#38BDF8")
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
            put("aodTitle", islandTicker)
            put("aodPic", PIC_LOCATION)
            put("ticker", islandTicker)
            put("tickerPic", PIC_LOCATION)
            put("param_island", paramIsland)
        }
        val focusParam = JSONObject().put("param_v2", paramV2).toString()
        val customFocusParam = JSONObject().apply {
            put("ticker", islandTicker)
            put("tickerPic", PIC_LOCATION)
            put("aodTitle", islandTicker)
            put("aodPic", PIC_LOCATION)
            put("updatable", true)
            put("reopen", true)
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("param_island", paramIsland)
        }.toString()
        return focusParam to customFocusParam
    }

    private fun compactArrivalTicker(placeName: String, arrived: Boolean): String {
        val action = if (arrived) "Arrivo" else "Part."
        val candidate = "$placeName • $action"
        if (candidate.length <= 14) return candidate
        return if (arrived) "Luoghi Arrivo" else "Luoghi Part."
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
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

    private fun buildFocusIcon(): android.graphics.drawable.Icon {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val drawable = appContext.getDrawable(R.drawable.ic_location_island)
            ?: error("Icona Life360 non disponibile")
        drawable.setBounds(0, 0, 96, 96)
        drawable.draw(Canvas(bitmap))
        return android.graphics.drawable.Icon.createWithBitmap(bitmap)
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
        val battery = member.batteryPercent?.let { "$it%" } ?: "n/d"
        val charge = member.charging?.let { if (it) "in carica" else "non in carica" } ?: "ricarica n/d"
        val movement = member.moving?.let { if (it) "in movimento" else "fermo" } ?: "movimento n/d"
        val updated = member.lastUpdatedMs?.let {
            DateFormat.getDateTimeInstance().format(Date(it))
        } ?: "orario n/d"
        return "Batteria $battery · $charge · $movement · $updated"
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
        private const val OPEN_REQUEST_CODE = 7610
        private const val REFRESH_REQUEST_CODE = 7611
        private val FOCUS_ICON_LOCK = Any()

        @Volatile
        private var cachedFocusIcon: android.graphics.drawable.Icon? = null
    }
}
