package com.bitchord.island

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.media.MediaBrowserService
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class AutoLyricsMediaService : MediaBrowserService() {

    companion object {
        private const val TAG = "AutoLyrics"
        private const val SUPPORTED_ACTIONS =
            PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SEEK_TO
    }

    private lateinit var mediaSession: MediaSession
    private lateinit var renderer: AutoLyricsCanvasRenderer
    private lateinit var artAuthority: String

    private val mainHandler = Handler(Looper.getMainLooper())
    private val renderExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AutoLyricsRenderThread").apply {
            priority = Thread.NORM_PRIORITY - 1
            isDaemon = true
        }
    }

    private val renderGeneration = AtomicLong(0L)
    private val fontVersion = AtomicInteger(0)

    @Volatile
    private var isDestroyed = false

    @Volatile
    private var isDarkMode = true

    @Volatile
    private var requestedArtSizePx = AutoLyricsAutoPolicy.DEFAULT_ART_SIZE_PX

    @Volatile
    private var lastConnectedClientPackage: String? = null

    @Volatile
    private var lastVisualKey: String = ""

    @Volatile
    private var lastArtUri: Uri? = null

    @Volatile
    private var lastMetadataKey: String = ""

    @Volatile
    private var lastBrowseKey: String = ""

    private val stateListener: (AutoLyricsState?) -> Unit = { state ->
        scheduleUpdate(state)
    }

    private val sessionCallback = object : MediaSession.Callback() {
        override fun onPlay() {
            if (!LyricsPlaybackStore.isPlaying.value) {
                LyricsPlaybackStore.onPlayPause?.invoke()
            }
            scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        }

        override fun onPause() {
            if (LyricsPlaybackStore.isPlaying.value) {
                LyricsPlaybackStore.onPlayPause?.invoke()
            }
            scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        }

        override fun onStop() {
            if (LyricsPlaybackStore.isPlaying.value) {
                LyricsPlaybackStore.onPlayPause?.invoke()
            }
            scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        }

        override fun onSkipToNext() {
            LyricsPlaybackStore.onNext?.invoke()
        }

        override fun onSkipToPrevious() {
            LyricsPlaybackStore.onPrevious?.invoke()
        }

        override fun onSeekTo(pos: Long) {
            LyricsPlaybackStore.onSeekTo?.invoke(pos)
        }

        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            if (!LyricsPlaybackStore.isPlaying.value) {
                LyricsPlaybackStore.onPlayPause?.invoke()
            }
            scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        artAuthority = AutoLyricsAutoPolicy.buildArtAuthority(packageName)
        isDarkMode = resolveDarkMode(resources.configuration)

        renderer = AutoLyricsCanvasRenderer(this) {
            fontVersion.incrementAndGet()
            scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        }

        val sessionExtras = Bundle().apply {
            putBoolean(AutoLyricsAutoPolicy.EXTRA_RESERVE_SKIP_TO_PREV, true)
            putBoolean(AutoLyricsAutoPolicy.EXTRA_RESERVE_SKIP_TO_NEXT, true)
        }

        mediaSession = MediaSession(this, "BitChordAutoLyrics").apply {
            setCallback(sessionCallback)
            setExtras(sessionExtras)
            isActive = true
        }
        sessionToken = mediaSession.sessionToken

        // Publish an immediate initial PlaybackState & MediaMetadata so AA 18.3+
        // never observes a null session state on first connect.
        val initialState = AutoLyricsBridge.currentState ?: idleState()
        val initialFullArt = renderer.render(
            state = initialState,
            targetSizePx = requestedArtSizePx,
            isDarkMode = isDarkMode
        )
        val initialUri = AutoLyricsArtProvider.updateArtwork(artAuthority, initialFullArt)
        grantArtworkReadPermissions(initialUri)
        val initialVersion = AutoLyricsArtProvider.currentVersion()
        lastArtUri = initialUri
        lastVisualKey = buildVisualKey(initialState, requestedArtSizePx, isDarkMode)
        lastMetadataKey = buildMetadataKey(lastVisualKey, initialState)
        mediaSession.setPlaybackState(buildPlaybackState(initialState))
        mediaSession.setMetadata(buildMetadata(initialState, initialUri, initialVersion))

        AutoLyricsBridge.setAutoConnected(true)
        AutoLyricsBridge.registerListener(stateListener)
        Log.d(
            TAG,
            "mediaService onCreate lineIndex=${initialState.lineIndex} version=$initialVersion " +
                "autoConnected=${AutoLyricsBridge.isAutoConnected} widgetCount=${AutoLyricsBridge.activeWidgetCount}"
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val newDarkMode = resolveDarkMode(newConfig)
        if (newDarkMode != isDarkMode) {
            isDarkMode = newDarkMode
            scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        AutoLyricsBridge.setAutoConnected(true)
        scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        return super.onBind(intent)
    }

    override fun onRebind(intent: Intent?) {
        super.onRebind(intent)
        AutoLyricsBridge.setAutoConnected(true)
        scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // Android Auto frequently unbinds MediaBrowser after browsing while keeping
        // the MediaSession/MediaController alive in the Dashboard/Media Card.
        // Do NOT gate future MediaSession updates or clear the bridge subscription here.
        Log.d(
            TAG,
            "mediaService onUnbind (keeping session & AutoLyricsBridge listener active) " +
                "autoConnected=${AutoLyricsBridge.isAutoConnected} widgetCount=${AutoLyricsBridge.activeWidgetCount}"
        )
        return true
    }

    private fun resolveDarkMode(config: Configuration): Boolean {
        val nightMode = config.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightMode != Configuration.UI_MODE_NIGHT_NO
    }

    private fun isDebugBuild(): Boolean {
        return (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    private fun idleState(): AutoLyricsState {
        return AutoLyricsState(
            trackKey = "idle",
            lineIndex = -1,
            title = "BitChord Lyrics",
            artist = "Avvia un brano su BitChord",
            durationMs = 0L,
            positionMs = 0L,
            isPlaying = false,
            prev2 = "",
            prev1 = "",
            curr = "In attesa della musica…",
            next1 = "",
            next2 = "",
            cover = null,
            palette = CoverPalette()
        )
    }

    private fun buildVisualKey(state: AutoLyricsState, artSizePx: Int, darkMode: Boolean): String {
        val blankPlayFlag = if (state.curr.isBlank()) state.isPlaying else true
        val coverId = System.identityHashCode(state.cover)
        val accent = state.palette.accent.toArgb()
        return "${state.trackKey}|${state.lineIndex}|${state.prev1}|${state.curr}|${state.next1}|${state.next2}|$blankPlayFlag|$coverId|$accent|$artSizePx|$darkMode|${fontVersion.get()}"
    }

    private fun buildMetadataKey(visualKey: String, state: AutoLyricsState): String {
        return "$visualKey|${state.title}|${state.artist}|${state.durationMs}|${state.isPlaying}"
    }

    private fun grantArtworkReadPermissions(uri: Uri) {
        runCatching {
            grantUriPermission(
                AutoLyricsAutoPolicy.GEARHEAD_PACKAGE,
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        runCatching {
            grantUriPermission(
                AutoLyricsAutoPolicy.DHU_PACKAGE,
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val lastPkg = lastConnectedClientPackage
        if (!lastPkg.isNullOrBlank() &&
            lastPkg != AutoLyricsAutoPolicy.GEARHEAD_PACKAGE &&
            lastPkg != AutoLyricsAutoPolicy.DHU_PACKAGE
        ) {
            runCatching {
                grantUriPermission(lastPkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun scheduleUpdate(rawState: AutoLyricsState?, forceMetadata: Boolean = false) {
        if (isDestroyed) return

        val state = rawState ?: idleState()
        val artSizePx = requestedArtSizePx
        val darkMode = isDarkMode
        val visualKey = buildVisualKey(state, artSizePx, darkMode)
        val metadataKey = buildMetadataKey(visualKey, state)
        val browseKey = "${state.trackKey}|${state.title}|${state.artist}"

        // Aggiorna subito play/pausa e barra di avanzamento senza aspettare il render
        val pbState = buildPlaybackState(state)
        mainHandler.post {
            if (!isDestroyed) {
                mediaSession.isActive = true
                mediaSession.setPlaybackState(pbState)
            }
        }

        // Se testo, tema, dimensione, copertina e metadati sono identici, non ridisegna nulla
        val cachedUri = lastArtUri
        if (!forceMetadata && metadataKey == lastMetadataKey && cachedUri != null) {
            return
        }

        // Se solo titolo/durata/play cambiano ma l'immagine dei versi è già pronta, riusa URI
        if (!forceMetadata && visualKey == lastVisualKey && cachedUri != null) {
            val version = AutoLyricsArtProvider.currentVersion()
            grantArtworkReadPermissions(cachedUri)
            val metadata = buildMetadata(state, cachedUri, version)
            lastMetadataKey = metadataKey
            mainHandler.post {
                if (!isDestroyed) {
                    mediaSession.setPlaybackState(pbState)
                    mediaSession.setMetadata(metadata)
                    Log.d(
                        TAG,
                        "mediaPush(reuseUri) lineIndex=${state.lineIndex} version=$version " +
                            "autoConnected=${AutoLyricsBridge.isAutoConnected} widgetCount=${AutoLyricsBridge.activeWidgetCount}"
                    )
                    if (browseKey != lastBrowseKey) {
                        lastBrowseKey = browseKey
                        notifyChildrenChanged(AutoLyricsAutoPolicy.ROOT_ID)
                    }
                }
            }
            return
        }

        val gen = renderGeneration.incrementAndGet()
        if (renderExecutor.isShutdown) return

        renderExecutor.execute {
            if (isDestroyed || gen != renderGeneration.get()) return@execute

            val fullArt = renderer.render(state, targetSizePx = artSizePx, isDarkMode = darkMode)
            if (isDestroyed || gen != renderGeneration.get()) return@execute

            val artUri = AutoLyricsArtProvider.updateArtwork(artAuthority, fullArt)
            val version = AutoLyricsArtProvider.currentVersion()
            grantArtworkReadPermissions(artUri)
            val metadata = buildMetadata(state, artUri, version)
            val refreshedPbState = buildPlaybackState(state)

            mainHandler.post {
                if (isDestroyed || gen != renderGeneration.get()) return@post
                lastVisualKey = visualKey
                lastMetadataKey = metadataKey
                lastArtUri = artUri
                mediaSession.isActive = true
                mediaSession.setPlaybackState(refreshedPbState)
                mediaSession.setMetadata(metadata)
                Log.d(
                    TAG,
                    "mediaPush lineIndex=${state.lineIndex} version=$version " +
                        "autoConnected=${AutoLyricsBridge.isAutoConnected} widgetCount=${AutoLyricsBridge.activeWidgetCount}"
                )
                if (browseKey != lastBrowseKey) {
                    lastBrowseKey = browseKey
                    notifyChildrenChanged(AutoLyricsAutoPolicy.ROOT_ID)
                }
            }
        }
    }

    private fun buildMetadata(state: AutoLyricsState, artUri: Uri, artVersion: Long): MediaMetadata {
        val activeLyricTitle = AutoLyricsAutoPolicy.resolveMediaCardTitle(state.curr, state.title)
        val nextLyricSubtitle = AutoLyricsAutoPolicy.resolveMediaCardSubtitle(
            nextLyric = state.next1,
            trackTitle = state.title,
            artist = state.artist
        )
        val albumLabel = AutoLyricsAutoPolicy.formatTrackAlbum(state.title, state.artist)
        val uriString = artUri.toString()

        // IMPORTANT (AA 18.3+): Use ONLY versioned content:// URI fields — never attach
        // inline METADATA_KEY_ALBUM_ART bitmap, which AA caches/throttles over Binder
        // and blocks subsequent URI refreshes after verse 1-2.
        return MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "${state.trackKey}|${state.lineIndex}|$artVersion")
            .putString(MediaMetadata.METADATA_KEY_TITLE, activeLyricTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, nextLyricSubtitle)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, albumLabel)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, activeLyricTitle)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, nextLyricSubtitle)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs.coerceAtLeast(0L))
            .putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, uriString)
            .putString(MediaMetadata.METADATA_KEY_ART_URI, uriString)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, uriString)
            .build()
    }

    private fun buildPlaybackState(state: AutoLyricsState): PlaybackState {
        return PlaybackState.Builder()
            .setActions(SUPPORTED_ACTIONS)
            .setState(
                if (state.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                state.positionMs.coerceAtLeast(0L),
                if (state.isPlaying) 1f else 0f
            )
            .build()
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): BrowserRoot? {
        if (
            !AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = clientPackageName,
                clientUid = clientUid,
                ownPackageName = packageName,
                isDebugBuild = isDebugBuild()
            )
        ) {
            return null
        }

        lastConnectedClientPackage = clientPackageName
        val artSizeHint = rootHints?.getInt(
            AutoLyricsAutoPolicy.EXTRA_MEDIA_ART_SIZE_HINT_IN_PIXELS,
            AutoLyricsAutoPolicy.DEFAULT_ART_SIZE_PX
        )
        requestedArtSizePx = AutoLyricsAutoPolicy.resolveArtSizePx(artSizeHint)
        isDarkMode = resolveDarkMode(resources.configuration)
        AutoLyricsBridge.setAutoConnected(true)
        scheduleUpdate(AutoLyricsBridge.currentState, forceMetadata = true)
        Log.d(
            TAG,
            "mediaService onGetRoot client=$clientPackageName artSize=$requestedArtSizePx " +
                "autoConnected=${AutoLyricsBridge.isAutoConnected} widgetCount=${AutoLyricsBridge.activeWidgetCount}"
        )

        val rootExtras = Bundle().apply {
            putBoolean(AutoLyricsAutoPolicy.CONTENT_STYLE_SUPPORTED, true)
            putInt(
                AutoLyricsAutoPolicy.CONTENT_STYLE_BROWSABLE_HINT,
                AutoLyricsAutoPolicy.CONTENT_STYLE_LIST_ITEM_HINT_VALUE
            )
            putInt(
                AutoLyricsAutoPolicy.CONTENT_STYLE_PLAYABLE_HINT,
                AutoLyricsAutoPolicy.CONTENT_STYLE_LIST_ITEM_HINT_VALUE
            )
        }
        return BrowserRoot(AutoLyricsAutoPolicy.ROOT_ID, rootExtras)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<MutableList<MediaBrowser.MediaItem>>
    ) {
        if (parentId != AutoLyricsAutoPolicy.ROOT_ID) {
            result.sendResult(mutableListOf())
            return
        }

        val state = AutoLyricsBridge.currentState
        val title = state?.title?.ifBlank { "Testi Live • BitChord" } ?: "Testi Live • BitChord"
        val subtitle = state?.artist?.ifBlank { "Tocca per aprire la vista testi" }
            ?: "Tocca per aprire la vista testi"
        val iconUri = lastArtUri ?: AutoLyricsArtProvider.currentUriOrNull(artAuthority)
        if (iconUri != null) {
            grantArtworkReadPermissions(iconUri)
        }

        val descBuilder = MediaDescription.Builder()
            .setMediaId(AutoLyricsAutoPolicy.ITEM_ID_LIVE)
            .setTitle(title)
            .setSubtitle(subtitle)
        if (iconUri != null) {
            descBuilder.setIconUri(iconUri)
        }

        val item = MediaBrowser.MediaItem(descBuilder.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE)
        result.sendResult(mutableListOf(item))
    }

    override fun onDestroy() {
        isDestroyed = true
        AutoLyricsBridge.setAutoConnected(false)
        renderGeneration.incrementAndGet()
        mainHandler.removeCallbacksAndMessages(null)
        AutoLyricsBridge.unregisterListener(stateListener)
        renderExecutor.shutdownNow()
        renderer.clearCache()
        lastArtUri = null
        mediaSession.isActive = false
        mediaSession.release()
        super.onDestroy()
    }
}
