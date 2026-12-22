package tv.lantern

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.text.Normalizer
import java.util.Locale

data class TeamBrandInfo(
    val league: String,
    val name: String,
    val abbrev: String,
    val logoUrl: String,
    val primaryColor: Color,
    val secondaryColor: Color,
    val aliases: Set<String> = emptySet(),
)

private val teamCombiningMarksRegex = Regex("""[\u0300-\u036F]+""")
private val teamNonAlnumRegex = Regex("""[^a-z0-9\s]+""")
private val teamMultiSpaceRegex = Regex("""\s+""")

private fun normalizeTeamText(raw: String): String {
    if (raw.isBlank()) return ""
    val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
    val ascii = teamCombiningMarksRegex.replace(nfd, "")
    return ascii
        .lowercase(Locale.ROOT)
        .replace('&', ' ')
        .replace(teamNonAlnumRegex, " ")
        .replace(teamMultiSpaceRegex, " ")
        .trim()
}

private fun espnLogo(leagueSlug: String, code: String): String =
    "https://a.espncdn.com/i/teamlogos/$leagueSlug/500/$code.png"

private fun ncaaLogo(teamId: Int): String =
    "https://a.espncdn.com/i/teamlogos/ncaa/500/$teamId.png"

private fun proTeam(
    league: String,
    leagueSlug: String,
    code: String,
    name: String,
    abbrev: String,
    primaryHex: Long,
    secondaryHex: Long,
    vararg extraAliases: String,
): TeamBrandInfo {
    val aliases = buildSet {
        add(name)
        add(abbrev)
        add(code)
        val norm = normalizeTeamText(name)
        val lastWord = norm.substringAfterLast(' ')
        if (lastWord.length >= 4 && lastWord != "city" && lastWord != "united") {
            add(lastWord)
        }
        extraAliases.forEach { if (it.isNotBlank()) add(it) }
    }
    return TeamBrandInfo(
        league = league,
        name = name,
        abbrev = abbrev,
        logoUrl = espnLogo(leagueSlug, code),
        primaryColor = Color(primaryHex),
        secondaryColor = Color(secondaryHex),
        aliases = aliases,
    )
}

private fun ncaaTeam(
    id: Int,
    name: String,
    abbrev: String,
    primaryHex: Long,
    secondaryHex: Long,
    vararg extraAliases: String,
): TeamBrandInfo {
    val aliases = buildSet {
        add(name)
        add(abbrev)
        extraAliases.forEach { if (it.isNotBlank()) add(it) }
    }
    return TeamBrandInfo(
        league = "NCAA",
        name = name,
        abbrev = abbrev,
        logoUrl = ncaaLogo(id),
        primaryColor = Color(primaryHex),
        secondaryColor = Color(secondaryHex),
        aliases = aliases,
    )
}

private data class IndexedTeamBrand(
    val info: TeamBrandInfo,
    val normName: String,
    val normAbbrevs: Set<String>,
    val normExactAliases: Set<String>,
    val normCityOrShortAliases: Set<String>,
)

object TeamBrandCatalog {

    private val nflTeams: List<TeamBrandInfo> = listOf(
        proTeam("NFL", "nfl", "ari", "Arizona Cardinals", "ARI", 0xFFA40227, 0xFFFFFFFF, "arizona", "az cardinals", "cards"),
        proTeam("NFL", "nfl", "atl", "Atlanta Falcons", "ATL", 0xFFA71930, 0xFF000000, "atlanta"),
        proTeam("NFL", "nfl", "bal", "Baltimore Ravens", "BAL", 0xFF29126F, 0xFF000000, "baltimore"),
        proTeam("NFL", "nfl", "buf", "Buffalo Bills", "BUF", 0xFF00338D, 0xFFD50A0A, "buffalo"),
        proTeam("NFL", "nfl", "car", "Carolina Panthers", "CAR", 0xFF0085CA, 0xFF000000, "carolina"),
        proTeam("NFL", "nfl", "chi", "Chicago Bears", "CHI", 0xFF0B1C3A, 0xFFE64100, "chicago"),
        proTeam("NFL", "nfl", "cin", "Cincinnati Bengals", "CIN", 0xFFFB4F14, 0xFF000000, "cincinnati"),
        proTeam("NFL", "nfl", "cle", "Cleveland Browns", "CLE", 0xFF472A08, 0xFFFF3C00, "cleveland"),
        proTeam("NFL", "nfl", "dal", "Dallas Cowboys", "DAL", 0xFF002A5C, 0xFFB0B7BC, "dallas"),
        proTeam("NFL", "nfl", "den", "Denver Broncos", "DEN", 0xFF0A2343, 0xFFFC4C02, "denver"),
        proTeam("NFL", "nfl", "det", "Detroit Lions", "DET", 0xFF0076B6, 0xFFBBBBBB, "det lions"),
        proTeam("NFL", "nfl", "gb", "Green Bay Packers", "GB", 0xFF204E32, 0xFFFFB612, "green bay", "gb packers", "gnb"),
        proTeam("NFL", "nfl", "hou", "Houston Texans", "HOU", 0xFF021018, 0xFFEB0028, "houston"),
        proTeam("NFL", "nfl", "ind", "Indianapolis Colts", "IND", 0xFF003B75, 0xFFFFFFFF, "indianapolis", "indy"),
        proTeam("NFL", "nfl", "jax", "Jacksonville Jaguars", "JAX", 0xFF007487, 0xFFD7A22A, "jacksonville", "jags", "jac"),
        proTeam("NFL", "nfl", "kc", "Kansas City Chiefs", "KC", 0xFFE31837, 0xFFFFB612, "kansas city", "kc chiefs"),
        proTeam("NFL", "nfl", "lv", "Las Vegas Raiders", "LV", 0xFF000000, 0xFFA5ACAF, "las vegas", "lv raiders", "oakland raiders", "lvr"),
        proTeam("NFL", "nfl", "lac", "Los Angeles Chargers", "LAC", 0xFF0080C6, 0xFFFFC20E, "la chargers", "san diego chargers"),
        proTeam("NFL", "nfl", "lar", "Los Angeles Rams", "LAR", 0xFF003594, 0xFFFFD100, "la rams", "st louis rams"),
        proTeam("NFL", "nfl", "mia", "Miami Dolphins", "MIA", 0xFF008E97, 0xFFFC4C02, "fins"),
        proTeam("NFL", "nfl", "min", "Minnesota Vikings", "MIN", 0xFF4F2683, 0xFFFFC62F, "vikes"),
        proTeam("NFL", "nfl", "ne", "New England Patriots", "NE", 0xFF002A5C, 0xFFC60C30, "new england", "ne patriots", "pats", "nwe"),
        proTeam("NFL", "nfl", "no", "New Orleans Saints", "NO", 0xFFD3BC8D, 0xFF000000, "new orleans", "no saints", "nor"),
        proTeam("NFL", "nfl", "nyg", "New York Giants", "NYG", 0xFF003C7F, 0xFFC9243F, "ny giants"),
        proTeam("NFL", "nfl", "nyj", "New York Jets", "NYJ", 0xFF115740, 0xFFFFFFFF, "ny jets"),
        proTeam("NFL", "nfl", "phi", "Philadelphia Eagles", "PHI", 0xFF06424D, 0xFF000000, "philly eagles"),
        proTeam("NFL", "nfl", "pit", "Pittsburgh Steelers", "PIT", 0xFF000000, 0xFFFFB612, "pittsburgh"),
        proTeam("NFL", "nfl", "sf", "San Francisco 49ers", "SF", 0xFFAA0000, 0xFFB3995D, "san francisco", "sf 49ers", "niners", "sfo"),
        proTeam("NFL", "nfl", "sea", "Seattle Seahawks", "SEA", 0xFF002A5C, 0xFF69BE28, "seattle"),
        proTeam("NFL", "nfl", "tb", "Tampa Bay Buccaneers", "TB", 0xFFBD1C36, 0xFF3E3A35, "tampa bay", "tb buccaneers", "bucs", "tam"),
        proTeam("NFL", "nfl", "ten", "Tennessee Titans", "TEN", 0xFF4495D2, 0xFF001532, "tennessee"),
        proTeam("NFL", "nfl", "wsh", "Washington Commanders", "WSH", 0xFF5A1414, 0xFFFFB612, "was", "washington football team", "commanders"),
    )

    private val nhlTeams: List<TeamBrandInfo> = listOf(
        proTeam("NHL", "nhl", "ana", "Anaheim Ducks", "ANA", 0xFFFC4C02, 0xFF000000, "anaheim"),
        proTeam("NHL", "nhl", "bos", "Boston Bruins", "BOS", 0xFF231F20, 0xFFFDB71A, "boston"),
        proTeam("NHL", "nhl", "buf", "Buffalo Sabres", "BUF", 0xFF00468B, 0xFFFDB71A, "buffalo"),
        proTeam("NHL", "nhl", "cgy", "Calgary Flames", "CGY", 0xFFDD1A32, 0xFF000000, "calgary", "cal"),
        proTeam("NHL", "nhl", "car", "Carolina Hurricanes", "CAR", 0xFFE30426, 0xFF000000, "carolina", "canes"),
        proTeam("NHL", "nhl", "chi", "Chicago Blackhawks", "CHI", 0xFFE31937, 0xFF000000, "blackhawks", "hawks"),
        proTeam("NHL", "nhl", "col", "Colorado Avalanche", "COL", 0xFF860038, 0xFF005EA3, "colorado", "avs"),
        proTeam("NHL", "nhl", "cbj", "Columbus Blue Jackets", "CBJ", 0xFF002D62, 0xFFE31937, "blue jackets", "jackets", "columbus"),
        proTeam("NHL", "nhl", "dal", "Dallas Stars", "DAL", 0xFF20864C, 0xFF000000, "dallas"),
        proTeam("NHL", "nhl", "det", "Detroit Red Wings", "DET", 0xFFE30526, 0xFFFFFFFF, "red wings", "wings", "det red wings"),
        proTeam("NHL", "nhl", "edm", "Edmonton Oilers", "EDM", 0xFF00205B, 0xFFFF4C00, "edmonton"),
        proTeam("NHL", "nhl", "fla", "Florida Panthers", "FLA", 0xFFE51937, 0xFF002D62, "florida"),
        proTeam("NHL", "nhl", "la", "Los Angeles Kings", "LAK", 0xFF121212, 0xFFA2AAAD, "la", "la kings"),
        proTeam("NHL", "nhl", "min", "Minnesota Wild", "MIN", 0xFF124734, 0xFFAE122A, "minnesota"),
        proTeam("NHL", "nhl", "mtl", "Montreal Canadiens", "MTL", 0xFFC41230, 0xFF013A81, "habs", "montreal", "mtl canadiens", "canadiens de montreal"),
        proTeam("NHL", "nhl", "nsh", "Nashville Predators", "NSH", 0xFFFDBA31, 0xFF002D62, "nashville", "preds"),
        proTeam("NHL", "nhl", "nj", "New Jersey Devils", "NJD", 0xFFE30B2B, 0xFF000000, "nj", "nj devils", "new jersey"),
        proTeam("NHL", "nhl", "nyi", "New York Islanders", "NYI", 0xFF00529B, 0xFFF47D31, "ny islanders", "isles"),
        proTeam("NHL", "nhl", "nyr", "New York Rangers", "NYR", 0xFF0056AE, 0xFFE51937, "ny rangers"),
        proTeam("NHL", "nhl", "ott", "Ottawa Senators", "OTT", 0xFFDD1A32, 0xFFB79257, "ottawa", "sens"),
        proTeam("NHL", "nhl", "phi", "Philadelphia Flyers", "PHI", 0xFFFE5823, 0xFF000000, "philadelphia"),
        proTeam("NHL", "nhl", "pit", "Pittsburgh Penguins", "PIT", 0xFF000000, 0xFFFDB71A, "pittsburgh", "pens"),
        proTeam("NHL", "nhl", "sj", "San Jose Sharks", "SJS", 0xFF00788A, 0xFF070707, "sj", "sj sharks", "san jose"),
        proTeam("NHL", "nhl", "sea", "Seattle Kraken", "SEA", 0xFF000D33, 0xFFA3DCE4, "seattle"),
        proTeam("NHL", "nhl", "stl", "St. Louis Blues", "STL", 0xFF0070B9, 0xFFFDB71A, "st louis blues", "saint louis blues"),
        proTeam("NHL", "nhl", "tb", "Tampa Bay Lightning", "TBL", 0xFF003E7E, 0xFFFFFFFF, "tb", "tb lightning", "bolts", "tampa bay"),
        proTeam("NHL", "nhl", "tor", "Toronto Maple Leafs", "TOR", 0xFF003E7E, 0xFFFFFFFF, "maple leafs", "leafs", "toronto"),
        proTeam("NHL", "nhl", "utah", "Utah Mammoth", "UTA", 0xFF000000, 0xFF7AB2E1, "utah hockey club", "utah hc", "utah", "arizona coyotes", "coyotes"),
        proTeam("NHL", "nhl", "van", "Vancouver Canucks", "VAN", 0xFF003E7E, 0xFF008752, "vancouver", "nucks"),
        proTeam("NHL", "nhl", "vgk", "Vegas Golden Knights", "VGK", 0xFF344043, 0xFFB4975A, "golden knights", "vegas"),
        proTeam("NHL", "nhl", "wsh", "Washington Capitals", "WSH", 0xFFD71830, 0xFF0B1F41, "was", "caps"),
        proTeam("NHL", "nhl", "wpg", "Winnipeg Jets", "WPG", 0xFF002D62, 0xFFC41230, "winnipeg"),
    )

    private val nbaTeams: List<TeamBrandInfo> = listOf(
        proTeam("NBA", "nba", "atl", "Atlanta Hawks", "ATL", 0xFFC8102E, 0xFFFDB927, "atlanta"),
        proTeam("NBA", "nba", "bos", "Boston Celtics", "BOS", 0xFF008348, 0xFFFFFFFF, "boston"),
        proTeam("NBA", "nba", "bkn", "Brooklyn Nets", "BKN", 0xFF000000, 0xFFFFFFFF, "brooklyn", "brk"),
        proTeam("NBA", "nba", "cha", "Charlotte Hornets", "CHA", 0xFF008CA8, 0xFF1D1060, "charlotte", "cho"),
        proTeam("NBA", "nba", "chi", "Chicago Bulls", "CHI", 0xFFCE1141, 0xFF000000, "chicago"),
        proTeam("NBA", "nba", "cle", "Cleveland Cavaliers", "CLE", 0xFF860038, 0xFFBC945C, "cleveland", "cavs"),
        proTeam("NBA", "nba", "dal", "Dallas Mavericks", "DAL", 0xFF0064B1, 0xFFBBC4CA, "dallas", "mavs"),
        proTeam("NBA", "nba", "den", "Denver Nuggets", "DEN", 0xFF0E2240, 0xFFFEC524, "denver"),
        proTeam("NBA", "nba", "det", "Detroit Pistons", "DET", 0xFF1D428A, 0xFFC8102E, "det pistons"),
        proTeam("NBA", "nba", "gs", "Golden State Warriors", "GSW", 0xFFFDB927, 0xFF1D428A, "gs", "gs warriors", "golden state"),
        proTeam("NBA", "nba", "hou", "Houston Rockets", "HOU", 0xFFCE0E2D, 0xFF000000, "houston"),
        proTeam("NBA", "nba", "ind", "Indiana Pacers", "IND", 0xFF0C2340, 0xFFFFD520, "indiana"),
        proTeam("NBA", "nba", "lac", "LA Clippers", "LAC", 0xFF12173F, 0xFFC8102E, "los angeles clippers"),
        proTeam("NBA", "nba", "lal", "Los Angeles Lakers", "LAL", 0xFF552583, 0xFFFDB927, "la lakers"),
        proTeam("NBA", "nba", "mem", "Memphis Grizzlies", "MEM", 0xFF5D76A9, 0xFF12173F, "memphis", "grizz"),
        proTeam("NBA", "nba", "mia", "Miami Heat", "MIA", 0xFF98002E, 0xFF000000),
        proTeam("NBA", "nba", "mil", "Milwaukee Bucks", "MIL", 0xFF00471B, 0xFFEEE1C6, "milwaukee"),
        proTeam("NBA", "nba", "min", "Minnesota Timberwolves", "MIN", 0xFF266092, 0xFF79BC43, "wolves", "t wolves"),
        proTeam("NBA", "nba", "no", "New Orleans Pelicans", "NOP", 0xFF0A2240, 0xFFB4975A, "no", "pels", "new orleans"),
        proTeam("NBA", "nba", "ny", "New York Knicks", "NYK", 0xFF1D428A, 0xFFF58426, "ny", "ny knicks"),
        proTeam("NBA", "nba", "okc", "Oklahoma City Thunder", "OKC", 0xFF007AC1, 0xFFEF3B24, "okc thunder", "oklahoma city"),
        proTeam("NBA", "nba", "orl", "Orlando Magic", "ORL", 0xFF0150B5, 0xFF9CA0A3, "orlando"),
        proTeam("NBA", "nba", "phi", "Philadelphia 76ers", "PHI", 0xFF1D428A, 0xFFE01234, "sixers", "philadelphia"),
        proTeam("NBA", "nba", "phx", "Phoenix Suns", "PHX", 0xFF29127A, 0xFFE56020, "phoenix", "pho"),
        proTeam("NBA", "nba", "por", "Portland Trail Blazers", "POR", 0xFFE03A3E, 0xFF000000, "trail blazers", "portland"),
        proTeam("NBA", "nba", "sac", "Sacramento Kings", "SAC", 0xFF5A2D81, 0xFF6A7A82, "sacramento"),
        proTeam("NBA", "nba", "sa", "San Antonio Spurs", "SAS", 0xFF000000, 0xFFC4CED4, "sa", "san antonio"),
        proTeam("NBA", "nba", "tor", "Toronto Raptors", "TOR", 0xFFD91244, 0xFF000000, "raps", "toronto"),
        proTeam("NBA", "nba", "utah", "Utah Jazz", "UTA", 0xFF4E008E, 0xFF79A3DC, "utah"),
        proTeam("NBA", "nba", "wsh", "Washington Wizards", "WSH", 0xFFE31837, 0xFF002B5C, "was"),
    )

    private val mlbTeams: List<TeamBrandInfo> = listOf(
        proTeam("MLB", "mlb", "ari", "Arizona Diamondbacks", "ARI", 0xFFAA182C, 0xFF000000, "d backs", "dbacks", "arizona"),
        proTeam("MLB", "mlb", "ath", "Athletics", "ATH", 0xFF003831, 0xFFEFB21E, "oak", "oakland athletics", "a s", "sacramento athletics"),
        proTeam("MLB", "mlb", "atl", "Atlanta Braves", "ATL", 0xFF0C2340, 0xFFBA0C2F, "atlanta"),
        proTeam("MLB", "mlb", "bal", "Baltimore Orioles", "BAL", 0xFFDF4601, 0xFF000000, "baltimore", "o s"),
        proTeam("MLB", "mlb", "bos", "Boston Red Sox", "BOS", 0xFF0D2B56, 0xFFBD3039, "red sox", "boston"),
        proTeam("MLB", "mlb", "chc", "Chicago Cubs", "CHC", 0xFF0E3386, 0xFFCC3433, "cubbies"),
        proTeam("MLB", "mlb", "chw", "Chicago White Sox", "CHW", 0xFF000000, 0xFFC4CED4, "cws", "white sox"),
        proTeam("MLB", "mlb", "cin", "Cincinnati Reds", "CIN", 0xFFC6011F, 0xFFFFFFFF, "cincinnati"),
        proTeam("MLB", "mlb", "cle", "Cleveland Guardians", "CLE", 0xFF002B5C, 0xFFE31937, "cleveland", "cleveland indians"),
        proTeam("MLB", "mlb", "col", "Colorado Rockies", "COL", 0xFF33006F, 0xFF000000, "colorado"),
        proTeam("MLB", "mlb", "det", "Detroit Tigers", "DET", 0xFF0A2240, 0xFFFF4713, "det tigers"),
        proTeam("MLB", "mlb", "hou", "Houston Astros", "HOU", 0xFF002D62, 0xFFEB6E1F, "houston", "stros"),
        proTeam("MLB", "mlb", "kc", "Kansas City Royals", "KC", 0xFF004687, 0xFF7AB2DD, "kansas city", "kc royals", "kcr"),
        proTeam("MLB", "mlb", "laa", "Los Angeles Angels", "LAA", 0xFFBA0021, 0xFFC4CED4, "la angels"),
        proTeam("MLB", "mlb", "lad", "Los Angeles Dodgers", "LAD", 0xFF005A9C, 0xFFFFFFFF, "la dodgers"),
        proTeam("MLB", "mlb", "mia", "Miami Marlins", "MIA", 0xFF00A3E0, 0xFF000000),
        proTeam("MLB", "mlb", "mil", "Milwaukee Brewers", "MIL", 0xFF13294B, 0xFFFFC72C, "milwaukee"),
        proTeam("MLB", "mlb", "min", "Minnesota Twins", "MIN", 0xFF031F40, 0xFFE20E32),
        proTeam("MLB", "mlb", "nym", "New York Mets", "NYM", 0xFF002D72, 0xFFFF5910, "ny mets"),
        proTeam("MLB", "mlb", "nyy", "New York Yankees", "NYY", 0xFF132448, 0xFFC4CED4, "ny yankees"),
        proTeam("MLB", "mlb", "phi", "Philadelphia Phillies", "PHI", 0xFFE81828, 0xFF003278, "philadelphia"),
        proTeam("MLB", "mlb", "pit", "Pittsburgh Pirates", "PIT", 0xFF000000, 0xFFFDB827, "pittsburgh"),
        proTeam("MLB", "mlb", "sd", "San Diego Padres", "SD", 0xFF2F241D, 0xFFFFC425, "san diego", "sd padres", "sdp"),
        proTeam("MLB", "mlb", "sf", "San Francisco Giants", "SF", 0xFF000000, 0xFFFD5A1E, "san francisco", "sf giants", "sfg"),
        proTeam("MLB", "mlb", "sea", "Seattle Mariners", "SEA", 0xFF005C5C, 0xFF0C2C56, "seattle", "m s"),
        proTeam("MLB", "mlb", "stl", "St. Louis Cardinals", "STL", 0xFFBE0A14, 0xFF001541, "st louis cardinals", "saint louis cardinals"),
        proTeam("MLB", "mlb", "tb", "Tampa Bay Rays", "TB", 0xFF092C5C, 0xFF8FBCE6, "tampa bay", "tb rays", "tbr"),
        proTeam("MLB", "mlb", "tex", "Texas Rangers", "TEX", 0xFF003278, 0xFFC0111F, "texas"),
        proTeam("MLB", "mlb", "tor", "Toronto Blue Jays", "TOR", 0xFF134A8E, 0xFF6CACE5, "blue jays", "jays", "toronto"),
        proTeam("MLB", "mlb", "wsh", "Washington Nationals", "WSH", 0xFFAB0003, 0xFF11225B, "was", "nats"),
    )

    // 100+ Major NCAAF / NCAAM Schools using official ESPN NCAA Team IDs
    private val ncaaTeams: List<TeamBrandInfo> = listOf(
        ncaaTeam(2005, "Air Force Falcons", "AF", 0xFF003594, 0xFFFFFFFF, "air force", "afa"),
        ncaaTeam(333, "Alabama Crimson Tide", "ALA", 0xFF9E1B32, 0xFFFFFFFF, "alabama", "bama", "crimson tide"),
        ncaaTeam(2026, "App State Mountaineers", "APP", 0xFF000000, 0xFFFFCD00, "appalachian state", "app state"),
        ncaaTeam(9, "Arizona State Sun Devils", "ASU", 0xFFFFC627, 0xFF8C1D40, "arizona state", "arizona st", "sun devils"),
        ncaaTeam(12, "Arizona Wildcats", "ARIZ", 0xFFCC0033, 0xFF003366, "arizona"),
        ncaaTeam(8, "Arkansas Razorbacks", "ARK", 0xFFA32136, 0xFFFFFFFF, "arkansas", "razorbacks"),
        ncaaTeam(349, "Army Black Knights", "ARMY", 0xFF000000, 0xFFD3BC8D, "army", "army west point"),
        ncaaTeam(2, "Auburn Tigers", "AUB", 0xFF002B5C, 0xFFF26522, "auburn"),
        ncaaTeam(239, "Baylor Bears", "BAY", 0xFF154734, 0xFFFFB81C, "baylor", "baylor bears"),
        ncaaTeam(68, "Boise State Broncos", "BOIS", 0xFF0033A0, 0xFFD64309, "boise state", "boise st", "bsu"),
        ncaaTeam(103, "Boston College Eagles", "BC", 0xFF8C2232, 0xFFDBCCA6, "boston college"),
        ncaaTeam(2086, "Butler Bulldogs", "BTLR", 0xFF0D1361, 0xFF00A3E0, "butler", "but"),
        ncaaTeam(252, "BYU Cougars", "BYU", 0xFF0047BA, 0xFF002E5D, "byu", "brigham young"),
        ncaaTeam(25, "California Golden Bears", "CAL", 0xFF041E42, 0xFFFFC72C, "california", "cal bears"),
        ncaaTeam(2132, "Cincinnati Bearcats", "CIN", 0xFF000000, 0xFFE00122, "cincinnati", "bearcats"),
        ncaaTeam(228, "Clemson Tigers", "CLEM", 0xFFF56600, 0xFFFFFFFF, "clemson"),
        ncaaTeam(324, "Coastal Carolina Chanticleers", "CCU", 0xFF006F71, 0xFFA27752, "coastal carolina"),
        ncaaTeam(38, "Colorado Buffaloes", "COLO", 0xFFCFB87C, 0xFF000000, "colorado", "buffs", "buffaloes"),
        ncaaTeam(36, "Colorado State Rams", "CSU", 0xFF004C23, 0xFFC8C372, "colorado state", "colorado st"),
        ncaaTeam(156, "Creighton Bluejays", "CREI", 0xFF005CA9, 0xFF6CADDE, "creighton", "bluejays"),
        ncaaTeam(2166, "Davidson Wildcats", "DAV", 0xFF000000, 0xFFE51837, "davidson"),
        ncaaTeam(2168, "Dayton Flyers", "DAY", 0xFF004B8D, 0xFFFFFFFF, "dayton", "flyers"),
        ncaaTeam(2181, "Drake Bulldogs", "DRKE", 0xFF005596, 0xFFBEC0C2, "drake"),
        ncaaTeam(150, "Duke Blue Devils", "DUKE", 0xFF00539B, 0xFFFFFFFF, "duke", "blue devils"),
        ncaaTeam(151, "East Carolina Pirates", "ECU", 0xFF582C83, 0xFFFFC72C, "east carolina"),
        ncaaTeam(57, "Florida Gators", "FLA", 0xFF0021A5, 0xFFFA4616, "florida", "gators"),
        ncaaTeam(52, "Florida State Seminoles", "FSU", 0xFF782F40, 0xFFCEB888, "florida state", "florida st", "seminoles"),
        ncaaTeam(278, "Fresno State Bulldogs", "FRES", 0xFFB1102B, 0xFF13284C, "fresno state", "fresno st"),
        ncaaTeam(46, "Georgetown Hoyas", "GTWN", 0xFF110E42, 0xFF001C58, "georgetown", "hoyas"),
        ncaaTeam(61, "Georgia Bulldogs", "UGA", 0xFFBA0C2F, 0xFF2C2A29, "georgia"),
        ncaaTeam(59, "Georgia Tech Yellow Jackets", "GT", 0xFFB3A369, 0xFFFFFFFF, "georgia tech", "yellow jackets"),
        ncaaTeam(2250, "Gonzaga Bulldogs", "GONZ", 0xFF041E42, 0xFFC8102E, "gonzaga", "zags"),
        ncaaTeam(62, "Hawai'i Rainbow Warriors", "HAW", 0xFF005737, 0xFF000000, "hawaii", "hawai i"),
        ncaaTeam(248, "Houston Cougars", "HOU", 0xFFC8102E, 0xFFFFFFFF, "houston"),
        ncaaTeam(356, "Illinois Fighting Illini", "ILL", 0xFFFF5F05, 0xFF13294B, "illinois", "fighting illini", "illini"),
        ncaaTeam(84, "Indiana Hoosiers", "IU", 0xFF970310, 0xFFFFFFFF, "indiana", "hoosiers", "ind"),
        ncaaTeam(2294, "Iowa Hawkeyes", "IOWA", 0xFF231F20, 0xFFFCD116, "iowa", "hawkeyes"),
        ncaaTeam(66, "Iowa State Cyclones", "ISU", 0xFFAE192D, 0xFFFFC72A, "iowa state", "iowa st", "cyclones"),
        ncaaTeam(256, "James Madison Dukes", "JMU", 0xFF450084, 0xFFCBB677, "james madison"),
        ncaaTeam(2305, "Kansas Jayhawks", "KU", 0xFF0051BA, 0xFFE8000D, "kansas", "jayhawks", "kan"),
        ncaaTeam(2306, "Kansas State Wildcats", "KSU", 0xFF330A57, 0xFFE2E3E4, "kansas state", "kansas st"),
        ncaaTeam(96, "Kentucky Wildcats", "UK", 0xFF0033A0, 0xFFFFFFFF, "kentucky", "ky"),
        ncaaTeam(2335, "Liberty Flames", "LIB", 0xFF0A254E, 0xFFB72025, "liberty"),
        ncaaTeam(97, "Louisville Cardinals", "LOU", 0xFFC9001F, 0xFFFFFFFF, "louisville"),
        ncaaTeam(2350, "Loyola Chicago Ramblers", "LUC", 0xFF9D1244, 0xFFFFC72C, "loyola chicago", "ramblers"),
        ncaaTeam(99, "LSU Tigers", "LSU", 0xFF461D76, 0xFFFDD023, "lsu", "louisiana state"),
        ncaaTeam(269, "Marquette Golden Eagles", "MARQ", 0xFF003366, 0xFFFFCC00, "marquette", "golden eagles"),
        ncaaTeam(276, "Marshall Thundering Herd", "MRSH", 0xFF00B140, 0xFF000000, "marshall"),
        ncaaTeam(120, "Maryland Terrapins", "MD", 0xFFCE1126, 0xFFFFFFFF, "maryland", "terps", "terrapins"),
        ncaaTeam(235, "Memphis Tigers", "MEM", 0xFF004991, 0xFF8E908F, "memphis"),
        ncaaTeam(193, "Miami (OH) RedHawks", "M-OH", 0xFFC41230, 0xFFFFFFFF, "miami oh", "miami ohio", "redhawks", "moh"),
        ncaaTeam(2390, "Miami Hurricanes", "MIA", 0xFFF47423, 0xFF035131, "miami fl", "miami hurricanes"),
        ncaaTeam(127, "Michigan State Spartans", "MSU", 0xFF173F35, 0xFFFFFFFF, "michigan state", "michigan st", "spartans"),
        ncaaTeam(130, "Michigan Wolverines", "MICH", 0xFF00274C, 0xFFFFCB05, "michigan", "wolverines", "u of m"),
        ncaaTeam(135, "Minnesota Golden Gophers", "MINN", 0xFF5E0A2F, 0xFFFAB41C, "minnesota", "golden gophers", "gophers"),
        ncaaTeam(344, "Mississippi State Bulldogs", "MSST", 0xFF5D1725, 0xFFC1C6C8, "mississippi state", "mississippi st", "miss state"),
        ncaaTeam(142, "Missouri Tigers", "MIZ", 0xFFF1B82D, 0xFF000000, "missouri", "mizzou"),
        ncaaTeam(93, "Murray State Racers", "MUR", 0xFF002148, 0xFFFAB41C, "murray state", "murray st"),
        ncaaTeam(152, "NC State Wolfpack", "NCSU", 0xFFCC0000, 0xFFFFFFFF, "nc state", "north carolina state", "ncst", "wolfpack"),
        ncaaTeam(158, "Nebraska Cornhuskers", "NEB", 0xFFE31937, 0xFFFFFFFF, "nebraska", "huskers", "cornhuskers"),
        ncaaTeam(2440, "Nevada Wolf Pack", "NEV", 0xFF041E42, 0xFF8A8D8F, "nevada", "wolf pack"),
        ncaaTeam(167, "New Mexico Lobos", "UNM", 0xFFBA0C2F, 0xFFA7A8AA, "new mexico", "lobos"),
        ncaaTeam(153, "North Carolina Tar Heels", "UNC", 0xFF7BAFD4, 0xFF13294B, "north carolina", "tar heels"),
        ncaaTeam(249, "North Texas Mean Green", "UNT", 0xFF068F33, 0xFFFFFFFF, "north texas", "mean green"),
        ncaaTeam(77, "Northwestern Wildcats", "NU", 0xFF492F92, 0xFFFFFFFF, "northwestern", "nw"),
        ncaaTeam(87, "Notre Dame Fighting Irish", "ND", 0xFF062340, 0xFFC99700, "notre dame", "fighting irish"),
        ncaaTeam(195, "Ohio Bobcats", "OHIO", 0xFF154734, 0xFFFFFFFF, "ohio"),
        ncaaTeam(194, "Ohio State Buckeyes", "OSU", 0xFFBA0C2F, 0xFFA8ADB4, "ohio state", "ohio st", "buckeyes"),
        ncaaTeam(201, "Oklahoma Sooners", "OU", 0xFF990000, 0xFFFFFFFF, "oklahoma", "sooners"),
        ncaaTeam(197, "Oklahoma State Cowboys", "OKST", 0xFFFE5C00, 0xFF000000, "oklahoma state", "oklahoma st"),
        ncaaTeam(145, "Ole Miss Rebels", "MISS", 0xFF13294B, 0xFFCF142B, "ole miss", "mississippi", "rebels"),
        ncaaTeam(2483, "Oregon Ducks", "ORE", 0xFF00934B, 0xFFFFF41B, "oregon"),
        ncaaTeam(204, "Oregon State Beavers", "ORST", 0xFFDC4405, 0xFF000000, "oregon state", "oregon st", "beavers"),
        ncaaTeam(213, "Penn State Nittany Lions", "PSU", 0xFF061440, 0xFFFFFFFF, "penn state", "penn st", "nittany lions"),
        ncaaTeam(221, "Pittsburgh Panthers", "PITT", 0xFF003594, 0xFFFFB81C, "pitt", "pittsburgh"),
        ncaaTeam(2507, "Providence Friars", "PROV", 0xFF000000, 0xFFA3A19E, "providence", "friars"),
        ncaaTeam(2509, "Purdue Boilermakers", "PUR", 0xFFCEB888, 0xFF000000, "purdue", "boilermakers"),
        ncaaTeam(227, "Rhode Island Rams", "URI", 0xFF091F3F, 0xFF5AB3E8, "rhode island"),
        ncaaTeam(242, "Rice Owls", "RICE", 0xFF00205B, 0xFFC1C6C8, "rice"),
        ncaaTeam(164, "Rutgers Scarlet Knights", "RUTG", 0xFFCE0E2D, 0xFFFFFFFF, "rutgers", "scarlet knights"),
        ncaaTeam(2608, "Saint Mary's Gaels", "SMC", 0xFFD80024, 0xFF003057, "saint marys", "st marys", "saint mary s", "gaels"),
        ncaaTeam(21, "San Diego State Aztecs", "SDSU", 0xFFA6192E, 0xFF000000, "san diego state", "san diego st", "aztecs"),
        ncaaTeam(2550, "Seton Hall Pirates", "HALL", 0xFF0857B1, 0xFF8A8D8F, "seton hall"),
        ncaaTeam(2567, "SMU Mustangs", "SMU", 0xFFA80000, 0xFF0033A1, "smu", "southern methodist"),
        ncaaTeam(2579, "South Carolina Gamecocks", "SC", 0xFF73000A, 0xFF000000, "south carolina", "gamecocks", "scar"),
        ncaaTeam(58, "South Florida Bulls", "USF", 0xFF006747, 0xFFCFC493, "south florida", "usf"),
        ncaaTeam(2599, "St. John's Red Storm", "SJU", 0xFFD10000, 0xFF101010, "st johns", "st john s", "saint johns", "red storm"),
        ncaaTeam(24, "Stanford Cardinal", "STAN", 0xFF8C1515, 0xFFFFFFFF, "stanford"),
        ncaaTeam(183, "Syracuse Orange", "SYR", 0xFF000E54, 0xFFFF431B, "syracuse"),
        ncaaTeam(2628, "TCU Horned Frogs", "TCU", 0xFF4D1979, 0xFFFFFFFF, "tcu", "horned frogs"),
        ncaaTeam(218, "Temple Owls", "TEM", 0xFFA41E35, 0xFFFFFFFF, "temple"),
        ncaaTeam(2633, "Tennessee Volunteers", "TENN", 0xFFFF8200, 0xFFFFFFFF, "tennessee", "vols", "volunteers"),
        ncaaTeam(245, "Texas A&M Aggies", "TA&M", 0xFF500000, 0xFFFFFFFF, "texas a m", "texas am", "tamu", "aggies"),
        ncaaTeam(251, "Texas Longhorns", "TEX", 0xFFAF5C37, 0xFFFFFFFF, "texas", "longhorns"),
        ncaaTeam(2641, "Texas Tech Red Raiders", "TTU", 0xFFDA291C, 0xFF000000, "texas tech", "red raiders"),
        ncaaTeam(2655, "Tulane Green Wave", "TULN", 0xFF006747, 0xFF418FDE, "tulane", "green wave"),
        ncaaTeam(202, "Tulsa Golden Hurricane", "TLSA", 0xFF003595, 0xFFD0B787, "tulsa"),
        ncaaTeam(5, "UAB Blazers", "UAB", 0xFF1A5632, 0xFFFDB913, "uab"),
        ncaaTeam(2116, "UCF Knights", "UCF", 0xFF000000, 0xFFB4A169, "ucf", "central florida"),
        ncaaTeam(26, "UCLA Bruins", "UCLA", 0xFF2774AE, 0xFFF2A900, "ucla"),
        ncaaTeam(41, "UConn Huskies", "CONN", 0xFF0C2340, 0xFFA2AAAD, "uconn", "connecticut"),
        ncaaTeam(2439, "UNLV Rebels", "UNLV", 0xFFCF0A2C, 0xFFCAC8C8, "unlv"),
        ncaaTeam(30, "USC Trojans", "USC", 0xFF9D2235, 0xFFFFC72C, "usc", "southern cal", "trojans"),
        ncaaTeam(328, "Utah State Aggies", "USU", 0xFF0F2439, 0xFFFFFFFF, "utah state", "utah st"),
        ncaaTeam(254, "Utah Utes", "UTAH", 0xFFBE0000, 0xFFFFFFFF, "utah", "utes"),
        ncaaTeam(238, "Vanderbilt Commodores", "VAN", 0xFF000000, 0xFFCFAE70, "vanderbilt", "vandy", "commodores"),
        ncaaTeam(2670, "VCU Rams", "VCU", 0xFFFFAF00, 0xFF000000, "vcu"),
        ncaaTeam(222, "Villanova Wildcats", "VILL", 0xFF00205B, 0xFF13B5EA, "villanova", "nova"),
        ncaaTeam(258, "Virginia Cavaliers", "UVA", 0xFF232D4B, 0xFFF84C1E, "virginia", "cavaliers", "wahoos"),
        ncaaTeam(259, "Virginia Tech Hokies", "VT", 0xFF6A2C3E, 0xFFCF4520, "virginia tech", "va tech", "hokies"),
        ncaaTeam(154, "Wake Forest Demon Deacons", "WAKE", 0xFFCEB888, 0xFF2C2A29, "wake forest", "demon deacons"),
        ncaaTeam(264, "Washington Huskies", "WASH", 0xFF33006F, 0xFFE8D3A2, "washington"),
        ncaaTeam(265, "Washington State Cougars", "WSU", 0xFFA60F2D, 0xFF4D4D4D, "washington state", "washington st", "wazzu"),
        ncaaTeam(277, "West Virginia Mountaineers", "WVU", 0xFFEAAA00, 0xFF002855, "west virginia", "mountaineers"),
        ncaaTeam(98, "Western Kentucky Hilltoppers", "WKU", 0xFFE13A3E, 0xFFFFFFFF, "western kentucky", "wku"),
        ncaaTeam(2724, "Wichita State Shockers", "WICH", 0xFFFFCD00, 0xFF27251F, "wichita state", "wichita st", "shockers"),
        ncaaTeam(275, "Wisconsin Badgers", "WIS", 0xFFA00000, 0xFFFFFFFF, "wisconsin", "badgers"),
        ncaaTeam(2752, "Xavier Musketeers", "XAV", 0xFF21304E, 0xFFA5A7A8, "xavier", "musketeers"),
    )

    private val catalogByLeague: Map<String, List<TeamBrandInfo>> = linkedMapOf(
        "NFL" to nflTeams,
        "NHL" to nhlTeams,
        "NBA" to nbaTeams,
        "MLB" to mlbTeams,
        "NCAA" to ncaaTeams,
    )

    private val indexedByLeague: Map<String, List<IndexedTeamBrand>> =
        catalogByLeague.mapValues { (_, list) ->
            list.map { info ->
                val normName = normalizeTeamText(info.name)
                val normAbbrev = normalizeTeamText(info.abbrev)
                val shortAbbrevs = buildSet {
                    if (normAbbrev.isNotEmpty()) add(normAbbrev)
                    info.aliases.forEach { a ->
                        val na = normalizeTeamText(a)
                        if (na.isNotEmpty() && na.length <= 4 && !na.contains(' ')) add(na)
                    }
                }
                val exactAliases = buildSet {
                    add(normName)
                    info.aliases.forEach { a ->
                        val na = normalizeTeamText(a)
                        if (na.isNotEmpty() && (na.length >= 4 || na.contains(' '))) add(na)
                    }
                }
                val cityOrShort = buildSet {
                    val words = normName.split(' ')
                    if (words.size >= 2 && !normName.startsWith("miami oh")) {
                        val first = words.first()
                        if (first.length >= 4 && first !in setOf("new", "san", "los", "las", "st", "saint", "north", "south", "east", "west")) {
                            add(first)
                        }
                    }
                }
                IndexedTeamBrand(
                    info = info,
                    normName = normName,
                    normAbbrevs = shortAbbrevs,
                    normExactAliases = exactAliases,
                    normCityOrShortAliases = cityOrShort,
                )
            }
        }

    private val allIndexed: List<IndexedTeamBrand> = indexedByLeague.values.flatten()

    private fun canonicalLeague(raw: String): String? {
        val up = raw.trim().uppercase(Locale.ROOT)
        if (up.isEmpty()) return null
        return when (up) {
            "NFL" -> "NFL"
            "NHL" -> "NHL"
            "NBA" -> "NBA"
            "MLB" -> "MLB"
            "NCAA", "NCAAF", "NCAAM", "NCAAB", "CFB", "CBB", "NCAA FOOTBALL", "NCAA BASKETBALL" -> "NCAA"
            else -> "__UNKNOWN__"
        }
    }

    fun allCatalogTeamsByLeague(): Map<String, List<TeamBrandInfo>> = catalogByLeague

    fun resolveTeamBrand(
        name: String,
        abbrev: String = "",
        league: String = "",
    ): TeamBrandInfo? {
        val leagueKey = canonicalLeague(league)
        if (leagueKey == "__UNKNOWN__") return null

        val pool = if (leagueKey != null) indexedByLeague[leagueKey].orEmpty() else allIndexed
        if (pool.isEmpty()) return null

        val rawNameTrimmed = name.trim()
        val normName = normalizeTeamText(rawNameTrimmed)
        val normAbbrev = normalizeTeamText(abbrev)
        if (normName.isEmpty() && normAbbrev.isEmpty()) return null

        val nameLooksLikeUppercaseCode =
            rawNameTrimmed.isNotEmpty() &&
                rawNameTrimmed.length <= 5 &&
                rawNameTrimmed.none { it.isLowerCase() }

        var best: IndexedTeamBrand? = null
        var bestScore = 0

        for (entry in pool) {
            var nameScore = 0
            if (normName.isNotEmpty()) {
                nameScore = when {
                    normName == entry.normName -> 100
                    normName in entry.normExactAliases -> 85
                    nameLooksLikeUppercaseCode && normName in entry.normAbbrevs -> 75
                    normName in entry.normCityOrShortAliases -> 45
                    else -> 0
                }
            }

            val abbrevMatches = normAbbrev.isNotEmpty() && normAbbrev in entry.normAbbrevs
            val allowAbbrevOnly =
                normName.isEmpty() ||
                    nameLooksLikeUppercaseCode ||
                    nameScore > 0

            val abbrevScore = if (abbrevMatches && allowAbbrevOnly) 50 else 0
            val total = nameScore + abbrevScore

            if (total > bestScore) {
                bestScore = total
                best = entry
            }
        }

        return if (bestScore > 0) best?.info else null
    }

    fun resolveOfficialTeamLogo(
        existingLogo: String?,
        name: String,
        abbrev: String = "",
        league: String = "",
    ): String? {
        val trimmedExisting = existingLogo?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals("null", ignoreCase = true)
        }
        if (trimmedExisting != null) return trimmedExisting
        return resolveTeamBrand(name = name, abbrev = abbrev, league = league)?.logoUrl
    }

    fun teamAccentColor(
        name: String,
        abbrev: String = "",
        league: String = "",
    ): Color? {
        val brand = resolveTeamBrand(name = name, abbrev = abbrev, league = league) ?: return null
        return if (brand.primaryColor.luminance() >= 0.018f) {
            brand.primaryColor
        } else if (brand.secondaryColor.luminance() >= 0.04f) {
            brand.secondaryColor
        } else {
            brand.primaryColor
        }
    }
}

fun resolveTeamBrand(
    name: String,
    abbrev: String = "",
    league: String = "",
): TeamBrandInfo? = TeamBrandCatalog.resolveTeamBrand(name = name, abbrev = abbrev, league = league)

fun resolveOfficialTeamLogo(
    existingLogo: String?,
    name: String,
    abbrev: String = "",
    league: String = "",
): String? =
    TeamBrandCatalog.resolveOfficialTeamLogo(
        existingLogo = existingLogo,
        name = name,
        abbrev = abbrev,
        league = league,
    )

fun teamAccentColor(
    name: String,
    abbrev: String = "",
    league: String = "",
): Color? = TeamBrandCatalog.teamAccentColor(name = name, abbrev = abbrev, league = league)

fun allCatalogTeamsByLeague(): Map<String, List<TeamBrandInfo>> =
    TeamBrandCatalog.allCatalogTeamsByLeague()
