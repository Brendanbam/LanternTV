package tv.lantern

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*
import org.json.*

val leagues =
    linkedMapOf(
        "NFL" to "football/nfl",
        "NHL" to "hockey/nhl",
        "NBA" to "basketball/nba",
        "MLB" to "baseball/mlb",
        "NCAAF" to "football/college-football",
        "NCAAM" to "basketball/mens-college-basketball",
    )

data class Game(val id: String, val name: String, val status: String, val live: Boolean)

data class StatRow(val title: String, val values: String)

data class TeamSummary(
    val id: String,
    val name: String,
    val abbrev: String,
    val score: String,
    val logo: String?,
    val stats: Map<String, String> = emptyMap(),
    val linescores: List<String> = emptyList(),
)

data class PlayerStatLine(
    val name: String,
    val position: String,
    val jersey: String,
    val headshotUrl: String?,
    val stats: List<Pair<String, String>>,
)

data class ShotEvent(
    val x: Float,
    val y: Float,
    val made: Boolean,
    val teamIndex: Int,
    val text: String,
    val period: String,
    val id: Int = 0,
)

data class PlayEvent(
    val period: String,
    val clock: String,
    val text: String,
    val scoringPlay: Boolean,
    val awayScore: Int,
    val homeScore: Int,
    val teamIndex: Int,
    val id: Int = 0,
)

data class GameStats(
    val score: String,
    val state: String,
    val teams: List<StatRow>,
    val players: List<StatRow>,
    val final: Boolean,
    val teamSummaries: List<TeamSummary> = emptyList(),
    val playerGroups: List<Pair<String, List<PlayerStatLine>>> = emptyList(),
    val shots: List<ShotEvent> = emptyList(),
    val plays: List<PlayEvent> = emptyList(),
    val winProb: List<Float> = emptyList(),
    val linescores: List<Pair<String, List<String>>> = emptyList(),
    val broadcasts: List<String> = emptyList(),
)

internal fun JSONObject.rows(k: String): List<JSONObject> {
    val a = optJSONArray(k) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

private fun JSONObject.status() = optJSONObject("status")?.optJSONObject("type") ?: JSONObject()

fun games(root: JSONObject) =
    root
        .rows("events")
        .mapNotNull { event ->
            val id = event.optString("id")
            if (!id.matches(Regex("[0-9]+"))) null
            else
                Game(
                    id,
                    event.optString("shortName", event.optString("name")),
                    event.status().optString("shortDetail"),
                    event.status().optString("state") == "in",
                )
        }
        .sortedByDescending { it.live }

fun gameStats(root: JSONObject): GameStats {
    val header = root.optJSONObject("header") ?: throw IllegalArgumentException("Missing header")
    val comps = header.optJSONArray("competitions")
    val comp = comps?.takeIf { it.length() > 0 }?.optJSONObject(0)
        ?: throw IllegalArgumentException("Missing competition")
    val competitors = comp.rows("competitors")
    val score =
        competitors.joinToString("    ") {
            (it.optJSONObject("team")?.optString("abbreviation").orEmpty()) +
                "  " +
                it.optString("score", "–").trim().let { s ->
                    if (s.isEmpty() || s.equals("null", true)) "–" else s
                }
        }
    require(score.isNotBlank())
    val box = root.optJSONObject("boxscore") ?: JSONObject()
    val teams = mutableListOf<StatRow>()
    val players = mutableListOf<StatRow>()
    val teamStatMaps = mutableMapOf<String, Map<String, String>>()
    for (team in box.rows("teams")) {
        val teamObj = team.optJSONObject("team") ?: continue
        val teamId = teamObj.optString("id")
        val name = teamObj.optString("displayName")
        val values = mutableListOf<StatRow>()
        val statMap = linkedMapOf<String, String>()
        for (s in team.rows("statistics")) {
            for (v in s.rows("stats").ifEmpty { listOf(s) }) {
                val value = v.optString("displayValue")
                if (value.isNotBlank()) {
                    val label = v.optString("label", v.optString("displayName", v.optString("name")))
                    values += StatRow(label, value)
                    statMap[label] = value
                }
            }
        }
        if (teamId.isNotBlank()) teamStatMaps[teamId] = statMap
        if (values.isNotEmpty()) {
            teams += StatRow(name, "")
            teams += values
        }
    }
    val orderedCompetitors =
        competitors.sortedBy { if (it.optString("homeAway") == "home") 1 else 0 }
    val teamSummaries =
        orderedCompetitors.map { c ->
            val t = c.optJSONObject("team") ?: JSONObject()
            val tid = t.optString("id")
            val logo =
                t.optString("logo").takeIf { it.isNotBlank() }
                    ?: t.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.takeIf { it.isNotBlank() }
            val periodScores =
                c.rows("linescores").mapNotNull { entry ->
                    entry.optString("displayValue", "").trim()
                        .takeIf { it.isNotEmpty() && !it.equals("null", true) }
                        ?: entry.optDouble("value", Double.NaN)
                            .takeIf { !it.isNaN() }
                            ?.let { num ->
                                if (num == num.toLong().toDouble()) num.toLong().toString()
                                else num.toString()
                            }
                }
            TeamSummary(
                id = tid,
                name = t.optString("displayName", t.optString("name")),
                abbrev = t.optString("abbreviation"),
                score =
                    c.optString("score", "–").trim().let { s ->
                        if (s.isEmpty() || s.equals("null", true)) "–" else s
                    },
                logo = logo,
                stats = teamStatMaps[tid].orEmpty(),
                linescores = periodScores,
            )
        }
    val linescores =
        teamSummaries.mapNotNull { ts ->
            if (ts.linescores.isEmpty()) null
            else ts.abbrev.ifBlank { ts.name } to ts.linescores
        }
    val broadcasts = extractBroadcasts(comp, root)
    val playerGroups = mutableListOf<Pair<String, List<PlayerStatLine>>>()
    for (team in box.rows("players")) {
        val name = team.optJSONObject("team")?.optString("abbreviation").orEmpty()
        for (group in team.rows("statistics")) {
            val labels = group.optJSONArray("labels") ?: continue
            val groupTitle =
                name +
                    "  " +
                    group.optString(
                        "text",
                        group.optString("name", group.optString("type")),
                    )
            val structured = mutableListOf<PlayerStatLine>()
            val list =
                group.rows("athletes").mapNotNull { person ->
                    val stats = person.optJSONArray("stats") ?: return@mapNotNull null
                    val athleteObj = person.optJSONObject("athlete") ?: return@mapNotNull null
                    val athlete = athleteObj.optString("displayName").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val headshot =
                        athleteObj.optJSONObject("headshot")?.optString("href")?.takeIf { it.isNotBlank() }
                            ?: athleteObj.optString("headshot").takeIf { it.startsWith("https://") }
                    val jersey = athleteObj.optString("jersey")
                    val pos = athleteObj.optJSONObject("position")?.optString("abbreviation").orEmpty()
                    val pairs =
                        (0 until minOf(labels.length(), stats.length())).mapNotNull { i ->
                            val value = stats.optString(i, "")
                            if (value.isBlank()) null else labels.optString(i) to value
                        }
                    if (pairs.isEmpty()) null
                    else {
                        structured += PlayerStatLine(athlete, pos, jersey, headshot, pairs)
                        StatRow(athlete, pairs.joinToString("    ") { "${it.first} ${it.second}" })
                    }
                }
            if (list.isNotEmpty()) {
                players += StatRow(groupTitle, "")
                players += list
                playerGroups += groupTitle.trim() to structured
            }
        }
    }
    val teamIndexById =
        teamSummaries
            .mapIndexedNotNull { idx, t -> t.id.takeIf { it.isNotBlank() }?.let { it to idx } }
            .toMap()
    val playsRaw = root.rows("plays")
    val shots =
        playsRaw.mapIndexedNotNull { idx, play ->
            val coord = play.optJSONObject("coordinate") ?: return@mapIndexedNotNull null
            val x = coord.optDouble("x", Double.NaN).toFloat()
            val y = coord.optDouble("y", Double.NaN).toFloat()
            if (x.isNaN() || y.isNaN()) return@mapIndexedNotNull null
            val typeText = play.optJSONObject("type")?.optString("text").orEmpty()
            val isShot =
                play.optBoolean("shootingPlay", false) ||
                    typeText.contains("shot", ignoreCase = true) ||
                    typeText.contains("goal", ignoreCase = true) ||
                    typeText.contains("dunk", ignoreCase = true) ||
                    typeText.contains("layup", ignoreCase = true)
            if (!isShot) return@mapIndexedNotNull null
            val teamId = play.optJSONObject("team")?.optString("id").orEmpty()
            val tIdx = teamIndexById[teamId] ?: 0
            val made = play.optBoolean("scoringPlay", false) || typeText.equals("Goal", ignoreCase = true)
            val period = play.optJSONObject("period")?.optString("displayValue").orEmpty()
            ShotEvent(x, y, made, tIdx, play.optString("text"), period, id = idx)
        }
    val playEvents =
        playsRaw
            .mapIndexedNotNull { idx, play ->
                val text = play.optString("text").trim()
                if (text.isBlank()) null
                else {
                    val teamId = play.optJSONObject("team")?.optString("id").orEmpty()
                    val tIdx = teamIndexById[teamId] ?: -1
                    val period = play.optJSONObject("period")?.optString("displayValue").orEmpty()
                    val clock = play.optJSONObject("clock")?.optString("displayValue").orEmpty()
                    PlayEvent(
                        period = period,
                        clock = clock,
                        text = text,
                        scoringPlay = play.optBoolean("scoringPlay", false),
                        awayScore = play.optInt("awayScore", 0),
                        homeScore = play.optInt("homeScore", 0),
                        teamIndex = tIdx,
                        id = idx,
                    )
                }
            }
    val rawWinProb =
        root.rows("winprobability").mapNotNull { wp ->
            val p = wp.optDouble("homeWinPercentage", Double.NaN)
            if (p.isNaN()) null else p.toFloat().coerceIn(0.02f, 0.98f)
        }
    val winProb =
        if (rawWinProb.size >= 2) rawWinProb
        else if (playEvents.size >= 2) {
            playEvents.map { ev ->
                val diff = (ev.homeScore - ev.awayScore).toDouble()
                (1.0 / (1.0 + kotlin.math.exp(-diff * 0.16))).toFloat().coerceIn(0.04f, 0.96f)
            }
        } else emptyList()
    return GameStats(
        score = score,
        state = comp.status().optString("shortDetail"),
        teams = teams,
        players = players,
        final = comp.status().optString("state") == "post",
        teamSummaries = teamSummaries,
        playerGroups = playerGroups,
        shots = shots,
        plays = playEvents.asReversed().take(80),
        winProb = winProb,
        linescores = linescores,
        broadcasts = broadcasts,
    )
}

private fun extractBroadcasts(comp: JSONObject, root: JSONObject): List<String> {
    val out = mutableListOf<String>()
    fun collect(list: List<JSONObject>) {
        for (b in list) {
            b.optJSONArray("names")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i, "")
                        .trim()
                        .takeIf { it.isNotEmpty() && !it.equals("null", true) }
                        ?.let { out += it }
                }
            }
            b.optJSONObject("media")
                ?.optString("shortName", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
                ?.let { out += it }
            b.optString("station", "")
                .trim()
                .takeIf { it.isNotEmpty() && !it.equals("null", true) }
                ?.let { out += it }
        }
    }
    collect(comp.rows("broadcasts"))
    collect(comp.rows("geoBroadcasts"))
    root.optJSONObject("gameInfo")?.rows("broadcasts")?.let(::collect)
    return out.distinct()
}

object SportsFeed {
    private fun pathFor(league: String): String = leagues.getValue(league)

    private fun fetchJson(url: String, ttlMs: Long): JSONObject {
        val body =
            LanternHttp.fetchTextDeduped(
                url = url,
                ttlMs = ttlMs,
                bypassHttpCache = true,
            )
        return JSONObject(body)
    }

    fun read(league: String, id: String?): JSONObject {
        val path = pathFor(league)
        require(id == null || id.matches(Regex("[0-9]+")))
        val route = if (id == null) "scoreboard" else "summary?event=$id"
        return fetchJson("https://site.api.espn.com/apis/site/v2/sports/$path/$route", 15_000L)
    }

    fun readDate(league: String, ymd: String): JSONObject {
        val path = pathFor(league)
        require(ymd.matches(Regex("[0-9]{8}")))
        return fetchJson(
            "https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard?dates=$ymd",
            60_000L,
        )
    }

    fun readStandings(league: String): JSONObject {
        val path = pathFor(league)
        return fetchJson("https://site.api.espn.com/apis/v2/sports/$path/standings", 120_000L)
    }
}

@Composable
fun Main.StatsPanel(
    mod: Modifier,
    match: Match? = null,
    embedded: Boolean = false,
    onWatchLive: (() -> Unit)? = null,
    close: () -> Unit = { statsOpen = false },
) {
    val initialLeague =
        match?.league?.takeIf { it in leagues }
            ?: p.text("league", "NFL").takeIf { it in leagues }
            ?: "NFL"
    var league by remember(match?.league) { mutableStateOf(initialLeague) }
    var game by
        remember(p.current.id, match?.eventId) {
            mutableStateOf<Game?>(
                match
                    ?.takeIf { it.eventId.matches(Regex("[0-9]+")) && it.league in leagues }
                    ?.let { Game(it.eventId, it.name, it.detail, it.live) }
            )
        }
    val hideScores = p.flag("hideScores") || p.flag("spoilerFree")
    var options by remember(league) { mutableStateOf(emptyList<Game>()) }
    var data by remember(league, game) { mutableStateOf<GameStats?>(null) }
    var tab by remember { mutableIntStateOf(0) } // 0 = Team, 1 = Players, 2 = Shot Chart
    var shotTeamFilter by remember { mutableIntStateOf(-1) } // -1 = Both, 0 = Team 0, 1 = Team 1
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var updated by remember(game, league) { mutableStateOf("") }
    LaunchedEffect(league, game, reload) {
        val selected = game
        val sport = league
        while (isActive) {
            if (!p.foreground) {
                delay(2000)
                continue
            }
            busy = true
            try {
                if (selected == null)
                    options = withContext(Dispatchers.IO) { games(sportsReader(sport, null)) }
                else
                    data =
                        withContext(Dispatchers.IO) { gameStats(sportsReader(sport, selected.id)) }
                failed = false
                updated = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            } finally {
                busy = false
            }
            if (data?.final == true) break
            delay(if (selected == null || failed) 60000 else 30000)
        }
    }
    val hasShotChart =
        game != null && (league in listOf("NBA", "NCAAM", "NHL") || data?.shots?.isNotEmpty() == true)
    val networks =
        remember(data?.broadcasts, match?.networks, game?.id, match?.eventId) {
            val fromSummary = data?.broadcasts.orEmpty()
            val fromMatch =
                if (game == null || game?.id == match?.eventId) match?.networks.orEmpty()
                else emptyList()
            fromSummary.ifEmpty { fromMatch }.distinct()
        }
    val isLiveBroadcast = game?.live == true || (game == null && match?.live == true)
    val watchLiveAction = if (onWatchLive != null && isLiveBroadcast) onWatchLive else null
    val body: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.fillMaxSize().padding(if (embedded) 0.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Pro Broadcast Header
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val summaries = data?.teamSummaries.orEmpty()
                if (game != null && summaries.size == 2 && !hideScores) {
                    val away = summaries[0]
                    val home = summaries[1]
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (game?.live == true) LiveBroadcastBadge()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TeamBadge(away.logo, away.abbrev, away.name, size = 28.dp)
                            T(away.abbrev, 16, true, amberHighlight, lines = 1)
                            T(away.score, 21, true, cream, lines = 1)
                        }
                        T("–", 15, false, textMuted)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            T(home.score, 21, true, cream, lines = 1)
                            T(home.abbrev, 16, true, Color(0xFF38BDF8), lines = 1)
                            TeamBadge(home.logo, home.abbrev, home.name, size = 28.dp)
                        }
                    }
                } else {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (game?.live == true || match?.live == true) LiveBroadcastBadge()
                        T(
                            if (hideScores) game?.name ?: match?.name ?: "Game stats"
                            else data?.score ?: match?.name ?: "Game stats",
                            19,
                            true,
                            amberHighlight,
                            Modifier.weight(1f, false),
                            lines = 1,
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (watchLiveAction != null) {
                        Box(
                            Modifier.defaultMinSize(minHeight = 44.dp)
                                .cinemaFocusable(
                                    shape = pill,
                                    selected = true,
                                    backgroundColor = amber,
                                    onClick = watchLiveAction,
                                )
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            T("▶ Watch Live", 13, true, obsidian, lines = 1)
                        }
                    }
                    if (!embedded) Chip("Close") { close() }
                }
            }
            H {
                if (game != null) {
                    Chip("‹ Games") {
                        game = null
                        tab = 0
                    }
                    Chip("Team", tab == 0) { tab = 0 }
                    Chip("Players", tab == 1) { tab = 1 }
                    if (hasShotChart) {
                        Chip(if (league == "NHL") "Ice Chart" else "Shot Chart", tab == 2) { tab = 2 }
                    }
                    Chip("Plays", tab == 3) { tab = 3 }
                } else
                    leagues.keys.forEach { l ->
                        Chip(l, league == l) {
                            league = l
                            p.save("league", l)
                        }
                    }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                T(
                    if (failed) {
                        if (updated.isBlank()) "Update failed · Unavailable" else "Update failed · Last check $updated"
                    } else if (busy && updated == "") "Checking scores…"
                    else (data?.state ?: "Choose a game") + " · ESPN $updated",
                    13,
                    false,
                    textSecondary,
                    Modifier.weight(1f),
                    lines = 1,
                )
                if (networks.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        networks.take(3).forEach { net ->
                            NetworkBroadcastPill(net)
                        }
                    }
                }
            }
            if (failed) B("Retry", true) { reload++ }
            key(league, game, tab, shotTeamFilter) {
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (game == null) {
                        if (options.isEmpty() && !busy && !failed)
                            item(key = "no-games", contentType = "emptyMessage") {
                                T("No games listed. Try another league.", 15, false, textSecondary)
                            }
                        items(
                            options.distinctBy { it.id },
                            key = { g -> "game-${g.id}" },
                            contentType = { "gameOption" },
                        ) { g ->
                            GlassCard(
                                Modifier.fillMaxWidth(),
                                shape = round,
                                selected = g.live,
                                onClick = {
                                    game = g
                                    tab = 0
                                },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    T(g.name, 15, true, cream, Modifier.weight(1f), lines = 2)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (g.live) LivePulseDot(7.dp)
                                        T(g.status, 13, true, if (g.live) amberHighlight else textSecondary, lines = 1)
                                    }
                                }
                            }
                        }
                    } else if (tab == 2) {
                        val allShots = data?.shots.orEmpty()
                        val summaries = data?.teamSummaries.orEmpty()
                        val awayName = summaries.getOrNull(0)?.abbrev ?: "Away"
                        val homeName = summaries.getOrNull(1)?.abbrev ?: "Home"
                        val visibleShots =
                            if (shotTeamFilter < 0) allShots
                            else allShots.filter { it.teamIndex == shotTeamFilter }
                        item(key = "shot-chart", contentType = "shotChart") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                H {
                                    Chip("Both", shotTeamFilter == -1) { shotTeamFilter = -1 }
                                    Chip(awayName, shotTeamFilter == 0) { shotTeamFilter = 0 }
                                    Chip(homeName, shotTeamFilter == 1) { shotTeamFilter = 1 }
                                }
                                if (league == "NHL") {
                                    HockeyRinkChart(visibleShots)
                                } else {
                                    BasketballCourtChart(visibleShots)
                                }
                                H {
                                    ShotLegendDot(amber, true, "$awayName Made/Goal")
                                    ShotLegendDot(amber, false, "$awayName Miss")
                                    ShotLegendDot(Color(0xFF38BDF8), true, "$homeName Made/Goal")
                                    ShotLegendDot(Color(0xFF38BDF8), false, "$homeName Miss")
                                }
                            }
                        }
                        if (visibleShots.isEmpty()) {
                            item(key = "no-shots", contentType = "emptyMessage") {
                                T(
                                    "No shot coordinates reported by ESPN for this game yet.",
                                    14,
                                    false,
                                    textSecondary,
                                    Modifier.padding(top = 6.dp),
                                )
                            }
                        } else {
                            val recentShots =
                                visibleShots.asReversed().take(25).distinctBy {
                                    "${it.id}|${it.period}|${it.x}|${it.y}"
                                }
                            items(
                                recentShots,
                                key = { s -> "shot-${s.id}-${s.period}-${s.x}-${s.y}" },
                                contentType = { "shotRow" },
                            ) { s ->
                                val teamColor = if (s.teamIndex == 0) amberHighlight else Color(0xFF38BDF8)
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(round)
                                        .background(Color(0xFF141A26))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ShotLegendDot(teamColor, s.made, "")
                                    T(s.period.ifBlank { "Play" }, 12, true, teamColor, lines = 1)
                                    T(s.text.ifBlank { if (s.made) "Made shot" else "Missed shot" }, 13, false, cream, Modifier.weight(1f), lines = 2)
                                }
                            }
                        }
                    } else if (tab == 3) {
                        val wp = data?.winProb.orEmpty()
                        val summaries = data?.teamSummaries.orEmpty()
                        val awayLabel = summaries.getOrNull(0)?.abbrev ?: "AWAY"
                        val homeLabel = summaries.getOrNull(1)?.abbrev ?: "HOME"
                        if (!hideScores && wp.size >= 2) {
                            item(key = "win-prob", contentType = "winProbChart") {
                                WinProbabilityChart(wp, awayLabel, homeLabel)
                            }
                        }
                        val playsList = data?.plays.orEmpty()
                        if (playsList.isEmpty()) {
                            item(key = "no-plays", contentType = "emptyMessage") {
                                T("Play-by-play feed will appear once the game is underway.", 14, false, textSecondary)
                            }
                        } else {
                            items(
                                playsList.distinctBy { it.id },
                                key = { play -> "play-${play.id}" },
                                contentType = { "playRow" },
                            ) { play ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(round)
                                        .background(
                                            if (play.scoringPlay) amber.copy(alpha = 0.14f)
                                            else Color(0xFF141A26)
                                        )
                                        .border(
                                            0.75.dp,
                                            if (play.scoringPlay) amber.copy(alpha = 0.45f) else glassBorder,
                                            round,
                                        )
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.width(64.dp)) {
                                        T(
                                            listOfNotNull(
                                                play.period.takeIf { it.isNotBlank() },
                                                play.clock.takeIf { it.isNotBlank() },
                                            ).joinToString(" "),
                                            11,
                                            true,
                                            if (play.scoringPlay) amberHighlight else textMuted,
                                            lines = 1,
                                        )
                                        if (!hideScores && (play.awayScore > 0 || play.homeScore > 0)) {
                                            T(
                                                "${play.awayScore}-${play.homeScore}",
                                                12,
                                                true,
                                                cream,
                                                lines = 1,
                                            )
                                        }
                                    }
                                    T(
                                        play.text,
                                        13,
                                        play.scoringPlay,
                                        if (play.scoringPlay) cream else textSecondary,
                                        Modifier.weight(1f),
                                        lines = 3,
                                    )
                                }
                            }
                        }
                    } else if (tab == 1) {
                        val groups = data?.playerGroups.orEmpty()
                        if (groups.isEmpty() && !busy && !failed)
                            item(key = "no-players", contentType = "emptyMessage") {
                                T("Player stats aren’t available for this game yet.", 15, false, textSecondary)
                            }
                        groups.forEachIndexed { gIdx, (groupTitle, list) ->
                            item(
                                key = "hdr-$gIdx-$groupTitle",
                                contentType = "playerGroupHeader",
                            ) {
                                T(groupTitle, 16, true, amberHighlight, Modifier.padding(top = 6.dp))
                            }
                            items(
                                list.distinctBy { "${it.name}|${it.jersey}|${it.position}" },
                                key = { pl -> "pl-$gIdx-$groupTitle-${pl.name}-${pl.jersey}-${pl.position}" },
                                contentType = { "playerStatRow" },
                            ) { pl ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(round)
                                        .background(Color(0xFF141A26))
                                        .border(0.75.dp, glassBorder, round)
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    PlayerAvatar(pl.headshotUrl, pl.name)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            T(pl.name, 15, true, cream, lines = 1)
                                            val meta = listOfNotNull(
                                                pl.jersey.takeIf { it.isNotBlank() }?.let { "#$it" },
                                                pl.position.takeIf { it.isNotBlank() },
                                            ).joinToString(" · ")
                                            if (meta.isNotBlank()) T(meta, 12, false, textMuted, lines = 1)
                                        }
                                        H {
                                            pl.stats.forEach { (lbl, valStr) ->
                                                val highlight = lbl in setOf("PTS", "G", "TD", "HR", "RBI")
                                                Box(
                                                    Modifier.clip(RoundedCornerShape(6.dp))
                                                        .background(if (highlight) amber.copy(alpha = 0.16f) else glassLight)
                                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                                ) {
                                                    T(
                                                        "$lbl $valStr",
                                                        12,
                                                        highlight,
                                                        if (highlight) amberHighlight else textSecondary,
                                                        lines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val summaries = data?.teamSummaries.orEmpty()
                        if (!hideScores && summaries.size == 2 && summaries.any { it.linescores.isNotEmpty() }) {
                            item(key = "linescore-breakdown", contentType = "linescoreCard") {
                                LinescoreBreakdownCard(
                                    league = league,
                                    away = summaries[0],
                                    home = summaries[1],
                                    networks = networks,
                                )
                            }
                        } else if (networks.isNotEmpty()) {
                            item(key = "broadcast-info", contentType = "broadcastInfo") {
                                BroadcastInfoCard(networks)
                            }
                        }
                        if (summaries.size == 2 && summaries[0].stats.isNotEmpty() && summaries[1].stats.isNotEmpty()) {
                            val away = summaries[0]
                            val home = summaries[1]
                            val keys = (away.stats.keys + home.stats.keys).distinct()
                            items(
                                keys,
                                key = { k -> "cmp-$k" },
                                contentType = { "teamComparisonRow" },
                            ) { k ->
                                val av = away.stats[k].orEmpty().ifBlank { "–" }
                                val hv = home.stats[k].orEmpty().ifBlank { "–" }
                                val an = av.substringBefore('-').trim().toFloatOrNull() ?: 0f
                                val hn = hv.substringBefore('-').trim().toFloatOrNull() ?: 0f
                                val total = (an + hn).coerceAtLeast(1f)
                                Column(
                                    Modifier.fillMaxWidth()
                                        .clip(round)
                                        .background(Color(0xFF141A26))
                                        .border(0.75.dp, glassBorder, round)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        T(av, 15, true, amberHighlight, lines = 1)
                                        T(k, 13, false, textSecondary, lines = 1)
                                        T(hv, 15, true, Color(0xFF38BDF8), lines = 1)
                                    }
                                    if (an > 0f || hn > 0f) {
                                        Row(
                                            Modifier.fillMaxWidth().height(4.dp).clip(pill).background(glassLight),
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Box(Modifier.weight((an / total).coerceAtLeast(0.02f)).fillMaxHeight().background(amber))
                                            Box(Modifier.weight((hn / total).coerceAtLeast(0.02f)).fillMaxHeight().background(Color(0xFF38BDF8)))
                                        }
                                    }
                                }
                            }
                        } else {
                            val rows = data?.teams.orEmpty()
                            if (rows.isEmpty() && !busy && !failed)
                                item(key = "no-team-stats", contentType = "emptyMessage") {
                                    T("Stats aren’t available for this game yet.", 15, false, textSecondary)
                                }
                            var currentGroup = ""
                            val keyedRows =
                                rows.map { r ->
                                    if (r.values.isEmpty()) currentGroup = r.title
                                    val k =
                                        if (r.values.isEmpty()) "hdr-${r.title}"
                                        else "row-$currentGroup-${r.title}-${r.values}"
                                    k to r
                                }.distinctBy { it.first }
                            items(
                                keyedRows,
                                key = { it.first },
                                contentType = { pair -> if (pair.second.values.isEmpty()) "teamHeader" else "teamStatRow" },
                            ) { (_, r) ->
                                if (r.values == "") {
                                    T(r.title, 17, true, amberHighlight, Modifier.padding(top = 6.dp))
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .clip(round)
                                            .background(Color(0xFF141A26))
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        T(r.title, 15, false, cream, Modifier.weight(1f))
                                        T(r.values, 15, true, amberHighlight)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (embedded) {
        Column(modifier = mod, content = body)
    } else {
        GlassCard(
            modifier = mod,
            shape = roundLg,
            backgroundColor = Color(0xFF0B0F17),
            hairline = true,
            content = body,
        )
    }
}

@Composable
private fun BroadcastInfoCard(networks: List<String>) {
    if (networks.isEmpty()) return
    Row(
        Modifier.fillMaxWidth()
            .clip(round)
            .background(Color(0xFF141A26))
            .border(0.75.dp, glassBorder, round)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T("BROADCAST", 11, true, textMuted, lines = 1)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            networks.forEach { net -> NetworkBroadcastPill(net) }
        }
    }
}

@Composable
private fun LinescoreBreakdownCard(
    league: String,
    away: TeamSummary,
    home: TeamSummary,
    networks: List<String>,
) {
    val periodCount = maxOf(away.linescores.size, home.linescores.size).coerceAtLeast(1)
    val periodHeaders =
        remember(league, periodCount) {
            (0 until periodCount).map { idx ->
                when (league) {
                    "NHL" ->
                        when {
                            idx < 3 -> "${idx + 1}"
                            idx == 3 -> "OT"
                            else -> "SO"
                        }
                    "MLB" -> "${idx + 1}"
                    else ->
                        when {
                            idx < 4 -> "Q${idx + 1}"
                            idx == 4 -> "OT"
                            else -> "OT${idx - 3}"
                        }
                }
            }
        }
    val cellWidth = if (periodCount > 6) 26.dp else 32.dp
    val totalWidth = 38.dp
    val scrollState = rememberScrollState()

    Column(
        Modifier.fillMaxWidth()
            .clip(round)
            .background(Color(0xFF141A26))
            .border(0.75.dp, glassBorder, round)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T(
                when (league) {
                    "NHL" -> "SCORING BY PERIOD"
                    "MLB" -> "LINE SCORE"
                    else -> "SCORING BY QUARTER"
                },
                11,
                true,
                textMuted,
                lines = 1,
            )
            if (networks.isNotEmpty()) {
                T("TV · ${networks.joinToString(" / ")}", 11, true, amberHighlight, lines = 1)
            }
        }

        // Header row
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T("TEAM", 11, true, textMuted, Modifier.weight(1f), lines = 1)
            Row(
                Modifier.then(
                    if (periodCount > 6) Modifier.horizontalScroll(scrollState) else Modifier
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                periodHeaders.forEach { hdr ->
                    Text(
                        text = hdr,
                        color = textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(cellWidth),
                        maxLines = 1,
                    )
                }
                Text(
                    text = "T",
                    color = amberHighlight,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(totalWidth),
                    maxLines = 1,
                )
            }
        }

        HorizontalDivider(thickness = 0.75.dp, color = Color(0x16FFFFFF))

        LinescoreTeamRow(
            team = away,
            periodCount = periodCount,
            accentColor = amberHighlight,
            cellWidth = cellWidth,
            totalWidth = totalWidth,
            scrollState = scrollState,
            scrollable = periodCount > 6,
        )

        HorizontalDivider(thickness = 0.5.dp, color = Color(0x10FFFFFF))

        LinescoreTeamRow(
            team = home,
            periodCount = periodCount,
            accentColor = Color(0xFF38BDF8),
            cellWidth = cellWidth,
            totalWidth = totalWidth,
            scrollState = scrollState,
            scrollable = periodCount > 6,
        )
    }
}

@Composable
private fun LinescoreTeamRow(
    team: TeamSummary,
    periodCount: Int,
    accentColor: Color,
    cellWidth: androidx.compose.ui.unit.Dp,
    totalWidth: androidx.compose.ui.unit.Dp,
    scrollState: androidx.compose.foundation.ScrollState,
    scrollable: Boolean,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TeamBadge(team.logo, team.abbrev, team.name, size = 22.dp)
            T(
                team.abbrev.ifBlank { team.name },
                13,
                true,
                accentColor,
                lines = 1,
            )
        }
        Row(
            Modifier.then(if (scrollable) Modifier.horizontalScroll(scrollState) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (idx in 0 until periodCount) {
                val cell = team.linescores.getOrNull(idx).orEmpty().ifBlank { "–" }
                Text(
                    text = cell,
                    color = textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(cellWidth),
                    maxLines = 1,
                )
            }
            Text(
                text = team.score,
                color = cream,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.Center,
                modifier = Modifier.width(totalWidth),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PlayerAvatar(url: String?, name: String) {
    val initial = remember(url) { ArtworkCache.peek(url, 96) }
    val image by
        key(url) {
            produceState(initial, url) {
                if (value == null && url != null) value = ArtworkCache.load(url, 96)
            }
        }
    val initials =
        remember(name) {
            name.split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercase() }
                .ifBlank { "?" }
        }
    Box(
        Modifier.size(38.dp)
            .clip(CircleShape)
            .background(Color(0xFF1E2638))
            .border(0.75.dp, glassBorder, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = image
        if (bmp != null) {
            val img = remember(bmp) { bmp.asImageBitmap() }
            Image(img, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            T(initials, 13, true, cream, lines = 1)
        }
    }
}

@Composable
private fun ShotLegendDot(color: Color, filled: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Canvas(Modifier.size(10.dp)) {
            if (filled) drawCircle(color)
            else drawCircle(color, style = Stroke(width = 2.dp.toPx()))
        }
        if (label.isNotBlank()) T(label, 12, false, textSecondary, lines = 1)
    }
}

@Composable
private fun BasketballCourtChart(shots: List<ShotEvent>) {
    Box(
        Modifier.fillMaxWidth()
            .height(230.dp)
            .clip(roundLg)
            .background(Color(0xFF111827))
            .border(0.75.dp, glassBorder, roundLg)
            .padding(12.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val line = Color(0x45FFFFFF)
            val w = size.width
            val h = size.height
            val stroke = 1.5.dp.toPx()
            // Half-court boundary
            drawRect(line, style = Stroke(stroke))
            // Key / Paint
            val keyW = w * 0.32f
            val keyH = h * 0.42f
            drawRect(line, Offset((w - keyW) / 2f, h - keyH), Size(keyW, keyH), style = Stroke(stroke))
            // Free throw circle
            drawCircle(line, radius = keyW * 0.35f, center = Offset(w / 2f, h - keyH), style = Stroke(stroke))
            // 3-point arc
            drawArc(
                color = line,
                startAngle = 195f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(w * 0.08f, h * 0.14f),
                size = Size(w * 0.84f, h * 1.45f),
                style = Stroke(stroke),
            )
            // Hoop & Backboard
            drawLine(amber, Offset(w * 0.44f, h * 0.93f), Offset(w * 0.56f, h * 0.93f), strokeWidth = 2.5.dp.toPx())
            drawCircle(amber, radius = 5.dp.toPx(), center = Offset(w / 2f, h * 0.89f), style = Stroke(2.dp.toPx()))
            // Plot shots (ESPN x: 0..50, y: 0..47)
            shots.forEach { s ->
                val nx = (s.x / 50f).coerceIn(0.03f, 0.97f)
                val ny = (s.y / 47f).coerceIn(0.04f, 0.94f)
                val cx = nx * w
                val cy = h - ny * h
                val c = if (s.teamIndex == 0) amber else Color(0xFF38BDF8)
                if (s.made) drawCircle(c, radius = 5.dp.toPx(), center = Offset(cx, cy))
                else drawCircle(c, radius = 4.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.8.dp.toPx()))
            }
        }
    }
}

@Composable
private fun HockeyRinkChart(shots: List<ShotEvent>) {
    Box(
        Modifier.fillMaxWidth()
            .height(210.dp)
            .clip(roundLg)
            .background(Color(0xFF0E1726))
            .border(0.75.dp, glassBorder, roundLg)
            .padding(12.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val stroke = 1.5.dp.toPx()
            // Rink boards
            drawRoundRect(
                Color(0x50FFFFFF),
                cornerRadius = CornerRadius(h * 0.28f, h * 0.28f),
                style = Stroke(stroke),
            )
            // Center red line & blue lines
            drawLine(liveRed.copy(alpha = 0.55f), Offset(w / 2f, 0f), Offset(w / 2f, h), strokeWidth = 2.dp.toPx())
            drawLine(Color(0x6638BDF8), Offset(w * 0.34f, 0f), Offset(w * 0.34f, h), strokeWidth = 2.dp.toPx())
            drawLine(Color(0x6638BDF8), Offset(w * 0.66f, 0f), Offset(w * 0.66f, h), strokeWidth = 2.dp.toPx())
            // Goal lines
            drawLine(liveRed.copy(alpha = 0.4f), Offset(w * 0.08f, h * 0.06f), Offset(w * 0.08f, h * 0.94f), strokeWidth = stroke)
            drawLine(liveRed.copy(alpha = 0.4f), Offset(w * 0.92f, h * 0.06f), Offset(w * 0.92f, h * 0.94f), strokeWidth = stroke)
            // Center faceoff circle
            drawCircle(Color(0x5538BDF8), radius = h * 0.17f, center = Offset(w / 2f, h / 2f), style = Stroke(stroke))
            // Goal creases
            drawCircle(Color(0x4538BDF8), radius = h * 0.08f, center = Offset(w * 0.08f, h / 2f))
            drawCircle(Color(0x4538BDF8), radius = h * 0.08f, center = Offset(w * 0.92f, h / 2f))
            // Plot shots (ESPN NHL x: -100..100, y: -42.5..42.5)
            shots.forEach { s ->
                val nx = ((s.x + 100f) / 200f).coerceIn(0.03f, 0.97f)
                val ny = ((s.y + 42.5f) / 85f).coerceIn(0.05f, 0.95f)
                val cx = nx * w
                val cy = h - ny * h
                val c = if (s.teamIndex == 0) amber else Color(0xFF38BDF8)
                if (s.made) drawCircle(c, radius = 5.5.dp.toPx(), center = Offset(cx, cy))
                else drawCircle(c, radius = 4.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.8.dp.toPx()))
            }
        }
    }
}

@Composable
private fun WinProbabilityChart(
    winProb: List<Float>,
    awayLabel: String,
    homeLabel: String,
) {
    val homePct = (winProb.lastOrNull()?.times(100f) ?: 50f).toInt().coerceIn(1, 99)
    val awayPct = 100 - homePct
    Column(
        Modifier.fillMaxWidth()
            .clip(round)
            .background(Color(0xFF141A26))
            .border(0.75.dp, glassBorder, round)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            T("$homeLabel $homePct%", 13, true, Color(0xFF38BDF8))
            T("WIN PROBABILITY", 11, true, textMuted)
            T("$awayLabel $awayPct%", 13, true, amberHighlight)
        }
        Canvas(Modifier.fillMaxWidth().height(92.dp)) {
            val w = size.width
            val h = size.height
            drawLine(
                Color(0x40FFFFFF),
                Offset(0f, h / 2f),
                Offset(w, h / 2f),
                strokeWidth = 1.dp.toPx(),
            )
            if (winProb.size >= 2) {
                val step = w / (winProb.size - 1).coerceAtLeast(1)
                val path = androidx.compose.ui.graphics.Path()
                winProb.forEachIndexed { idx, p ->
                    val x = idx * step
                    val y = h - (p.coerceIn(0.02f, 0.98f) * h)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = Color(0xFF38BDF8),
                    style = Stroke(width = 2.4.dp.toPx()),
                )
                val lastX = (winProb.size - 1) * step
                val lastY = h - (winProb.last().coerceIn(0.02f, 0.98f) * h)
                drawCircle(amber, radius = 4.dp.toPx(), center = Offset(lastX, lastY))
            }
        }
    }
}
