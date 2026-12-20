package com.livematch.island.crests

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

data class EnrichedMatchInfo(
    val competitionLabel: String?,   // es. "Copa del Rey · 16esimi"
    val lastGoalLabel: String?,      // es. "42' Lewandowski"
    val recentGoalsLabel: String?,   // es. "18' Olmo · 42' Yamal"
    val lastCardLabel: String? = null // es. "🟨 45+1' T. Matuludi"
)

object MatchDetailsEnricher {
    private const val SCOREBOARD_URL =
        "https://site.api.espn.com/apis/site/v2/sports/soccer/all/scoreboard"

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    @Volatile private var cachedJson: String? = null
    @Volatile private var cachedAtMs: Long = 0L

    // Mappa alias IT -> EN/ES per matching affidabile tra Diretta (italiano) e ESPN (inglese)
    private val teamAliases = mapOf(
        "saragozza" to "zaragoza",
        "barcellona" to "barcelona",
        "siviglia" to "sevilla",
        "atletico madrid" to "atletico",
        "real societa" to "real sociedad",
        "stella rossa" to "red star",
        "marsiglia" to "marseille",
        "lione" to "lyon",
        "nizza" to "nice",
        "monaco di baviera" to "bayern",
        "bayern monaco" to "bayern",
        "colonia" to "koln",
        "magonza" to "mainz",
        "lipsia" to "leipzig",
        "francoforte" to "frankfurt",
        "stoccarda" to "stuttgart",
        "norimberga" to "nurnberg",
        "benfica" to "benfica",
        "spagna" to "spain",
        "italia" to "italy",
        "francia" to "france",
        "germania" to "germany",
        "inghilterra" to "england",
        "portogallo" to "portugal",
        "paesi bassi" to "netherlands",
        "olanda" to "netherlands",
        "belgio" to "belgium",
        "croazia" to "croatia"
    )

    suspend fun enrich(
        homeTeam: String,
        awayTeam: String,
        forceRefresh: Boolean = false
    ): EnrichedMatchInfo? = withContext(Dispatchers.IO) {
        if (homeTeam.isBlank() || awayTeam.isBlank()) return@withContext null

        val now = System.currentTimeMillis()
        val body = if (!forceRefresh && cachedJson != null && (now - cachedAtMs) < 25_000L) {
            cachedJson
        } else {
            runCatching {
                val req = Request.Builder()
                    .url(SCOREBOARD_URL)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull()?.also {
                cachedJson = it
                cachedAtMs = now
            } ?: cachedJson
        } ?: return@withContext null

        val hQuery = normalizeTeam(homeTeam)
        val aQuery = normalizeTeam(awayTeam)

        runCatching {
            val root = JSONObject(body)
            val events = root.optJSONArray("events") ?: return@runCatching null

            for (i in 0 until events.length()) {
                val event = events.optJSONObject(i) ?: continue
                val comps = event.optJSONArray("competitions") ?: continue
                val comp = comps.optJSONObject(0) ?: continue
                val competitors = comp.optJSONArray("competitors") ?: continue
                if (competitors.length() < 2) continue

                var homeObj: JSONObject? = null
                var awayObj: JSONObject? = null
                for (c in 0 until competitors.length()) {
                    val item = competitors.optJSONObject(c) ?: continue
                    when (item.optString("homeAway")) {
                        "home" -> homeObj = item
                        "away" -> awayObj = item
                    }
                }
                if (homeObj == null || awayObj == null) continue

                val hTeamObj = homeObj.optJSONObject("team") ?: continue
                val aTeamObj = awayObj.optJSONObject("team") ?: continue

                if (!matchesTeam(hQuery, hTeamObj) || !matchesTeam(aQuery, aTeamObj)) continue

                // 1. Competizione + Turno tradotto in italiano
                val leagueName = cleanCompetitionName(
                    event.optJSONObject("league")?.optString("name", "")
                        ?.ifBlank { event.optJSONObject("league")?.optString("abbreviation", "") }
                        .orEmpty()
                )
                val noteHeadline = comp.optJSONArray("notes")
                    ?.optJSONObject(0)?.optString("headline", "").orEmpty()
                val seasonSlug = event.optJSONObject("season")?.optString("slug", "").orEmpty()
                val roundIt = extractItalianRound(noteHeadline, seasonSlug)

                val competitionLabel = when {
                    leagueName.isNotBlank() && roundIt != null -> "$leagueName · $roundIt"
                    leagueName.isNotBlank() -> leagueName
                    roundIt != null -> roundIt
                    else -> null
                }

                // 2. Lista marcatori + cartellini da comp.details (separazione rigorosa)
                val details = comp.optJSONArray("details")
                val goals = ArrayList<String>()
                val cards = ArrayList<String>()
                if (details != null) {
                    for (d in 0 until details.length()) {
                        val det = details.optJSONObject(d) ?: continue
                        val typeText = det.optJSONObject("type")?.optString("text", "")
                            ?.lowercase(Locale.ROOT).orEmpty()
                        val isYellowCard = det.optBoolean("yellowCard", false) || typeText.contains("yellow")
                        val isRedCard = det.optBoolean("redCard", false) || typeText.contains("red")
                        val isTrueGoal = det.optBoolean("scoringPlay", false) &&
                            !isYellowCard &&
                            !isRedCard &&
                            !typeText.contains("card") &&
                            !typeText.contains("sub") &&
                            !typeText.contains("var")

                        if (!isTrueGoal && !isYellowCard && !isRedCard) continue

                        val minute = det.optJSONObject("clock")?.optString("displayValue", "")
                            ?.trim().orEmpty()
                        val athlete = det.optJSONArray("athletesInvolved")?.optJSONObject(0)
                        val rawName = athlete?.optString("shortName", "")
                            ?.ifBlank { athlete.optString("displayName", "") }
                            ?.trim().orEmpty()
                        val surname = compactSurname(rawName)

                        if (isTrueGoal) {
                            val tag = when {
                                det.optBoolean("ownGoal", false) -> " (aut.)"
                                det.optBoolean("penaltyKick", false) -> " (rig.)"
                                else -> ""
                            }
                            if (surname.isNotEmpty()) {
                                goals += if (minute.isNotEmpty()) "$minute $surname$tag" else "$surname$tag"
                            }
                        } else if (isRedCard || isYellowCard) {
                            val emoji = if (isRedCard) "🟥" else "🟨"
                            val who = rawName.ifBlank { surname }
                            if (who.isNotEmpty()) {
                                cards += if (minute.isNotEmpty()) "$emoji $minute $who" else "$emoji $who"
                            }
                        }
                    }
                }

                val lastGoal = goals.lastOrNull()
                val recentGoals = if (goals.size <= 2) {
                    goals.joinToString(" · ").takeIf { it.isNotBlank() }
                } else {
                    goals.takeLast(2).joinToString(" · ")
                }
                val lastCard = cards.lastOrNull()

                return@runCatching EnrichedMatchInfo(
                    competitionLabel = competitionLabel,
                    lastGoalLabel = lastGoal,
                    recentGoalsLabel = recentGoals,
                    lastCardLabel = lastCard
                )
            }
            null
        }.getOrNull()
    }

    private fun normalizeTeam(raw: String): String {
        val noAccents = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\b(fc|cf|ac|as|ss|ssc|us|ud|cd|rc|rcd|sd|real|club|deportivo|calcio|sporting)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return teamAliases[noAccents] ?: noAccents
    }

    private fun matchesTeam(query: String, teamObj: JSONObject): Boolean {
        if (query.length < 3) return false
        val candidates = listOf(
            teamObj.optString("displayName", ""),
            teamObj.optString("shortDisplayName", ""),
            teamObj.optString("name", ""),
            teamObj.optString("location", ""),
            teamObj.optString("abbreviation", "")
        ).map { normalizeTeam(it) }.filter { it.isNotEmpty() }

        return candidates.any { cand ->
            cand == query || cand.contains(query) || query.contains(cand)
        }
    }

    private fun cleanCompetitionName(raw: String): String {
        val t = raw.trim()
            .removePrefix("Spanish ")
            .removePrefix("Italian ")
            .removePrefix("English ")
            .removePrefix("German ")
            .removePrefix("French ")
            .removePrefix("UEFA ")
            .trim()
        return when {
            t.contains("Copa del Rey", true) -> "Copa del Rey"
            t.contains("Coppa Italia", true) -> "Coppa Italia"
            t.contains("Champions League", true) -> "Champions League"
            t.contains("Europa League", true) -> "Europa League"
            t.contains("Conference League", true) -> "Conference League"
            t.contains("LaLiga", true) -> "LaLiga"
            t.contains("Serie A", true) -> "Serie A"
            t.contains("Premier League", true) -> "Premier League"
            else -> t
        }
    }

    private fun extractItalianRound(headline: String, slug: String): String? {
        val src = "$headline$slug".lowercase(Locale.ROOT)
        return when {
            src.contains("round of 64") || src.contains("round-of-64") || src.contains("1/32") -> "32esimi"
            src.contains("round of 32") || src.contains("round-of-32") || src.contains("1/16") -> "16esimi"
            src.contains("round of 16") || src.contains("round-of-16") || src.contains("1/8") -> "Ottavi"
            src.contains("quarterfinal") || src.contains("quarter-final") || src.contains("1/4") -> "Quarti"
            src.contains("semifinal") || src.contains("semi-final") -> "Semifinale"
            src.contains("final") && !src.contains("quarter") && !src.contains("semi") -> "Finale"
            src.contains("second round") || src.contains("second-round") -> "2° Turno"
            src.contains("first round") || src.contains("first-round") -> "1° Turno"
            src.contains("group") || src.contains("league-phase") -> "Fase a gironi"
            else -> null
        }
    }

    private fun compactSurname(name: String): String {
        if (name.isBlank()) return ""
        val parts = name.trim().split(Regex("\\s+"))
        // Se è già "R. Lewandowski" o "L. Yamal" prendi il cognome per restare compatto sulla card
        return if (parts.size >= 2 && parts.first().endsWith(".")) {
            parts.drop(1).joinToString(" ")
        } else {
            parts.last()
        }
    }
}
