package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.net.URL
import java.text.DateFormat
import java.util.Date
import javax.net.ssl.HttpsURLConnection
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

data class GameStats(
    val score: String,
    val state: String,
    val teams: List<StatRow>,
    val players: List<StatRow>,
    val final: Boolean,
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
    val score =
        comp.rows("competitors").joinToString("    ") {
            it.getJSONObject("team").optString("abbreviation") + "  " + it.optString("score", "–")
        }
    require(score.isNotBlank())
    val box = root.optJSONObject("boxscore") ?: JSONObject()
    val teams = mutableListOf<StatRow>()
    val players = mutableListOf<StatRow>()
    for (team in box.rows("teams")) {
        val name = team.getJSONObject("team").optString("displayName")
        val values = mutableListOf<StatRow>()
        for (s in team.rows("statistics")) {
            for (v in s.rows("stats").ifEmpty { listOf(s) }) {
                val value = v.optString("displayValue")
                if (value.isNotBlank())
                    values +=
                        StatRow(
                            v.optString("label", v.optString("displayName", v.optString("name"))),
                            value,
                        )
            }
        }
        if (values.isNotEmpty()) {
            teams += StatRow(name, "")
            teams += values
        }
    }
    for (team in box.rows("players")) {
        val name = team.getJSONObject("team").optString("abbreviation")
        for (group in team.rows("statistics")) {
            val labels = group.optJSONArray("labels") ?: continue
            val list =
                group.rows("athletes").mapNotNull { person ->
                    val stats = person.optJSONArray("stats") ?: return@mapNotNull null
                    val athlete =
                        person.optJSONObject("athlete")?.optString("displayName")
                            ?: return@mapNotNull null
                    val values =
                        (0 until minOf(labels.length(), stats.length())).mapNotNull { i ->
                            val value = stats.optString(i, "")
                            if (value.isBlank()) null else labels.optString(i) + " " + value
                        }
                    if (values.isEmpty()) null else StatRow(athlete, values.joinToString("    "))
                }
            if (list.isNotEmpty()) {
                players +=
                    StatRow(
                        name +
                            "  " +
                            group.optString(
                                "text",
                                group.optString("name", group.optString("type")),
                            ),
                        "",
                    )
                players += list
            }
        }
    }
    return GameStats(
        score,
        comp.status().optString("shortDetail"),
        teams,
        players,
        comp.status().optString("state") == "post",
    )
}

object SportsFeed {
    private fun pathFor(league: String): String = leagues.getValue(league)

    private fun fetchJson(url: String): JSONObject {
        val conn = URL(url).openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 12000
            conn.useCaches = false
            require(conn.responseCode == 200)
            return conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            conn.disconnect()
        }
    }

    fun read(league: String, id: String?): JSONObject {
        val path = pathFor(league)
        require(id == null || id.matches(Regex("[0-9]+")))
        val route = if (id == null) "scoreboard" else "summary?event=$id"
        return fetchJson("https://site.api.espn.com/apis/site/v2/sports/$path/$route")
    }

    fun readDate(league: String, ymd: String): JSONObject {
        val path = pathFor(league)
        require(ymd.matches(Regex("[0-9]{8}")))
        return fetchJson("https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard?dates=$ymd")
    }
}

@Composable
fun Main.StatsPanel(
    mod: Modifier,
    match: Match? = null,
    embedded: Boolean = false,
    close: () -> Unit = { statsOpen = false },
) {
    var league by remember { mutableStateOf(match?.league ?: p.text("league", "NFL")) }
    var game by
        remember(p.current.id) {
            mutableStateOf<Game?>(match?.let { Game(it.eventId, it.name, it.detail, it.live) })
        }
    var options by remember(league) { mutableStateOf(emptyList<Game>()) }
    var data by remember(league, game) { mutableStateOf<GameStats?>(null) }
    var players by remember { mutableStateOf(false) }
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
    val body: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.fillMaxSize().padding(if (embedded) 0.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (game?.live == true) LivePulseDot(8.dp)
                    T(
                        if (p.flag("hideScores")) game?.name ?: "Game stats"
                        else data?.score ?: "Game stats",
                        19,
                        true,
                        amberHighlight,
                        Modifier.weight(1f, false),
                    )
                }
                if (!embedded) B("Close") { close() }
            }
            H {
                if (game != null) {
                    Chip("‹ Games") { game = null }
                    Chip("Team", !players) { players = false }
                    Chip("Players", players) { players = true }
                } else
                    leagues.keys.forEach { l ->
                        Chip(l, league == l) {
                            league = l
                            p.save("league", l)
                        }
                    }
            }
            T(
                if (failed) "Update failed · Last check $updated"
                else if (busy && updated == "") "Checking scores…"
                else (data?.state ?: "Choose a game") + " · ESPN $updated",
                14,
                false,
                textSecondary,
            )
            if (failed) B("Retry", true) { reload++ }
            key(league, game, players) {
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (game == null) {
                        if (options.isEmpty() && !busy && !failed)
                            item { T("No games listed. Try another league.", 15, false, textSecondary) }
                        itemsIndexed(options, key = { i, g -> "$i-${g.id}" }) { _, g ->
                            GlassCard(
                                Modifier.fillMaxWidth(),
                                shape = round,
                                selected = g.live,
                                onClick = {
                                    game = g
                                    players = false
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
                    } else {
                        val rows = if (players) data?.players else data?.teams
                        if (rows.isNullOrEmpty() && !busy && !failed)
                            item { T("Stats aren’t available for this game yet.", 15, false, textSecondary) }
                        itemsIndexed(rows.orEmpty(), key = { i, r -> "$i-${r.title}|${r.values}" }) { _, r ->
                            if (r.values == "") {
                                T(r.title, 17, true, amberHighlight, Modifier.padding(top = 6.dp))
                            } else if (players) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .background(glassLight, round)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    T(r.title, 15, true, cream)
                                    T(r.values, 14, false, textSecondary, lines = 12)
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(glassLight, round)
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
    if (embedded) {
        Column(modifier = mod, content = body)
    } else {
        GlassCard(
            modifier = mod,
            shape = roundLg,
            backgroundColor = glassSurface,
            hairline = true,
            content = body,
        )
    }
}
