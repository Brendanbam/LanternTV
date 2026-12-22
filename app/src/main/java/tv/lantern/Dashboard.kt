package tv.lantern


import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*

private val teamBadgePalette =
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

@Composable
fun TeamBadge(
    logo: String?,
    abbrev: String,
    name: String,
    size: Dp = 30.dp,
    modifier: Modifier = Modifier,
    league: String = "",
    showBrandRing: Boolean = true,
) {
    val cleanUrl =
        remember(logo, name, abbrev, league) {
            TeamBrandCatalog.resolveOfficialTeamLogo(
                existingLogo = logo,
                name = name,
                abbrev = abbrev,
                league = league,
            )
        }
    val brandAccent =
        remember(name, abbrev, league) {
            TeamBrandCatalog.teamAccentColor(
                name = name,
                abbrev = abbrev,
                league = league,
            )
        }
    val density = LocalDensity.current
    val maxDim =
        remember(size, density.density) {
            with(density) { size.coerceAtMost(40.dp).roundToPx() }.coerceAtLeast(1)
        }
    val initial =
        remember(cleanUrl, maxDim) {
            cleanUrl?.let { ArtworkCache.peek(it, maxDim) }?.takeIf { !it.isRecycled }
        }
    val image by
        key(cleanUrl, maxDim) {
            produceState(initial, cleanUrl, maxDim) {
                if (value == null && cleanUrl != null) {
                    value = ArtworkCache.load(cleanUrl, maxDim)?.takeIf { !it.isRecycled }
                }
            }
        }
    val code =
        remember(abbrev, name) {
            abbrev.trim()
                .ifBlank {
                    name.split(" ")
                        .filter { it.isNotBlank() }
                        .take(2)
                        .joinToString("") { it.take(1) }
                        .ifBlank { name.take(3) }
                }
                .take(4)
                .uppercase()
        }
    val tint =
        remember(brandAccent, code, name) {
            brandAccent
                ?: run {
                    val seed = name.ifBlank { code }
                    teamBadgePalette[(seed.hashCode() and 0x7fffffff) % teamBadgePalette.size]
                }
        }
    val ringColor =
        if (showBrandRing && brandAccent != null) brandAccent.copy(alpha = 0.62f)
        else Color(0x38FFFFFF)
    val ringWidth = if (showBrandRing && brandAccent != null) 1.25.dp else 1.dp

    val bmp = image?.takeIf { !it.isRecycled }
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (bmp != null || brandAccent != null) {
                    Brush.verticalGradient(listOf(Color(0xFF1A2232), Color(0xFF0E131E)))
                } else {
                    Brush.radialGradient(listOf(tint.copy(alpha = 0.92f), tint.copy(alpha = 0.55f)))
                }
            )
            .border(ringWidth, ringColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            val img = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = img,
                contentDescription = null,
                modifier = Modifier.matchParentSize().padding(3.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = code.ifBlank { "?" },
                color = Color.White,
                fontSize = (size.value * (if (code.length >= 4) 0.28f else 0.34f)).sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.3.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

@Composable
fun TeamAccentStrip(
    sides: List<Side>,
    league: String = "",
    modifier: Modifier = Modifier,
    height: Dp = 3.dp,
) {
    val resolved =
        remember(sides, league) {
            sides.take(2).map { s ->
                TeamBrandCatalog.teamAccentColor(s.name, s.short, league)
            }
        }
    if (resolved.all { it == null }) return
    Row(
        modifier.fillMaxWidth().height(height).clip(pill),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        resolved.forEach { color ->
            Box(
                Modifier.weight(1f)
                    .fillMaxHeight()
                    .background((color ?: amber).copy(alpha = if (color != null) 0.88f else 0.45f))
            )
        }
    }
}

@Composable
fun LiveBroadcastBadge(label: String = "LIVE", modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(pill)
            .background(Color(0xE6260C12))
            .border(0.75.dp, liveRed.copy(alpha = 0.55f), pill)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(10.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(liveRed.copy(alpha = 0.28f)))
            Box(Modifier.size(5.dp).clip(CircleShape).background(liveRed))
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun NetworkBroadcastPill(network: String, modifier: Modifier = Modifier) {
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
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun Logo(url: String?, size: Int = 40) {
    if (url.isNullOrBlank()) return
    val maxDim = (size * 3).coerceIn(96, 256)
    val initial = remember(url, maxDim) { ArtworkCache.peek(url, maxDim) }
    val image by
        key(url, maxDim) {
            produceState(initial, url, maxDim) {
                if (value == null) value = ArtworkCache.load(url, maxDim)
            }
        }
    image?.let {
        val img = remember(it) { it.asImageBitmap() }
        Image(img, null, Modifier.size(size.dp), contentScale = ContentScale.Fit)
    }
}

fun Main.tune(channel: Item) {
    if (p.destination.isNotEmpty()) {
        p.notice = "Return to tablet to switch channels."
        return
    }
    page = 0
    sheet = ""
    statsOpen = false
    p.save("page", "0")
    if (p.current.id != channel.id || p.player == null) p.start(channel)
    full = true
    p.save("full", true)
}

fun Main.remind(name: String, network: String, start: Long, end: Long) {
    if (!GameReminderManager.isReminded(p, name, start) &&
        !GameReminderManager.hasNotificationPermission(this)) {
        requestReminderPermission { remind(name, network, start, end) }
        return
    }
    val removing = GameReminderManager.isReminded(p, name, start)
    p.notice = runCatching {
        if (GameReminderManager.toggle(applicationContext, p, name, network, start))
            "Reminder set for $name"
        else "Reminder removed for $name"
    }.getOrElse {
        if (removing) "Couldn’t remove the reminder. Try again."
        else "Reminder not set. Check game notifications in Android settings."
    }
}

fun detectCrunchTimeGame(matches: List<Match>, followedTeams: Set<String>): Match? {
    val liveGames = matches.filter { it.live && it.league != "Demo" }
    if (liveGames.isEmpty()) return null
    val closeGames = liveGames.filter { it.close }
    if (closeGames.isEmpty()) return null
    return closeGames.firstOrNull { m -> m.sides.any { it.name in followedTeams } }
        ?: closeGames.first()
}

@Composable
fun Main.PickChannel(
    title: String,
    options: List<Item>,
    subtitle: String = "",
    emptyMessage: String = "No matching channels found for this broadcast.",
    onBrowseAll: (() -> Unit)? = null,
    close: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    Dialog(onDismissRequest = close) {
        GlassCard(
            Modifier.fillMaxWidth().padding(4.dp),
            shape = roundLg,
            backgroundColor = surfaceElevated,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = gap) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        T(title, 20, true, cream, lines = 2)
                        if (subtitle.isNotBlank()) {
                            T("Broadcast: $subtitle", 13, true, amberHighlight, lines = 1)
                        }
                    }
                    Chip("Close") { close() }
                }
                if (options.isNotEmpty()) {
                    CinemaSearchBar(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = "Filter matching channels",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val filtered = options.filter { it.title.contains(q, true) }
                if (filtered.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        T(emptyMessage, 15, false, textSecondary)
                        if (onBrowseAll != null) {
                            Chip("Browse Live TV Guide") {
                                close()
                                onBrowseAll()
                            }
                        }
                    }
                } else {
                    val uniqueFiltered = remember(filtered) { filtered.distinctBy { it.id } }
                    LazyColumn(
                        Modifier.heightIn(max = 380.dp),
                        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            uniqueFiltered,
                            key = { ch -> ch.id },
                            contentType = { "channelOption" },
                        ) { ch ->
                            val chScrub = scrubbedChannel(ch)
                            val info = schedule(ch)
                            GlassCard(
                                Modifier.fillMaxWidth(),
                                shape = round,
                                onClick = {
                                    close()
                                    tune(ch)
                                },
                            ) {
                                Column(
                                    Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        T(chScrub.title, 17, true, amberHighlight, Modifier.weight(1f, false), lines = 1)
                                        chScrub.badges.take(2).forEach { MicroBadge(it, accent = true) }
                                    }
                                    T(if (info.first == "No guide") "Live broadcast" else info.first, 15, false, cream, lines = 1)
                                    if (info.second != "—") {
                                        T("Next · ${info.second}", 14, false, textSecondary, lines = 1)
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
fun Main.scoreFeed(): List<Match> {
    val demo = channels.firstOrNull()?.local == true
    if (demo)
        return listOf(
            Match(
                "Demo",
                "Sunday Football",
                listOf(Side("Harbor", "HAR", points = "24"), Side("Ridge", "RDG", points = "17")),
                "in",
                "Q3 · 8:42",
                clock,
                listOf("Sports One"),
            ),
            Match(
                "Demo",
                "Bay vs Coast",
                listOf(Side("Bay", "BAY", points = "3"), Side("Coast", "CST", points = "2")),
                "post",
                "Final",
                clock,
                emptyList(),
            ),
            Match(
                "Demo",
                "Valley vs City",
                listOf(Side("Valley", "VAL"), Side("City", "CTY")),
                "pre",
                localTime(clock + 7200000),
                clock + 7200000,
                listOf("Sports One"),
            ),
        )
    LaunchedEffect(Unit) { ensureScorePolling() }
    val prefsSnapshot = remember(p.revision) { p.prefs.all }
    if (channels.size <= 200) {
        val orderedChannels =
            remember(channels, p.revision) {
                healthSweeper.filterAndOrderChannels(channels, p.mirrorHealth)
            }
        return remember(liveMatches, orderedChannels, programs, clock / 60000L, prefsSnapshot) {
            enrichAndRankSportsMatches(
                espnMatches = liveMatches,
                channels = orderedChannels,
                programs = programs,
                nowMs = clock,
                prefs = prefsSnapshot,
            )
        }
    }
    val feed by
        produceState(
            initialValue = liveMatches,
            liveMatches,
            channels,
            programs,
            clock / 60000L,
            prefsSnapshot,
            p.revision,
        ) {
            val currentMatches = liveMatches
            val currentChannels = channels
            val currentPrograms = programs
            val currentClock = clock
            val currentPrefs = prefsSnapshot
            val currentMirrorHealth = p.mirrorHealth
            value =
                withContext(Dispatchers.Default) {
                    val ordered = healthSweeper.filterAndOrderChannels(currentChannels, currentMirrorHealth)
                    enrichAndRankSportsMatches(
                        espnMatches = currentMatches,
                        channels = ordered,
                        programs = currentPrograms,
                        nowMs = currentClock,
                        prefs = currentPrefs,
                    )
                }
        }
    return feed
}

@Composable
fun Main.ScoreRow(matches: List<Match>, now: List<Airing>) {
    var options by remember { mutableStateOf<Pair<Match, List<Item>>?>(null) }
    var selected by remember { mutableStateOf<Match?>(null) }
    var box by remember { mutableStateOf<Match?>(null) }
    var mode by remember { mutableStateOf("All") }
    box?.let { match ->
        Dialog(
            onDismissRequest = { box = null },
            properties =
                androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            StatsPanel(Modifier.fillMaxWidth(.94f).fillMaxHeight(.9f), match) { box = null }
        }
    }
    val hidden = p.flag("hideScores") || p.flag("spoilerFree")
    val revealed = remember(hidden) { mutableStateMapOf<String, Boolean>() }
    var teamDetail by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    teamDetail?.let { (lg, tName, tLogo) ->
        TeamDetailDialog(lg, tName, tLogo) { teamDetail = null }
    }
    val prefsSnapshot = remember(p.revision) { p.prefs.all }
    val sorted =
        remember(matches, mode, hidden, selected, prefsSnapshot) {
            matches
                .filter { m ->
                    when (mode) {
                        "Live" -> m.live
                        "My teams" -> isFavoriteMatch(m, prefsSnapshot)
                        "All" -> true
                        else -> m.league == mode
                    }
                }
                .sortedWith(
                    compareByDescending<Match> { isFavoriteMatch(it, prefsSnapshot) }
                        .thenByDescending { it.live }
                        .thenByDescending { !hidden && it.close }
                        .thenBy { it.state == "post" }
                        .thenBy { it.start }
                )
        }
    options?.let { (game, list) ->
        PickChannel(
            title = game.name,
            options = list,
            subtitle = game.networks.joinToString(" / "),
            emptyMessage =
                if (game.networks.isNotEmpty())
                    "No ${game.networks.joinToString(" / ")} channels found in your playlist."
                else "No matching channels found for this game in your playlist.",
            onBrowseAll = { go(0) },
        ) { options = null }
    }
    selected?.let { m ->
        Dialog(onDismissRequest = { selected = null }) {
            GlassCard(
                Modifier.fillMaxWidth(),
                shape = roundLg,
                backgroundColor = surfaceElevated,
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = gap) {
                    T(m.name, 20, true)
                    m.sides.forEach { s ->
                        val key = "team:" + s.name
                        B((if (p.flag(key)) "★ " else "☆ ") + s.name, p.flag(key), Modifier.fillMaxWidth()) {
                            p.save(key, !p.flag(key))
                        }
                    }
                    B("Done", true, Modifier.fillMaxWidth()) { selected = null }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LivePulseDot(8.dp)
                    T("Live Scores", 20, true, cream, lines = 1)
                }
                T(
                    if (channels.firstOrNull()?.local == true) "Sample scores" else scoreNote,
                    12,
                    false,
                    textMuted,
                    lines = 1,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(if (hidden) "Show scores" else "Hide scores") { toggleScores() }
            }
        }
        if (matches.any { it.league != "Demo" })
            H {
                (listOf("All", "Live", "My teams") + matches.map { it.league }.distinct().sorted())
                    .forEach { f -> Chip(f, f == mode) { mode = f } }
            }
        if (matches.isNotEmpty() && sorted.isEmpty())
            T(
                if (mode == "My teams") "Tap ★ on a game to follow a team."
                else "No games here right now. Try All.",
                16,
                false,
                textSecondary,
            )
        if (matches.isEmpty()) {
            if (scoreNote == "Checking scores…") Skeleton()
            else
                T(
                    if (scoreNote == "Scores unavailable") "We’ll retry automatically."
                    else "No games listed today.",
                    16,
                    false,
                    textSecondary,
                )
        }
        val uniqueSorted = remember(sorted) {
            sorted.distinctBy { "${it.league}|${it.eventId}|${it.name}|${it.start}" }
        }
        LazyRow(
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(
                uniqueSorted,
                key = { m -> "${m.league}|${m.eventId}|${m.name}|${m.start}" },
                contentType = { "scoreCard" },
            ) { m ->
                val net = m.networks.joinToString(" / ")
                val exact =
                    remember(m, now) {
                        if (!m.live) emptyList()
                        else
                            now.filter {
                                verified(m, it) ||
                                    m.league == "Demo" && it.channel.title == "Sports One"
                            }
                    }
                val matched =
                    remember(m, now, channels) {
                        if (!m.live) emptyList() else matchGameChannels(m, now, channels)
                    }
                val action: () -> Unit = {
                    if (m.live) {
                        if (exact.size == 1) tune(exact.first().channel)
                        else if (matched.size == 1) tune(matched.first())
                        else options = m to matched
                    } else if (m.state == "pre") remind(m.name, net, m.start, m.start + 10800000)
                    else if (m.eventId != "" && m.league in leagues) box = m else selected = m
                }
                val isFavTeam = isFavoriteMatch(m, prefsSnapshot)
                val scoreKey = "${m.league}|${m.eventId}|${m.name}"
                val scoresHidden = hidden && revealed[scoreKey] != true
                val isReminded = m.state == "pre" && GameReminderManager.isReminded(p, m.name, m.start)
                val sideScores = m.sides.map { it.points.toIntOrNull() }
                val maxSideScore = sideScores.filterNotNull().maxOrNull()
                val tiedScore = sideScores.filterNotNull().distinct().size <= 1
                val cardBorder =
                    when {
                        m.live -> liveRed.copy(alpha = 0.42f)
                        isFavTeam -> amber.copy(alpha = 0.34f)
                        else -> glassBorder
                    }
                Column(
                    modifier =
                        Modifier.width(344.dp)
                            .clip(roundLg)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF151C2A), Color(0xFF0C1018))
                                )
                            )
                            .border(1.dp, cardBorder, roundLg)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (m.live && m.sides.isNotEmpty()) {
                        TeamAccentStrip(sides = m.sides, league = m.league)
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            if (m.live) {
                                LiveBroadcastBadge()
                                if (m.league.isNotBlank() && m.league != "Demo") {
                                    MicroBadge(m.league)
                                }
                                T(m.detail, 12, true, cream.copy(alpha = 0.92f), lines = 1)
                            } else {
                                Box(
                                    Modifier.clip(pill)
                                        .background(glassLight)
                                        .border(0.75.dp, glassBorder, pill)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    T(m.league, 11, true, textSecondary, lines = 1)
                                }
                                T(m.detail, 12, true, if (m.state == "pre") amberHighlight else textSecondary, lines = 1)
                            }
                            if (m.close && !scoresHidden && m.live) {
                                MicroBadge("CLOSE", accent = true)
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (net.isNotBlank()) NetworkBroadcastPill(net)
                            if (m.eventId != "" && m.league in leagues) {
                                Box(
                                    Modifier.cinemaFocusable(
                                        shape = pill,
                                        showIdleBorder = true,
                                        backgroundColor = glassLight,
                                        onClick = { box = m },
                                    )
                                        .padding(horizontal = 9.dp, vertical = 3.dp)
                                ) {
                                    T("Stats", 11, true, cream, lines = 1)
                                }
                            }
                            if (m.sides.isNotEmpty()) {
                                Box(
                                    Modifier.cinemaFocusable(
                                        shape = CircleShape,
                                        showIdleBorder = true,
                                        backgroundColor = if (isFavTeam) amber.copy(alpha = 0.18f) else glassLight,
                                        onClick = { selected = m },
                                    )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    T(
                                        if (isFavTeam) "★" else "☆",
                                        12,
                                        true,
                                        if (isFavTeam) amber else textSecondary,
                                        lines = 1,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.75.dp, color = Color(0x16FFFFFF))

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            if (m.sides.isEmpty()) {
                                T(m.name, 15, true, cream, lines = 2)
                            } else {
                                m.sides.take(2).forEach { s ->
                                    val sInt = s.points.toIntOrNull()
                                    val isLeading = !scoresHidden && !tiedScore && sInt != null && sInt == maxSideScore
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .cinemaFocusable(
                                                shape = RoundedCornerShape(10.dp),
                                                onClick = {
                                                    if (scoresHidden) {
                                                        revealed[scoreKey] = true
                                                    } else if (m.league in leagues) {
                                                        teamDetail = Triple(m.league, s.name, s.logo)
                                                    } else if (hidden) {
                                                        revealed[scoreKey] = false
                                                    }
                                                },
                                            )
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    ) {
                                        TeamBadge(s.logo, s.short, s.name, size = 26.dp, league = m.league)
                                        T(
                                            s.short.ifBlank { s.name },
                                            15,
                                            true,
                                            if (m.state == "post" && !isLeading && !tiedScore && !scoresHidden) textSecondary else cream,
                                            Modifier.weight(1f),
                                            lines = 1,
                                        )
                                        if (scoresHidden) {
                                            Text(
                                                text = "••",
                                                color = textMuted,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        } else if (s.points.isNotBlank()) {
                                            Text(
                                                text = s.points,
                                                color = if (isLeading || m.live || tiedScore) cream else textSecondary,
                                                fontSize = 19.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                style = TextStyle(fontFeatureSettings = "tnum"),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Box(
                            Modifier.cinemaFocusable(
                                shape = pill,
                                selected = m.live,
                                showIdleBorder = !m.live,
                                backgroundColor =
                                    when {
                                        m.live -> amber
                                        isReminded -> amber.copy(alpha = 0.16f)
                                        else -> glassLight
                                    },
                                onClick = action,
                            )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            T(
                                if (m.live) {
                                    if (exact.size == 1 || matched.size == 1) "▶  Watch Live" else "Find Channel"
                                } else if (m.state == "pre") (if (isReminded) "✓ Reminded" else "Remind me")
                                else "Final",
                                13,
                                true,
                                if (m.live) obsidian else if (isReminded) amberHighlight else cream,
                                lines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Skeleton() {
    Row(horizontalArrangement = gap) {
        repeat(3) {
            Box(
                Modifier.width(240.dp)
                    .height(112.dp)
                    .background(surfaceElevated, roundLg)
                    .border(1.dp, glassBorder, roundLg)
            )
        }
    }
}

@Composable
fun Main.EventRow(label: String, entries: List<Airing>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T(label, 22, true, cream)
        val distinctEntries =
            remember(entries) {
                entries.distinctBy { it.program.label to it.program.start }.take(60)
            }
        LazyRow(
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(
                distinctEntries,
                key = { a -> "${a.channel.id}|${a.program.start}|${a.program.label}" },
                contentType = { "eventCard" },
            ) { a ->
                val live = a.program.start <= clock
                val chScrub = scrubbedChannel(a.channel)
                GlassCard(
                    modifier = Modifier.width(288.dp),
                    shape = roundLg,
                    onClick = {
                        if (live) tune(a.channel)
                        else
                            remind(
                                a.program.label,
                                a.channel.title,
                                a.program.start,
                                a.program.stop,
                            )
                    },
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (a.channel.local || a.program.image != null)
                            BroadcastArt(a, Modifier.fillMaxWidth().height(94.dp).clip(round))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Logo(a.channel.artworkUrl, 28)
                            T(chScrub.title, 14, true, amberHighlight, Modifier.weight(1f, false), lines = 1)
                            if (live) MicroBadge("LIVE", live = true)
                        }
                        T(a.program.label, 18, true, cream, lines = 2)
                        if (live)
                            Bar(
                                ((clock - a.program.start).toFloat() /
                                        (a.program.stop - a.program.start).coerceAtLeast(1L))
                                    .coerceIn(0f, 1f)
                            )
                        val reminded = !live && GameReminderManager.isReminded(p, a.program.label, a.program.start)
                        T(
                            if (live) "▶  Watch Live"
                            else if (reminded) localTime(a.program.start) + "  ·  ✓ Reminded"
                            else localTime(a.program.start) + "  ·  Remind me",
                            14,
                            true,
                            if (live) amber else if (reminded) amberHighlight else textSecondary,
                        )
                    }
                }
            }
        }
    }
}

internal fun Main.scoresHidden() = p.flag("hideScores") || p.flag("spoilerFree")

internal fun Main.toggleScores() {
    val hide = !scoresHidden()
    p.save("hideScores", hide)
    p.save("spoilerFree", false)
}
