package com.dynamiccore.tracker.data.tracker

data class TrackerItem(
    val id: String = DEFAULT_ID,
    val label: String = "Contatore",
    val count: Int = 0,
    val step: Int = 1,
    val target: Int? = null,
    val accentColorHex: String = "#38BDF8",
    val iconKey: String = TrackerState.ICON_STAR,
    val pinnedToPill: Boolean = true
) {
    val hasTarget: Boolean get() = target != null && target > 0
    val isGoalReached: Boolean get() = hasTarget && count >= (target ?: 0)
    val compactValueText: String
        get() = if (hasTarget) "$count/$target" else "$count"
    val expandedValueText: String
        get() = if (hasTarget) "$count / $target" else "$count"

    companion object {
        const val DEFAULT_ID = "default"
    }
}

data class TrackerState(
    val isEnabled: Boolean = false,
    val items: List<TrackerItem> = listOf(TrackerItem()),
    val activeItemId: String = TrackerItem.DEFAULT_ID
) {
    val activeItem: TrackerItem
        get() = items.firstOrNull { it.id == activeItemId } ?: items.firstOrNull() ?: TrackerItem()

    val label: String get() = activeItem.label
    val count: Int get() = activeItem.count
    val step: Int get() = activeItem.step
    val target: Int? get() = activeItem.target
    val accentColorHex: String get() = activeItem.accentColorHex
    val iconKey: String get() = activeItem.iconKey
    val hasTarget: Boolean get() = activeItem.hasTarget
    val isGoalReached: Boolean get() = activeItem.isGoalReached
    val compactValueText: String get() = activeItem.compactValueText
    val expandedValueText: String get() = activeItem.expandedValueText

    /**
     * At most 2 counters are shown simultaneously on the HyperIsland pill (compact + expanded).
     */
    fun pillItems(): List<TrackerItem> {
        val pinned = items.filter { it.pinnedToPill }
        return if (pinned.isNotEmpty()) {
            pinned.take(MAX_PILL_COUNTERS)
        } else {
            items.take(MAX_PILL_COUNTERS)
        }
    }

    companion object {
        const val MAX_PILL_COUNTERS = 2
        const val ICON_STAR = "star"
        const val ICON_COFFEE = "coffee"
        const val ICON_BOOK = "book"
        const val ICON_BOLT = "bolt"
        const val ICON_SPORT = "sport"
        const val ICON_CHECK = "check"
    }
}

data class TrackerIconOption(
    val key: String,
    val title: String,
    val glyph: String
)

data class TrackerAccentOption(
    val name: String,
    val hex: String
)

data class TrackerPreset(
    val name: String,
    val label: String,
    val iconKey: String,
    val accentColorHex: String,
    val step: Int,
    val target: Int?
)

object TrackerCatalog {
    val icons = listOf(
        TrackerIconOption(TrackerState.ICON_STAR, "Contatore", "✦"),
        TrackerIconOption(TrackerState.ICON_COFFEE, "Caffè", "☕"),
        TrackerIconOption(TrackerState.ICON_BOOK, "Studio", "📖"),
        TrackerIconOption(TrackerState.ICON_BOLT, "Focus", "⚡"),
        TrackerIconOption(TrackerState.ICON_SPORT, "Sport", "🏋"),
        TrackerIconOption(TrackerState.ICON_CHECK, "Task", "✓")
    )

    val accents = listOf(
        TrackerAccentOption("Azzurro", "#38BDF8"),
        TrackerAccentOption("Ambra", "#F59E0B"),
        TrackerAccentOption("Smeraldo", "#34D399"),
        TrackerAccentOption("Viola", "#A78BFA"),
        TrackerAccentOption("Corallo", "#FB7185"),
        TrackerAccentOption("Indaco", "#818CF8")
    )

    val presets = listOf(
        TrackerPreset("Caffè", "Caffè", TrackerState.ICON_COFFEE, "#F59E0B", step = 1, target = 3),
        TrackerPreset("Studio", "Studio", TrackerState.ICON_BOOK, "#38BDF8", step = 1, target = 4),
        TrackerPreset("Focus", "Sessioni", TrackerState.ICON_BOLT, "#A78BFA", step = 1, target = 5),
        TrackerPreset("Libero", "Contatore", TrackerState.ICON_STAR, "#34D399", step = 1, target = null)
    )

    val stepOptions = listOf(1, 2, 5, 10)

    fun glyphFor(iconKey: String): String =
        icons.firstOrNull { it.key == iconKey }?.glyph ?: "✦"
}
