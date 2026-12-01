package com.dynamiccore.core

interface IslandModule {
    val id: String
    val label: String
    val priority: Int
}

sealed interface IslandContent {
    val moduleId: String
    val title: String
    val subtitle: String
    val details: List<String>

    data class Music(
        override val title: String,
        override val subtitle: String,
        override val details: List<String> = emptyList(),
        val isPlaying: Boolean = false
    ) : IslandContent {
        override val moduleId = "lyrics"
    }

    data class Match(
        override val title: String,
        override val subtitle: String,
        override val details: List<String> = emptyList()
    ) : IslandContent {
        override val moduleId = "football"
    }

    data class Location(
        override val title: String,
        override val subtitle: String,
        override val details: List<String> = emptyList()
    ) : IslandContent {
        override val moduleId = "location"
    }

    data class Custom(
        override val moduleId: String,
        override val title: String,
        override val subtitle: String = "",
        override val details: List<String> = emptyList()
    ) : IslandContent

    data class Alert(
        override val moduleId: String,
        override val title: String,
        override val subtitle: String,
        override val details: List<String> = emptyList()
    ) : IslandContent
}

data class IslandAlert(
    val id: String,
    val content: IslandContent.Alert,
    val priority: Int,
    val durationMs: Long,
    val createdAtMs: Long = System.currentTimeMillis()
)
