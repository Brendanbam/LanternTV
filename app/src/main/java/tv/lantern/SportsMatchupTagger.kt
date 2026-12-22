package tv.lantern

import java.text.Normalizer

data class ParsedSportsMatchup(
    val league: String,
    val awayTeam: String,
    val homeTeam: String,
    val awayAbbrev: String,
    val homeAbbrev: String,
    val isFavoriteMatch: Boolean,
    val matchedFavoriteTeams: List<String>,
    val rawTitle: String,
)

private data class DefaultFavoriteTeam(
    val canonical: String,
    val league: String,
    val aliases: Set<String>,
)

private data class TeamRosterEntry(
    val league: String,
    val canonical: String,
    val abbrev: String,
    val aliases: Set<String>,
)

private val defaultFavoriteTeams =
    listOf(
        DefaultFavoriteTeam(
            canonical = "Detroit Lions",
            league = "NFL",
            aliases = setOf("lions", "detroit lions", "det", "det lions"),
        ),
        DefaultFavoriteTeam(
            canonical = "Detroit Red Wings",
            league = "NHL",
            aliases = setOf("red wings", "detroit red wings", "wings", "det", "det red wings"),
        ),
        DefaultFavoriteTeam(
            canonical = "Montreal Canadiens",
            league = "NHL",
            aliases = setOf("canadiens", "montreal canadiens", "habs", "mtl", "mtl canadiens"),
        ),
    )

private val combiningMarksRegex = Regex("""[\u0300-\u036F]+""")
private val nonAlnumSpaceRegex = Regex("""[^a-z0-9\s]+""")
private val multiSpaceRegex = Regex("""\s+""")
private val colonPrefixRegex = Regex(""".*:\s+""")
private val nonAsciiAlnumSpaceRegex = Regex("""[^A-Za-z0-9\s]""")

private fun normalizeSportToken(raw: String): String {
    if (raw.isBlank()) return ""
    val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
    val ascii = combiningMarksRegex.replace(nfd, "")
    return ascii
        .lowercase()
        .replace('&', ' ')
        .replace(nonAlnumSpaceRegex, " ")
        .replace(multiSpaceRegex, " ")
        .trim()
}

private fun teamEntry(
    league: String,
    canonical: String,
    abbrev: String,
    vararg extraAliases: String,
): TeamRosterEntry {
    val normCanon = normalizeSportToken(canonical)
    val normAbbrev = normalizeSportToken(abbrev)
    val parts = normCanon.split(' ')
    val nickname = parts.lastOrNull().orEmpty()
    val aliases = buildSet {
        add(normCanon)
        add(normAbbrev)
        if (nickname.length >= 3) add(nickname)
        for (a in extraAliases) {
            val na = normalizeSportToken(a)
            if (na.isNotEmpty()) add(na)
        }
    }
    return TeamRosterEntry(league = league, canonical = canonical, abbrev = abbrev, aliases = aliases)
}

private val knownTeams: List<TeamRosterEntry> = buildList {
    // NFL (32)
    add(teamEntry("NFL", "Arizona Cardinals", "ARI", "az cardinals", "arizona"))
    add(teamEntry("NFL", "Atlanta Falcons", "ATL", "atlanta"))
    add(teamEntry("NFL", "Baltimore Ravens", "BAL", "baltimore"))
    add(teamEntry("NFL", "Buffalo Bills", "BUF", "buffalo"))
    add(teamEntry("NFL", "Carolina Panthers", "CAR", "carolina"))
    add(teamEntry("NFL", "Chicago Bears", "CHI", "chicago"))
    add(teamEntry("NFL", "Cincinnati Bengals", "CIN", "cincinnati"))
    add(teamEntry("NFL", "Cleveland Browns", "CLE", "cleveland"))
    add(teamEntry("NFL", "Dallas Cowboys", "DAL", "dallas"))
    add(teamEntry("NFL", "Denver Broncos", "DEN", "denver"))
    add(teamEntry("NFL", "Detroit Lions", "DET", "det lions"))
    add(teamEntry("NFL", "Green Bay Packers", "GB", "gb packers", "green bay"))
    add(teamEntry("NFL", "Houston Texans", "HOU", "houston"))
    add(teamEntry("NFL", "Indianapolis Colts", "IND", "indianapolis", "indy"))
    add(teamEntry("NFL", "Jacksonville Jaguars", "JAX", "jags", "jacksonville"))
    add(teamEntry("NFL", "Kansas City Chiefs", "KC", "kc chiefs", "kansas city"))
    add(teamEntry("NFL", "Las Vegas Raiders", "LV", "lv raiders", "oakland raiders", "las vegas"))
    add(teamEntry("NFL", "Los Angeles Chargers", "LAC", "la chargers"))
    add(teamEntry("NFL", "Los Angeles Rams", "LAR", "la rams"))
    add(teamEntry("NFL", "Miami Dolphins", "MIA", "miami", "fins"))
    add(teamEntry("NFL", "Minnesota Vikings", "MIN", "minnesota", "vikes"))
    add(teamEntry("NFL", "New England Patriots", "NE", "ne patriots", "pats", "new england"))
    add(teamEntry("NFL", "New Orleans Saints", "NO", "no saints", "new orleans"))
    add(teamEntry("NFL", "New York Giants", "NYG", "ny giants"))
    add(teamEntry("NFL", "New York Jets", "NYJ", "ny jets"))
    add(teamEntry("NFL", "Philadelphia Eagles", "PHI", "philly eagles", "philadelphia"))
    add(teamEntry("NFL", "Pittsburgh Steelers", "PIT", "pittsburgh"))
    add(teamEntry("NFL", "San Francisco 49ers", "SF", "sf 49ers", "niners", "san francisco"))
    add(teamEntry("NFL", "Seattle Seahawks", "SEA", "seattle"))
    add(teamEntry("NFL", "Tampa Bay Buccaneers", "TB", "bucs", "tb buccaneers", "tampa bay"))
    add(teamEntry("NFL", "Tennessee Titans", "TEN", "tennessee"))
    add(teamEntry("NFL", "Washington Commanders", "WSH", "was", "washington"))

    // NHL (32)
    add(teamEntry("NHL", "Anaheim Ducks", "ANA", "anaheim"))
    add(teamEntry("NHL", "Boston Bruins", "BOS", "boston"))
    add(teamEntry("NHL", "Buffalo Sabres", "BUF", "buffalo"))
    add(teamEntry("NHL", "Calgary Flames", "CGY", "calgary"))
    add(teamEntry("NHL", "Carolina Hurricanes", "CAR", "canes", "carolina"))
    add(teamEntry("NHL", "Chicago Blackhawks", "CHI", "blackhawks", "chicago"))
    add(teamEntry("NHL", "Colorado Avalanche", "COL", "avs", "colorado"))
    add(teamEntry("NHL", "Columbus Blue Jackets", "CBJ", "blue jackets", "jackets", "columbus"))
    add(teamEntry("NHL", "Dallas Stars", "DAL", "dallas"))
    add(teamEntry("NHL", "Detroit Red Wings", "DET", "red wings", "wings", "det red wings"))
    add(teamEntry("NHL", "Edmonton Oilers", "EDM", "edmonton"))
    add(teamEntry("NHL", "Florida Panthers", "FLA", "florida"))
    add(teamEntry("NHL", "Los Angeles Kings", "LAK", "la", "la kings"))
    add(teamEntry("NHL", "Minnesota Wild", "MIN", "minnesota"))
    add(teamEntry("NHL", "Montreal Canadiens", "MTL", "habs", "montreal", "mtl canadiens"))
    add(teamEntry("NHL", "Nashville Predators", "NSH", "preds", "nashville"))
    add(teamEntry("NHL", "New Jersey Devils", "NJD", "nj", "nj devils", "new jersey"))
    add(teamEntry("NHL", "New York Islanders", "NYI", "ny islanders", "isles"))
    add(teamEntry("NHL", "New York Rangers", "NYR", "ny rangers"))
    add(teamEntry("NHL", "Ottawa Senators", "OTT", "sens", "ottawa"))
    add(teamEntry("NHL", "Philadelphia Flyers", "PHI", "philadelphia"))
    add(teamEntry("NHL", "Pittsburgh Penguins", "PIT", "pens", "pittsburgh"))
    add(teamEntry("NHL", "San Jose Sharks", "SJS", "sj", "sj sharks", "san jose"))
    add(teamEntry("NHL", "Seattle Kraken", "SEA", "seattle"))
    add(teamEntry("NHL", "St. Louis Blues", "STL", "st louis", "saint louis blues"))
    add(teamEntry("NHL", "Tampa Bay Lightning", "TBL", "tb", "bolts", "tb lightning", "tampa bay"))
    add(teamEntry("NHL", "Toronto Maple Leafs", "TOR", "maple leafs", "leafs", "toronto"))
    add(teamEntry("NHL", "Utah Hockey Club", "UTA", "utah", "utah mammoth", "arizona coyotes", "coyotes"))
    add(teamEntry("NHL", "Vancouver Canucks", "VAN", "nucks", "vancouver"))
    add(teamEntry("NHL", "Vegas Golden Knights", "VGK", "golden knights", "vegas"))
    add(teamEntry("NHL", "Washington Capitals", "WSH", "caps", "washington"))
    add(teamEntry("NHL", "Winnipeg Jets", "WPG", "winnipeg"))

    // NBA (30)
    add(teamEntry("NBA", "Atlanta Hawks", "ATL", "atlanta"))
    add(teamEntry("NBA", "Boston Celtics", "BOS", "boston"))
    add(teamEntry("NBA", "Brooklyn Nets", "BKN", "brooklyn"))
    add(teamEntry("NBA", "Charlotte Hornets", "CHA", "charlotte"))
    add(teamEntry("NBA", "Chicago Bulls", "CHI", "chicago"))
    add(teamEntry("NBA", "Cleveland Cavaliers", "CLE", "cavs", "cleveland"))
    add(teamEntry("NBA", "Dallas Mavericks", "DAL", "mavs", "dallas"))
    add(teamEntry("NBA", "Denver Nuggets", "DEN", "denver"))
    add(teamEntry("NBA", "Detroit Pistons", "DET", "det pistons"))
    add(teamEntry("NBA", "Golden State Warriors", "GSW", "gs", "gs warriors", "golden state"))
    add(teamEntry("NBA", "Houston Rockets", "HOU", "houston"))
    add(teamEntry("NBA", "Indiana Pacers", "IND", "indiana"))
    add(teamEntry("NBA", "LA Clippers", "LAC", "los angeles clippers", "clippers"))
    add(teamEntry("NBA", "Los Angeles Lakers", "LAL", "la lakers", "lakers"))
    add(teamEntry("NBA", "Memphis Grizzlies", "MEM", "grizz", "memphis"))
    add(teamEntry("NBA", "Miami Heat", "MIA", "miami"))
    add(teamEntry("NBA", "Milwaukee Bucks", "MIL", "milwaukee"))
    add(teamEntry("NBA", "Minnesota Timberwolves", "MIN", "wolves", "t wolves", "minnesota"))
    add(teamEntry("NBA", "New Orleans Pelicans", "NOP", "no", "pels", "new orleans"))
    add(teamEntry("NBA", "New York Knicks", "NYK", "ny knicks"))
    add(teamEntry("NBA", "Oklahoma City Thunder", "OKC", "okc thunder", "oklahoma city"))
    add(teamEntry("NBA", "Orlando Magic", "ORL", "orlando"))
    add(teamEntry("NBA", "Philadelphia 76ers", "PHI", "sixers", "philadelphia"))
    add(teamEntry("NBA", "Phoenix Suns", "PHX", "phoenix"))
    add(teamEntry("NBA", "Portland Trail Blazers", "POR", "trail blazers", "portland"))
    add(teamEntry("NBA", "Sacramento Kings", "SAC", "sacramento"))
    add(teamEntry("NBA", "San Antonio Spurs", "SAS", "sa", "san antonio"))
    add(teamEntry("NBA", "Toronto Raptors", "TOR", "raps", "toronto"))
    add(teamEntry("NBA", "Utah Jazz", "UTA", "utah"))
    add(teamEntry("NBA", "Washington Wizards", "WSH", "washington"))

    // MLB (30)
    add(teamEntry("MLB", "Arizona Diamondbacks", "ARI", "d backs", "dbacks", "diamondbacks", "arizona"))
    add(teamEntry("MLB", "Atlanta Braves", "ATL", "atlanta"))
    add(teamEntry("MLB", "Baltimore Orioles", "BAL", "o s", "baltimore"))
    add(teamEntry("MLB", "Boston Red Sox", "BOS", "red sox", "boston"))
    add(teamEntry("MLB", "Chicago Cubs", "CHC", "cubbies"))
    add(teamEntry("MLB", "Chicago White Sox", "CHW", "cws", "white sox"))
    add(teamEntry("MLB", "Cincinnati Reds", "CIN", "cincinnati"))
    add(teamEntry("MLB", "Cleveland Guardians", "CLE", "cleveland"))
    add(teamEntry("MLB", "Colorado Rockies", "COL", "colorado"))
    add(teamEntry("MLB", "Detroit Tigers", "DET", "det tigers"))
    add(teamEntry("MLB", "Houston Astros", "HOU", "stros", "houston"))
    add(teamEntry("MLB", "Kansas City Royals", "KC", "kc royals", "kansas city"))
    add(teamEntry("MLB", "Los Angeles Angels", "LAA", "la angels", "angels"))
    add(teamEntry("MLB", "Los Angeles Dodgers", "LAD", "la dodgers", "dodgers"))
    add(teamEntry("MLB", "Miami Marlins", "MIA", "miami"))
    add(teamEntry("MLB", "Milwaukee Brewers", "MIL", "milwaukee"))
    add(teamEntry("MLB", "Minnesota Twins", "MIN", "minnesota"))
    add(teamEntry("MLB", "New York Mets", "NYM", "ny mets"))
    add(teamEntry("MLB", "New York Yankees", "NYY", "ny yankees"))
    add(teamEntry("MLB", "Oakland Athletics", "OAK", "ath", "athletics", "a s", "oakland"))
    add(teamEntry("MLB", "Philadelphia Phillies", "PHI", "philadelphia"))
    add(teamEntry("MLB", "Pittsburgh Pirates", "PIT", "pittsburgh", "bucs"))
    add(teamEntry("MLB", "San Diego Padres", "SD", "sd padres", "san diego"))
    add(teamEntry("MLB", "San Francisco Giants", "SF", "sf giants", "san francisco"))
    add(teamEntry("MLB", "Seattle Mariners", "SEA", "seattle", "m s"))
    add(teamEntry("MLB", "St. Louis Cardinals", "STL", "st louis"))
    add(teamEntry("MLB", "Tampa Bay Rays", "TB", "tb rays", "tampa bay"))
    add(teamEntry("MLB", "Texas Rangers", "TEX", "texas"))
    add(teamEntry("MLB", "Toronto Blue Jays", "TOR", "blue jays", "jays", "toronto"))
    add(teamEntry("MLB", "Washington Nationals", "WSH", "nats", "washington"))

    // Major NCAAF / NCAAM programs (stored under NCAAF or NCAAM as primary, matched across college leagues)
    add(teamEntry("NCAAF", "Michigan Wolverines", "MICH", "michigan", "u of m"))
    add(teamEntry("NCAAF", "Ohio State Buckeyes", "OSU", "ohio state", "ohio st"))
    add(teamEntry("NCAAF", "Alabama Crimson Tide", "ALA", "alabama", "bama", "crimson tide"))
    add(teamEntry("NCAAF", "Georgia Bulldogs", "UGA", "georgia"))
    add(teamEntry("NCAAF", "Texas Longhorns", "TEX", "texas"))
    add(teamEntry("NCAAF", "Notre Dame Fighting Irish", "ND", "notre dame", "fighting irish"))
    add(teamEntry("NCAAF", "Penn State Nittany Lions", "PSU", "penn state", "penn st", "nittany lions"))
    add(teamEntry("NCAAF", "Oregon Ducks", "ORE", "oregon"))
    add(teamEntry("NCAAF", "Clemson Tigers", "CLEM", "clemson"))
    add(teamEntry("NCAAF", "LSU Tigers", "LSU", "lsu"))
    add(teamEntry("NCAAF", "USC Trojans", "USC", "usc"))
    add(teamEntry("NCAAF", "Florida Gators", "FLA", "florida"))
    add(teamEntry("NCAAF", "Florida State Seminoles", "FSU", "florida state", "fsu", "seminoles"))
    add(teamEntry("NCAAF", "Oklahoma Sooners", "OU", "oklahoma", "sooners"))
    add(teamEntry("NCAAF", "Tennessee Volunteers", "TENN", "tennessee", "vols", "volunteers"))
    add(teamEntry("NCAAF", "Michigan State Spartans", "MSU", "michigan state", "michigan st", "spartans"))
    add(teamEntry("NCAAF", "Wisconsin Badgers", "WIS", "wisconsin"))
    add(teamEntry("NCAAF", "Iowa Hawkeyes", "IOWA", "iowa"))
    add(teamEntry("NCAAF", "Washington Huskies", "WASH", "washington"))
    add(teamEntry("NCAAF", "Miami Hurricanes", "MIA", "miami", "miami fl"))
    add(teamEntry("NCAAF", "Texas A&M Aggies", "TAMU", "texas a m", "aggies"))
    add(teamEntry("NCAAF", "Auburn Tigers", "AUB", "auburn"))
    add(teamEntry("NCAAF", "Nebraska Cornhuskers", "NEB", "nebraska", "huskers", "cornhuskers"))
    add(teamEntry("NCAAF", "Colorado Buffaloes", "COLO", "colorado", "buffs"))
    add(teamEntry("NCAAF", "Ole Miss Rebels", "MISS", "ole miss"))
    add(teamEntry("NCAAF", "Utah Utes", "UTAH", "utah"))
    add(teamEntry("NCAAF", "Boise State Broncos", "BSU", "boise state", "boise st"))
    add(teamEntry("NCAAF", "Iowa State Cyclones", "ISU", "iowa state", "iowa st"))
    add(teamEntry("NCAAF", "Kansas State Wildcats", "KSU", "kansas state", "kansas st"))
    add(teamEntry("NCAAF", "Oklahoma State Cowboys", "OKST", "oklahoma state", "oklahoma st"))
    add(teamEntry("NCAAF", "Louisville Cardinals", "LOU", "louisville"))
    add(teamEntry("NCAAF", "Pittsburgh Panthers", "PITT", "pitt", "pittsburgh"))

    add(teamEntry("NCAAM", "Duke Blue Devils", "DUKE", "duke", "blue devils"))
    add(teamEntry("NCAAM", "North Carolina Tar Heels", "UNC", "north carolina", "tar heels", "carolina"))
    add(teamEntry("NCAAM", "Kansas Jayhawks", "KU", "kansas", "jayhawks"))
    add(teamEntry("NCAAM", "Kentucky Wildcats", "UK", "kentucky"))
    add(teamEntry("NCAAM", "UConn Huskies", "CONN", "uconn", "connecticut"))
    add(teamEntry("NCAAM", "Gonzaga Bulldogs", "GONZ", "gonzaga", "zags"))
    add(teamEntry("NCAAM", "Villanova Wildcats", "NOVA", "villanova", "nova"))
    add(teamEntry("NCAAM", "Purdue Boilermakers", "PUR", "purdue", "boilermakers"))
    add(teamEntry("NCAAM", "Houston Cougars", "HOU", "houston"))
    add(teamEntry("NCAAM", "Arizona Wildcats", "ARIZ", "arizona"))
    add(teamEntry("NCAAM", "UCLA Bruins", "UCLA", "ucla"))
    add(teamEntry("NCAAM", "Indiana Hoosiers", "IU", "indiana", "hoosiers"))
    add(teamEntry("NCAAM", "Syracuse Orange", "SYR", "syracuse"))
    add(teamEntry("NCAAM", "Baylor Bears", "BAY", "baylor"))
    add(teamEntry("NCAAM", "Arkansas Razorbacks", "ARK", "arkansas", "razorbacks"))
    add(teamEntry("NCAAM", "Marquette Golden Eagles", "MARQ", "marquette"))
    add(teamEntry("NCAAM", "Creighton Bluejays", "CREI", "creighton", "bluejays"))
    add(teamEntry("NCAAM", "Illinois Fighting Illini", "ILL", "illinois", "fighting illini", "illini"))
    add(teamEntry("NCAAM", "St. John's Red Storm", "SJU", "st johns", "st john s", "saint johns"))
    add(teamEntry("NCAAM", "Virginia Cavaliers", "UVA", "virginia"))
    add(teamEntry("NCAAM", "NC State Wolfpack", "NCST", "nc state", "north carolina state", "wolfpack"))
}

private val collegeLeagues = setOf("NCAAF", "NCAAM")

private fun isCollegeLeague(league: String?): Boolean =
    league != null && league.uppercase() in collegeLeagues

private fun leaguesCompatible(entryLeague: String, targetLeague: String?): Boolean {
    if (targetLeague.isNullOrBlank()) return true
    if (entryLeague.equals(targetLeague, ignoreCase = true)) return true
    return isCollegeLeague(entryLeague) && isCollegeLeague(targetLeague)
}

private fun isTurnedOff(canonical: String, prefs: Map<String, *>): Boolean {
    val exactKey = "team_off:$canonical"
    if ((prefs[exactKey] as? Boolean) == true) return true
    val normCanon = normalizeSportToken(canonical)
    return prefs.any { (k, v) ->
        (v as? Boolean) == true &&
            k.startsWith("team_off:", ignoreCase = true) &&
            normalizeSportToken(k.substringAfter(':')) == normCanon
    }
}

private fun resolveTeams(rawName: String, leagueHint: String?): List<TeamRosterEntry> {
    val norm = normalizeSportToken(rawName)
    if (norm.isEmpty()) return emptyList()
    return knownTeams.filter { entry ->
        leaguesCompatible(entry.league, leagueHint) && norm in entry.aliases
    }
}

fun isFavoriteTeam(
    teamName: String,
    league: String? = null,
    prefs: Map<String, *> = emptyMap<String, Any?>(),
): Boolean {
    val normInput = normalizeSportToken(teamName)
    if (normInput.isEmpty()) return false
    val normLeague = league?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

    // 1. Check built-in default favorite teams (unless turned off via "team_off:<canonical>")
    for (fav in defaultFavoriteTeams) {
        if (normLeague != null && !fav.league.equals(normLeague, ignoreCase = true)) continue
        if (normInput in fav.aliases && !isTurnedOff(fav.canonical, prefs)) {
            return true
        }
    }

    // 2. Check user-starred teams ("team:<name>" == true)
    val starredNames =
        prefs.entries.mapNotNull { (k, v) ->
            if ((v as? Boolean) == true && k.startsWith("team:", ignoreCase = true)) {
                k.substringAfter(':')
            } else {
                null
            }
        }
    if (starredNames.isEmpty()) return false

    val inputResolved = resolveTeams(teamName, normLeague).map { normalizeSportToken(it.canonical) }.toSet()
    for (starred in starredNames) {
        val normStarred = normalizeSportToken(starred)
        if (normStarred.isEmpty()) continue
        if (normStarred == normInput) return true
        if (normStarred in inputResolved) return true
        val starredResolved = resolveTeams(starred, normLeague).map { normalizeSportToken(it.canonical) }.toSet()
        if (normInput in starredResolved || inputResolved.any { it in starredResolved }) {
            return true
        }
    }
    return false
}

fun isFavoriteMatch(match: Match, prefs: Map<String, *> = emptyMap<String, Any?>()): Boolean {
    val league = match.league.takeIf { it.isNotBlank() }
    if (match.sides.isNotEmpty()) {
        return match.sides.any { side ->
            isFavoriteTeam(side.name, league, prefs) ||
                (side.short.isNotBlank() && isFavoriteTeam(side.short, league, prefs))
        }
    }
    val parsed = parseSportsMatchup(channelTitle = match.name, channelCategory = match.league)
    return if (parsed != null) {
        isFavoriteTeam(parsed.awayTeam, parsed.league, prefs) ||
            isFavoriteTeam(parsed.homeTeam, parsed.league, prefs)
    } else {
        false
    }
}

private val nonGamePattern =
    Regex(
        """(?i)\b(sportscenter|sports\s+center|nfl\s+live|nfl\s+redzone|redzone|nba\s+today|nhl\s+tonight|mlb\s+tonight|mlb\s+central|college\s+gameday|big\s+noon\s+kickoff|around\s+the\s+horn|pardon\s+the\s+interruption|first\s+take|get\s+up|undisputed|pat\s+mcafee|good\s+morning\s+football|inside\s+the\s+nba|pre[- ]?game|post[- ]?game|halftime\s+(?:show|report)|kickoff\s+show|highlights?|recaps?|condensed|replays?|re-?air|tape\s+delay|previews?|predictions?|betting|odds\s+show|draft\s+(?:show|special|live)|combine|press\s+conference|media\s+day|coach(?:'s|es)?\s+show|hard\s+knocks|30\s+for\s+30|documentary)\b"""
    )

private val nonSportsLeaguePattern =
    Regex(
        """(?i)\b(epl|premier\s+league|champions\s+league|europa\s+league|la\s+liga|serie\s+a|bundesliga|ligue\s+1|liga\s+mx|mls|uefa|fifa|world\s+cup|wwe|aew|ufc|boxing|bellator|pfl|f1|formula\s+1|nascar|indycar|pga|lpga|atp|wta|movie|movies|cinema|film)\b"""
    )

private val explicitLeaguePatterns: List<Pair<String, Regex>> = listOf(
    "NCAAF" to Regex("""(?i)\b(ncaaf|cfb|college\s+football|ncaa\s+football)\b"""),
    "NCAAM" to Regex("""(?i)\b(ncaam|ncaab|cbb|college\s+basketball|ncaa\s+basketball|march\s+madness)\b"""),
    "NFL" to Regex("""(?i)\b(nfl|sunday\s+ticket)\b"""),
    "NHL" to Regex("""(?i)\b(nhl|center\s+ice)\b"""),
    "NBA" to Regex("""(?i)\b(nba|league\s+pass)\b"""),
    "MLB" to Regex("""(?i)\b(mlb|extra\s+innings)\b"""),
)

private val sportHintPatterns: List<Pair<String, Regex>> = listOf(
    "NHL" to Regex("""(?i)\b(hockey|ice\s+hockey)\b"""),
    "NBA" to Regex("""(?i)\b(pro\s+basketball|basketball)\b"""),
    "MLB" to Regex("""(?i)\b(baseball)\b"""),
    "NFL" to Regex("""(?i)\b(pro\s+football|football)\b"""),
)

private val primarySeparatorRegex = Regex("""(?i)\s+(?:@|vs\.?|v\.?)\s+""")
private val atSeparatorRegex = Regex("""(?i)\s+at\s+""")
private val trailingQualityTagsRegex =
    Regex(
        """(?i)\s*(?:\[(?:live|hd|fhd|uhd|sd|4k|2160p|1080p|720p|480p|60fps|hevc|raw|vip|backup|us|ca|uk|en)[^\]]*\]|\((?:live|hd|fhd|uhd|sd|4k|2160p|1080p|720p|480p|60fps|hevc|raw|vip|backup|espn\+?|fox|cbs|nbc|abc|tnt|tbs|fs1|fs2|tsn\d*|rds|nesn|msg|usa|secn|accn|btn)\)|(?:\b(?:2160p|1080p|720p|480p|4k|uhd|fhd|hd|sd|60fps|hevc|live)\b))+\s*$"""
    )
private val trailingTimeOrNetworkRegex =
    Regex(
        """(?i)\s*(?:[-|:]\s*)?(?:\(\s*\d{1,2}(?::\d{2})?\s*(?:am|pm)(?:\s*(?:et|est|edt|ct|cst|cdt|pt|pst|pdt|mt|mst|mdt))?\s*\)|\b\d{1,2}(?::\d{2})?\s*(?:am|pm)(?:\s*(?:et|est|edt|ct|cst|cdt|pt|pst|pdt|mt|mst|mdt))?|\bon\s+(?:espn\+?|fox|cbs|nbc|abc|tnt|tbs|fs1|fs2|tsn\d*|rds)\b)\s*$"""
    )
private val leadingBracketPrefixRegex = Regex("""^\s*(?:\[[^\]]{1,24}\]|\([^)]{1,24}\))\s*""")
private val leadingRegionPrefixRegex = Regex("""(?i)^\s*(?:us|usa|ca|can|uk|en|eng)\s*[|:/-]\s*""")
private val leadingPackagePrefixRegex =
    Regex(
        """(?i)^\s*(?:ppv|espn\+?|fox\s+sports|nbc\s+sports|cbs\s+sports|nfl\s+sunday\s+ticket|nhl\s+center\s+ice|nba\s+league\s+pass|mlb\s+extra\s+innings|nfl|nhl|nba|mlb|ncaaf|ncaam|ncaab|cfb|cbb|ncaa\s+football|ncaa\s+basketball|college\s+football|college\s+basketball|nhl\s+hockey|nba\s+basketball|nfl\s+football|mlb\s+baseball)\b(?:\s+\d{1,3})?\s*(?:[|:/·-]+|\s+)"""
    )
private val leadingChannelNumberRegex = Regex("""^\s*(?:ch(?:annel)?\s*)?#?\d{1,4}\s*(?:[|:/·-]+|\s+(?=(?:mon|tue|wed|thu|fri|sat|sun|today|tonight|live)\b))""")
private val leadingDayTimeRegex =
    Regex(
        """(?i)^\s*(?:(?:mon|monday|tue|tuesday|wed|wednesday|thu|thursday|fri|friday|sat|saturday|sun|sunday|today|tonight)\b[\s,/-]*)?(?:\d{1,2}(?::\d{2})?\s*(?:am|pm)(?:\s*(?:et|est|edt|ct|cst|cdt|pt|pst|pdt|mt|mst|mdt))?|\d{1,2}/\d{1,2}(?:/\d{2,4})?)\s*[:|/-]?\s*"""
    )
private val leadingDayOnlyRegex =
    Regex("""(?i)^\s*(?:mon|monday|tue|tuesday|wed|wednesday|thu|thursday|fri|friday|sat|saturday|sun|sunday|today|tonight)\s*[:|/-]?\s*""")
private val seedPrefixRegex = Regex("""(?i)^\s*(?:#\d{1,2}|\(\d{1,2}\)|no\.?\s*\d{1,2})\s+""")
private val trailingPunctRegex = Regex("""[\s.,;:|/-]+$""")
private val leadingPunctRegex = Regex("""^[\s.,;:|/-]+""")

private fun detectExplicitLeague(vararg texts: String): String? {
    val combined = texts.filter { it.isNotBlank() }.joinToString(" ")
    if (combined.isBlank()) return null
    for ((league, regex) in explicitLeaguePatterns) {
        if (regex.containsMatchIn(combined)) return league
    }
    return null
}

private fun detectSportHint(vararg texts: String): String? {
    val combined = texts.filter { it.isNotBlank() }.joinToString(" ")
    if (combined.isBlank()) return null
    for ((league, regex) in sportHintPatterns) {
        if (regex.containsMatchIn(combined)) return league
    }
    return null
}

private fun stripNoiseSide(raw: String, isLeft: Boolean): String {
    var s = raw.trim()
    if (s.isEmpty()) return ""
    // Remove trailing quality/network/time tags iteratively
    repeat(4) {
        val next = s
            .replace(trailingQualityTagsRegex, "")
            .replace(trailingTimeOrNetworkRegex, "")
            .replace(trailingPunctRegex, "")
            .trim()
        if (next == s) return@repeat
        s = next
    }
    if (isLeft) {
        // If there's a middle-dot or explicit colon-space / pipe before the team segment, strip left-hand show/channel prefix
        val dotIdx = s.lastIndexOf('·')
        if (dotIdx in 1 until s.length - 1) {
            s = s.substring(dotIdx + 1).trim()
        }
        val pipeIdx = s.lastIndexOf('|')
        if (pipeIdx in 1 until s.length - 1) {
            s = s.substring(pipeIdx + 1).trim()
        }
        // Only strip at `: ` (colon followed by space), not inside `5:30`
        val colonMatch = colonPrefixRegex.find(s)
        if (colonMatch != null && colonMatch.range.last < s.length - 1) {
            s = s.substring(colonMatch.range.last + 1).trim()
        }
        repeat(6) {
            val next = s
                .replace(leadingBracketPrefixRegex, "")
                .replace(leadingRegionPrefixRegex, "")
                .replace(leadingPackagePrefixRegex, "")
                .replace(leadingChannelNumberRegex, "")
                .replace(leadingDayTimeRegex, "")
                .replace(leadingDayOnlyRegex, "")
                .replace(seedPrefixRegex, "")
                .replace(leadingPunctRegex, "")
                .trim()
            if (next == s) return@repeat
            s = next
        }
    } else {
        // Also strip seed prefix on right side (e.g. "#2 North Carolina")
        s = s.replace(seedPrefixRegex, "").replace(leadingPunctRegex, "").trim()
    }
    return s.replace(multiSpaceRegex, " ").trim()
}

private fun findTrailingKnownTeam(rawSide: String, leagueHint: String?): TeamRosterEntry? {
    val tokens = normalizeSportToken(rawSide).split(' ').filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return null
    for (len in minOf(4, tokens.size) downTo 1) {
        val candidate = tokens.subList(tokens.size - len, tokens.size).joinToString(" ")
        val matches = resolveTeams(candidate, leagueHint)
        if (matches.size == 1) return matches.first()
    }
    return null
}

private fun fallbackAbbrev(teamName: String): String {
    val cleaned =
        teamName
            .replace(nonAsciiAlnumSpaceRegex, " ")
            .trim()
            .split(multiSpaceRegex)
            .filter { it.isNotBlank() }
    if (cleaned.isEmpty()) return ""
    return when {
        cleaned.size == 1 -> cleaned.first().take(4).uppercase()
        cleaned.size == 2 -> {
            val first = cleaned[0]
            val second = cleaned[1]
            if (first.length <= 3) (first + second.take(1)).uppercase()
            else first.take(4).uppercase()
        }
        else -> cleaned.take(3).joinToString("") { it.take(1) }.uppercase()
    }
}

private fun resolveMatchupPair(
    rawLeft: String,
    rawRight: String,
    explicitLeague: String?,
    sportHint: String?,
    rawTitle: String,
): ParsedSportsMatchup? {
    val leftClean = stripNoiseSide(rawLeft, isLeft = true)
    val rightClean = stripNoiseSide(rawRight, isLeft = false)
    if (leftClean.length < 2 || rightClean.length < 2) return null

    // Reject obvious non-sports sentences
    if (leftClean.split(' ').size > 7 || rightClean.split(' ').size > 7) return null

    var leftMatches = resolveTeams(leftClean, explicitLeague)
    if (leftMatches.isEmpty()) {
        findTrailingKnownTeam(leftClean, explicitLeague)?.let { leftMatches = listOf(it) }
    }
    val rightMatches = resolveTeams(rightClean, explicitLeague)

    // Determine resolved league and entries
    val resolvedLeague: String
    val awayEntry: TeamRosterEntry?
    val homeEntry: TeamRosterEntry?

    if (explicitLeague != null) {
        resolvedLeague = explicitLeague
        awayEntry = leftMatches.firstOrNull { leaguesCompatible(it.league, explicitLeague) }
        homeEntry = rightMatches.firstOrNull { leaguesCompatible(it.league, explicitLeague) }
    } else {
        // Infer league from matching team rosters
        val commonLeagues =
            leftMatches
                .map { it.league }
                .filter { l -> rightMatches.any { leaguesCompatible(it.league, l) } }
        val inferredLeague =
            when {
                commonLeagues.isNotEmpty() -> {
                    val hintMatch = sportHint?.let { h -> commonLeagues.firstOrNull { it == h } }
                    if (hintMatch != null) hintMatch
                    else if (commonLeagues.all { isCollegeLeague(it) }) {
                        // College ambiguity: prefer NCAAM if basketball school pair like Duke/UNC, else NCAAF
                        val hasBasketballSchool =
                            (leftMatches + rightMatches).any { it.league == "NCAAM" }
                        if (hasBasketballSchool) "NCAAM" else "NCAAF"
                    } else {
                        commonLeagues.first()
                    }
                }
                leftMatches.size == 1 && rightMatches.isEmpty() -> leftMatches.first().league
                rightMatches.size == 1 && leftMatches.isEmpty() -> rightMatches.first().league
                leftMatches.isNotEmpty() && sportHint != null ->
                    leftMatches.firstOrNull { it.league == sportHint }?.league
                rightMatches.isNotEmpty() && sportHint != null ->
                    rightMatches.firstOrNull { it.league == sportHint }?.league
                else -> null
            } ?: return null

        resolvedLeague = inferredLeague
        awayEntry = leftMatches.firstOrNull { leaguesCompatible(it.league, resolvedLeague) }
        homeEntry = rightMatches.firstOrNull { leaguesCompatible(it.league, resolvedLeague) }
    }

    // Prevent false positives when neither side is a recognized team and there's no explicit league
    if (explicitLeague == null && awayEntry == null && homeEntry == null) return null

    val awayTeam = awayEntry?.canonical ?: leftClean
    val homeTeam = homeEntry?.canonical ?: rightClean
    val normAway = normalizeSportToken(awayTeam)
    val normHome = normalizeSportToken(homeTeam)
    if (normAway.isEmpty() || normHome.isEmpty() || normAway == normHome) return null

    val awayAbbrev = awayEntry?.abbrev ?: fallbackAbbrev(awayTeam)
    val homeAbbrev = homeEntry?.abbrev ?: fallbackAbbrev(homeTeam)

    val matchedFavs = buildList {
        for (fav in defaultFavoriteTeams) {
            if (!fav.league.equals(resolvedLeague, ignoreCase = true)) continue
            val awayHit = normalizeSportToken(awayTeam) in fav.aliases
            val homeHit = normalizeSportToken(homeTeam) in fav.aliases
            if (awayHit || homeHit) add(fav.canonical)
        }
    }

    return ParsedSportsMatchup(
        league = resolvedLeague,
        awayTeam = awayTeam,
        homeTeam = homeTeam,
        awayAbbrev = awayAbbrev,
        homeAbbrev = homeAbbrev,
        isFavoriteMatch = matchedFavs.isNotEmpty(),
        matchedFavoriteTeams = matchedFavs,
        rawTitle = rawTitle,
    )
}

private fun splitCandidateMatchup(candidate: String): Pair<String, String>? {
    val primary = primarySeparatorRegex.find(candidate)
    if (primary != null) {
        val left = candidate.substring(0, primary.range.first)
        val right = candidate.substring(primary.range.last + 1)
        return left to right
    }
    val atMatches = atSeparatorRegex.findAll(candidate).toList()
    for (m in atMatches.asReversed()) {
        val left = candidate.substring(0, m.range.first)
        val right = candidate.substring(m.range.last + 1)
        if (left.isNotBlank() && right.isNotBlank()) return left to right
    }
    return null
}

fun parseSportsMatchup(
    channelTitle: String,
    programTitle: String = "",
    programDescription: String = "",
    channelCategory: String = "",
): ParsedSportsMatchup? {
    // Reject non-game shows in channel or program title immediately
    if (channelTitle.isNotBlank() && nonGamePattern.containsMatchIn(channelTitle)) return null
    if (programTitle.isNotBlank() && nonGamePattern.containsMatchIn(programTitle)) return null

    val explicitLeague = detectExplicitLeague(channelTitle, programTitle, programDescription, channelCategory)
    val sportHint = detectSportHint(channelTitle, programTitle, programDescription, channelCategory)

    // Reject non-US-major sports / movies unless an explicit target league was found
    if (explicitLeague == null &&
        nonSportsLeaguePattern.containsMatchIn("$channelTitle $programTitle $channelCategory")
    ) {
        return null
    }

    val candidates = buildList {
        if (programTitle.isNotBlank()) add(programTitle.trim())
        if (channelTitle.isNotBlank()) add(channelTitle.trim())
        if (programDescription.isNotBlank() && !nonGamePattern.containsMatchIn(programDescription)) {
            add(programDescription.trim())
        }
    }

    for (candidate in candidates) {
        val split = splitCandidateMatchup(candidate) ?: continue
        val parsed = resolveMatchupPair(split.first, split.second, explicitLeague, sportHint, candidate)
        if (parsed != null) return parsed
    }
    return null
}

private fun matchTeamSignatures(match: Match): Set<String> {
    val sigs = mutableSetOf<String>()
    val league = match.league.takeIf { it.isNotBlank() }
    for (side in match.sides) {
        val resolved = resolveTeams(side.name, league).ifEmpty {
            if (side.short.isNotBlank()) resolveTeams(side.short, league) else emptyList()
        }
        if (resolved.isNotEmpty()) {
            resolved.forEach { sigs += normalizeSportToken(it.canonical) }
        } else {
            val norm = normalizeSportToken(side.name)
            if (norm.isNotEmpty()) sigs += norm
        }
    }
    return sigs
}

private fun sameMatchup(a: Match, b: Match): Boolean {
    if (a.league.isNotBlank() && b.league.isNotBlank() && !a.league.equals(b.league, ignoreCase = true)) {
        return false
    }
    val sigA = matchTeamSignatures(a)
    val sigB = matchTeamSignatures(b)
    if (sigA.size < 2 || sigB.size < 2) return false
    // Check that each side of A overlaps with sigB and vice versa
    val aSidesMatch = a.sides.all { side ->
        val league = a.league.takeIf { it.isNotBlank() }
        val keys = (resolveTeams(side.name, league).map { normalizeSportToken(it.canonical) } +
            normalizeSportToken(side.name)).toSet()
        keys.any { it in sigB }
    }
    val bSidesMatch = b.sides.all { side ->
        val league = b.league.takeIf { it.isNotBlank() }
        val keys = (resolveTeams(side.name, league).map { normalizeSportToken(it.canonical) } +
            normalizeSportToken(side.name)).toSet()
        keys.any { it in sigA }
    }
    return aSidesMatch && bSidesMatch
}

private fun matchStatePriority(match: Match): Int =
    when {
        match.live && match.close -> 0
        match.live -> 1
        match.state == "pre" -> 2
        else -> 3
    }

private val separatorChannelCheck = Regex("""^[#*=_\-\s]{3,}""")

fun enrichAndRankSportsMatches(
    espnMatches: List<Match>,
    channels: List<Item>,
    programs: Map<String, List<Program>>,
    nowMs: Long,
    prefs: Map<String, *>,
): List<Match> {
    data class LiveChannelGame(
        val parsed: ParsedSportsMatchup,
        val channel: Item,
        val program: Program?,
    )

    val detected = mutableListOf<LiveChannelGame>()
    for (channel in channels) {
        if (channel.url.isBlank() || separatorChannelCheck.containsMatchIn(channel.title.trim())) continue
        val currentProgram =
            if (channel.channel.isNotBlank()) {
                programs[channel.channel].orEmpty().firstOrNull { it.start <= nowMs && it.stop > nowMs }
            } else {
                null
            }
        val progTitle = currentProgram?.label ?: channel.now
        val category = listOf(channel.genre, currentProgram?.category.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val parsed =
            parseSportsMatchup(
                channelTitle = channel.title,
                programTitle = progTitle,
                programDescription = channel.description,
                channelCategory = category,
            ) ?: continue
        detected += LiveChannelGame(parsed, channel, currentProgram)
    }

    val enrichedExisting = espnMatches.toMutableList()
    val synthesizedByKey = linkedMapOf<String, MutableList<LiveChannelGame>>()

    for (entry in detected) {
        val p = entry.parsed
        val candidateMatch =
            Match(
                league = p.league,
                name = "${p.awayTeam} at ${p.homeTeam}",
                sides = listOf(Side(p.awayTeam, p.awayAbbrev), Side(p.homeTeam, p.homeAbbrev)),
                state = "in",
                detail = "LIVE",
                start = entry.program?.start ?: nowMs,
                networks = listOf(entry.channel.title),
            )
        val existingIdx = enrichedExisting.indexOfFirst { sameMatchup(it, candidateMatch) }
        if (existingIdx >= 0) {
            val existing = enrichedExisting[existingIdx]
            if (existing.live &&
                entry.channel.title.trim().length >= 2 &&
                entry.channel.title !in existing.networks &&
                matchGameChannels(existing, emptyList(), listOf(entry.channel)).isEmpty()
            ) {
                enrichedExisting[existingIdx] =
                    existing.copy(networks = (existing.networks + entry.channel.title).distinct())
            }
        } else {
            val pairSorted =
                listOf(normalizeSportToken(p.awayTeam), normalizeSportToken(p.homeTeam)).sorted()
            val key = "${p.league}|${pairSorted[0]}|${pairSorted[1]}"
            synthesizedByKey.getOrPut(key) { mutableListOf() }.add(entry)
        }
    }

    val synthesizedMatches =
        synthesizedByKey.values.map { group ->
            val first = group.first()
            val p = first.parsed
            val startMs = group.mapNotNull { it.program?.start }.minOrNull() ?: nowMs
            val channelTitles = group.map { it.channel.title }.filter { it.isNotBlank() }.distinct()
            Match(
                league = p.league,
                name = "${p.awayTeam} at ${p.homeTeam}",
                sides = listOf(Side(p.awayTeam, p.awayAbbrev), Side(p.homeTeam, p.homeAbbrev)),
                state = "in",
                detail = "LIVE",
                start = startMs,
                networks = channelTitles,
                eventId = "",
            )
        }

    return (enrichedExisting + synthesizedMatches).sortedWith(
        compareByDescending<Match> { isFavoriteMatch(it, prefs) }
            .thenBy { matchStatePriority(it) }
            .thenBy { it.start }
    )
}
