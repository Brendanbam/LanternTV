package tv.lantern

import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import org.json.JSONObject

data class Side(
    val name: String,
    val short: String,
    val logo: String = "",
    val points: String = "",
    val record: String = "",
)

data class BroadcastFeed(
    val channel: Item,
    val feedLabel: String,
    val networkTag: String,
)

data class Match(
    val league: String,
    val name: String,
    val sides: List<Side>,
    val state: String,
    val detail: String,
    val start: Long,
    val networks: List<String>,
    val eventId: String = "",
    val feeds: List<BroadcastFeed> = emptyList(),
) {
    val live
        get() = state == "in"

    val close
        get() =
            live &&
                sides.size == 2 &&
                sides.all { it.points.toIntOrNull() != null } &&
                abs(sides.first().points.toInt() - sides.last().points.toInt()) <=
                    when (league) {
                        "NBA",
                        "WNBA",
                        "NCAAM" -> 5
                        "NFL",
                        "NCAAF" -> 7
                        else -> 1
                    }
}

data class Airing(val channel: Item, val program: Program, val sport: Boolean)

val sportsPattern =
    Regex(
        """(?i)\b(nfl|nba|mlb|nhl|football|basketball|baseball|hockey|golf|tennis|ufc|boxing|nascar|formula 1|f1|racing|wwe|ncaa|olympics|playoffs|super bowl|world series|espn|sports)\b"""
    )
val eventPattern =
    Regex(
        """(?i)\b(awards?|vmas?|grammys?|oscars?|emmys?|tonys?|bet awards?|cma awards?|acm awards?|billboard|peoples? choice|met gala|halftime|red carpet|live show|state of the union|town hall|election|championship|draft|all-star|home run derby|wrestlemania|ppv|main event|fight night|concert|debate|inauguration|parade|(?:tv|holiday|comedy|live|music|awards?) special|festival|live from|gala|golden globes|new year.s eve|telethon)\b"""
    )

fun events(channels: List<Item>, guide: Map<String, List<Program>>, now: Long): List<Airing> {
    val end =
        Instant.ofEpochMilli(now)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .plusDays(1)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    return channels
        .flatMap { c ->
            val shows =
                if (c.local)
                    listOfNotNull(
                        c.now.takeIf { it.isNotBlank() }?.let { Program(now - 600000, now + 3000000, it) },
                        c.next.takeIf { it.isNotBlank() }?.let { Program(now + 3000000, now + 6600000, it) },
                    )
                else guide[c.channel].orEmpty()
            shows
                .asSequence()
                .filter { it.stop > it.start && it.stop > now && it.start < end && it.name.isNotBlank() }
                .map { Airing(c, it, sportsPattern.containsMatchIn(it.label + " " + it.category)) }
                .filter { it.program.start <= now || it.sport || it.program.special }
                .toList()
        }
        .sortedBy { it.program.start }
}

fun localTime(ms: Long) =
    Instant.ofEpochMilli(ms)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a"))

private fun JSONObject.cleanField(key: String): String =
    optString(key, "").trim().let { if (it.equals("null", true)) "" else it }

private fun parseEspnTimestamp(raw: String): Long? {
    if (raw.isBlank()) return null
    return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
}

private fun parseCompetitorSide(row: JSONObject, includeScore: Boolean): Side? {
    val team = row.optJSONObject("team") ?: return null
    val displayName =
        team.cleanField("displayName")
            .ifBlank { team.cleanField("shortDisplayName") }
            .ifBlank { team.cleanField("name") }
            .ifBlank { team.cleanField("location") }
            .ifBlank { team.cleanField("abbreviation") }
    if (displayName.isBlank()) return null
    val abbr = team.cleanField("abbreviation")
    val logo = team.cleanField("logo").takeIf(::isWebAddress).orEmpty()
    val score = if (includeScore) row.cleanField("score") else ""
    val record = row.rows("records").firstOrNull()?.cleanField("summary").orEmpty()
    return Side(displayName, abbr, logo, score, record)
}

private fun parseBroadcastNetworks(c: JSONObject): List<String> {
    val primary =
        c.rows("broadcasts").flatMap { b ->
            val names = b.optJSONArray("names") ?: return@flatMap emptyList()
            List(names.length()) { idx ->
                names.optString(idx, "").trim().let { if (it.equals("null", true)) "" else it }
            }
        }
    val geo =
        c.rows("geoBroadcasts").mapNotNull {
            it.optJSONObject("media")?.cleanField("shortName")
        }
    return (primary + geo).filter { it.isNotBlank() }.distinct()
}

fun parseBoard(root: JSONObject, league: String, now: Long): List<Match> =
    root.rows("events").mapNotNull { e ->
        val c = e.rows("competitions").firstOrNull() ?: return@mapNotNull null
        val st =
            (e.optJSONObject("status") ?: c.optJSONObject("status"))?.optJSONObject("type")
                ?: return@mapNotNull null
        val start = parseEspnTimestamp(e.cleanField("date")) ?: return@mapNotNull null
        val state = st.cleanField("state")
        fun day(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()
        if (state != "in" && day(start) != day(now)) return@mapNotNull null
        val sides = c.rows("competitors").mapNotNull { row -> parseCompetitorSide(row, state != "pre") }
        val eventName = e.cleanField("name").ifBlank { sides.joinToString(" vs ") { it.name } }
        if (eventName.isBlank() && sides.isEmpty()) return@mapNotNull null
        val tv = parseBroadcastNetworks(c)
        Match(
            league,
            eventName,
            sides,
            state,
            if (state == "pre") localTime(start) else st.cleanField("shortDetail"),
            start,
            tv,
            e.cleanField("id").takeIf { it.toLongOrNull() != null }.orEmpty(),
        )
    }

fun parseSchedule(
    root: JSONObject,
    league: String,
    fromDay: LocalDate? = null,
    toDay: LocalDate? = null,
): List<Match> =
    root
        .rows("events")
        .mapNotNull { e ->
            val c = e.rows("competitions").firstOrNull() ?: return@mapNotNull null
            val st =
                (e.optJSONObject("status") ?: c.optJSONObject("status"))?.optJSONObject("type")
            val start = parseEspnTimestamp(e.cleanField("date")) ?: return@mapNotNull null
            if (fromDay != null && toDay != null) {
                val eventDay = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()
                if (eventDay < fromDay || eventDay > toDay) return@mapNotNull null
            }
            val state = st?.cleanField("state")?.ifBlank { "pre" } ?: "pre"
            val sides = c.rows("competitors").mapNotNull { row -> parseCompetitorSide(row, includeScore = false) }
            val eventName = e.cleanField("name").ifBlank { sides.joinToString(" vs ") { it.name } }
            if (eventName.isBlank() && sides.isEmpty()) return@mapNotNull null
            val tv = parseBroadcastNetworks(c)
            Match(
                league = league,
                name = eventName,
                sides = sides,
                state = state,
                detail = localTime(start),
                start = start,
                networks = tv,
                eventId = e.cleanField("id").takeIf { it.toLongOrNull() != null }.orEmpty(),
            )
        }
        .sortedBy { it.start }

private val punctuation = Regex("[^a-z0-9]+")

private fun words(s: String) = " " + s.lowercase(Locale.ROOT).replace(punctuation, " ").trim() + " "

fun verified(game: Match, air: Airing): Boolean {
    if (!game.live || game.sides.size != 2) return false
    if (game.sides.any { it.name.isBlank() || it.name.equals("null", true) }) return false
    val title = words(air.program.label)
    return !Regex(" replay | classic | highlights | preview | postgame | pregame ")
        .containsMatchIn(title) &&
        game.sides.all { side ->
            val team = words(side.name).trim()
            team.length > 3 &&
                team != "null" &&
                (" $team " in title ||
                    team.substringAfterLast(' ').let { it.length >= 4 && " $it " in title })
        } &&
        (game.league.lowercase(Locale.ROOT) !in listOf("nfl", "nba", "mlb", "nhl") ||
            listOf("nfl", "nba", "mlb", "nhl").none {
                it != game.league.lowercase(Locale.ROOT) && " $it " in title
            })
}

fun networkOptions(game: Match, channels: List<Item>) =
    channels.filter { c ->
        game.networks.any { n -> n.length >= 2 && !n.contains("+") && words(n) in words(c.title) }
    }

private fun isSeparatorChannel(c: Item): Boolean =
    c.url.isBlank() || isDecorativeSeparatorTitle(c.title) || isIdleEventSlotTitle(c.title)

private val numberedEventSlotRegex =
    Regex("""(?i)\b(?:espn\s*(?:\+|plus)|peacock\s+ppv|paramount\s+ppv|max\s+ppv|dazn\s+us|nfl\s+live|nba\s+live(?:\s*\[km\])?|nhl\s+live|mlb\s+live|ncaaf|ncaam)\s*\d{1,4}\b""")

private val spinOffExclusionRegex =
    Regex("""(?i)\b(?:cbsn|cbs\s+news|cbs\s+sports\s+hq|cbs\s+sports\s+golazo|fox\s+news|fox\s+business|fox\s+soul|fox\s+weather|fox\s+soccer|fox\s+deportes|nbc\s+news|nbc\s+lx|nbc\s+universo|nbc\s+golf|abc\s+localish|abc\s+news)\b""")

private val espnSpinOffRegex =
    Regex("""(?i)\b(?:espn\s*\+|espn\s+plus|espn\s*2|espn\s+news|espnews|espn\s*u|espnu|espn\s+sec|espn\s+deportes|espn8|espn\s+play)\b""")

private fun networkAliases(network: String): List<String> {
    val norm = network.trim().uppercase()
    val aliases =
        when (norm) {
            "ESPN" -> listOf("espn 1", "espn")
            "ESPN2" -> listOf("espn 2", "espn2")
            "ESPNU" -> listOf("espn u", "espnu")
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
            "CHSN" -> listOf("chicago sports network", "chsn")
            "SCHN" -> listOf("space city home network")
            "YES" -> return listOf("yes network")
            "USA" -> return listOf("usa network")
            else -> emptyList()
        }
    val rawWord = network.trim().lowercase()
    return (aliases + listOfNotNull(rawWord.takeIf { it.length >= 2 })).distinct()
}

private val genericNicknames =
    setOf(
        "heat", "wild", "jazz", "nets", "jets", "reds", "suns", "kings", "bears", "magic",
        "stars", "blues", "flames", "wings", "spurs", "bulls", "hawks", "bucks", "lions",
        "rams", "colts", "browns", "giants", "rockets", "thunder",
    )

private fun teamTerms(game: Match, allowGenericSingle: Boolean = true): List<List<String>> =
    game.sides.mapNotNull { side ->
        if (side.name.isBlank() || side.name.equals("null", true)) return@mapNotNull null
        val full = words(side.name).trim()
        if (full.length <= 3 || full == "null") return@mapNotNull null
        val nick =
            full.substringAfterLast(' ').takeIf {
                it.length >= 4 && (allowGenericSingle || it !in genericNicknames)
            }
        listOfNotNull(full, nick).distinct()
    }

/**
 * Matches ONLY the channels that carry [game] (by live EPG, team names in channel title/now,
 * or broadcast network aliases). Never falls back to unrelated channels.
 */
fun matchGameChannels(game: Match, now: List<Airing>, channels: List<Item>): List<Item> {
    val validChannels = channels.filterNot(::isSeparatorChannel)
    val validIds = validChannels.map { it.id }.toSet()
    val seen = mutableSetOf<String>()
    val result = mutableListOf<Item>()

    fun addAll(items: Iterable<Item>) {
        for (c in items) {
            if (c.id in validIds && seen.add(c.id)) result += c
        }
    }

    // 1. Exact live EPG match
    val tier1 =
        now.filter {
            verified(game, it) || (game.league == "Demo" && it.channel.title == "Sports One")
        }.map { it.channel }
    addAll(tier1)

    // Pre-attached broadcast feeds from sports matchup enrichment
    if (game.feeds.isNotEmpty()) {
        addAll(game.feeds.map { it.channel })
    }

    // 2. Both teams appear in channel title or channel.now (e.g. "NHL 04: Sharks vs Canucks")
    val teams = teamTerms(game)
    if (teams.size == 2) {
        val tier2 =
            validChannels.filter { c ->
                val text = words(c.title + " " + c.now)
                teams.all { terms -> terms.any { t -> " $t " in text } }
            }
        addAll(tier2)
    }

    // 3. Single team on a sports/league channel (exclude generic nicknames to avoid false matches)
    val distinctiveTeams = teamTerms(game, allowGenericSingle = false)
    if (distinctiveTeams.isNotEmpty()) {
        val leagueWord = words(game.league).trim()
        val tier3 =
            validChannels.filter { c ->
                val meta = c.title + " " + c.genre + " " + c.now
                val text = words(meta)
                val hasTeam = distinctiveTeams.any { terms -> terms.any { t -> " $t " in text } }
                val isSportsChannel =
                    (leagueWord.length >= 2 && " $leagueWord " in text) ||
                        sportsPattern.containsMatchIn(meta)
                hasTeam && isSportsChannel
            }
        addAll(tier3)
    }

    // 4. Broadcast network aliases (e.g., ESPN, CBSSN, FS1, TNT, NBA TV)
    val aliases = game.networks.flatMap(::networkAliases).distinct()
    if (aliases.isNotEmpty()) {
        val tier4 =
            validChannels.filter { c ->
                if (numberedEventSlotRegex.containsMatchIn(c.title)) return@filter false
                if (spinOffExclusionRegex.containsMatchIn(c.title)) return@filter false
                val titleWords = words(c.title)
                aliases.any { alias ->
                    if (alias == "espn" || alias == "espn 1") {
                        !espnSpinOffRegex.containsMatchIn(c.title) &&
                            " ${words(alias).trim()} " in titleWords
                    } else if (alias == "espn+") {
                        c.title.contains("espn+", ignoreCase = true) || " espn plus " in titleWords
                    } else {
                        " ${words(alias).trim()} " in titleWords
                    }
                }
            }
        addAll(tier4)
    }

    return result
}

val Program.special
    get() = eventPattern.containsMatchIn(label + " " + category)

fun highlights(rows: List<Airing>, favorite: Set<String>): List<Airing> =
    rows
        .groupBy { it.program.label.lowercase() }
        .values
        .map { group ->
            val first = group.first()
            val preferred = group.firstOrNull { it.channel.id in favorite }
            val score = (if (preferred != null) 100 else 0) +
                (if (first.program.special) 20 else 0) +
                (if (first.program.image != null) 5 else 0) +
                group.asSequence().map { it.channel.channel }.distinct().take(12).count()
            score to (preferred ?: first)
        }
        .sortedByDescending { it.first }
        .map { it.second }

val liveQuickCategories =
    listOf(
        "All",
        "Entertainment",
        "News",
        "Sports",
        "Local & Networks",
        "Movies",
        "Documentary",
        "Crime & Mystery",
        "Comedy",
        "Drama",
        "Westerns & Classics",
        "Action & Sci-Fi",
        "Food & Home",
        "Outdoor & Auto",
        "Lifestyle & Reality",
        "Kids & Family",
        "Music",
        "Weather & Business",
        "24/7 Channels",
        "PPV & Live Events",
    )

private val entertainmentPattern =
    Regex(
        """(?i)\b(entertain|drama|comedy|bravo|tbs|tnt|usa network|fx|fxx|amc|syfy|a&e|paramount|lifetime|hallmark|e!|trutv|oxygen|bet|cw|pop|tv land|adult swim|comedy central|ion|we tv|own|freeform|ifc|sundance|bbc america)\b"""
    )
private val newsPattern =
    Regex(
        """(?i)\b(news|cnn|fox news|msnbc|cnbc|bloomberg|cbs news|abc news|nbc news|newsmax|newsnation|bbc|weather|c-?span|hln|fox business|sky news)\b"""
    )
private val localPattern =
    Regex(
        """(?i)\b(local|network|abc|cbs|nbc|fox|pbs|cw|wgn|mynetwork|me ?tv|antenna tv|cozi|grit|ion|telemundo|univision)\b"""
    )
private val movieChannelPattern =
    Regex(
        """(?i)\b(movie|cinema|film|hbo|showtime|starz|cinemax|tcm|epix|mgm|fxm|lmn|encore|flix|reelz|pixl|hallmark movies|lifetime movies)\b"""
    )
private val documentaryPattern =
    Regex(
        """(?i)\b(doc|documentary|discovery|history|nat ?geo|national geographic|science|animal planet|smithsonian|investigation|id\b|crime|american heroes|curiosity|vice|a&e|tlc)\b"""
    )
private val crimeMysteryPattern =
    Regex(
        """(?i)\b(crime|mystery|investigation|id\b|oxygen|court ?tv|law|justice|detective|forensic|true crime|hlN|a&e)\b"""
    )
private val comedyPattern =
    Regex(
        """(?i)\b(comedy|sitcom|stand-?up|tbs|comedy central|adult swim|trutv|ifc|funny|laugh)\b"""
    )
private val dramaPattern =
    Regex(
        """(?i)\b(drama|amc|fx|tnt|usa network|showtime|hbo|starz|paramount|hallmark|lifetime|own|sundance)\b"""
    )
private val westernClassicPattern =
    Regex(
        """(?i)\b(western|classic|retro|grit|tcm|turner classic|me ?tv|antenna|cozi|tv land|gettv|fetv|insp|cowboy|nostalgia)\b"""
    )
private val actionSciFiPattern =
    Regex(
        """(?i)\b(action|sci-?fi|syfy|thriller|horror|chiller|el rey|fx|fxx|comet|charge!?|shudder)\b"""
    )
private val foodHomePattern =
    Regex(
        """(?i)\b(food|cooking|hgtv|diy|magnolia|home|garden|kitchen|baking|taste|design|renovation)\b"""
    )
private val outdoorAutoPattern =
    Regex(
        """(?i)\b(outdoor|hunting|fishing|sportsman|pursuit|motor ?trend|velocity|auto|car|garage|mavtv|racing|camping)\b"""
    )
private val lifestylePattern =
    Regex(
        """(?i)\b(lifestyle|reality|bravo|tlc|e!|travel|oprah|own|we tv|vh1|style|living)\b"""
    )
private val kidsPattern =
    Regex(
        """(?i)\b(kid|kids|cartoon|disney|nick|nickelodeon|pbs kids|boomerang|baby|family|toon|junior|discovery family|universal kids)\b"""
    )
private val musicPattern =
    Regex("""(?i)\b(music|mtv|vh1|cmt|vevo|stingray|radio|concert|bet soul|bet jams|gac|axs)\b""")
private val weatherBusinessPattern =
    Regex("""(?i)\b(weather|accuweather|fox weather|cnbc|bloomberg|fox business|business|finance|market)\b""")
private val twentyFourSevenPattern = Regex("""(?i)(24/7|24-7|24x7)""")
private val ppvEventsPattern =
    Regex("""(?i)\b(ppv|pay[- ]per[- ]view|live event|special event|fight night|wrestle|ufc|boxing|concert)\b""")

fun matchesLiveCategory(channel: Item, category: String): Boolean {
    if (category == "All") return true
    val text = "${channel.genre} ${channel.title} ${channel.now}"
    return when (category) {
        "Sports" -> sportsPattern.containsMatchIn(text)
        "Entertainment" -> entertainmentPattern.containsMatchIn(text)
        "News" -> newsPattern.containsMatchIn(text)
        "Local", "Local & Networks" -> localPattern.containsMatchIn(text)
        "Movies" -> movieChannelPattern.containsMatchIn(text)
        "Documentary" -> documentaryPattern.containsMatchIn(text)
        "Crime & Mystery" -> crimeMysteryPattern.containsMatchIn(text)
        "Comedy" -> comedyPattern.containsMatchIn(text)
        "Drama" -> dramaPattern.containsMatchIn(text)
        "Westerns & Classics" -> westernClassicPattern.containsMatchIn(text)
        "Action & Sci-Fi" -> actionSciFiPattern.containsMatchIn(text)
        "Food & Home" -> foodHomePattern.containsMatchIn(text)
        "Outdoor & Auto" -> outdoorAutoPattern.containsMatchIn(text)
        "Lifestyle", "Lifestyle & Reality" -> lifestylePattern.containsMatchIn(text)
        "Kids", "Kids & Family" -> kidsPattern.containsMatchIn(text)
        "Music" -> musicPattern.containsMatchIn(text)
        "Weather & Business" -> weatherBusinessPattern.containsMatchIn(text)
        "24/7", "24/7 Channels" -> twentyFourSevenPattern.containsMatchIn(text)
        "PPV & Live Events" -> ppvEventsPattern.containsMatchIn(text)
        else -> channel.genre.equals(category, ignoreCase = true) || text.contains(category, ignoreCase = true)
    }
}
