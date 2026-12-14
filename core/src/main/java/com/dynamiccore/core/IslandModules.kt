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

object WeatherIslandModule : IslandModule {
    override val id = "weather"
    override val label = "Meteo"
    override val priority = 50
}

object TrackerIslandModule : IslandModule {
    override val id = "tracker"
    override val label = "Tracker"
    override val priority = 60
}
