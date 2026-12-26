package com.dynamiccore.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.dynamiccore.core.DynamicCoreControlStore
import kotlinx.coroutines.flow.MutableStateFlow

class AntiReelsAccessibilityService : AccessibilityService() {

    companion object {
        private const val ACTION_DEBOUNCE_MS = 1_200L
        private const val MAX_NODES_TO_SCAN = 350

        private val STORY_LABEL_PATTERN = Regex("""\b(story|stories|storia|storie)\b""")
        private val STORY_REPLY_PATTERN = Regex("""\b(reply|replied|rispondi|risposta)\b""")
        private val NON_ALPHA_PATTERN = Regex("[^a-z]")
        private val NON_ALNUM_PATTERN = Regex("[^a-z0-9]")
        private val NON_ALNUM_SPACE_PATTERN = Regex("[^a-z0-9 ]")
        private val MULTI_WHITESPACE_PATTERN = Regex("\\s+")
        private val STORY_CLASS_MARKERS = listOf("viewer", "player", "activity", "fragment")
        private val STORY_ID_EXACT = listOf(
            "story_viewer",
            "stories_viewer",
            "story_playback",
            "story_media_viewer",
            "story_fullscreen",
            "storia_viewer",
            "storie_viewer"
        )
        private val STORY_ID_TERMS = listOf("story", "stories", "storia", "storie")
        private val STORY_ID_PARTS = listOf("viewer", "playback", "fullscreen", "progress", "reply", "response")
        private val NAV_ID_HINTS = listOf("tab", "nav", "button", "entry", "destination")
        private val IG_SHORT_PLAYER_IDS = listOf("reel_viewer", "reels_viewer", "clips_viewer")
        private val YT_SHORT_PLAYER_IDS = listOf("shorts_player", "shorts_view", "shorts_player_view")
        private val FB_SHORT_PLAYER_IDS = listOf("reels_viewer", "reels_container", "reel_viewer")
        private val TT_SHORT_PLAYER_IDS = listOf("for_you_feed", "feed_for_you", "video_feed_page", "aweme_detail", "player_view")
        private val IG_PLAYER_CLASSES = listOf("clipsviewer", "reelviewer", "reelsviewer")
        private val IG_REELS_PLAYER_IDS = listOf(
            "clips_viewer", "clips_player", "clips_video_player",
            "reel_viewer", "reel_player", "reels_viewer", "reels_player"
        )
        private val SAFE_HOME_IDS = listOf("feed_tab", "tab_home", "home_tab")
        private val SAFE_FOLLOWING_IDS = listOf("following", "follow_tab", "friends_tab")

        val isServiceConnected = MutableStateFlow(false)
    }

    private val lastActionByPackage = mutableMapOf<String, Long>()
    private var instagramReelPlayerHandled = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceConnected.value = true
        AntiReelsPreferences.init(applicationContext)
        AntiReelsPreferences.setServiceConnected(true)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isServiceConnected.value = false
        AntiReelsPreferences.setServiceConnected(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isServiceConnected.value = false
        AntiReelsPreferences.setServiceConnected(false)
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        try {
            handleAccessibilityEventInternal(event)
        } catch (t: Throwable) {
            android.util.Log.w("AntiReelsA11y", "Errore gestito in onAccessibilityEvent", t)
        }
    }

    private fun handleAccessibilityEventInternal(event: AccessibilityEvent) {
        val packageName = event.packageName?.toString() ?: return
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, AntiReelsIslandNotifier.MODULE_ID)) return

        val target = AntiReelsAppTarget.fromPackage(packageName) ?: return
        val state = AntiReelsPreferences.state.value
        if (!state.isBlockingEnabled) {
            if (target == AntiReelsAppTarget.INSTAGRAM) instagramReelPlayerHandled = false
            return
        }
        if (isPausedNow(state.pauseUntilMillis) || !isTargetEnabled(target, state)) return

        val eventType = event.eventType
        val isSupportedEvent = eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!isSupportedEvent) return

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != packageName) return

        val activityClass = event.className?.toString().orEmpty()
        if (target == AntiReelsAppTarget.INSTAGRAM) {
            if (isInstagramStoryViewer(root, activityClass)) return
            if (eventType != AccessibilityEvent.TYPE_VIEW_CLICKED && isInstagramReelsPlayer(root, activityClass)) {
                if (instagramReelPlayerHandled) return
                val now = SystemClock.elapsedRealtime()
                if (now - (lastActionByPackage[packageName] ?: 0L) < ACTION_DEBOUNCE_MS) return
                instagramReelPlayerHandled = true
                lastActionByPackage[packageName] = now
                if (performGlobalAction(GLOBAL_ACTION_BACK)) {
                    AntiReelsPreferences.recordBlockedApp(applicationContext, packageName)
                    if (state.showBlockNotice) {
                        Toast.makeText(this, "Reel bloccato", Toast.LENGTH_SHORT).show()
                    }
                }
                return
            }
            if (eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) {
                instagramReelPlayerHandled = false
            }
        }

        val clickedBlockedControl = eventType == AccessibilityEvent.TYPE_VIEW_CLICKED &&
            state.blockNavigationControls &&
            hasBlockedControlAncestor(event.source, target)

        val inShortVideoScreen = eventType != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            containsShortVideoScreen(root, target)

        if (!clickedBlockedControl && !inShortVideoScreen) return

        val now = SystemClock.elapsedRealtime()
        if (now - (lastActionByPackage[packageName] ?: 0L) < ACTION_DEBOUNCE_MS) return
        lastActionByPackage[packageName] = now

        if (navigateToSafeSection(root, target)) {
            AntiReelsPreferences.recordBlockedApp(applicationContext, packageName)
            if (state.showBlockNotice) {
                Toast.makeText(this, "Sezione video brevi bloccata", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun isPausedNow(pauseUntilMillis: Long): Boolean {
        if (pauseUntilMillis <= 0L) return false
        if (pauseUntilMillis > System.currentTimeMillis()) return true
        AntiReelsPreferences.clearExpiredPause()
        return false
    }

    private fun isTargetEnabled(target: AntiReelsAppTarget, state: AntiReelsState): Boolean = when (target) {
        AntiReelsAppTarget.INSTAGRAM -> state.instagramEnabled
        AntiReelsAppTarget.YOUTUBE -> state.youtubeEnabled
        AntiReelsAppTarget.FACEBOOK -> state.facebookEnabled
        AntiReelsAppTarget.TIKTOK -> state.tikTokEnabled
    }

    private fun hasBlockedControlAncestor(source: AccessibilityNodeInfo?, target: AntiReelsAppTarget): Boolean {
        var current: AccessibilityNodeInfo? = source
        repeat(5) {
            val node = current ?: return false
            if (isBlockedNavigationControl(node, target)) return true
            current = node.parent
        }
        return false
    }

    private fun isBlockedNavigationControl(node: AccessibilityNodeInfo, target: AntiReelsAppTarget): Boolean {
        val resourceId = node.viewIdResourceName.orEmpty().lowercase()
        if (isBlockedNavigationId(resourceId, target)) return true
        val labels = nodeLabels(node)
        return labels.any { label ->
            when (target) {
                AntiReelsAppTarget.INSTAGRAM -> label.hasShortLabel("reels", "reel")
                AntiReelsAppTarget.YOUTUBE -> label.hasShortLabel("shorts")
                AntiReelsAppTarget.FACEBOOK -> label.hasShortLabel("reels", "reel", "video", "videos")
                AntiReelsAppTarget.TIKTOK -> label.hasShortLabel("for you", "per te")
            }
        }
    }

    private fun isBlockedNavigationId(resourceId: String, target: AntiReelsAppTarget): Boolean {
        val isNav = NAV_ID_HINTS.any(resourceId::contains)
        if (!isNav) return false
        return when (target) {
            AntiReelsAppTarget.INSTAGRAM -> resourceId.contains("reel") || resourceId.contains("clips")
            AntiReelsAppTarget.YOUTUBE -> resourceId.contains("shorts")
            AntiReelsAppTarget.FACEBOOK -> resourceId.contains("reel") || resourceId.contains("video")
            AntiReelsAppTarget.TIKTOK -> resourceId.contains("for_you") || resourceId.contains("foryou")
        }
    }

    private fun containsShortVideoScreen(root: AccessibilityNodeInfo, target: AntiReelsAppTarget): Boolean {
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        while (pending.isNotEmpty() && visited++ < MAX_NODES_TO_SCAN) {
            val node = pending.removeFirst()
            val resourceId = node.viewIdResourceName.orEmpty().lowercase()
            if (node.isVisibleToUser && isShortVideoPlayerId(resourceId, target)) return true
            if (node.isVisibleToUser && node.isSelected &&
                nodeLabels(node).any { it.isSelectedShortSection(target) }
            ) {
                return true
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(pending::addLast)
            }
        }
        return false
    }

    private fun isShortVideoPlayerId(resourceId: String, target: AntiReelsAppTarget): Boolean = when (target) {
        AntiReelsAppTarget.INSTAGRAM -> IG_SHORT_PLAYER_IDS.any(resourceId::contains)
        AntiReelsAppTarget.YOUTUBE -> YT_SHORT_PLAYER_IDS.any(resourceId::contains)
        AntiReelsAppTarget.FACEBOOK -> FB_SHORT_PLAYER_IDS.any(resourceId::contains)
        AntiReelsAppTarget.TIKTOK -> TT_SHORT_PLAYER_IDS.any(resourceId::contains)
    }

    private fun String.isSelectedShortSection(target: AntiReelsAppTarget): Boolean {
        val normalized = normalizeLabel()
        return when (target) {
            AntiReelsAppTarget.INSTAGRAM -> normalized.hasShortLabel("reels", "reel")
            AntiReelsAppTarget.YOUTUBE -> normalized.hasShortLabel("shorts")
            AntiReelsAppTarget.FACEBOOK -> normalized.hasShortLabel("reels", "reel")
            AntiReelsAppTarget.TIKTOK -> normalized.hasShortLabel("for you", "per te")
        }
    }

    private fun isInstagramStoryViewer(root: AccessibilityNodeInfo, activityClass: String): Boolean {
        val classNames = listOf(activityClass, root.className?.toString().orEmpty())
            .map { it.lowercase().replace(NON_ALPHA_PATTERN, "") }
        if (classNames.any { name ->
                STORY_ID_TERMS.any(name::contains) && STORY_CLASS_MARKERS.any(name::contains)
            }
        ) {
            return true
        }
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        while (pending.isNotEmpty() && visited++ < MAX_NODES_TO_SCAN) {
            val node = pending.removeFirst()
            if (node.isVisibleToUser) {
                val resId = node.viewIdResourceName.orEmpty().lowercase()
                if (STORY_ID_EXACT.any(resId::contains) ||
                    (STORY_ID_TERMS.any(resId::contains) && STORY_ID_PARTS.any(resId::contains))
                ) {
                    return true
                }
                val labels = nodeLabels(node)
                if (labels.any { STORY_LABEL_PATTERN.containsMatchIn(it) && STORY_REPLY_PATTERN.containsMatchIn(it) }) {
                    return true
                }
                if (labels.any(STORY_REPLY_PATTERN::containsMatchIn)) {
                    var ancestor = node.parent
                    repeat(4) {
                        val parent = ancestor ?: return@repeat
                        val parentId = parent.viewIdResourceName.orEmpty().lowercase()
                        if (STORY_ID_TERMS.any(parentId::contains) ||
                            nodeLabels(parent).any(STORY_LABEL_PATTERN::containsMatchIn)
                        ) {
                            return true
                        }
                        ancestor = parent.parent
                    }
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(pending::addLast)
            }
        }
        return false
    }

    private fun isInstagramReelsPlayer(root: AccessibilityNodeInfo, activityClass: String): Boolean {
        val normActivity = activityClass.lowercase().replace(NON_ALNUM_PATTERN, "")
        val normRoot = root.className?.toString().orEmpty().lowercase().replace(NON_ALNUM_PATTERN, "")
        if (IG_PLAYER_CLASSES.any { normActivity.contains(it) || normRoot.contains(it) }) return true

        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        while (pending.isNotEmpty() && visited++ < MAX_NODES_TO_SCAN) {
            val node = pending.removeFirst()
            val resId = node.viewIdResourceName.orEmpty().lowercase()
            if (node.isVisibleToUser && IG_REELS_PLAYER_IDS.any(resId::contains)) return true
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(pending::addLast)
            }
        }
        return false
    }

    private fun navigateToSafeSection(root: AccessibilityNodeInfo, target: AntiReelsAppTarget): Boolean {
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        val candidates = ArrayList<Pair<Int, AccessibilityNodeInfo>>(4)

        while (pending.isNotEmpty() && visited++ < MAX_NODES_TO_SCAN) {
            val node = pending.removeFirst()
            val resourceId = node.viewIdResourceName.orEmpty().lowercase()
            val rank = safeDestinationRank(resourceId, nodeLabels(node), target)
            if (rank != Int.MAX_VALUE) {
                findClickableAncestor(node)?.let { candidates += rank to it }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(pending::addLast)
            }
        }

        return candidates
            .sortedBy { it.first }
            .distinctBy { System.identityHashCode(it.second) }
            .any { (_, safeNode) -> safeNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
    }

    private fun safeDestinationRank(
        resourceId: String,
        labels: List<String>,
        target: AntiReelsAppTarget
    ): Int {
        val isSafeHomeId = SAFE_HOME_IDS.any(resourceId::contains) &&
            !resourceId.contains("reel")
        val isSafeFollowingId = target == AntiReelsAppTarget.TIKTOK &&
            SAFE_FOLLOWING_IDS.any(resourceId::contains)
        if (isSafeHomeId || isSafeFollowingId) return 0

        return when (target) {
            AntiReelsAppTarget.INSTAGRAM -> labels.firstOrNull {
                it.hasShortLabel("home", "feed", "home feed")
            }?.let { 1 } ?: Int.MAX_VALUE
            AntiReelsAppTarget.YOUTUBE, AntiReelsAppTarget.FACEBOOK -> labels.firstOrNull {
                it.hasShortLabel("home", "inicio", "accueil", "feed")
            }?.let { 1 } ?: Int.MAX_VALUE
            AntiReelsAppTarget.TIKTOK -> labels.firstOrNull {
                it.hasShortLabel("following", "seguiti", "seguidos", "abonnements")
            }?.let { 1 } ?: Int.MAX_VALUE
        }
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(5) {
            val candidate = current ?: return null
            if (candidate.isClickable && candidate.isEnabled) return candidate
            current = candidate.parent
        }
        return null
    }

    private fun nodeLabels(node: AccessibilityNodeInfo): List<String> =
        sequenceOf(node.text, node.contentDescription)
            .mapNotNull { it?.toString()?.trim()?.lowercase() }
            .filter { it.isNotBlank() && it.length <= 36 }
            .toList()

    private fun String.hasShortLabel(vararg labels: String): Boolean {
        val normalized = normalizeLabel()
        return labels.any { normalized == it || normalized == "$it tab" || normalized == "$it button" }
    }

    private fun String.normalizeLabel(): String =
        replace(NON_ALNUM_SPACE_PATTERN, " ").trim().replace(MULTI_WHITESPACE_PATTERN, " ")
}
