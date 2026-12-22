package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class TeamStanding(
    val teamName: String,
    val abbrev: String,
    val logo: String?,
    val wins: String,
    val losses: String,
    val pctOrPts: String,
    val streak: String,
    val otl: String = "",
)

data class StandingGroup(
    val title: String,
    val teams: List<TeamStanding>,
)

fun parseStandings(root: JSONObject): List<StandingGroup> {
    val groups = mutableListOf<StandingGroup>()
    fun collect(node: JSONObject) {
        val entries = node.optJSONObject("standings")?.rows("entries").orEmpty()
        if (entries.isNotEmpty()) {
            val title = node.optString("name", node.optString("abbreviation", "Standings"))
            val rows =
                entries.mapNotNull { entry ->
                    val team = entry.optJSONObject("team") ?: return@mapNotNull null
                    val stats = entry.rows("stats")
                    fun stat(vararg names: String): String =
                        stats.firstOrNull { s ->
                            val n = s.optString("name")
                            val a = s.optString("abbreviation")
                            names.any { it.equals(n, true) || it.equals(a, true) }
                        }?.optString("displayValue").orEmpty()
                    val logo =
                        team.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
                            ?.takeIf { it.isNotBlank() }
                    TeamStanding(
                        teamName = team.optString("displayName", team.optString("shortDisplayName")),
                        abbrev = team.optString("abbreviation"),
                        logo = logo,
                        wins = stat("wins", "W").ifBlank { "–" },
                        losses = stat("losses", "L").ifBlank { "–" },
                        pctOrPts = stat("winPercent", "PCT", "points", "PTS").ifBlank { "–" },
                        streak = stat("streak", "STRK").ifBlank { "–" },
                        otl = stat("otLosses", "overtimeLosses", "OTL", "OT"),
                    )
                }
            if (rows.isNotEmpty()) groups += StandingGroup(title, rows)
        }
        node.rows("children").forEach { collect(it) }
    }
    collect(root)
    return groups
}

@Composable
fun Main.StandingsDialog(
    initialLeague: String,
    onClose: () -> Unit,
) {
    var league by remember { mutableStateOf(if (initialLeague in leagues) initialLeague else "NBA") }
    var groups by remember(league) { mutableStateOf<List<StandingGroup>>(emptyList()) }
    var loading by remember(league) { mutableStateOf(true) }
    var error by remember(league) { mutableStateOf(false) }
    val appCtx = LocalContext.current.applicationContext

    LaunchedEffect(league) {
        loading = true
        error = false
        val res =
            runCatching {
                withContext(Dispatchers.IO) {
                    LanternHttp.init(appCtx)
                    parseStandings(SportsFeed.readStandings(league))
                }
            }
        loading = false
        res.onSuccess { groups = it }.onFailure { error = true }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassCard(
            Modifier.fillMaxSize().padding(18.dp),
            shape = roundLg,
            backgroundColor = Color(0xFF0B0F17),
            hairline = true,
        ) {
            Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        T("League Standings", 24, true, cream)
                        T("Conference & division tables · Tap a team to follow", 13, false, textSecondary)
                    }
                    Chip("Close") { onClose() }
                }
                H {
                    leagues.keys.forEach { l ->
                        Chip(l, league == l) { league = l }
                    }
                }
                when {
                    loading -> T("Loading $league standings…", 15, false, textSecondary)
                    error -> T("Standings unavailable for $league right now.", 15, false, textSecondary)
                    groups.isEmpty() -> T("No standings posted yet for $league.", 15, false, textSecondary)
                    else -> {
                        val isNhl = league == "NHL"
                        val wideCols = LocalConfiguration.current.screenWidthDp >= 520
                        val colScale =
                            if (wideCols) LocalDensity.current.fontScale.coerceIn(1f, 1.45f)
                            else 1f
                        val wColWidth = (if (isNhl) (if (wideCols) 38.dp else 32.dp) else 42.dp) * colScale
                        val otlColWidth = (if (wideCols) 42.dp else 36.dp) * colScale
                        val pctColWidth = (if (isNhl) (if (wideCols) 48.dp else 40.dp) else 68.dp) * colScale
                        val strkColWidth = (if (isNhl) (if (wideCols) 48.dp else 42.dp) else 50.dp) * colScale
                        val prefsSnapshot = remember(p.revision) { p.prefs.all }
                        LazyColumn(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            groups.forEachIndexed { gIdx, grp ->
                                item(
                                    key = "hdr-$gIdx-${grp.title}",
                                    contentType = "standingHeader",
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        T(grp.title.uppercase(), 12, true, amberHighlight, Modifier.weight(1f), lines = 1)
                                        T("W", 12, true, textMuted, Modifier.width(wColWidth), lines = 1)
                                        T("L", 12, true, textMuted, Modifier.width(wColWidth), lines = 1)
                                        if (isNhl) {
                                            T("OTL", 12, true, textMuted, Modifier.width(otlColWidth), lines = 1)
                                        }
                                        T(if (isNhl) "PTS" else "PCT/PTS", 12, true, textMuted, Modifier.width(pctColWidth), lines = 1)
                                        T("STRK", 12, true, textMuted, Modifier.width(strkColWidth), lines = 1)
                                    }
                                }
                                val uniqueTeams = grp.teams.distinctBy { "${it.teamName}|${it.abbrev}" }
                                items(
                                    uniqueTeams,
                                    key = { t -> "row-$gIdx-${t.teamName}-${t.abbrev}" },
                                    contentType = { "standingRow" },
                                ) { tm ->
                                    val followed = isFavoriteTeam(tm.teamName, league, prefsSnapshot)
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .cinemaFocusable(
                                                shape = round,
                                                selected = followed,
                                                showIdleBorder = true,
                                                backgroundColor = if (followed) amber.copy(alpha = 0.12f) else Color(0xFF141A26),
                                                onClick = { toggleFavoriteTeam(p, tm.teamName, followed) },
                                            )
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            TeamBadge(tm.logo, tm.abbrev, tm.teamName, size = 26.dp)
                                            T(
                                                (if (followed) "★ " else "") + tm.teamName,
                                                15,
                                                followed,
                                                cream,
                                                lines = 1,
                                            )
                                        }
                                        T(tm.wins, 14, true, cream, Modifier.width(wColWidth), lines = 1)
                                        T(tm.losses, 14, false, textSecondary, Modifier.width(wColWidth), lines = 1)
                                        if (isNhl) {
                                            T(tm.otl.ifBlank { "–" }, 14, false, textSecondary, Modifier.width(otlColWidth), lines = 1)
                                        }
                                        T(tm.pctOrPts, 14, isNhl, if (isNhl) cream else textSecondary, Modifier.width(pctColWidth), lines = 1)
                                        T(tm.streak, 13, true, amberHighlight, Modifier.width(strkColWidth), lines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Main.TeamDetailDialog(
    league: String,
    teamName: String,
    teamLogo: String?,
    onClose: () -> Unit,
) {
    var standing by remember(league, teamName) { mutableStateOf<TeamStanding?>(null) }
    var loading by remember(league, teamName) { mutableStateOf(true) }
    val prefsSnapshot = remember(p.revision) { p.prefs.all }
    val followed = isFavoriteTeam(teamName, league, prefsSnapshot)
    val appCtx = LocalContext.current.applicationContext

    LaunchedEffect(league, teamName) {
        if (league in leagues && teamName.isNotBlank()) {
            val res =
                runCatching {
                    withContext(Dispatchers.IO) {
                        LanternHttp.init(appCtx)
                        parseStandings(SportsFeed.readStandings(league))
                            .flatMap { it.teams }
                            .firstOrNull {
                                it.teamName.equals(teamName, true) ||
                                    it.teamName.contains(teamName, true) ||
                                    teamName.contains(it.teamName, true)
                            }
                    }
                }
            standing = res.getOrNull()
        }
        loading = false
    }

    val upcoming =
        remember(teamName, liveMatches, scheduleCache.size) {
            (liveMatches + scheduleCache.values.flatten())
                .distinctBy { it.eventId.ifBlank { it.name + it.start } }
                .filter { m -> m.sides.any { it.name.equals(teamName, true) } }
                .take(4)
        }

    Dialog(onDismissRequest = onClose) {
        GlassCard(
            Modifier.fillMaxWidth().padding(6.dp),
            shape = roundLg,
            backgroundColor = Color(0xFF0E131D),
            hairline = true,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TeamBadge(teamLogo ?: standing?.logo, standing?.abbrev.orEmpty(), teamName, size = 44.dp)
                    Column(Modifier.weight(1f)) {
                        T(teamName, 20, true, cream, lines = 2)
                        T(league, 13, true, amberHighlight)
                    }
                    Chip("Close") { onClose() }
                }
                if (loading) {
                    T("Loading team record…", 14, false, textSecondary)
                } else {
                    standing?.let { st ->
                        val recordText =
                            if (league == "NHL" && st.otl.isNotBlank()) "${st.wins}-${st.losses}-${st.otl}"
                            else "${st.wins}-${st.losses}"
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(round)
                                .background(Color(0xFF141A26))
                                .border(0.75.dp, glassBorder, round)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column { T("RECORD", 11, true, textMuted); T(recordText, 17, true, cream) }
                            Column { T(if (league == "NHL") "PTS" else "PCT / PTS", 11, true, textMuted); T(st.pctOrPts, 17, true, cream) }
                            Column { T("STREAK", 11, true, textMuted); T(st.streak, 17, true, amberHighlight) }
                        }
                    }
                }
                if (upcoming.isNotEmpty()) {
                    T("RECENT & UPCOMING", 12, true, textMuted)
                    upcoming.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(round)
                                .background(glassLight)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            T(m.name, 14, true, cream, Modifier.weight(1f), lines = 1)
                            T(m.detail, 12, false, amberHighlight, lines = 1)
                        }
                    }
                }
                B(
                    if (followed) "★ Following $teamName" else "☆ Follow $teamName",
                    followed,
                    Modifier.fillMaxWidth(),
                ) {
                    toggleFavoriteTeam(p, teamName, followed)
                }
            }
        }
    }
}
