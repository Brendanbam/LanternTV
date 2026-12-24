package tv.lantern

import java.text.Normalizer
import java.util.Locale

data class ChannelFeedChoice(
    val channel: Item,
    val feedLabel: String,
    val feedBadge: String = "",
    val networkBadge: String = "",
    val score: Int = 0,
    val isBackup: Boolean = false,
)

data class GameChannelBinding(
    val primaryChannel: Item?,
    val feedOptions: List<ChannelFeedChoice>,
    val suggestedChannels: List<Item>,
) {
    val channels: List<Item>
        get() = feedOptions.map { it.channel }

    val feedLabels: Map<String, String>
        get() = feedOptions.associate { it.channel.id to it.feedLabel }
}

private val binderPunctuationRegex = Regex("""[^a-z0-9]+""")
private val binderSeparatorChannelRegex = Regex("""^[#*=_\-\s]{3,}""")
private val binderSportsExtraRegex =
    Regex(
        """(?i)\b(espn\+?|fs[12]|fox\s+sports|cbs\s+sports|cbssn|nbc\s+sports|nbcsn|nbcs[a-z]{1,3}|tsn\d*|rds|tva\s+sports|sportsnet|sn\s*(?:1|one|360|east|west|ontario|pacific)|nesn|msg|yes\s+network|bally\s+sports|fanduel\s+sports|bein\s+sports?|sky\s+sports|sec\s+network|secn|acc\s+network|accn|big\s+ten|btn|nba\s+tv|nbatv|nhl\s+network|nhln|nfl\s+network|nfln|mlb\s+network|mlbn|redzone|center\s+ice|league\s+pass|sunday\s+ticket|extra\s+innings|ppv)\b"""
    )

private val binderBackupRegex = Regex("""(?i)(?:\bbackup\b|\bbk\d*\b|\[bk\d*\]|\(bk\d*\)|\(backup\)|\[backup\])""")

private val binderNumberedSlotRegex =
    Regex("""(?i)\b(?:espn\s*(?:\+|plus)|peacock\s+ppv|paramount\s+ppv|max\s+ppv|dazn\s+us|nfl\s+live|nba\s+live(?:\s*\[km\])?|nhl\s+live|mlb\s+live|ncaaf|ncaam)\s*\d{1,4}\b""")

private val binderSpinOffRegex =
    Regex("""(?i)\b(?:cbsn|cbs\s+news|cbs\s+sports\s+hq|cbs\s+sports\s+golazo|fox\s+news|fox\s+business|fox\s+soul|fox\s+weather|fox\s+soccer|fox\s+deportes|nbc\s+news|nbc\s+lx|nbc\s+universo|nbc\s+golf|abc\s+localish|abc\s+news)\b""")

private val binderEspnSpinOffRegex =
    Regex("""(?i)\b(?:espn\s*\+|espn\s+plus|espn\s*2|espn\s+news|espnews|espn\s*u|espnu|espn\s+sec|espn\s+deportes|espn8|espn\s+play)\b""")

private val binderReplayStudioRegex =
    Regex("""(?i)\b(?:full\s+game|202[0-5]\s+(?:divisional|wk|week)|good\s+morning\s+football|football:\s*nfl\s+live|nfl\s+fantasy\s+live|nba\s+layup\s+lines|nba\s+tip[_\s]off|pat\s+mcafee)\b""")

private val binderLocalCallsignRegex = Regex("""\([WK][A-Z]{2,4}(?:-[A-Z0-9]+)?\)""")

private val binderKnownTeamCities =
    listOf(
        "detroit", "green bay", "chicago", "new york", "boston", "philadelphia", "dallas", "denver",
        "seattle", "houston", "miami", "atlanta", "baltimore", "pittsburgh", "tampa bay", "tampa",
        "minnesota", "san francisco", "los angeles", "kansas city", "buffalo", "cincinnati",
        "cleveland", "indianapolis", "jacksonville", "las vegas", "new orleans", "nashville",
        "phoenix", "portland", "sacramento", "orlando", "charlotte", "milwaukee", "memphis",
        "oklahoma city", "salt lake", "san antonio", "st louis", "columbus", "raleigh",
        "washington", "toronto", "montreal", "ottawa", "edmonton", "calgary", "vancouver", "winnipeg",
    )

private val binderLeagueChannelPatterns: Map<String, Regex> =
    mapOf(
        "NFL" to Regex("""(?i)\b(nfl|football|redzone|sunday\s+ticket|espn|fox|cbs|nbc|prime\s+video)\b"""),
        "NHL" to Regex("""(?i)\b(nhl|hockey|center\s+ice|espn\+|espn\s+plus|tnt|tbs|nesn|msg|sportsnet|tsn|rds|bally|fanduel)\b"""),
        "NBA" to Regex("""(?i)\b(nba|basketball|league\s+pass|nbatv|nba\s+tv|espn|tnt|abc|msg|yes|bally|fanduel|spectrum\s+sports)\b"""),
        "MLB" to Regex("""(?i)\b(mlb|baseball|extra\s+innings|mlbn|mlb\s+network|espn|fox|fs1|tbs|nesn|yes|sny|masn|marquee|bally|fanduel)\b"""),
        "NCAAF" to Regex("""(?i)\b(ncaaf|cfb|college\s+football|ncaa\s+football|espn|espn2|espnu|espn\+|secn|sec\s+network|accn|acc\s+network|btn|big\s+ten|cbssn|fs1|fox|cbs|nbc|abc)\b"""),
        "NCAAM" to Regex("""(?i)\b(ncaam|ncaab|cbb|college\s+basketball|ncaa\s+basketball|march\s+madness|espn|espn2|espnu|espn\+|secn|accn|btn|cbssn|fs1|tbs|tnt|cbs|trutv)\b"""),
    )

private val binderGenericNicknames =
    setOf(
        "heat", "wild", "jazz", "nets", "jets", "reds", "suns", "kings", "bears", "magic",
        "stars", "blues", "flames", "wings", "spurs", "bulls", "hawks", "bucks", "lions",
        "rams", "colts", "browns", "giants", "rockets", "thunder",
    )

private val binderMultiWordNicknames =
    listOf(
        "blue jackets",
        "red wings",
        "maple leafs",
        "golden knights",
        "red sox",
        "white sox",
        "blue jays",
        "trail blazers",
        "blue devils",
        "tar heels",
        "crimson tide",
        "fighting illini",
        "nittany lions",
        "red storm",
        "golden eagles",
        "yellow jackets",
        "fighting irish",
    )

private val binderIndexStopWords =
    setOf("the", "and", "for", "with", "from", "live", "game", "vs", "at", "hd", "fhd", "uhd", "sd", "tv")

private val binderEspnPlusNumRegex = Regex("""(?i)\bespn\s*(?:\+|plus)\s*(\d{1,4})?\b""")
private val binderCenterIceNumRegex = Regex("""(?i)\b(?:nhl\s+)?center\s+ice\s*(\d{1,4})?\b""")
private val binderLeaguePassNumRegex = Regex("""(?i)\b(?:nba\s+)?league\s+pass\s*(\d{1,4})?\b""")
private val binderSundayTicketNumRegex = Regex("""(?i)\b(?:nfl\s+)?sunday\s+ticket\s*(\d{1,4})?\b""")
private val binderExtraInningsNumRegex = Regex("""(?i)\b(?:mlb\s+)?extra\s+innings\s*(\d{1,4})?\b""")
private val binderTsnNumRegex = Regex("""(?i)\btsn\s*([1-5])?\b""")
private val binderSportsnetRegex = Regex("""(?i)\b(?:sportsnet|sn)\s*(one|1|360|east|west|ontario|pacific|w|e|o|p)?\b""")
private val binderRdsRegex = Regex("""(?i)\brds(?:\s*(2|info))?\b""")
private val binderHomeFeedTagRegex = Regex("""(?i)(?:\bhome\s+feed\b|\(home\)|\[home\]|\(h\)|\[h\])""")
private val binderAwayFeedTagRegex = Regex("""(?i)(?:\baway\s+feed\b|\bvisitor\s+feed\b|\(away\)|\[away\]|\(a\)|\[a\])""")
private val binderVsSplitRegex = Regex("""(?i)\s+(?:vs\.?|v\.?)\s+""")

private val binderNationalBrands =
    setOf(
        "espn", "fs1", "fs2", "cbs_sports", "nbc_sports", "nfl_network", "nba_tv",
        "nhl_network", "mlb_network", "btn", "sec_network", "acc_network",
        "cbs", "nbc", "abc", "fox", "tnt", "tbs", "usa_network", "trutv",
    )

private val binderRsnTeamHints: List<Pair<Regex, Set<String>>> =
    listOf(
        Regex("""(?i)\bdetroit\s+sportsnet\b""") to setOf("red wings", "pistons", "tigers"),
        Regex("""(?i)\b(?:chicago\s+sports\s+network|chsn)\b""") to setOf("blackhawks", "bulls", "white sox"),
        Regex("""(?i)\bspace\s+city\s+home\s+network\b""") to setOf("rockets", "astros"),
        Regex("""(?i)\bmarquee\s+sports\s+network\b""") to setOf("cubs"),
        Regex("""(?i)\baltitude\s+sports\b""") to setOf("avalanche", "nuggets"),
        Regex("""(?i)\b(?:sportsnet\s+new\s+york|sny)\b""") to setOf("mets"),
        Regex("""(?i)\byes\s+network\b""") to setOf("yankees", "nets"),
        Regex("""(?i)\bmsg\b""") to setOf("knicks", "rangers", "islanders", "devils", "sabres"),
        Regex("""(?i)\bnesn\b""") to setOf("bruins", "red sox"),
        Regex("""(?i)\brds\b""") to setOf("canadiens"),
        Regex("""(?i)\b(?:nbc\s+sports\s+california|nbcs\s*ca|nbcsca)\b""") to setOf("sharks", "kings"),
        Regex("""(?i)\b(?:nbc\s+sports\s+bay\s+area|nbcs\s*ba|nbcsba)\b""") to setOf("warriors", "giants", "sharks"),
        Regex("""(?i)\b(?:nbc\s+sports\s+boston|nbcs\s*b|nbcsb)\b""") to setOf("celtics"),
        Regex("""(?i)\b(?:nbc\s+sports\s+philadelphia|nbcs\s*p|nbcsp)\b""") to setOf("76ers", "sixers", "flyers", "phillies"),
        Regex("""(?i)\b(?:nbc\s+sports\s+chicago|nbcs\s*ch|nbcsch)\b""") to setOf("bulls", "blackhawks", "white sox"),
        Regex("""(?i)\bmsg\b""") to setOf("rangers", "knicks", "islanders", "devils", "sabres"),
        Regex("""(?i)\byes(?:\s+network)?\b""") to setOf("yankees", "nets"),
        Regex("""(?i)\bsny\b""") to setOf("mets"),
        Regex("""(?i)\bmasn\b""") to setOf("orioles", "nationals"),
        Regex("""(?i)\bmarquee\b""") to setOf("cubs"),
        Regex("""(?i)\b(?:spectrum\s+sports|spsn)\b""") to setOf("lakers"),
        Regex("""(?i)\baltitude\b""") to setOf("avalanche", "nuggets"),
    )

private val binderCombiningMarksRegex = Regex("""[\u0300-\u036F]+""")

private fun binderWords(s: String): String {
    val ascii =
        if (s.any { it.code > 127 }) {
            binderCombiningMarksRegex.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")
        } else {
            s
        }
    return " " + ascii.lowercase(Locale.ROOT).replace(binderPunctuationRegex, " ").trim() + " "
}

private fun binderTokens(paddedWords: String, minLen: Int = 2): List<String> =
    paddedWords
        .trim()
        .split(' ')
        .filter { it.length >= minLen }
        .distinct()

private fun binderNetworkAliases(network: String): List<String> {
    val norm = network.trim().uppercase(Locale.ROOT)
    val aliases =
        when (norm) {
            "ESPN+" -> listOf("espn+", "espn plus")
            "CBSSN" -> listOf("cbssn", "cbs sports network", "cbs sports")
            "FS1" -> listOf("fs1", "fox sports 1")
            "FS2" -> listOf("fs2", "fox sports 2")
            "NBA TV", "NBATV" -> listOf("nba tv", "nbatv")
            "NHL NETWORK", "NHLN" -> listOf("nhl network", "nhln")
            "NFL NETWORK", "NFLN" -> listOf("nfl network", "nfln")
            "MLB NETWORK", "MLBN" -> listOf("mlb network", "mlbn")
            "SECN" -> listOf("sec network", "secn")
            "ACCN" -> listOf("acc network", "accn")
            "BTN" -> listOf("big ten network", "big ten", "btn")
            "NBCSCA" -> listOf("nbc sports california", "nbcs california", "nbcs ca", "nbcsca")
            "NBCSBA" -> listOf("nbc sports bay area", "nbcs bay area", "nbcsba")
            "NBCSB" -> listOf("nbc sports boston", "nbcs boston", "nbcsb")
            "NBCSP" -> listOf("nbc sports philadelphia", "nbcs philadelphia", "nbcsp")
            "NBCSW" -> listOf("nbc sports washington", "nbcs washington", "nbcsw")
            "NBCSCH" -> listOf("nbc sports chicago", "nbcs chicago", "nbcsch")
            "SN", "SN1", "SNW", "SNO", "SNP", "SNE" -> return listOf("sportsnet")
            "SPECTRUM SPORTSNET", "SPSN" -> listOf("spectrum sports", "spectrum sportsnet")
            "FDSN", "BALLY" -> listOf("detroit sportsnet", "fanduel sports", "bally sports")
            "YES" -> return listOf("yes network")
            "USA" -> return listOf("usa network")
            else -> emptyList()
        }
    val rawWord = network.trim().lowercase(Locale.ROOT)
    return (aliases + listOfNotNull(rawWord.takeIf { it.length >= 2 })).distinct()
}

private fun binderNetworkFamilyTokens(network: String): List<String> {
    val norm = network.trim().uppercase(Locale.ROOT)
    return when {
        norm.startsWith("ESPN") -> listOf("espn")
        norm in setOf("FS1", "FS2", "FOX") -> listOf("fox", "fs1", "fs2")
        norm in setOf("CBSSN", "CBS") -> listOf("cbs", "cbssn")
        norm.startsWith("NBCS") || norm == "NBC" -> listOf("nbc", "nbcsn")
        norm.startsWith("SN") || norm.startsWith("SPORTSNET") -> listOf("sportsnet")
        norm.startsWith("TSN") -> listOf("tsn")
        norm in setOf("NHLN", "NHL NETWORK") -> listOf("nhl")
        norm in setOf("NBATV", "NBA TV") -> listOf("nba")
        norm in setOf("NFLN", "NFL NETWORK") -> listOf("nfl")
        norm in setOf("MLBN", "MLB NETWORK") -> listOf("mlb")
        norm in setOf("FDSN", "BALLY") -> listOf("fanduel", "bally")
        else -> binderTokens(binderWords(network), minLen = 3)
    }
}

private fun teamFeedShortName(side: Side): String {
    val raw = side.name.trim()
    if (raw.isEmpty()) return side.short.trim()
    val lower = raw.lowercase(Locale.ROOT)
    for (multi in binderMultiWordNicknames) {
        if (lower.endsWith(" $multi") || lower == multi) {
            return raw.substring(raw.length - multi.length).trim()
        }
    }
    val lastWord = raw.substringAfterLast(' ').trim()
    if (lastWord.lowercase(Locale.ROOT) in setOf("club", "fc", "sc", "united", "city")) {
        val firstWord = raw.substringBefore(' ').trim()
        if (firstWord.length >= 3) return firstWord
    }
    return if (lastWord.length >= 3) lastWord else raw
}

private fun sideMatchTerms(side: Side, allowGenericSingle: Boolean): List<String> {
    if (side.name.isBlank() || side.name.equals("null", true)) return emptyList()
    val full = binderWords(side.name).trim()
    if (full.length <= 3 || full == "null") return emptyList()
    val multi =
        binderMultiWordNicknames.firstOrNull { m ->
            full == m || full.endsWith(" $m")
        }
    val nick =
        full.substringAfterLast(' ').takeIf {
            it.length >= 4 && (allowGenericSingle || it !in binderGenericNicknames)
        }
    return listOfNotNull(full, multi, nick).distinct()
}

private fun computeQualityScore(titleWords: String): Int {
    var score = 0
    if (" 4k " in titleWords || " uhd " in titleWords || " 2160p " in titleWords) score += 30
    else if (" fhd " in titleWords || " 1080p " in titleWords) score += 15
    else if (" hd " in titleWords || " 720p " in titleWords) score += 8
    if (" east " in titleWords) score += 10
    if (" sd " in titleWords) score -= 20
    return score
}

private fun computeSportsProminence(titleWords: String, isSports: Boolean): Int {
    if (!isSports) return 0
    var score = 10
    val majorTerms =
        listOf(
            "espn", "tnt", "tbs", "fs1", "fs2", "fox", "cbs", "nbc", "abc",
            "sportsnet", "tsn", "nhl", "nba", "nfl", "mlb", "nesn", "msg",
        )
    for (term in majorTerms) {
        if (" $term " in titleWords) {
            score += 25
            break
        }
    }
    return score
}

/**
 * Pre-indexed channel and live-EPG lookup for O(1)/bounded sports channel binding
 * during Compose scrolling and instant smart fallback discovery.
 */
class SportsChannelIndex(
    channels: List<Item>,
    liveAirings: List<Airing> = emptyList(),
) {
    private class IndexedChannel(
        val item: Item,
        val titleWords: String,
        val nowWords: String,
        val metaWords: String,
        val hasEspnPlus: Boolean,
        val isSports: Boolean,
        val matchedLeagues: Set<String>,
        val isBackup: Boolean,
        val qualityScore: Int,
        val prominenceScore: Int,
    )

    private val validById = LinkedHashMap<String, IndexedChannel>()
    private val byTitleToken = HashMap<String, MutableList<IndexedChannel>>()
    private val byTitleOrNowToken = HashMap<String, MutableList<IndexedChannel>>()
    private val leagueBuckets = HashMap<String, MutableList<IndexedChannel>>()
    private val familyBuckets = HashMap<String, MutableList<IndexedChannel>>()
    private val topSportsChannels: List<IndexedChannel>
    private val demoSportsOne: IndexedChannel?

    private val airingsByWord = HashMap<String, MutableList<Airing>>()
    private val demoSportsOneAirings = mutableListOf<Airing>()

    init {
        var foundDemo: IndexedChannel? = null
        val allSports = mutableListOf<IndexedChannel>()

        for (c in channels) {
            if (c.url.isBlank() || isDecorativeSeparatorTitle(c.title) || isIdleEventSlotTitle(c.title)) continue
            if (c.id in validById) continue

            val titleWords = binderWords(c.title)
            val nowWords = if (c.now.isBlank()) " " else binderWords(c.now)
            val metaRaw = buildString {
                append(c.title)
                if (c.genre.isNotBlank()) {
                    append(' ')
                    append(c.genre)
                }
                if (c.now.isNotBlank()) {
                    append(' ')
                    append(c.now)
                }
            }
            val metaWords = if (c.genre.isBlank() && c.now.isBlank()) titleWords else binderWords(metaRaw)
            val hasEspnPlus = c.title.contains("espn+", ignoreCase = true) || " espn plus " in titleWords
            val isSports =
                sportsPattern.containsMatchIn(metaRaw) ||
                    binderSportsExtraRegex.containsMatchIn(metaRaw)
            val isBackup = binderBackupRegex.containsMatchIn(c.title)
            val qualityScore = computeQualityScore(titleWords)
            val prominenceScore = computeSportsProminence(titleWords, isSports)

            val matchedLeagues =
                if (!isSports) emptySet()
                else {
                    buildSet {
                        for ((league, pattern) in binderLeagueChannelPatterns) {
                            if (pattern.containsMatchIn(metaRaw)) add(league)
                        }
                    }
                }

            val indexed =
                IndexedChannel(
                    item = c,
                    titleWords = titleWords,
                    nowWords = nowWords,
                    metaWords = metaWords,
                    hasEspnPlus = hasEspnPlus,
                    isSports = isSports,
                    matchedLeagues = matchedLeagues,
                    isBackup = isBackup,
                    qualityScore = qualityScore,
                    prominenceScore = prominenceScore,
                )
            validById[c.id] = indexed
            if (c.title == "Sports One" && foundDemo == null) {
                foundDemo = indexed
            }

            val titleToks = binderTokens(titleWords, minLen = 2)
            for (tok in titleToks) {
                byTitleToken.getOrPut(tok) { mutableListOf() }.add(indexed)
                byTitleOrNowToken.getOrPut(tok) { mutableListOf() }.add(indexed)
            }
            if (hasEspnPlus) {
                byTitleToken.getOrPut("espn+") { mutableListOf() }.add(indexed)
            }
            if (c.now.isNotBlank()) {
                for (tok in binderTokens(nowWords, minLen = 3)) {
                    if (tok !in titleToks) {
                        byTitleOrNowToken.getOrPut(tok) { mutableListOf() }.add(indexed)
                    }
                }
            }

            if (isSports) {
                allSports.add(indexed)
                for (league in matchedLeagues) {
                    leagueBuckets.getOrPut(league) { mutableListOf() }.add(indexed)
                }
                for (familyTok in titleToks) {
                    if (familyTok.length >= 3 && familyTok !in binderIndexStopWords) {
                        familyBuckets.getOrPut(familyTok) { mutableListOf() }.add(indexed)
                    }
                }
            }
        }

        demoSportsOne = foundDemo

        val sportsComparator =
            compareByDescending<IndexedChannel> {
                it.prominenceScore + it.qualityScore - (if (it.isBackup) 30 else 0)
            }.thenBy { it.item.title }

        allSports.sortWith(sportsComparator)
        topSportsChannels = allSports.take(80)

        for ((_, list) in leagueBuckets) {
            list.sortWith(sportsComparator)
            if (list.size > 40) list.subList(40, list.size).clear()
        }
        for ((_, list) in familyBuckets) {
            list.sortWith(sportsComparator)
            if (list.size > 25) list.subList(25, list.size).clear()
        }

        for (airing in liveAirings) {
            if (airing.channel.id !in validById) continue
            if (airing.channel.title == "Sports One") {
                demoSportsOneAirings.add(airing)
            }
            val labelWords = binderWords(airing.program.label)
            for (tok in binderTokens(labelWords, minLen = 3)) {
                if (tok !in binderIndexStopWords) {
                    airingsByWord.getOrPut(tok) { mutableListOf() }.add(airing)
                }
            }
        }
    }

    private data class CandidateMatch(
        val indexed: IndexedChannel,
        val tierScore: Int,
        val airing: Airing? = null,
    )

    private fun lookupSmallestTitleOrNowBucket(terms: List<String>): List<IndexedChannel> {
        var best: List<IndexedChannel>? = null
        for (term in terms) {
            val toks =
                term.split(' ').filter { it.length >= 3 && it !in binderIndexStopWords }.ifEmpty {
                    term.split(' ').filter { it.length >= 2 }
                }
            // Every match for `term` contains all of `toks`, so the smallest token bucket is a safe superset.
            var smallestForTerm: List<IndexedChannel>? = null
            for (tok in toks) {
                val bucket = byTitleOrNowToken[tok] ?: emptyList()
                if (smallestForTerm == null || bucket.size < smallestForTerm.size) {
                    smallestForTerm = bucket
                }
            }
            if (smallestForTerm != null && (best == null || smallestForTerm.size > best.size)) {
                best = smallestForTerm
            }
        }
        return best ?: emptyList()
    }

    private fun candidatesForTeamTerms(terms: List<String>): List<IndexedChannel> {
        if (terms.isEmpty()) return emptyList()
        if (terms.size == 1) return lookupSmallestTitleOrNowBucket(terms)
        val seen = HashSet<String>()
        val result = mutableListOf<IndexedChannel>()
        for (term in terms) {
            val toks =
                term.split(' ').filter { it.length >= 3 && it !in binderIndexStopWords }.ifEmpty {
                    term.split(' ').filter { it.length >= 2 }
                }
            var smallest: List<IndexedChannel>? = null
            for (tok in toks) {
                val bucket = byTitleOrNowToken[tok] ?: emptyList()
                if (smallest == null || bucket.size < smallest.size) {
                    smallest = bucket
                }
            }
            if (smallest != null) {
                for (ch in smallest) {
                    if (seen.add(ch.item.id)) result.add(ch)
                }
            }
        }
        return result
    }

    fun bind(game: Match): GameChannelBinding {
        val candidates = LinkedHashMap<String, CandidateMatch>()

        fun recordCandidate(ch: IndexedChannel, tierScore: Int, airing: Airing? = null) {
            val existing = candidates[ch.item.id]
            if (existing == null || tierScore > existing.tierScore || (existing.airing == null && airing != null)) {
                candidates[ch.item.id] = CandidateMatch(ch, maxOf(tierScore, existing?.tierScore ?: 0), airing ?: existing?.airing)
            }
        }

        // 1. Exact live EPG match via inverted airing index
        if (game.live) {
            if (game.league == "Demo") {
                for (air in demoSportsOneAirings) {
                    validById[air.channel.id]?.let { recordCandidate(it, 400, air) }
                }
                if (demoSportsOne != null && demoSportsOneAirings.isEmpty()) {
                    recordCandidate(demoSportsOne, 400, null)
                }
            }
            if (game.sides.size == 2) {
                val side0Terms = sideMatchTerms(game.sides[0], allowGenericSingle = true)
                val side1Terms = sideMatchTerms(game.sides[1], allowGenericSingle = true)
                val allSeedWords =
                    (side0Terms + side1Terms)
                        .flatMap { it.split(' ') }
                        .filter { it.length >= 4 && it !in binderIndexStopWords }
                        .distinct()
                var smallestAiringBucket: List<Airing>? = null
                for (w in allSeedWords) {
                    val bucket = airingsByWord[w] ?: emptyList()
                    if (smallestAiringBucket == null || bucket.size < smallestAiringBucket.size) {
                        smallestAiringBucket = bucket
                    }
                }
                if (smallestAiringBucket != null) {
                    for (air in smallestAiringBucket) {
                        if (verified(game, air)) {
                            validById[air.channel.id]?.let { recordCandidate(it, 400, air) }
                        }
                    }
                }
            }
        }

        // 2. Both teams appear in channel title or channel.now
        val twoSideTerms = game.sides.map { sideMatchTerms(it, allowGenericSingle = true) }.filter { it.isNotEmpty() }
        if (twoSideTerms.size == 2) {
            val pool0 = candidatesForTeamTerms(twoSideTerms[0])
            val pool1 = candidatesForTeamTerms(twoSideTerms[1])
            val smallerPool = if (pool0.size <= pool1.size) pool0 else pool1
            for (ch in smallerPool) {
                if (binderReplayStudioRegex.containsMatchIn(ch.item.title)) continue
                val text = if (ch.nowWords.length <= 1) ch.titleWords else "${ch.titleWords}${ch.nowWords}"
                if (twoSideTerms.all { terms -> terms.any { t -> " $t " in text } }) {
                    recordCandidate(ch, 300)
                }
            }
        }

        // 3. Single team on a sports/league channel (excluding generic nicknames)
        val distinctiveTeams = game.sides.map { sideMatchTerms(it, allowGenericSingle = false) }.filter { it.isNotEmpty() }
        if (distinctiveTeams.isNotEmpty()) {
            val leagueWord = binderWords(game.league).trim()
            for (terms in distinctiveTeams) {
                for (ch in candidatesForTeamTerms(terms)) {
                    if (binderReplayStudioRegex.containsMatchIn(ch.item.title)) continue
                    val isLeagueOrSports =
                        ch.isSports || (leagueWord.length >= 2 && " $leagueWord " in ch.metaWords)
                    if (!isLeagueOrSports) continue
                    val text = if (ch.nowWords.length <= 1) ch.titleWords else "${ch.titleWords}${ch.nowWords}"
                    if (terms.any { t -> " $t " in text }) {
                        recordCandidate(ch, 200)
                    }
                }
            }
        }

        // 4. Broadcast network aliases
        val aliases = game.networks.flatMap(::binderNetworkAliases).distinct()
        for (alias in aliases) {
            if (alias == "espn+") {
                val espnPlusBucket = byTitleToken["espn+"]
                if (espnPlusBucket != null) {
                    for (ch in espnPlusBucket) {
                        if (ch.hasEspnPlus && !binderNumberedSlotRegex.containsMatchIn(ch.item.title)) recordCandidate(ch, 100)
                    }
                }
                val plusBucket = byTitleToken["plus"]
                if (plusBucket != null) {
                    for (ch in plusBucket) {
                        if (" espn plus " in ch.titleWords && !binderNumberedSlotRegex.containsMatchIn(ch.item.title)) recordCandidate(ch, 100)
                    }
                }
            } else {
                val aliasNorm = binderWords(alias).trim()
                if (aliasNorm.isEmpty()) continue
                val keyWord =
                    aliasNorm.split(' ').filter { it.length >= 2 }.maxByOrNull { it.length } ?: continue
                val bucket = byTitleToken[keyWord] ?: continue
                for (ch in bucket) {
                    if (binderNumberedSlotRegex.containsMatchIn(ch.item.title)) continue
                    if (binderSpinOffRegex.containsMatchIn(ch.item.title)) continue
                    if ((aliasNorm == "espn" || aliasNorm == "espn 1") && binderEspnSpinOffRegex.containsMatchIn(ch.item.title)) continue
                    if (" $aliasNorm " in ch.titleWords) {
                        recordCandidate(ch, 100)
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            val fallback = buildSuggestedChannels(game)
            return GameChannelBinding(
                primaryChannel = null,
                feedOptions = emptyList(),
                suggestedChannels = fallback,
            )
        }

        val feedChoices =
            candidates.values
                .map { cand -> buildFeedChoice(game, cand) }
                .sortedWith(
                    compareBy<ChannelFeedChoice> { it.isBackup }
                        .thenByDescending { it.score }
                        .thenBy { it.feedLabel }
                )

        return GameChannelBinding(
            primaryChannel = feedChoices.firstOrNull()?.channel,
            feedOptions = feedChoices,
            suggestedChannels = emptyList(),
        )
    }

    private fun buildSuggestedChannels(game: Match): List<Item> {
        val normLeague = game.league.trim().uppercase(Locale.ROOT)
        val familyTokens = game.networks.flatMap(::binderNetworkFamilyTokens).distinct()
        val scored = LinkedHashMap<String, Pair<IndexedChannel, Int>>()

        fun consider(ch: IndexedChannel, bonus: Int) {
            val base =
                ch.prominenceScore +
                    ch.qualityScore +
                    (if (normLeague in ch.matchedLeagues) 100 else 0) -
                    (if (ch.isBackup) 30 else 0) +
                    bonus
            val prev = scored[ch.item.id]
            if (prev == null || base > prev.second) {
                scored[ch.item.id] = ch to base
            }
        }

        leagueBuckets[normLeague]?.forEach { ch -> consider(ch, 20) }
        for (fam in familyTokens) {
            familyBuckets[fam]?.forEach { ch -> consider(ch, 70) }
        }
        topSportsChannels.forEach { ch -> consider(ch, 0) }

        return scored.values
            .sortedWith(
                compareByDescending<Pair<IndexedChannel, Int>> { it.second }
                    .thenBy { it.first.item.title }
            )
            .take(24)
            .map { it.first.item }
    }

    private fun buildFeedChoice(game: Match, candidate: CandidateMatch): ChannelFeedChoice {
        val ch = candidate.indexed.item
        val cleaned = ChannelCleaner.cleanChannel(ch)
        val networkBadge = extractNetworkBadge(ch.title, cleaned)
        val feedBadge = extractFeedBadge(game, candidate.indexed, candidate.airing, cleaned)

        val rawLabel =
            when {
                feedBadge.isNotBlank() && networkBadge.isNotBlank() && !feedBadge.equals(networkBadge, true) ->
                    "$feedBadge · $networkBadge"
                networkBadge.isNotBlank() -> networkBadge
                feedBadge.isNotBlank() -> feedBadge
                else -> cleaned.displayTitle.ifBlank { ch.title.trim() }
            }
        val finalLabel =
            if (candidate.indexed.isBackup && !rawLabel.contains("Backup", ignoreCase = true)) {
                "$rawLabel · Backup"
            } else {
                rawLabel
            }

        val isSpanish = isSpanishOrAlternateFeed(ch.title)
        val hasLocalCallsign = binderLocalCallsignRegex.containsMatchIn(ch.title)
        val gameCities =
            game.sides.mapNotNull { side ->
                val w = binderWords(side.name)
                binderKnownTeamCities.firstOrNull { city -> " $city " in w }
            }
        val matchesTeamCity =
            hasLocalCallsign && gameCities.any { city -> " $city " in candidate.indexed.titleWords }
        val isNationalFeed = !hasLocalCallsign && candidate.tierScore == 100
        val cityOrNationalBonus =
            when {
                matchesTeamCity -> 75
                isNationalFeed -> 60
                hasLocalCallsign -> -45
                else -> 0
            }
        val penalty = (if (candidate.indexed.isBackup) 90 else 0) + (if (isSpanish) 120 else 0)
        val totalScore =
            candidate.tierScore +
                candidate.indexed.qualityScore +
                (if (feedBadge.endsWith("Feed") && feedBadge != "Live Feed" && feedBadge != "National Feed") 15 else 0) +
                (if (networkBadge.isNotBlank()) 5 else 0) +
                cityOrNationalBonus -
                penalty

        return ChannelFeedChoice(
            channel = ch,
            feedLabel = finalLabel,
            feedBadge = feedBadge,
            networkBadge = networkBadge,
            score = totalScore,
            isBackup = candidate.indexed.isBackup,
        )
    }

    private fun extractNetworkBadge(rawTitle: String, cleaned: CleanedChannel): String {
        binderEspnPlusNumRegex.find(rawTitle)?.let { m ->
            val num = m.groupValues[1]
            return if (num.isNotBlank()) "ESPN+ $num" else "ESPN+"
        }
        binderCenterIceNumRegex.find(rawTitle)?.let { m ->
            val num = m.groupValues[1]
            return if (num.isNotBlank()) "Center Ice $num" else "Center Ice"
        }
        binderLeaguePassNumRegex.find(rawTitle)?.let { m ->
            val num = m.groupValues[1]
            return if (num.isNotBlank()) "League Pass $num" else "League Pass"
        }
        binderSundayTicketNumRegex.find(rawTitle)?.let { m ->
            val num = m.groupValues[1]
            return if (num.isNotBlank()) "Sunday Ticket $num" else "Sunday Ticket"
        }
        binderExtraInningsNumRegex.find(rawTitle)?.let { m ->
            val num = m.groupValues[1]
            return if (num.isNotBlank()) "Extra Innings $num" else "Extra Innings"
        }
        binderTsnNumRegex.find(rawTitle)?.let { m ->
            val num = m.groupValues[1]
            return if (num.isNotBlank()) "TSN$num" else "TSN"
        }
        binderSportsnetRegex.find(rawTitle)?.let { m ->
            val suffix = m.groupValues[1].trim()
            return if (suffix.isNotBlank()) {
                val pretty =
                    when (suffix.uppercase(Locale.ROOT)) {
                        "1", "ONE" -> "One"
                        "W" -> "West"
                        "E" -> "East"
                        "O" -> "Ontario"
                        "P" -> "Pacific"
                        else -> suffix.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }
                    }
                "Sportsnet $pretty"
            } else {
                "Sportsnet"
            }
        }
        binderRdsRegex.find(rawTitle)?.let { m ->
            val suffix = m.groupValues[1]
            return if (suffix.isNotBlank()) "RDS ${suffix.uppercase(Locale.ROOT)}" else "RDS"
        }

        val baseTitle = cleaned.displayTitle.substringBefore(':').trim()
        val brand = cleaned.brandInfo ?: ChannelBrandCatalog.match(baseTitle)
        if (brand != null) {
            return when (brand.canonicalKey) {
                "espn" -> if (baseTitle.contains("2")) "ESPN2" else if (baseTitle.contains("U", false) && baseTitle.uppercase(Locale.ROOT).contains("ESPNU")) "ESPNU" else "ESPN"
                "fs1" -> "FS1"
                "fs2" -> "FS2"
                "cbs_sports" -> "CBS Sports"
                "nbc_sports" -> baseTitle.ifBlank { "NBC Sports" }
                "nfl_network" -> if ("redzone" in baseTitle.lowercase(Locale.ROOT)) "NFL RedZone" else "NFL Network"
                "nba_tv" -> "NBA TV"
                "nhl_network" -> "NHL Network"
                "mlb_network" -> "MLB Network"
                "btn" -> "Big Ten Network"
                "sec_network" -> "SEC Network"
                "acc_network" -> "ACC Network"
                "yes_network" -> "YES Network"
                "usa_network" -> "USA Network"
                "bally_sports" -> baseTitle.ifBlank { "Bally Sports" }
                "fanduel_sports" -> baseTitle.ifBlank { "FanDuel Sports" }
                "sky_sports" -> baseTitle.ifBlank { "Sky Sports" }
                "bein_sports" -> "beIN Sports"
                else -> brand.monogram
            }
        }
        return baseTitle.ifBlank { cleaned.displayTitle }
    }

    private fun extractFeedBadge(
        game: Match,
        ch: IndexedChannel,
        airing: Airing?,
        cleaned: CleanedChannel,
    ): String {
        val rawCombined =
            listOfNotNull(
                ch.item.title,
                ch.item.now.takeIf { it.isNotBlank() },
                airing?.program?.label?.takeIf { it.isNotBlank() },
            ).joinToString(" ")

        // 1. Explicit "<Team> Feed" or explicit Home / Away tag
        val sideShortNames = game.sides.map { it to teamFeedShortName(it) }
        val sideTerms = game.sides.map { it to sideMatchTerms(it, allowGenericSingle = true) }

        for ((_, short) in sideShortNames) {
            if (short.isNotBlank() && Regex("""(?i)\b${Regex.escape(short)}\s+(?:feed|broadcast|stream)\b""").containsMatchIn(rawCombined)) {
                return "$short Feed"
            }
        }
        if (binderHomeFeedTagRegex.containsMatchIn(rawCombined)) {
            val homeSide = if (" at " in game.name.lowercase(Locale.ROOT)) game.sides.getOrNull(1) else null
            val short = homeSide?.let(::teamFeedShortName).orEmpty()
            return if (short.isNotBlank()) "$short Feed" else "Home Feed"
        }
        if (binderAwayFeedTagRegex.containsMatchIn(rawCombined)) {
            val awaySide = if (" at " in game.name.lowercase(Locale.ROOT)) game.sides.getOrNull(0) else null
            val short = awaySide?.let(::teamFeedShortName).orEmpty()
            return if (short.isNotBlank()) "$short Feed" else "Away Feed"
        }

        // 2. Single-team match in title or dual-team "Team A vs Team B" ordering on package feeds
        val titleHits =
            sideTerms.mapNotNull { (side, terms) ->
                val hitPos =
                    terms
                        .mapNotNull { t ->
                            val idx = ch.titleWords.indexOf(" $t ")
                            if (idx >= 0) idx else null
                        }
                        .minOrNull()
                hitPos?.let { side to it }
            }

        if (titleHits.size == 1) {
            val short = teamFeedShortName(titleHits.first().first)
            if (short.isNotBlank()) return "$short Feed"
        }

        if (titleHits.size == 2) {
            val brandKey = cleaned.brandInfo?.canonicalKey
            val isPackageFeed =
                ch.hasEspnPlus ||
                    binderCenterIceNumRegex.containsMatchIn(ch.item.title) ||
                    binderLeaguePassNumRegex.containsMatchIn(ch.item.title) ||
                    binderSundayTicketNumRegex.containsMatchIn(ch.item.title) ||
                    binderExtraInningsNumRegex.containsMatchIn(ch.item.title) ||
                    brandKey !in binderNationalBrands
            if (isPackageFeed && binderVsSplitRegex.containsMatchIn(ch.item.title)) {
                val firstSide = titleHits.minByOrNull { it.second }?.first
                val short = firstSide?.let(::teamFeedShortName).orEmpty()
                if (short.isNotBlank()) return "$short Feed"
            }
        }

        // 3. RSN team affiliation (e.g., NESN -> Bruins, NBCSCA -> Sharks, RDS -> Canadiens)
        for ((rsnRegex, teamHints) in binderRsnTeamHints) {
            if (rsnRegex.containsMatchIn(ch.item.title)) {
                for ((side, terms) in sideTerms) {
                    if (terms.any { t -> teamHints.any { hint -> t == hint || t.endsWith(" $hint") } }) {
                        val short = teamFeedShortName(side)
                        if (short.isNotBlank()) return "$short Feed"
                    }
                }
            }
        }

        // 4. National broadcast network vs generic live feed
        val brandKey = cleaned.brandInfo?.canonicalKey
        return if (brandKey in binderNationalBrands && !ch.hasEspnPlus) {
            "National Feed"
        } else {
            "Live Feed"
        }
    }
}
