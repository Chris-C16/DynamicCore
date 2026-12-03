package com.dynamiccore.core

object LyricsIslandModule : IslandModule {
    override val id = "lyrics"
    override val label = "Musica"
    override val priority = 10
}

object FootballIslandModule : IslandModule {
    override val id = "football"
    override val label = "Partita"
    override val priority = 20
}

object LocationIslandModule : IslandModule {
    override val id = "location"
    override val label = "Luoghi"
    override val priority = 30
}

object WaterIslandModule : IslandModule {
    override val id = "water"
    override val label = "Acqua"
    override val priority = 40
}
