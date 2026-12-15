package tv.lantern

import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import org.json.JSONObject

data class Side(
    val name: String,
    val short: String,
    val logo: String = "",
    val points: String = "",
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
        """(?i)\b(nfl|nba|mlb|nhl|football|basketball|baseball|hockey|soccer|golf|tennis|ufc|boxing|nascar|formula 1|f1|racing|wwe|premier league|ncaa|world cup|olympics|playoffs|super bowl|world series|vs|espn|sports)\b"""
    )
val eventPattern =
    Regex(
        """(?i)\b(awards?|vmas?|grammys?|oscars?|emmys?|tonys?|bet awards?|cma awards?|acm awards?|billboard|peoples? choice|met gala|halftime|red carpet|live show|state of the union|town hall|election|championship|draft|all-star|home run derby|wrestlemania|ppv|main event|fight night|concert|premiere|finale|debate|inauguration|parade|special|festival|live from|countdown|gala|golden globes|new year.s eve|telethon)\b"""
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
                    listOf(
                        Program(now - 600000, now + 3000000, c.now),
                        Program(now + 3000000, now + 6600000, c.next),
                    )
                else guide[c.channel].orEmpty()
            shows
                .asSequence()
                .filter { it.stop > now && it.start < end }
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

fun parseBoard(root: JSONObject, league: String, now: Long): List<Match> =
    root.rows("events").mapNotNull { e ->
        val c = e.rows("competitions").firstOrNull() ?: return@mapNotNull null
        val st =
            (e.optJSONObject("status") ?: c.optJSONObject("status"))?.optJSONObject("type")
                ?: return@mapNotNull null
        val start =
            runCatching { OffsetDateTime.parse(e.getString("date")).toInstant().toEpochMilli() }
                .getOrNull() ?: return@mapNotNull null
        val state = st.optString("state")
        fun day(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()
        if (state != "in" && day(start) != day(now)) return@mapNotNull null
        val sides =
            c.rows("competitors").mapNotNull side@{ row ->
                val team = row.optJSONObject("team") ?: return@side null
                Side(
                    team.optString("displayName"),
                    team.optString("abbreviation"),
                    team.optString("logo"),
                    if (state == "pre") "" else row.optString("score"),
                )
            }
        val tv =
            c.rows("broadcasts").flatMap { b ->
                val names = b.optJSONArray("names")
                List(names?.length() ?: 0) { names!!.optString(it) }
            } +
                c.rows("geoBroadcasts").mapNotNull {
                    it.optJSONObject("media")?.optString("shortName")
                }
        Match(
            league,
            e.optString("name"),
            sides,
            state,
            if (state == "pre") localTime(start) else st.optString("shortDetail"),
            start,
            tv.filter { it.isNotBlank() }.distinct(),
            e.optString("id").takeIf { it.toLongOrNull() != null }.orEmpty(),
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
            val start =
                runCatching { OffsetDateTime.parse(e.getString("date")).toInstant().toEpochMilli() }
                    .getOrNull() ?: return@mapNotNull null
            if (fromDay != null && toDay != null) {
                val eventDay = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()
                if (eventDay < fromDay || eventDay > toDay) return@mapNotNull null
            }
            val state = st?.optString("state")?.ifBlank { "pre" } ?: "pre"
            val sides =
                c.rows("competitors").mapNotNull side@{ row ->
                    val team = row.optJSONObject("team") ?: return@side null
                    Side(
                        team.optString("displayName"),
                        team.optString("abbreviation"),
                        team.optString("logo"),
                        "",
                    )
                }
            val tv =
                c.rows("broadcasts").flatMap { b ->
                    val names = b.optJSONArray("names")
                    List(names?.length() ?: 0) { names!!.optString(it) }
                } +
                    c.rows("geoBroadcasts").mapNotNull {
                        it.optJSONObject("media")?.optString("shortName")
                    }
            Match(
                league = league,
                name = e.optString("name"),
                sides = sides,
                state = state,
                detail = localTime(start),
                start = start,
                networks = tv.filter { it.isNotBlank() }.distinct(),
                eventId = e.optString("id").takeIf { it.toLongOrNull() != null }.orEmpty(),
            )
        }
        .sortedBy { it.start }

private val punctuation = Regex("[^a-z0-9]+")

private fun words(s: String) = " " + s.lowercase().replace(punctuation, " ").trim() + " "

fun verified(game: Match, air: Airing): Boolean {
    if (!game.live || game.sides.size != 2) return false
    val title = words(air.program.label)
    return !Regex(" replay | classic | highlights | preview | postgame | pregame ")
        .containsMatchIn(title) &&
        game.sides.all { side ->
            val team = words(side.name).trim()
            team.length > 3 &&
                (" $team " in title ||
                    team.substringAfterLast(' ').let { it.length >= 4 && " $it " in title })
        } &&
        (game.league.lowercase() !in listOf("nfl", "nba", "mlb", "nhl") ||
            listOf("nfl", "nba", "mlb", "nhl").none {
                it != game.league.lowercase() && " $it " in title
            })
}

fun networkOptions(game: Match, channels: List<Item>) =
    channels.filter { c ->
        game.networks.any { n -> n.length >= 2 && !n.contains("+") && words(n) in words(c.title) }
    }

val Program.special
    get() = eventPattern.containsMatchIn(label + " " + category)

fun highlights(rows: List<Airing>, favorite: Set<String>): List<Airing> =
    rows
        .groupBy { it.program.label.lowercase() }
        .values
        .sortedByDescending { group ->
            val p = group.first().program
            (if (group.any { it.channel.id in favorite }) 100 else 0) +
                (if (p.special) 20 else 0) +
                (if (p.image != null) 5 else 0) +
                group.map { it.channel.channel }.distinct().size.coerceAtMost(12)
        }
        .map { g -> g.firstOrNull { it.channel.id in favorite } ?: g.first() }
