package com.livematch.island.crests

import com.livematch.island.model.TeamIdentityHelper
import java.util.concurrent.ConcurrentHashMap

enum class Big5League(
    val displayName: String,
    val countryCode: String,
    val accentHex: String
) {
    LA_LIGA("LaLiga", "ES", "#F43F5E"),
    PREMIER_LEAGUE("Premier League", "EN", "#8B5CF6"),
    SERIE_A("Serie A", "IT", "#0EA5E9"),
    BUNDESLIGA("Bundesliga", "DE", "#EF4444"),
    LIGUE_1("Ligue 1", "FR", "#14B8A6")
}

enum class CrestPattern {
    STRIPES_VERTICAL,
    STRIPES_HORIZONTAL,
    DIAGONAL_SASH,
    HALVES,
    MONOCHROME_ROYAL,
    CREST_SHIELD,
    STAR_EMBLEM,
    CROSS_EMBLEM
}

enum class CitySymbolType {
    CROWN,
    CATHEDRAL_TOWER,
    MODERN_ARCH,
    DRAGON_BAT,
    LION,
    SHIP_ANCHOR,
    MOUNTAIN_PEAK,
    SUNBURST,
    FORTRESS_GATE,
    WAVE_COAST
}

enum class StadiumArchType {
    OPEN_BOWL,
    STEEP_TIERED,
    ROOF_CANOPY,
    CLASSIC_ARCH,
    MODERN_ARENA
}

enum class GoalMotionArchetype {
    RECOIL_FLASH,
    SONAR_GLIDE,
    SERPENTINE_WIPE,
    ARCHITECTURAL_RISE,
    EMBLEM_SWEEP
}

data class ClubGoalTheme(
    val clubId: String,
    val normalizedClubId: String,
    val primaryColorHex: String,
    val secondaryColorHex: String,
    val accentColorHex: String,
    val motionArchetype: GoalMotionArchetype
)

data class Big5ClubProfile(
    val id: String,
    val league: Big5League,
    val officialName: String,
    val aliases: List<String>,
    val shortCode: String,
    val primaryColorHex: String,
    val secondaryColorHex: String,
    val accentColorHex: String,
    val crestPattern: CrestPattern,
    val city: String,
    val citySymbol: CitySymbolType,
    val citySymbolLabel: String,
    val stadiumName: String,
    val stadiumCapacity: Int,
    val stadiumArch: StadiumArchType,
    val goalChantTagline: String,
    val motionArchetype: GoalMotionArchetype
) {
    val normalizedClubId: String
        get() = Big5ClubRegistry.normalizeClubId(
            if (id.startsWith("fallback_")) officialName else id
        )

    fun toGoalTheme(): ClubGoalTheme = ClubGoalTheme(
        clubId = id,
        normalizedClubId = normalizedClubId,
        primaryColorHex = primaryColorHex,
        secondaryColorHex = secondaryColorHex,
        accentColorHex = accentColorHex,
        motionArchetype = motionArchetype
    )
}

object Big5ClubRegistry {
    private val leaguePrefixRegex = Regex("^(?:en|es|it|de|fr)_")
    private val nonSlugRegex = Regex("[^a-z0-9]+")

    fun normalizeClubId(rawIdOrName: String): String {
        val stripped = rawIdOrName.trim().lowercase().replace(leaguePrefixRegex, "")
        return stripped
            .replace(nonSlugRegex, "_")
            .trim('_')
    }
    private val clubsById = LinkedHashMap<String, Big5ClubProfile>()
    private val lookupIndex = ConcurrentHashMap<String, Big5ClubProfile>()

    @Volatile
    private var initialized = false

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            registerClubs(PremierLeagueClubs.clubs)
            registerClubs(LaLigaClubs.clubs)
            registerClubs(SerieAClubs.clubs)
            registerClubs(BundesligaClubs.clubs)
            registerClubs(Ligue1Clubs.clubs)
            initialized = true
        }
    }

    fun registerClubs(clubs: List<Big5ClubProfile>) {
        synchronized(this) {
            clubs.forEach { club ->
                clubsById[club.id] = club
                val keys = buildList {
                    add(club.officialName)
                    add(club.shortCode)
                    addAll(club.aliases)
                }
                keys.forEach { raw ->
                    val norm = TeamIdentityHelper.normalizeTeamSlug(raw)
                    if (norm.isNotBlank()) {
                        lookupIndex[norm] = club
                    }
                }
            }
        }
    }

    fun findClub(teamName: String): Big5ClubProfile? {
        ensureInitialized()
        val rawKey = TeamIdentityHelper.normalizeTeamSlug(teamName)
        if (rawKey.isBlank()) return null
        lookupIndex[rawKey]?.let { return it }

        val canonical = TeamAliasRegistry.resolveSearchAlias(teamName)
        val canonicalKey = TeamIdentityHelper.normalizeTeamSlug(canonical)
        lookupIndex[canonicalKey]?.let { return it }

        return clubsById.values.firstOrNull { club ->
            val clubNorm = TeamIdentityHelper.normalizeTeamSlug(club.officialName)
            clubNorm == canonicalKey || rawKey.contains(clubNorm) || clubNorm.contains(rawKey)
        }
    }

    fun clubsByLeague(league: Big5League): List<Big5ClubProfile> {
        ensureInitialized()
        return clubsById.values.filter { it.league == league }
    }

    fun allClubs(): List<Big5ClubProfile> {
        ensureInitialized()
        return clubsById.values.toList()
    }
}
