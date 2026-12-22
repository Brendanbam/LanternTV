package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

data class ManagedTeam(
    val league: String,
    val canonical: String,
    val abbrev: String,
    val aliases: List<String> = emptyList(),
) {
    val searchBlob: String =
        (listOf(canonical, abbrev, league) + aliases).joinToString(" ").lowercase()
}

val defaultFavoriteTeamCanonicals =
    setOf(
        "Detroit Lions",
        "Detroit Red Wings",
        "Montreal Canadiens",
    )

internal fun canonicalFavoriteName(rawName: String): String =
    when {
        rawName.equals("Montréal Canadiens", ignoreCase = true) ||
            rawName.equals("Montreal Canadiens", ignoreCase = true) -> "Montreal Canadiens"
        rawName.equals("Detroit Red Wings", ignoreCase = true) -> "Detroit Red Wings"
        rawName.equals("Detroit Lions", ignoreCase = true) -> "Detroit Lions"
        else -> rawName
    }

internal fun toggleFavoriteTeam(
    p: Playback,
    teamName: String,
    currentlyFollowed: Boolean,
) {
    val canonical = canonicalFavoriteName(teamName)
    val next = !currentlyFollowed
    if (canonical in defaultFavoriteTeamCanonicals) {
        p.save("team_off:$canonical", !next)
    }
    p.save("team:$canonical", next)
}

private fun managed(league: String, canonical: String, abbrev: String, vararg aliases: String) =
    ManagedTeam(league, canonical, abbrev, aliases.toList())

val managedTeamsCatalog: List<ManagedTeam> = buildList {
    // NFL (32)
    add(managed("NFL", "Arizona Cardinals", "ARI", "az cardinals", "arizona"))
    add(managed("NFL", "Atlanta Falcons", "ATL", "atlanta"))
    add(managed("NFL", "Baltimore Ravens", "BAL", "baltimore"))
    add(managed("NFL", "Buffalo Bills", "BUF", "buffalo"))
    add(managed("NFL", "Carolina Panthers", "CAR", "carolina"))
    add(managed("NFL", "Chicago Bears", "CHI", "chicago"))
    add(managed("NFL", "Cincinnati Bengals", "CIN", "cincinnati"))
    add(managed("NFL", "Cleveland Browns", "CLE", "cleveland"))
    add(managed("NFL", "Dallas Cowboys", "DAL", "dallas"))
    add(managed("NFL", "Denver Broncos", "DEN", "denver"))
    add(managed("NFL", "Detroit Lions", "DET", "det lions", "detroit"))
    add(managed("NFL", "Green Bay Packers", "GB", "gb packers", "green bay"))
    add(managed("NFL", "Houston Texans", "HOU", "houston"))
    add(managed("NFL", "Indianapolis Colts", "IND", "indianapolis", "indy"))
    add(managed("NFL", "Jacksonville Jaguars", "JAX", "jags", "jacksonville"))
    add(managed("NFL", "Kansas City Chiefs", "KC", "kc chiefs", "kansas city"))
    add(managed("NFL", "Las Vegas Raiders", "LV", "lv raiders", "oakland raiders", "las vegas"))
    add(managed("NFL", "Los Angeles Chargers", "LAC", "la chargers"))
    add(managed("NFL", "Los Angeles Rams", "LAR", "la rams"))
    add(managed("NFL", "Miami Dolphins", "MIA", "miami", "fins"))
    add(managed("NFL", "Minnesota Vikings", "MIN", "minnesota", "vikes"))
    add(managed("NFL", "New England Patriots", "NE", "ne patriots", "pats", "new england"))
    add(managed("NFL", "New Orleans Saints", "NO", "no saints", "new orleans"))
    add(managed("NFL", "New York Giants", "NYG", "ny giants"))
    add(managed("NFL", "New York Jets", "NYJ", "ny jets"))
    add(managed("NFL", "Philadelphia Eagles", "PHI", "philly eagles", "philadelphia"))
    add(managed("NFL", "Pittsburgh Steelers", "PIT", "pittsburgh"))
    add(managed("NFL", "San Francisco 49ers", "SF", "sf 49ers", "niners", "san francisco"))
    add(managed("NFL", "Seattle Seahawks", "SEA", "seattle"))
    add(managed("NFL", "Tampa Bay Buccaneers", "TB", "bucs", "tb buccaneers", "tampa bay"))
    add(managed("NFL", "Tennessee Titans", "TEN", "tennessee"))
    add(managed("NFL", "Washington Commanders", "WSH", "was", "washington"))

    // NHL (32)
    add(managed("NHL", "Anaheim Ducks", "ANA", "anaheim"))
    add(managed("NHL", "Boston Bruins", "BOS", "boston"))
    add(managed("NHL", "Buffalo Sabres", "BUF", "buffalo"))
    add(managed("NHL", "Calgary Flames", "CGY", "calgary"))
    add(managed("NHL", "Carolina Hurricanes", "CAR", "canes", "carolina"))
    add(managed("NHL", "Chicago Blackhawks", "CHI", "blackhawks", "chicago"))
    add(managed("NHL", "Colorado Avalanche", "COL", "avs", "colorado"))
    add(managed("NHL", "Columbus Blue Jackets", "CBJ", "blue jackets", "jackets", "columbus"))
    add(managed("NHL", "Dallas Stars", "DAL", "dallas"))
    add(managed("NHL", "Detroit Red Wings", "DET", "red wings", "wings", "det red wings"))
    add(managed("NHL", "Edmonton Oilers", "EDM", "edmonton"))
    add(managed("NHL", "Florida Panthers", "FLA", "florida"))
    add(managed("NHL", "Los Angeles Kings", "LAK", "la kings"))
    add(managed("NHL", "Minnesota Wild", "MIN", "minnesota"))
    add(managed("NHL", "Montreal Canadiens", "MTL", "habs", "montreal", "mtl canadiens"))
    add(managed("NHL", "Nashville Predators", "NSH", "preds", "nashville"))
    add(managed("NHL", "New Jersey Devils", "NJD", "nj devils", "new jersey"))
    add(managed("NHL", "New York Islanders", "NYI", "ny islanders", "isles"))
    add(managed("NHL", "New York Rangers", "NYR", "ny rangers"))
    add(managed("NHL", "Ottawa Senators", "OTT", "sens", "ottawa"))
    add(managed("NHL", "Philadelphia Flyers", "PHI", "philadelphia"))
    add(managed("NHL", "Pittsburgh Penguins", "PIT", "pens", "pittsburgh"))
    add(managed("NHL", "San Jose Sharks", "SJS", "sj sharks", "san jose"))
    add(managed("NHL", "Seattle Kraken", "SEA", "seattle"))
    add(managed("NHL", "St. Louis Blues", "STL", "st louis", "saint louis blues"))
    add(managed("NHL", "Tampa Bay Lightning", "TBL", "bolts", "tb lightning", "tampa bay"))
    add(managed("NHL", "Toronto Maple Leafs", "TOR", "maple leafs", "leafs", "toronto"))
    add(managed("NHL", "Utah Hockey Club", "UTA", "utah", "utah mammoth", "arizona coyotes"))
    add(managed("NHL", "Vancouver Canucks", "VAN", "nucks", "vancouver"))
    add(managed("NHL", "Vegas Golden Knights", "VGK", "golden knights", "vegas"))
    add(managed("NHL", "Washington Capitals", "WSH", "caps", "washington"))
    add(managed("NHL", "Winnipeg Jets", "WPG", "winnipeg"))

    // NBA (30)
    add(managed("NBA", "Atlanta Hawks", "ATL", "atlanta"))
    add(managed("NBA", "Boston Celtics", "BOS", "boston"))
    add(managed("NBA", "Brooklyn Nets", "BKN", "brooklyn"))
    add(managed("NBA", "Charlotte Hornets", "CHA", "charlotte"))
    add(managed("NBA", "Chicago Bulls", "CHI", "chicago"))
    add(managed("NBA", "Cleveland Cavaliers", "CLE", "cavs", "cleveland"))
    add(managed("NBA", "Dallas Mavericks", "DAL", "mavs", "dallas"))
    add(managed("NBA", "Denver Nuggets", "DEN", "denver"))
    add(managed("NBA", "Detroit Pistons", "DET", "det pistons"))
    add(managed("NBA", "Golden State Warriors", "GSW", "gs warriors", "golden state"))
    add(managed("NBA", "Houston Rockets", "HOU", "houston"))
    add(managed("NBA", "Indiana Pacers", "IND", "indiana"))
    add(managed("NBA", "LA Clippers", "LAC", "los angeles clippers", "clippers"))
    add(managed("NBA", "Los Angeles Lakers", "LAL", "la lakers", "lakers"))
    add(managed("NBA", "Memphis Grizzlies", "MEM", "grizz", "memphis"))
    add(managed("NBA", "Miami Heat", "MIA", "miami"))
    add(managed("NBA", "Milwaukee Bucks", "MIL", "milwaukee"))
    add(managed("NBA", "Minnesota Timberwolves", "MIN", "wolves", "t wolves", "minnesota"))
    add(managed("NBA", "New Orleans Pelicans", "NOP", "pels", "new orleans"))
    add(managed("NBA", "New York Knicks", "NYK", "ny knicks"))
    add(managed("NBA", "Oklahoma City Thunder", "OKC", "okc thunder", "oklahoma city"))
    add(managed("NBA", "Orlando Magic", "ORL", "orlando"))
    add(managed("NBA", "Philadelphia 76ers", "PHI", "sixers", "philadelphia"))
    add(managed("NBA", "Phoenix Suns", "PHX", "phoenix"))
    add(managed("NBA", "Portland Trail Blazers", "POR", "trail blazers", "portland"))
    add(managed("NBA", "Sacramento Kings", "SAC", "sacramento"))
    add(managed("NBA", "San Antonio Spurs", "SAS", "san antonio"))
    add(managed("NBA", "Toronto Raptors", "TOR", "raps", "toronto"))
    add(managed("NBA", "Utah Jazz", "UTA", "utah"))
    add(managed("NBA", "Washington Wizards", "WSH", "washington"))

    // MLB (30)
    add(managed("MLB", "Arizona Diamondbacks", "ARI", "dbacks", "diamondbacks", "arizona"))
    add(managed("MLB", "Atlanta Braves", "ATL", "atlanta"))
    add(managed("MLB", "Baltimore Orioles", "BAL", "baltimore"))
    add(managed("MLB", "Boston Red Sox", "BOS", "red sox", "boston"))
    add(managed("MLB", "Chicago Cubs", "CHC", "cubbies"))
    add(managed("MLB", "Chicago White Sox", "CHW", "cws", "white sox"))
    add(managed("MLB", "Cincinnati Reds", "CIN", "cincinnati"))
    add(managed("MLB", "Cleveland Guardians", "CLE", "cleveland"))
    add(managed("MLB", "Colorado Rockies", "COL", "colorado"))
    add(managed("MLB", "Detroit Tigers", "DET", "det tigers"))
    add(managed("MLB", "Houston Astros", "HOU", "stros", "houston"))
    add(managed("MLB", "Kansas City Royals", "KC", "kc royals", "kansas city"))
    add(managed("MLB", "Los Angeles Angels", "LAA", "la angels", "angels"))
    add(managed("MLB", "Los Angeles Dodgers", "LAD", "la dodgers", "dodgers"))
    add(managed("MLB", "Miami Marlins", "MIA", "miami"))
    add(managed("MLB", "Milwaukee Brewers", "MIL", "milwaukee"))
    add(managed("MLB", "Minnesota Twins", "MIN", "minnesota"))
    add(managed("MLB", "New York Mets", "NYM", "ny mets"))
    add(managed("MLB", "New York Yankees", "NYY", "ny yankees"))
    add(managed("MLB", "Oakland Athletics", "OAK", "athletics", "oakland"))
    add(managed("MLB", "Philadelphia Phillies", "PHI", "philadelphia"))
    add(managed("MLB", "Pittsburgh Pirates", "PIT", "pittsburgh", "bucs"))
    add(managed("MLB", "San Diego Padres", "SD", "sd padres", "san diego"))
    add(managed("MLB", "San Francisco Giants", "SF", "sf giants", "san francisco"))
    add(managed("MLB", "Seattle Mariners", "SEA", "seattle"))
    add(managed("MLB", "St. Louis Cardinals", "STL", "st louis"))
    add(managed("MLB", "Tampa Bay Rays", "TB", "tb rays", "tampa bay"))
    add(managed("MLB", "Texas Rangers", "TEX", "texas"))
    add(managed("MLB", "Toronto Blue Jays", "TOR", "blue jays", "jays", "toronto"))
    add(managed("MLB", "Washington Nationals", "WSH", "nats", "washington"))

    // NCAAF (32)
    add(managed("NCAAF", "Michigan Wolverines", "MICH", "michigan", "u of m"))
    add(managed("NCAAF", "Ohio State Buckeyes", "OSU", "ohio state", "ohio st"))
    add(managed("NCAAF", "Alabama Crimson Tide", "ALA", "alabama", "bama", "crimson tide"))
    add(managed("NCAAF", "Georgia Bulldogs", "UGA", "georgia"))
    add(managed("NCAAF", "Texas Longhorns", "TEX", "texas"))
    add(managed("NCAAF", "Notre Dame Fighting Irish", "ND", "notre dame", "fighting irish"))
    add(managed("NCAAF", "Penn State Nittany Lions", "PSU", "penn state", "penn st", "nittany lions"))
    add(managed("NCAAF", "Oregon Ducks", "ORE", "oregon"))
    add(managed("NCAAF", "Clemson Tigers", "CLEM", "clemson"))
    add(managed("NCAAF", "LSU Tigers", "LSU", "lsu"))
    add(managed("NCAAF", "USC Trojans", "USC", "usc"))
    add(managed("NCAAF", "Florida Gators", "FLA", "florida"))
    add(managed("NCAAF", "Florida State Seminoles", "FSU", "florida state", "fsu", "seminoles"))
    add(managed("NCAAF", "Oklahoma Sooners", "OU", "oklahoma", "sooners"))
    add(managed("NCAAF", "Tennessee Volunteers", "TENN", "tennessee", "vols", "volunteers"))
    add(managed("NCAAF", "Michigan State Spartans", "MSU", "michigan state", "michigan st", "spartans"))
    add(managed("NCAAF", "Wisconsin Badgers", "WIS", "wisconsin"))
    add(managed("NCAAF", "Iowa Hawkeyes", "IOWA", "iowa"))
    add(managed("NCAAF", "Washington Huskies", "WASH", "washington"))
    add(managed("NCAAF", "Miami Hurricanes", "MIA", "miami", "miami fl"))
    add(managed("NCAAF", "Texas A&M Aggies", "TAMU", "texas a m", "aggies"))
    add(managed("NCAAF", "Auburn Tigers", "AUB", "auburn"))
    add(managed("NCAAF", "Nebraska Cornhuskers", "NEB", "nebraska", "huskers", "cornhuskers"))
    add(managed("NCAAF", "Colorado Buffaloes", "COLO", "colorado", "buffs"))
    add(managed("NCAAF", "Ole Miss Rebels", "MISS", "ole miss"))
    add(managed("NCAAF", "Utah Utes", "UTAH", "utah"))
    add(managed("NCAAF", "Boise State Broncos", "BSU", "boise state", "boise st"))
    add(managed("NCAAF", "Iowa State Cyclones", "ISU", "iowa state", "iowa st"))
    add(managed("NCAAF", "Kansas State Wildcats", "KSU", "kansas state", "kansas st"))
    add(managed("NCAAF", "Oklahoma State Cowboys", "OKST", "oklahoma state", "oklahoma st"))
    add(managed("NCAAF", "Louisville Cardinals", "LOU", "louisville"))
    add(managed("NCAAF", "Pittsburgh Panthers", "PITT", "pitt", "pittsburgh"))

    // NCAAM (21)
    add(managed("NCAAM", "Duke Blue Devils", "DUKE", "duke", "blue devils"))
    add(managed("NCAAM", "North Carolina Tar Heels", "UNC", "north carolina", "tar heels", "carolina"))
    add(managed("NCAAM", "Kansas Jayhawks", "KU", "kansas", "jayhawks"))
    add(managed("NCAAM", "Kentucky Wildcats", "UK", "kentucky"))
    add(managed("NCAAM", "UConn Huskies", "CONN", "uconn", "connecticut"))
    add(managed("NCAAM", "Gonzaga Bulldogs", "GONZ", "gonzaga", "zags"))
    add(managed("NCAAM", "Villanova Wildcats", "NOVA", "villanova", "nova"))
    add(managed("NCAAM", "Purdue Boilermakers", "PUR", "purdue", "boilermakers"))
    add(managed("NCAAM", "Houston Cougars", "HOU", "houston"))
    add(managed("NCAAM", "Arizona Wildcats", "ARIZ", "arizona"))
    add(managed("NCAAM", "UCLA Bruins", "UCLA", "ucla"))
    add(managed("NCAAM", "Indiana Hoosiers", "IU", "indiana", "hoosiers"))
    add(managed("NCAAM", "Syracuse Orange", "SYR", "syracuse"))
    add(managed("NCAAM", "Baylor Bears", "BAY", "baylor"))
    add(managed("NCAAM", "Arkansas Razorbacks", "ARK", "arkansas", "razorbacks"))
    add(managed("NCAAM", "Marquette Golden Eagles", "MARQ", "marquette"))
    add(managed("NCAAM", "Creighton Bluejays", "CREI", "creighton", "bluejays"))
    add(managed("NCAAM", "Illinois Fighting Illini", "ILL", "illinois", "fighting illini", "illini"))
    add(managed("NCAAM", "St. John's Red Storm", "SJU", "st johns", "saint johns"))
    add(managed("NCAAM", "Virginia Cavaliers", "UVA", "virginia"))
    add(managed("NCAAM", "NC State Wolfpack", "NCST", "nc state", "north carolina state", "wolfpack"))
}

@Composable
fun Main.MyTeamsManagerDialog(
    initialLeague: String = "All",
    onClose: () -> Unit,
) {
    val tabs = remember { listOf("All", "Pinned") + leagues.keys.toList() }
    var selectedTab by remember(initialLeague) {
        mutableStateOf(if (initialLeague in tabs) initialLeague else "All")
    }
    var query by remember { mutableStateOf("") }
    val prefsSnapshot = remember(p.revision) { p.prefs.all }

    val pinnedTeams = remember(prefsSnapshot) {
        managedTeamsCatalog.filter { t ->
            isFavoriteTeam(t.canonical, t.league, prefsSnapshot)
        }
    }
    val pinnedSet = remember(pinnedTeams) {
        pinnedTeams.map { "${it.league}|${it.canonical}" }.toSet()
    }

    val filteredTeams = remember(selectedTab, query, pinnedSet) {
        val q = query.trim().lowercase()
        managedTeamsCatalog
            .filter { t ->
                val tabOk = when (selectedTab) {
                    "All" -> true
                    "Pinned" -> "${t.league}|${t.canonical}" in pinnedSet
                    else -> t.league == selectedTab
                }
                val qOk = q.isEmpty() || t.searchBlob.contains(q)
                tabOk && qOk
            }
            .sortedWith(
                compareByDescending<ManagedTeam> { "${it.league}|${it.canonical}" in pinnedSet }
                    .thenBy { it.league }
                    .thenBy { it.canonical }
            )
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
            Column(
                Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        T("My Teams", 24, true, cream)
                        T(
                            "${pinnedTeams.size} pinned · Tap any team to pin or unpin",
                            13,
                            false,
                            textSecondary,
                        )
                    }
                    Chip("Close") { onClose() }
                }

                CinemaSearchBar(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search NFL, NHL, NBA, MLB, NCAAF, NCAAM teams…",
                    modifier = Modifier.fillMaxWidth(),
                )

                H {
                    tabs.forEach { tab ->
                        val label = if (tab == "Pinned") "Pinned (${pinnedTeams.size})" else tab
                        Chip(label, selectedTab == tab) { selectedTab = tab }
                    }
                }

                HorizontalDivider(thickness = 0.75.dp, color = Color(0x1AFFFFFF))

                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    if (filteredTeams.isEmpty()) {
                        item(key = "empty-teams", contentType = "emptyMessage") {
                            GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                                T(
                                    if (query.isNotBlank()) "No teams match \"$query\"."
                                    else "No pinned teams in this view yet.",
                                    15,
                                    false,
                                    textSecondary,
                                    Modifier.padding(16.dp),
                                )
                            }
                        }
                    } else {
                        items(
                            filteredTeams,
                            key = { t -> "team-${t.league}-${t.canonical}" },
                            contentType = { "managedTeamRow" },
                        ) { team ->
                            val pinned = "${team.league}|${team.canonical}" in pinnedSet
                            val isDefault = team.canonical in defaultFavoriteTeamCanonicals
                            Row(
                                Modifier.fillMaxWidth()
                                    .cinemaFocusable(
                                        shape = round,
                                        selected = pinned,
                                        showIdleBorder = true,
                                        backgroundColor =
                                            if (pinned) amber.copy(alpha = 0.14f)
                                            else Color(0xFF141A26),
                                        onClick = {
                                            toggleFavoriteTeam(p, team.canonical, pinned)
                                        },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                TeamBadge(
                                    logo = null,
                                    abbrev = team.abbrev,
                                    name = team.canonical,
                                    size = 34.dp,
                                )
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    T(
                                        team.canonical,
                                        15,
                                        pinned,
                                        cream,
                                        lines = 1,
                                    )
                                    T(
                                        buildString {
                                            append(team.league)
                                            append(" · ")
                                            append(team.abbrev)
                                            if (isDefault && pinned) append(" · Default Favorite")
                                        },
                                        12,
                                        false,
                                        if (pinned) amberHighlight else textMuted,
                                        lines = 1,
                                    )
                                }
                                Box(
                                    Modifier.clip(pill)
                                        .background(
                                            if (pinned) amber.copy(alpha = 0.20f) else glassLight
                                        )
                                        .border(
                                            0.75.dp,
                                            if (pinned) amber.copy(alpha = 0.55f) else glassBorder,
                                            pill,
                                        )
                                        .padding(horizontal = 11.dp, vertical = 5.dp)
                                ) {
                                    T(
                                        if (pinned) "★ Pinned" else "☆ Pin",
                                        12,
                                        true,
                                        if (pinned) amberHighlight else textSecondary,
                                        lines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
