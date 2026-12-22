package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class GameFeedOption(
    val channel: Item,
    val label: String,
    val isFavoriteFeed: Boolean = false,
)

internal fun matchStableKey(m: Match): String = "${m.league}|${m.eventId}|${m.name}|${m.start}"

private val spotlightCardBrush =
    Brush.verticalGradient(listOf(Color(0xFF182032), Color(0xFF0B0F18)))
private val matchCardBrush =
    Brush.verticalGradient(listOf(Color(0xFF141B29), Color(0xFF0A0E16)))
private val scheduleCardBrush =
    Brush.verticalGradient(listOf(Color(0xFF131926), Color(0xFF0A0E16)))

private val fallbackTeamColors =
    listOf(
        Color(0xFF1D4ED8),
        Color(0xFFB91C1C),
        Color(0xFF047857),
        Color(0xFFD97706),
        Color(0xFF6D28D9),
        Color(0xFF0E7490),
        Color(0xFFBE185D),
        Color(0xFF334155),
    )

private val curatedTeamColors: Map<String, Color> =
    mapOf(
        "detroit lions" to Color(0xFF0076B6),
        "detroit red wings" to Color(0xFFCE1126),
        "montreal canadiens" to Color(0xFFAF1E2D),
        "detroit tigers" to Color(0xFFFA4616),
        "detroit pistons" to Color(0xFF1D42BA),
        "boston celtics" to Color(0xFF007A33),
        "los angeles lakers" to Color(0xFF552583),
        "kansas city chiefs" to Color(0xFFE31837),
        "buffalo bills" to Color(0xFF00338D),
        "boston bruins" to Color(0xFFFFB81C),
        "new york rangers" to Color(0xFF0038A8),
        "new york knicks" to Color(0xFFF58426),
        "toronto maple leafs" to Color(0xFF00205B),
        "new york yankees" to Color(0xFF1C2841),
        "los angeles dodgers" to Color(0xFF005A9C),
        "san francisco 49ers" to Color(0xFFAA0000),
        "philadelphia eagles" to Color(0xFF004C54),
        "green bay packers" to Color(0xFF203731),
        "edmonton oilers" to Color(0xFFFF4C00),
        "florida panthers" to Color(0xFFC8102E),
        "golden state warriors" to Color(0xFF1D428A),
        "denver nuggets" to Color(0xFF0E2240),
    )

fun teamPrimaryAccentColor(
    teamName: String,
    abbrev: String = "",
    league: String = "",
): Color {
    TeamBrandCatalog.teamAccentColor(teamName, abbrev, league)?.let { return it }
    val norm = teamName.trim().lowercase()
    curatedTeamColors[norm]?.let { return it }
    val seed = teamName.ifBlank { abbrev }.ifBlank { "team" }
    return fallbackTeamColors[(seed.hashCode() and 0x7fffffff) % fallbackTeamColors.size]
}

private val stripChannelNoiseRegex =
    Regex("""(?i)\b(?:hd|fhd|uhd|4k|sd|raw|live|backup|vip|hevc|1080p|720p|2160p|60fps)\b""")

private fun shortenSingleNetwork(raw: String): String {
    val cleaned =
        raw.trim()
            .replace(Regex("""^(?:US|USA|CA|UK)\s*[:|\-]\s*""", RegexOption.IGNORE_CASE), "")
            .replace(stripChannelNoiseRegex, "")
            .replace(Regex("""[\[\]()]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    if (cleaned.isBlank()) return ""
    val lower = cleaned.lowercase()
    return when {
        "fanduel" in lower || lower.startsWith("fdsn") -> "FDSN"
        "bally" in lower -> "Bally"
        "cbs sports" in lower || lower == "cbssn" -> "CBSSN"
        "fox sports 1" in lower || lower == "fs1" -> "FS1"
        "fox sports 2" in lower || lower == "fs2" -> "FS2"
        "nfl network" in lower || lower == "nfln" -> "NFLN"
        "nhl network" in lower || lower == "nhln" -> "NHLN"
        "mlb network" in lower || lower == "mlbn" -> "MLBN"
        "nba tv" in lower || lower == "nbatv" -> "NBATV"
        "big ten" in lower || lower == "btn" -> "BTN"
        "sec network" in lower || lower == "secn" -> "SECN"
        "acc network" in lower || lower == "accn" -> "ACCN"
        "nbc sports" in lower -> "NBCS"
        "spectrum sports" in lower -> "SPSN"
        "sportsnet" in lower -> "SN"
        "yes network" in lower -> "YES"
        "usa network" in lower -> "USA"
        "espn+" in lower || "espn plus" in lower -> "ESPN+"
        "tnt" == lower -> "TNT"
        "tbs" == lower -> "TBS"
        "abc" == lower -> "ABC"
        "cbs" == lower -> "CBS"
        "nbc" == lower -> "NBC"
        "fox" == lower -> "FOX"
        "espn2" == lower -> "ESPN2"
        "espn" == lower -> "ESPN"
        cleaned.length <= 10 -> cleaned
        else -> cleaned.split(" ").filter { it.isNotBlank() }.take(2).joinToString(" ").take(10).trim()
    }
}

fun formatShortNetworkBadge(networks: List<String>): String {
    val short = networks.map(::shortenSingleNetwork).filter { it.isNotBlank() }.distinct()
    if (short.isEmpty()) return ""
    if (short.size == 1) return short.first()
    val two = "${short[0]}/${short[1]}"
    return if (short.size == 2 && two.length <= 11) two else "${short[0]} +${short.size - 1}"
}

private val feedNonAlnumRegex = Regex("""[^a-z0-9\s]+""")

private fun feedWords(s: String): String =
    " " + s.lowercase().replace(feedNonAlnumRegex, " ").replace(Regex("""\s+"""), " ").trim() + " "

private fun channelMatchesSide(channel: Item, side: Side?): Boolean {
    if (side == null) return false
    val text = feedWords(channel.title + " " + channel.now)
    val full = feedWords(side.name).trim()
    val nick = full.substringAfterLast(' ').takeIf { it.length >= 4 }
    val abbr = feedWords(side.short).trim().takeIf { it.length >= 2 }
    return (full.length > 3 && " $full " in text) ||
        (nick != null && " $nick " in text) ||
        (abbr != null && " $abbr " in text)
}

private fun sideMatchesFeedLabel(side: Side, label: String): Boolean {
    val labelWords = feedWords(label)
    val full = feedWords(side.name).trim()
    if (full.length > 3 && " $full " in labelWords) return true
    val parts = full.split(' ').filter { it.isNotEmpty() }
    val twoLast = if (parts.size >= 2) "${parts[parts.size - 2]} ${parts.last()}" else null
    if (twoLast != null && twoLast.length >= 5 && " $twoLast " in labelWords) return true
    val lastWord = parts.lastOrNull()?.takeIf { it.length >= 4 }
    if (lastWord != null && " $lastWord " in labelWords) return true
    val abbr = feedWords(side.short).trim()
    return abbr.length >= 2 && " $abbr " in labelWords
}

fun buildGameFeedOptions(
    match: Match,
    exactAirings: List<Airing>,
    matchedChannels: List<Item>,
    cleanedTitle: (Item) -> String,
    prefs: Map<String, *> = emptyMap<String, Any?>(),
    binding: GameChannelBinding? = null,
): List<GameFeedOption> {
    val matchFeedById = match.feeds.associateBy { it.channel.id }
    val bindingChoiceById = binding?.feedOptions?.associateBy { it.channel.id }.orEmpty()
    val ordered =
        (match.feeds.map { it.channel } +
            exactAirings.map { it.channel } +
            binding?.channels.orEmpty() +
            matchedChannels)
            .distinctBy { it.id }
    if (ordered.isEmpty()) return emptyList()
    val away = match.sides.getOrNull(0)
    val home = match.sides.getOrNull(1)
    val awayFav = away != null && isFavoriteTeam(away.name, match.league, prefs)
    val homeFav = home != null && isFavoriteTeam(home.name, match.league, prefs)

    val usedLabels = mutableMapOf<String, Int>()
    val options =
        ordered.map { ch ->
            val matchFeed = matchFeedById[ch.id]
            val bindChoice = bindingChoiceById[ch.id]
            val explicitFeedLabel =
                matchFeed?.feedLabel?.trim()?.takeIf { it.isNotBlank() }
                    ?: bindChoice?.feedBadge?.trim()?.takeIf { it.isNotBlank() }
            val labelMatchesAway =
                explicitFeedLabel != null && (
                    explicitFeedLabel.equals("Away Feed", true) ||
                        (away != null && sideMatchesFeedLabel(away, explicitFeedLabel))
                    )
            val labelMatchesHome =
                explicitFeedLabel != null && (
                    explicitFeedLabel.equals("Home Feed", true) ||
                        (home != null && sideMatchesFeedLabel(home, explicitFeedLabel))
                    )
            val isAway: Boolean
            val isHome: Boolean
            if (labelMatchesAway || labelMatchesHome) {
                isAway = labelMatchesAway
                isHome = labelMatchesHome
            } else {
                isAway = channelMatchesSide(ch, away)
                isHome = channelMatchesSide(ch, home)
            }
            val shortNet =
                matchFeed?.networkTag?.takeIf { it.isNotBlank() }
                    ?: bindChoice?.networkBadge?.takeIf { it.isNotBlank() }
                    ?: shortenSingleNetwork(cleanedTitle(ch)).ifBlank { "Feed" }
            val baseLabel =
                when {
                    explicitFeedLabel != null -> explicitFeedLabel
                    isAway && !isHome -> "Away"
                    isHome && !isAway -> "Home"
                    else -> shortNet
                }
            val count = (usedLabels[baseLabel] ?: 0) + 1
            usedLabels[baseLabel] = count
            val finalLabel =
                if (count == 1) baseLabel
                else if ((baseLabel == "Away" || baseLabel == "Home" || baseLabel.endsWith("Feed")) && shortNet != baseLabel) {
                    "$baseLabel · $shortNet"
                } else {
                    "$baseLabel $count"
                }
            val isFavFeed = (isAway && awayFav) || (isHome && homeFav)
            GameFeedOption(channel = ch, label = finalLabel, isFavoriteFeed = isFavFeed)
        }
    return options.sortedByDescending { it.isFavoriteFeed }
}

@Composable
fun ShortNetworkPill(
    network: String,
    modifier: Modifier = Modifier,
) {
    if (network.isBlank()) return
    Box(
        modifier
            .clip(pill)
            .background(Color(0xFF1A2233))
            .border(1.dp, glassBorder, pill)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = network,
            color = cream.copy(alpha = 0.92f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun FavoriteStarPill(
    isFavorite: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier.cinemaFocusable(
            shape = CircleShape,
            showIdleBorder = true,
            backgroundColor = if (isFavorite) amber.copy(alpha = 0.18f) else glassLight,
            onClick = onClick,
        )
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (isFavorite) "★" else "☆",
            color = if (isFavorite) amber else textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun FeedToggleRow(
    feeds: List<GameFeedOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    if (feeds.size <= 1) return
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Feed",
            color = textMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            feeds.take(3).forEachIndexed { idx, feed ->
                val selected = idx == selectedIndex
                Box(
                    Modifier.cinemaFocusable(
                        shape = pill,
                        selected = selected,
                        showIdleBorder = !selected,
                        backgroundColor = if (selected) amber.copy(alpha = 0.20f) else glassLight,
                        onClick = { onSelect(idx) },
                    )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = feed.label,
                        color = if (selected) amberHighlight else textSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun preGameStatusText(match: Match, clockMs: Long): String {
    if (match.state != "pre" || match.start <= clockMs) return match.detail
    val minutes = (match.start - clockMs + 59999L) / 60000L
    val countdown =
        when {
            minutes < 60L -> "in ${minutes}m"
            minutes < 24L * 60L -> {
                val h = minutes / 60L
                val m = minutes % 60L
                if (m == 0L) "in ${h}h" else "in ${h}h ${m}m"
            }
            else -> "Tomorrow"
        }
    return if (match.detail.isNotBlank()) "${match.detail} · $countdown" else countdown
}

@Composable
fun MyTeamsSpotlightCarousel(
    matches: List<Match>,
    wide: Boolean,
    clockMs: Long,
    scoresHidden: Boolean,
    revealedKeys: Map<String, Boolean>,
    prefsSnapshot: Map<String, *>,
    feedsForMatch: (Match) -> List<GameFeedOption>,
    isReminded: (Match) -> Boolean,
    canOpenStats: (Match) -> Boolean,
    onRevealScore: (String) -> Unit,
    onWatchFeed: (Match, Item) -> Unit,
    onFindChannel: (Match) -> Unit,
    onRemind: (Match) -> Unit,
    onOpenStats: (Match) -> Unit,
    onToggleFavorite: (Match) -> Unit,
) {
    val uniqueMatches = remember(matches) { matches.distinctBy(::matchStableKey) }
    if (uniqueMatches.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            T("My Teams Spotlight", 20, true, cream)
            T(
                "${uniqueMatches.size} pinned",
                12,
                true,
                amberHighlight,
                lines = 1,
            )
        }

        LazyRow(
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(
                uniqueMatches,
                key = ::matchStableKey,
                contentType = { "spotlightMatchCard" },
            ) { m ->
                val rawFeeds = feedsForMatch(m)
                val matchKey = matchStableKey(m)
                val feeds =
                    remember(matchKey, rawFeeds, m.feeds, prefsSnapshot) {
                        if (rawFeeds.isNotEmpty()) rawFeeds
                        else if (m.feeds.isNotEmpty()) {
                            buildGameFeedOptions(
                                match = m,
                                exactAirings = emptyList(),
                                matchedChannels = emptyList(),
                                cleanedTitle = { it.title },
                                prefs = prefsSnapshot,
                            )
                        } else emptyList()
                    }
                var selectedFeedIdx by remember(matchKey, feeds.size) { mutableIntStateOf(0) }
                val safeFeedIdx = selectedFeedIdx.coerceIn(0, (feeds.size - 1).coerceAtLeast(0))
                val scoreKey = "${m.league}|${m.eventId}|${m.name}"
                val hideThisScore = scoresHidden && revealedKeys[scoreKey] != true
                val shortNet = remember(m.networks) { formatShortNetworkBadge(m.networks) }
                val favSide =
                    remember(m, prefsSnapshot) {
                        m.sides.firstOrNull { s ->
                            isFavoriteTeam(s.name, m.league, prefsSnapshot) ||
                                (s.short.isNotBlank() && isFavoriteTeam(s.short, m.league, prefsSnapshot))
                        } ?: m.sides.firstOrNull()
                    }
                val accentColor =
                    remember(favSide?.name, favSide?.short, m.league) {
                        if (favSide != null) teamPrimaryAccentColor(favSide.name, favSide.short, m.league)
                        else amber
                    }
                val reminded = m.state == "pre" && isReminded(m)
                val statsEnabled = canOpenStats(m)

                Row(
                    Modifier.width(if (wide) 388.dp else 326.dp)
                        .height(IntrinsicSize.Min)
                        .clip(roundLg)
                        .background(spotlightCardBrush)
                        .border(
                            1.dp,
                            if (m.live) liveRed.copy(alpha = 0.45f) else amber.copy(alpha = 0.40f),
                            roundLg,
                        )
                        .then(
                            if (statsEnabled) {
                                Modifier.clickable(interactionSource = null, indication = null) {
                                    onOpenStats(m)
                                }
                            } else Modifier
                        ),
                ) {
                    // Team-color vertical accent bar
                    Box(
                        Modifier.width(4.dp)
                            .fillMaxHeight()
                            .background(accentColor)
                    )

                    Column(
                        Modifier.weight(1f).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Top bar: status / period clock + short network pill + star
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (m.live) {
                                    LiveBroadcastBadge()
                                    if (m.detail.isNotBlank()) {
                                        Box(
                                            Modifier.clip(pill)
                                                .background(glassLight)
                                                .border(0.75.dp, glassBorder, pill)
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            T(m.detail, 11, true, cream, lines = 1)
                                        }
                                    }
                                } else {
                                    Box(
                                        Modifier.clip(pill)
                                            .background(glassLight)
                                            .border(0.75.dp, glassBorder, pill)
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        T(m.league, 11, true, textSecondary, lines = 1)
                                    }
                                    T(
                                        preGameStatusText(m, clockMs),
                                        12,
                                        true,
                                        if (m.state == "pre") amberHighlight else textSecondary,
                                        lines = 1,
                                    )
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (shortNet.isNotBlank()) ShortNetworkPill(shortNet)
                                if (m.sides.isNotEmpty()) {
                                    FavoriteStarPill(isFavorite = true) { onToggleFavorite(m) }
                                }
                            }
                        }

                        // Hero matchup with 44.dp team emblems
                        if (m.sides.size >= 2) {
                            val away = m.sides[0]
                            val home = m.sides[1]
                            val awayInt = away.points.toIntOrNull()
                            val homeInt = home.points.toIntOrNull()
                            val tied = awayInt != null && awayInt == homeInt

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(
                                    Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    TeamBadge(away.logo, away.short, away.name, size = 44.dp, league = m.league)
                                    Text(
                                        text = away.name,
                                        color = cream,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier =
                                        if (hideThisScore) {
                                            Modifier.clickable(
                                                interactionSource = null,
                                                indication = null,
                                            ) { onRevealScore(scoreKey) }
                                        } else Modifier,
                                ) {
                                    when {
                                        hideThisScore -> {
                                            Text(
                                                text = "••  –  ••",
                                                color = textMuted,
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = "Tap to reveal",
                                                color = textMuted,
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                            )
                                        }
                                        away.points.isNotBlank() && home.points.isNotBlank() -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    text = away.points,
                                                    color =
                                                        if (m.live || tied || (awayInt != null && homeInt != null && awayInt > homeInt)) cream
                                                        else textSecondary,
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                                    maxLines = 1,
                                                )
                                                Text(
                                                    text = "–",
                                                    color = textMuted,
                                                    fontSize = 16.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                Text(
                                                    text = home.points,
                                                    color =
                                                        if (m.live || tied || (awayInt != null && homeInt != null && homeInt > awayInt)) cream
                                                        else textSecondary,
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                                    maxLines = 1,
                                                )
                                            }
                                            Text(
                                                text = m.league,
                                                color = textMuted,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                        else -> {
                                            Text(
                                                text = "VS",
                                                color = amberHighlight,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = away.short.ifBlank { "AWAY" } + " @ " + home.short.ifBlank { "HOME" },
                                                color = textMuted,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }

                                Column(
                                    Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    TeamBadge(home.logo, home.short, home.name, size = 44.dp, league = m.league)
                                    Text(
                                        text = home.name,
                                        color = cream,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        } else {
                            T(m.name, 16, true, cream, lines = 2)
                        }

                        if (m.live && feeds.size > 1) {
                            FeedToggleRow(
                                feeds = feeds,
                                selectedIndex = safeFeedIdx,
                                onSelect = { selectedFeedIdx = it },
                            )
                        }

                        // Action bar with prominent amber ▶ Watch Live CTA
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val primaryBg =
                                when {
                                    m.live -> amber
                                    reminded -> amber.copy(alpha = 0.16f)
                                    else -> glassLight
                                }
                            val primaryFg =
                                when {
                                    m.live -> obsidian
                                    reminded -> amberHighlight
                                    else -> cream
                                }
                            val primaryLabel =
                                when {
                                    m.live && feeds.isNotEmpty() -> "▶  Watch Live"
                                    m.live -> "Find Channel"
                                    m.state == "pre" -> if (reminded) "✓ Reminded" else "Remind Me"
                                    else -> "Final"
                                }
                            Box(
                                Modifier.weight(1f)
                                    .cinemaFocusable(
                                        shape = pill,
                                        selected = m.live,
                                        showIdleBorder = !m.live,
                                        backgroundColor = primaryBg,
                                        onClick = {
                                            when {
                                                m.live && feeds.isNotEmpty() -> onWatchFeed(m, feeds[safeFeedIdx].channel)
                                                m.live -> onFindChannel(m)
                                                m.state == "pre" -> onRemind(m)
                                                statsEnabled -> onOpenStats(m)
                                                else -> onToggleFavorite(m)
                                            }
                                        },
                                    )
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                T(primaryLabel, 13, true, primaryFg, lines = 1)
                            }
                            if (statsEnabled) {
                                Box(
                                    Modifier.cinemaFocusable(
                                        shape = pill,
                                        showIdleBorder = true,
                                        backgroundColor = glassLight,
                                        onClick = { onOpenStats(m) },
                                    )
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    T("Game Stats", 13, true, cream, lines = 1)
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
fun SportsHubMatchCard(
    match: Match,
    wide: Boolean,
    clockMs: Long,
    isFavorite: Boolean,
    scoresHidden: Boolean,
    feeds: List<GameFeedOption>,
    isReminded: Boolean,
    canOpenStats: Boolean,
    teamRecords: Map<String, String> = emptyMap(),
    onRevealScore: () -> Unit,
    onWatchFeed: (Item) -> Unit,
    onFindChannel: () -> Unit,
    onRemind: () -> Unit,
    onOpenStats: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val matchKey = matchStableKey(match)
    val resolvedFeeds =
        remember(matchKey, feeds, match.feeds) {
            if (feeds.isNotEmpty()) feeds
            else if (match.feeds.isNotEmpty()) {
                buildGameFeedOptions(
                    match = match,
                    exactAirings = emptyList(),
                    matchedChannels = emptyList(),
                    cleanedTitle = { it.title },
                )
            } else emptyList()
        }
    var selectedFeedIdx by remember(matchKey, resolvedFeeds.size) { mutableIntStateOf(0) }
    val safeFeedIdx = selectedFeedIdx.coerceIn(0, (resolvedFeeds.size - 1).coerceAtLeast(0))
    val shortNet = remember(match.networks) { formatShortNetworkBadge(match.networks) }
    val sideScores = match.sides.map { it.points.toIntOrNull() }
    val maxSideScore = sideScores.filterNotNull().maxOrNull()
    val tiedScore = sideScores.filterNotNull().distinct().size <= 1
    val cardBorder =
        when {
            match.live -> liveRed.copy(alpha = 0.44f)
            isFavorite -> amber.copy(alpha = 0.36f)
            else -> glassBorder
        }

    Column(
        modifier =
            Modifier.width(if (wide) 356.dp else 304.dp)
                .clip(roundLg)
                .background(matchCardBrush)
                .border(1.dp, cardBorder, roundLg)
                .clickable(interactionSource = null, indication = null) {
                    if (canOpenStats) onOpenStats() else onToggleFavorite()
                }
                .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        if (match.live && match.sides.isNotEmpty()) {
            TeamAccentStrip(sides = match.sides, league = match.league)
        }
        // Top bar: LIVE + period/clock + short network pill + favorite star
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (match.live) {
                    LiveBroadcastBadge()
                    if (match.detail.isNotBlank()) {
                        Box(
                            Modifier.clip(pill)
                                .background(glassLight)
                                .border(0.75.dp, glassBorder, pill)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            T(match.detail, 11, true, cream.copy(alpha = 0.94f), lines = 1)
                        }
                    }
                    if (match.close && !scoresHidden) {
                        MicroBadge("CLOSE", accent = true)
                    }
                } else {
                    Box(
                        Modifier.clip(pill)
                            .background(glassLight)
                            .border(0.75.dp, glassBorder, pill)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        T(match.league, 11, true, textSecondary, lines = 1)
                    }
                    T(
                        preGameStatusText(match, clockMs),
                        12,
                        true,
                        if (match.state == "pre") amberHighlight else textSecondary,
                        lines = 1,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (shortNet.isNotBlank()) ShortNetworkPill(shortNet)
                if (match.sides.isNotEmpty()) {
                    FavoriteStarPill(isFavorite = isFavorite, onClick = onToggleFavorite)
                }
            }
        }

        HorizontalDivider(thickness = 0.75.dp, color = Color(0x16FFFFFF))

        // Stacked team rows
        if (match.sides.isEmpty()) {
            T(match.name, 16, true, cream, lines = 2)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                match.sides.take(2).forEach { s ->
                    val sInt = s.points.toIntOrNull()
                    val isLeading = !scoresHidden && !tiedScore && sInt != null && sInt == maxSideScore
                    val record = teamRecords[s.name].orEmpty().ifBlank { teamRecords[s.short].orEmpty() }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 34.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TeamBadge(s.logo, s.short, s.name, size = 32.dp, league = match.league)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            T(
                                s.name,
                                15,
                                isLeading || match.live || tiedScore,
                                if (match.state == "post" && !isLeading && !tiedScore && !scoresHidden) textSecondary else cream,
                                lines = 1,
                            )
                            if (record.isNotBlank()) {
                                Text(
                                    text = record,
                                    color = textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (scoresHidden) {
                            Text(
                                text = "••",
                                color = textMuted,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier =
                                    Modifier.clickable(
                                        interactionSource = null,
                                        indication = null,
                                        onClick = onRevealScore,
                                    ),
                            )
                        } else if (s.points.isNotBlank()) {
                            Text(
                                text = s.points,
                                color = if (isLeading || match.live || tiedScore) cream else textSecondary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Inline Home/Away feed toggle pills when >1 feed
        if (match.live && resolvedFeeds.size > 1) {
            FeedToggleRow(
                feeds = resolvedFeeds,
                selectedIndex = safeFeedIdx,
                onSelect = { selectedFeedIdx = it },
            )
        }

        // Bottom action bar: Watch Live / Find Channel + Game Stats
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.weight(1f)
                    .cinemaFocusable(
                        shape = pill,
                        selected = match.live,
                        showIdleBorder = !match.live,
                        backgroundColor =
                            when {
                                match.live -> amber
                                isReminded -> amber.copy(alpha = 0.16f)
                                else -> glassLight
                            },
                        onClick = {
                            when {
                                match.live && resolvedFeeds.isNotEmpty() -> onWatchFeed(resolvedFeeds[safeFeedIdx].channel)
                                match.live -> onFindChannel()
                                match.state == "pre" -> onRemind()
                                canOpenStats -> onOpenStats()
                                else -> onToggleFavorite()
                            }
                        },
                    )
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                T(
                    when {
                        match.live && resolvedFeeds.isNotEmpty() -> "▶  Watch Live"
                        match.live -> "Find Channel"
                        match.state == "pre" -> if (isReminded) "✓ Reminded" else "Remind Me"
                        else -> "Final"
                    },
                    13,
                    true,
                    if (match.live) obsidian else if (isReminded) amberHighlight else cream,
                    lines = 1,
                )
            }
            if (canOpenStats) {
                Box(
                    Modifier.weight(1f)
                        .cinemaFocusable(
                            shape = pill,
                            showIdleBorder = true,
                            backgroundColor = glassLight,
                            onClick = onOpenStats,
                        )
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    T("Game Stats", 13, true, cream, lines = 1)
                }
            }
        }
    }
}

@Composable
fun ScheduleMatchCard(
    match: Match,
    wide: Boolean,
    isFavorite: Boolean,
    isReminded: Boolean,
    onToggleFavorite: () -> Unit,
    onRemind: () -> Unit,
) {
    val shortNet = remember(match.networks) { formatShortNetworkBadge(match.networks) }
    val startText = match.detail.ifBlank { localTime(match.start) }

    Column(
        modifier =
            Modifier.width(if (wide) 340.dp else 296.dp)
                .clip(roundLg)
                .background(scheduleCardBrush)
                .border(
                    1.dp,
                    if (isFavorite) amber.copy(alpha = 0.36f) else glassBorder,
                    roundLg,
                )
                .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    Modifier.clip(pill)
                        .background(glassLight)
                        .border(0.75.dp, glassBorder, pill)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    T(match.league, 11, true, textSecondary, lines = 1)
                }
                T(startText, 13, true, cream.copy(alpha = 0.90f), lines = 1)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (shortNet.isNotBlank()) ShortNetworkPill(shortNet)
                if (match.sides.isNotEmpty()) {
                    FavoriteStarPill(isFavorite = isFavorite, onClick = onToggleFavorite)
                }
            }
        }

        HorizontalDivider(thickness = 0.75.dp, color = Color(0x16FFFFFF))

        if (match.sides.isEmpty()) {
            T(match.name, 16, true, cream, lines = 2)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                match.sides.take(2).forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TeamBadge(s.logo, s.short, s.name, size = 30.dp, league = match.league)
                        T(s.name, 15, true, cream, Modifier.weight(1f), lines = 1)
                    }
                }
            }
        }

        Box(
            Modifier.fillMaxWidth()
                .cinemaFocusable(
                    shape = pill,
                    selected = isReminded,
                    showIdleBorder = true,
                    backgroundColor = if (isReminded) amber.copy(alpha = 0.16f) else glassLight,
                    onClick = onRemind,
                )
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            T(
                if (isReminded) "✓ Reminded" else "Remind Me",
                13,
                true,
                if (isReminded) amberHighlight else cream,
                lines = 1,
            )
        }
    }
}
