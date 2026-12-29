package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore

@Composable
private fun Main.FavoriteTeamPickerDialog(
    match: Match,
    prefsSnapshot: Map<String, *>,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            Modifier.fillMaxWidth(),
            shape = roundLg,
            backgroundColor = surfaceElevated,
            hairline = true,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = gap) {
                T(match.name, 20, true, cream)
                match.sides.forEach { s ->
                    val isFav = isFavoriteTeam(s.name, match.league, prefsSnapshot)
                    B(
                        (if (isFav) "★ " else "☆ ") + s.name,
                        isFav,
                        Modifier.fillMaxWidth(),
                    ) {
                        val key = "team:" + s.name
                        val offKey = "team_off:" + s.name
                        if (isFav) {
                            p.save(key, false)
                            p.save(offKey, true)
                        } else {
                            p.save(offKey, false)
                            p.save(key, true)
                        }
                    }
                }
                B("Done", true, Modifier.fillMaxWidth()) { onDismiss() }
            }
        }
    }
}

@Composable
private fun Main.rememberLiveFeedsByMatch(
    matches: List<Match>,
    now: List<Airing>,
    prefsSnapshot: Map<String, *>,
    sportsIndex: SportsChannelIndex? = null,
): Map<String, List<GameFeedOption>> {
    val liveMatches = remember(matches) { matches.filter { it.live }.distinctBy(::matchStableKey) }
    if (liveMatches.isEmpty()) return emptyMap()

    fun compute(): Map<String, List<GameFeedOption>> =
        liveMatches.associate { m ->
            val exact =
                now.filter {
                    verified(m, it) || (m.league == "Demo" && it.channel.title == "Sports One")
                }
            val binding = sportsIndex?.bind(m)
            val matched = binding?.channels ?: matchGameChannels(m, now, channels)
            val feeds =
                buildGameFeedOptions(
                    match = m,
                    exactAirings = exact,
                    matchedChannels = matched,
                    cleanedTitle = { ch -> cleanedChannel(ch).displayTitle },
                    prefs = prefsSnapshot,
                    binding = binding,
                )
            matchStableKey(m) to feeds
        }

    return if (channels.size <= 200) {
        remember(liveMatches, now, channels, prefsSnapshot, sportsIndex) { compute() }
    } else {
        val asyncFeeds by
            produceState(emptyMap<String, List<GameFeedOption>>(), liveMatches, now, channels, prefsSnapshot, sportsIndex) {
                value = withContext(Dispatchers.Default) { compute() }
            }
        asyncFeeds
    }
}

@Composable
private fun Main.weeklyScheduleForDay(
    selectedDay: LocalDate,
    demo: Boolean,
): Pair<List<Match>, Boolean> {
    val zone = ZoneId.systemDefault()
    val today = remember(clock / 60000) { Instant.ofEpochMilli(clock).atZone(zone).toLocalDate() }

    if (demo) {
        val sample =
            remember(today, selectedDay) {
                fun at(dayOffset: Long, hour: Int, min: Int) =
                    today.plusDays(dayOffset).atTime(hour, min).atZone(zone).toInstant().toEpochMilli()
                fun sideWithLogo(name: String, short: String, league: String) =
                    Side(
                        name = name,
                        short = short,
                        logo = TeamBrandCatalog.resolveOfficialTeamLogo(null, name, short, league).orEmpty(),
                    )
                listOf(
                    Match("NBA", "Celtics at Knicks", listOf(sideWithLogo("Boston Celtics", "BOS", "NBA"), sideWithLogo("New York Knicks", "NYK", "NBA")), "pre", "7:30 PM", at(1, 19, 30), listOf("ESPN")),
                    Match("NHL", "Bruins at Rangers", listOf(sideWithLogo("Boston Bruins", "BOS", "NHL"), sideWithLogo("New York Rangers", "NYR", "NHL")), "pre", "7:00 PM", at(1, 19, 0), listOf("TNT")),
                    Match("NFL", "Chiefs at Bills", listOf(sideWithLogo("Kansas City Chiefs", "KC", "NFL"), sideWithLogo("Buffalo Bills", "BUF", "NFL")), "pre", "8:15 PM", at(2, 20, 15), listOf("NBC")),
                    Match("NBA", "Lakers at Nuggets", listOf(sideWithLogo("Los Angeles Lakers", "LAL", "NBA"), sideWithLogo("Denver Nuggets", "DEN", "NBA")), "pre", "10:00 PM", at(3, 22, 0), listOf("TNT")),
                    Match("NCAAM", "Duke at North Carolina", listOf(sideWithLogo("Duke Blue Devils", "DUKE", "NCAAM"), sideWithLogo("North Carolina Tar Heels", "UNC", "NCAAM")), "pre", "7:00 PM", at(4, 19, 0), listOf("ESPN")),
                    Match("NFL", "49ers at Lions", listOf(sideWithLogo("San Francisco 49ers", "SF", "NFL"), sideWithLogo("Detroit Lions", "DET", "NFL")), "pre", "4:25 PM", at(5, 16, 25), listOf("FOX")),
                    Match("NBA", "Bucks at 76ers", listOf(sideWithLogo("Milwaukee Bucks", "MIL", "NBA"), sideWithLogo("Philadelphia 76ers", "PHI", "NBA")), "pre", "6:00 PM", at(6, 18, 0), listOf("ABC")),
                ).filter { Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate() == selectedDay }
            }
        return sample to false
    }

    val cache = scheduleCache
    var loadingDay by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(selectedDay) {
        if (selectedDay in cache) return@LaunchedEffect
        loadingDay = selectedDay
        val ymd = selectedDay.format(DateTimeFormatter.BASIC_ISO_DATE)
        val paths = leagues.keys.toList()
        val limit = Semaphore(4)
        val perLeague = mutableMapOf<String, List<Match>>()
        coroutineScope {
            paths
                .map { l ->
                    launch {
                        limit.acquire()
                        try {
                            val parsed =
                                withContext(Dispatchers.IO) {
                                    parseSchedule(SportsFeed.readDate(l, ymd), l, selectedDay, selectedDay)
                                        .map { m ->
                                            m.copy(
                                                sides = m.sides.map { s ->
                                                    val logo =
                                                        TeamBrandCatalog.resolveOfficialTeamLogo(
                                                            existingLogo = s.logo,
                                                            name = s.name,
                                                            abbrev = s.short,
                                                            league = l,
                                                        ).orEmpty()
                                                    if (logo == s.logo) s else s.copy(logo = logo)
                                                }
                                            )
                                        }
                                }
                            perLeague[l] = parsed
                            cache[selectedDay] = perLeague.values.flatten().sortedBy { it.start }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Ignore individual unavailable leagues so others still show
                        } finally {
                            limit.release()
                        }
                    }
                }
                .joinAll()
        }
        if (selectedDay !in cache) cache[selectedDay] = emptyList()
        if (loadingDay == selectedDay) loadingDay = null
    }

    val list = cache[selectedDay].orEmpty()
    val isLoading = loadingDay == selectedDay || selectedDay !in cache
    return list to isLoading
}

@Composable
private fun Main.WeeklyScheduleSection(
    demo: Boolean,
    selectedLeague: String,
    wide: Boolean,
    prefsSnapshot: Map<String, *>,
    onPickFavorite: (Match) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val today = remember(clock / 60000) { Instant.ofEpochMilli(clock).atZone(zone).toLocalDate() }
    val days = remember(today) { (1L..6L).map { today.plusDays(it) } }
    var selectedDayIndex by remember { mutableIntStateOf(0) }

    val selectedDay = days.getOrElse(selectedDayIndex) { days.first() }
    val (dayMatches, loading) = weeklyScheduleForDay(selectedDay, demo)

    val filtered =
        remember(dayMatches, selectedLeague, prefsSnapshot) {
            dayMatches
                .filter { m ->
                    when (selectedLeague) {
                        "All", "Live" -> true
                        "My Teams" -> isFavoriteMatch(m, prefsSnapshot)
                        else -> m.league == selectedLeague
                    }
                }
                .sortedWith(
                    compareByDescending<Match> { isFavoriteMatch(it, prefsSnapshot) }
                        .thenBy { it.start }
                )
        }

    val dayFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val inlineDays = LocalConfiguration.current.screenWidthDp >= 960 && LocalDensity.current.fontScale <= 1.15f
        if (!inlineDays) T("Upcoming", 21, true, cream)
        H {
            if (inlineDays) T("Upcoming", 21, true, cream, Modifier.padding(end = 12.dp))
            days.forEachIndexed { idx, day ->
                val label = if (idx == 0) "Tomorrow" else day.format(dayFmt)
                SportsTab(label, selectedDayIndex == idx) { selectedDayIndex = idx }
            }
        }

        if (loading && dayMatches.isEmpty()) {
            Skeleton()
        } else if (filtered.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                T(
                    if (selectedLeague == "My Teams") "No favorite-team games scheduled on this day."
                    else "No $selectedLeague games scheduled for ${if (selectedDayIndex == 0) "Tomorrow" else selectedDay.format(dayFmt)}.",
                    15,
                    false,
                    textSecondary,
                    Modifier.padding(18.dp),
                )
            }
        } else {
            val uniqueFiltered = remember(filtered) { filtered.distinctBy(::matchStableKey) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val across = minOf(uniqueFiltered.size, if (maxWidth >= 1160.dp) 3 else if (maxWidth >= 760.dp) 2 else 1)
                val slot = (maxWidth - 14.dp * (across - 1)) / across
                LazyRow(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(
                        uniqueFiltered,
                        key = ::matchStableKey,
                        contentType = { "scheduleMatchCard" },
                    ) { m ->
                        val net = m.networks.joinToString(" / ")
                        val isFavTeam = isFavoriteMatch(m, prefsSnapshot)
                        val schedReminded = GameReminderManager.isReminded(p, m.name, m.start)
                        Box(Modifier.width(slot)) {
                        ScheduleMatchCard(
                            match = m,
                            wide = wide,
                            isFavorite = isFavTeam,
                            isReminded = schedReminded,
                            onToggleFavorite = { onPickFavorite(m) },
                            onRemind = {
                                remind(m.name, net.ifBlank { m.league }, m.start, m.start + 10800000)
                            },
                        )
                        }
                    }
                }
            }
        }
    }
}

private val boardInk = Color(0xFF101621)
private val boardLiveRed = Color(0xFFFF7479)

private fun Match.whenText(): String = when {
    live -> detail.ifBlank { "Live" }
    state == "post" -> "Final"
    start > 0 -> localTime(start)
    else -> detail.ifBlank { "TBD" }
}

@Composable
private fun SportsTab(label: String, active: Boolean, action: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(round).clickable(
        role = androidx.compose.ui.semantics.Role.Tab, onClick = action
    ).semantics { selected = active }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        T(label, 16, true, if (active) amber else textSecondary, lines = 1)
        if (active) Box(Modifier.align(Alignment.BottomCenter).width(25.dp).height(3.dp).background(amber, round))
    }
}

@Composable
private fun ScoreLine(m: Match, active: Boolean, hidden: Boolean, favorite: Boolean, pick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(round).background(if (active) Color(0xFF252631) else Color.Transparent)
            .semantics { selected = active }.clickable(onClick = pick).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(40.dp).background(if (active) amber else Color.Transparent, round))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (m.sides.size < 2) T(m.name, 15, true)
            else m.sides.take(2).forEach { team ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TeamBadge(team.logo, team.short, team.name, 24.dp, league = m.league, showBrandRing = false)
                    T(team.name, 14, true, cream, Modifier.weight(1f), 1)
                    if (!hidden && m.state != "pre") T(team.points, 16, true, cream, lines = 1)
                }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            T((if (favorite) "★  " else "") + m.league, 12, true, if (favorite) amber else textMuted, lines = 1)
            T(if (hidden && m.state != "pre") "Hidden" else m.whenText(), 13, true,
                if (m.live) boardLiveRed else textSecondary, Modifier.widthIn(max = 112.dp), 1)
        }
    }
}

@Composable
private fun Main.MatchStage(
    m: Match, wide: Boolean, favorite: Boolean, concealed: Boolean,
    feeds: List<GameFeedOption>, reveal: () -> Unit, chooseChannel: () -> Unit,
    favoritePicker: () -> Unit, stats: () -> Unit, mod: Modifier,
) {
    val a = m.sides.firstOrNull()
    val b = m.sides.getOrNull(1)
    fun tint(side: Side?) = side?.let { teamPrimaryAccentColor(it.name, it.short, m.league) } ?: amber
    val left = tint(a)
    val right = tint(b)
    val net = formatShortNetworkBadge(m.networks)
    val time = m.whenText()
    val tag = when {
        m.live -> "LIVE"
        m.state == "post" -> "FINAL"
        m.start > 0 -> Instant.ofEpochMilli(m.start).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE, MMM d")).uppercase()
        else -> "UPCOMING"
    }
    var picking by remember(matchStableKey(m)) { mutableStateOf(false) }
    if (picking) Dialog(onDismissRequest = { picking = false }) {
        Column(Modifier.fillMaxWidth().clip(roundLg).background(boardInk)
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = gap) {
            T("Choose broadcast", 21, true)
            feeds.forEach { feed ->
                B(feed.label.ifBlank { feed.channel.title }, feed.isFavoriteFeed, Modifier.fillMaxWidth()) {
                    picking = false
                    tune(feed.channel)
                }
            }
            B("All channels") { picking = false; chooseChannel() }
            B("Close") { picking = false }
        }
    }
    Column(mod.testTag("featured-match").clip(roundLg).background(boardInk).drawBehind {
        val w = size.width
        val h = size.height
        drawRect(Brush.horizontalGradient(listOf(left.copy(alpha = .42f), Color.Transparent, right.copy(alpha = .42f))))
        drawRect(Brush.verticalGradient(listOf(boardInk.copy(alpha = .35f), Color.Transparent, boardInk.copy(alpha = .94f))))
        val line = Color.White.copy(alpha = .075f)
        val stroke = Stroke(1.4.dp.toPx())
        for (x in listOf(-.05f, 1.05f)) {
            drawCircle(line, w * .31f, Offset(w*x, h*.45f), style = stroke)
            drawCircle(line, w * .35f, Offset(w*x, h*.45f), style = stroke)
        }
        drawCircle(line, h*.24f, Offset(w*.5f, h*.44f), style = stroke)
    }.border(1.dp, glassBorder, roundLg).padding(horizontal = if (wide) 22.dp else 14.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(if (m.live) "●  LIVE" else tag, 13, true, if (m.live) boardLiveRed else amber, lines = 1)
            T("   /   " + listOf(m.league, net).filter { it.isNotBlank() }.joinToString("   ·   "), 14, true, cream, Modifier.weight(1f), 1)
            if (m.sides.isNotEmpty()) Box(Modifier.size(48.dp).clip(round).clickable(
                onClickLabel = "Manage favorite teams", onClick = favoritePicker), contentAlignment = Alignment.Center) {
                T(if (favorite) "★" else "☆", 26, true, if (favorite) amber else cream)
            }
        }
        if (a != null && b != null) {
            val separateNames = !wide && LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 380f
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun RowScope.teamSide(side: Side) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TeamBadge(side.logo, side.short, side.name, if (wide) 84.dp else 56.dp, league = m.league)
                        if (!separateNames) Text(side.name, color = cream, fontSize = (if (wide) 19 else 15).sp,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                teamSide(a)
                Column(Modifier.widthIn(max = if (wide) 174.dp else 104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        m.state == "pre" -> {
                            T("VS", 16, true, textSecondary)
                            T(time, if (wide) 23 else 16, true, cream, lines = 1)
                        }
                        concealed -> B("Reveal") { reveal() }
                        else -> {
                            T(a.points.ifBlank { "–" } + " : " + b.points.ifBlank { "–" },
                                if (wide) 34 else 19, true, cream, lines = 1)
                            T(time, 14, true, if (m.live) boardLiveRed else textSecondary, lines = 1)
                        }
                    }
                }
                teamSide(b)
            }
            if (separateNames) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(a, b).forEach { side ->
                        Text(side.name, Modifier.weight(1f), color = cream, fontSize = 15.sp,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else T(m.name, 22, true)
        H {
            if (m.live) {
                B(if (feeds.isEmpty()) "Find channel" else "▶  Watch live", true) {
                    if (feeds.isEmpty()) chooseChannel() else tune(feeds.first().channel)
                }
                if (feeds.size > 1) B("Feeds") { picking = true }
            } else if (m.state == "pre") {
                val set = GameReminderManager.isReminded(p, m.name, m.start)
                B(if (set) "Reminder set" else "Remind me", true) {
                    remind(m.name, m.networks.joinToString(" / ").ifBlank { m.league }, m.start, m.start + 10800000)
                }
            }
            if (m.eventId.isNotBlank() && m.league in leagues) B("Game stats", m.state == "post") { stats() }
            else if (m.state == "post" && m.sides.isNotEmpty()) B("My teams") { favoritePicker() }
        }
    }
}

@Composable
fun Main.OpenSports(wide: Boolean) {
    val uiState by sportsHubEngine.uiState.collectAsState()
    val demo = channels.firstOrNull()?.local == true
    val prefsSnapshot = remember(p.revision) { p.prefs.all }

    LaunchedEffect(demo) {
        if (!demo) ensureScorePolling()
    }

    val snapshotChannels = channels
    val snapshotLiveMatches = liveMatches
    val snapshotPrograms = programs
    val snapshotClockMinute = clock / 60_000L
    val snapshotRevision = p.revision
    val snapshotScoreNote = scoreNote
    LaunchedEffect(
        snapshotLiveMatches,
        snapshotChannels,
        snapshotPrograms,
        snapshotClockMinute,
        snapshotRevision,
        snapshotScoreNote,
    ) {
        syncSportsHubEngine(immediate = snapshotChannels.size <= 200)
    }

    val sportsIndex: SportsChannelIndex? =
        if (channels.size <= 200) {
            remember(channels, uiState.nowAirings) {
                if (channels.isEmpty()) null else SportsChannelIndex(channels, uiState.nowAirings)
            }
        } else {
            val asyncIndex by
                produceState<SportsChannelIndex?>(null, channels, uiState.nowAirings) {
                    val currentChannels = channels
                    val currentAirings = uiState.nowAirings
                    value =
                        withContext(Dispatchers.Default) {
                            if (currentChannels.isEmpty()) null
                            else SportsChannelIndex(currentChannels, currentAirings)
                        }
                }
            asyncIndex
        }

    var channelPick by remember { mutableStateOf<Pair<Match, GameChannelBinding>?>(null) }
    var teamPicker by remember { mutableStateOf<Match?>(null) }
    var statsMatch by remember { mutableStateOf<Match?>(null) }
    var showStatsDialog by remember { mutableStateOf(false) }
    var showStandings by remember { mutableStateOf(false) }
    var showMyTeamsManager by remember { mutableStateOf(false) }
    val selectedLeague = uiState.selectedLeague
    val hidden = scoresHidden()
    val revealed = remember(hidden) { mutableStateMapOf<String, Boolean>() }

    fun bindGameChannels(game: Match): GameChannelBinding {
        val indexed = sportsIndex?.bind(game)
        if (game.feeds.isEmpty()) {
            if (indexed != null) return indexed
            val fallbackMatched = if (game.live) matchGameChannels(game, uiState.nowAirings, channels) else emptyList()
            val choices =
                fallbackMatched.map { ch ->
                    ChannelFeedChoice(
                        channel = ch,
                        feedLabel = cleanedChannel(ch).displayTitle.ifBlank { ch.title },
                    )
                }
            return GameChannelBinding(
                primaryChannel = choices.firstOrNull()?.channel,
                feedOptions = choices,
                suggestedChannels = emptyList(),
            )
        }
        val mergedById = LinkedHashMap<String, ChannelFeedChoice>()
        for (bf in game.feeds) {
            val label =
                listOf(bf.feedLabel, bf.networkTag)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                    .ifBlank { cleanedChannel(bf.channel).displayTitle.ifBlank { bf.channel.title } }
            mergedById[bf.channel.id] =
                ChannelFeedChoice(
                    channel = bf.channel,
                    feedLabel = label,
                    feedBadge = bf.feedLabel,
                    networkBadge = bf.networkTag,
                    score = 500,
                )
        }
        if (indexed != null) {
            for (opt in indexed.feedOptions) {
                if (opt.channel.id !in mergedById) {
                    mergedById[opt.channel.id] = opt
                }
            }
        }
        val choices = mergedById.values.toList()
        return GameChannelBinding(
            primaryChannel = choices.firstOrNull()?.channel ?: indexed?.primaryChannel,
            feedOptions = choices,
            suggestedChannels = if (choices.isEmpty()) indexed?.suggestedChannels.orEmpty() else emptyList(),
        )
    }

    val openChannelPicker: (Match) -> Unit = { m ->
        val binding = bindGameChannels(m)
        if (binding.feedOptions.size == 1) {
            tune(binding.feedOptions.first().channel)
        } else {
            channelPick = m to binding
        }
    }

    channelPick?.let { (game, binding) ->
        PickChannel(
            title = game.name,
            options = binding.channels,
            subtitle = game.networks.joinToString(" / "),
            emptyMessage =
                if (game.networks.isNotEmpty())
                    "No ${game.networks.joinToString(" / ")} channels found in your playlist."
                else "No matching channels found for this game in your playlist.",
            onBrowseAll = { go(0) },
            feedLabels = binding.feedLabels,
            suggestedOptions = binding.suggestedChannels,
            onTune = { ch -> tune(ch) },
        ) { channelPick = null }
    }

    teamPicker?.let { m ->
        FavoriteTeamPickerDialog(m, prefsSnapshot) { teamPicker = null }
    }

    if (showMyTeamsManager) {
        MyTeamsManagerDialog(initialLeague = selectedLeague) {
            showMyTeamsManager = false
        }
    }

    if (showStandings) {
        StandingsDialog(selectedLeague) { showStandings = false }
    }

    val allCardMatches = remember(uiState.allMatches) { uiState.allMatches.map { it.match } }
    val liveFeedsByMatch = rememberLiveFeedsByMatch(allCardMatches, uiState.nowAirings, prefsSnapshot, sportsIndex)

    if (showStatsDialog) {
        val activeMatch = statsMatch
        val watchLiveForStats: (() -> Unit)? =
            if (activeMatch != null && activeMatch.live && channels.any { it.url.isNotBlank() }) {
                {
                    showStatsDialog = false
                    statsMatch = null
                    val feeds = liveFeedsByMatch[matchStableKey(activeMatch)].orEmpty()
                    if (feeds.size == 1) {
                        tune(feeds.first().channel)
                    } else {
                        openChannelPicker(activeMatch)
                    }
                }
            } else null
        Dialog(
            onDismissRequest = {
                showStatsDialog = false
                statsMatch = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            StatsPanel(
                Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.90f),
                match = activeMatch,
                onWatchLive = watchLiveForStats,
            ) {
                showStatsDialog = false
                statsMatch = null
            }
        }
    }

    val scheduleSnapshot = remember { derivedStateOf { scheduleCache.values.flatten() } }.value
    val spotlightGames =
        remember(uiState.allMatches, scheduleSnapshot, selectedLeague, prefsSnapshot, snapshotClockMinute) {
            val boardFavs = uiState.allMatches.filter { it.isFavorite }.map { it.match }
            val schedFavs = scheduleSnapshot.filter { it.start > clock && isFavoriteMatch(it, prefsSnapshot) }
            (boardFavs + schedFavs)
                .distinctBy(::matchStableKey)
                .filter { m ->
                    when (selectedLeague) {
                        "All", "My Teams" -> true
                        "Live" -> m.live
                        else -> m.league == selectedLeague
                    }
                }
                .sortedWith(
                    compareByDescending<Match> { it.live }
                        .thenBy { it.state == "post" }
                        .thenBy { it.start }
                )
        }

    val openStats: (Match) -> Unit = { match ->
        statsMatch = match
        showStatsDialog = true
    }

    var options by remember { mutableStateOf(false) }
    if (options) Dialog(onDismissRequest = { options = false }) {
        Column(Modifier.fillMaxWidth().clip(roundLg).background(boardInk)
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = gap) {
            T("Sports options", 22, true)
            B("Manage teams", mod = Modifier.fillMaxWidth()) { options = false; showMyTeamsManager = true }
            B("Standings", mod = Modifier.fillMaxWidth()) { options = false; showStandings = true }
            B(if (hidden) "Show scores" else "Hide scores", mod = Modifier.fillMaxWidth()) { toggleScores(); options = false }
            B(if (uiState.isRefreshing) "Refreshing…" else "Refresh scores", mod = Modifier.fillMaxWidth()) {
                if (!uiState.isRefreshing) {
                    if (!demo) refreshScoresNow() else syncSportsHubEngine(immediate = true)
                    options = false
                }
            }
            B("Close", true, Modifier.fillMaxWidth()) { options = false }
        }
    }
    val starred = remember(spotlightGames) { spotlightGames.mapTo(mutableSetOf(), ::matchStableKey) }
    val games = remember(spotlightGames, uiState.filteredMatches) {
        (spotlightGames + uiState.filteredMatches.map { it.match }).distinctBy(::matchStableKey)
    }
    var selectedKey by remember(selectedLeague) { mutableStateOf<String?>(null) }
    // Feed-only games can receive a fresh start time on every guide refresh.
    fun selectionKey(m: Match) = when {
        m.eventId.isNotBlank() -> m.league + ":" + m.eventId
        m.live -> m.league + ":" + m.name
        else -> matchStableKey(m)
    }
    val scale = LocalDensity.current.fontScale
    val split = wide && LocalConfiguration.current.screenWidthDp >= 900 && scale <= 1.23f
    val stageHeight = if (split) (68 + minOf(4, maxOf(3, games.size)) * (73 + 44 * (scale - 1f).coerceAtLeast(0f))).dp else 300.dp
    val useLarge = LocalConfiguration.current.screenWidthDp >= 600 && scale <= 1.3f
    fun scoreId(m: Match) = "${m.league}|${m.eventId}|${m.name}"
    fun masked(m: Match) = hidden && revealed[scoreId(m)] != true

    LazyColumn(
        Modifier.fillMaxSize().testTag("sports-page"),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 30.dp),
    ) {
        item(key = "sports-filters") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 10.dp).horizontalScroll(rememberScrollState())) {
                    uiState.availableLeagues.forEach { league ->
                        SportsTab(league, selectedLeague == league) { sportsHubEngine.selectLeague(league) }
                    }
                }
                if (split) SportsTab("Standings", false) { showStandings = true }
                B(if (split) "Options" else "More") { options = true }
            }
        }
        item(key = "sports-board") {
            val feature = games.find { selectionKey(it) == selectedKey } ?: games.firstOrNull()
            if (feature == null) {
                if (uiState.scoreNote.startsWith("Checking scores")) Skeleton()
                else Column(Modifier.fillMaxWidth().clip(roundLg).background(boardInk).padding(22.dp),
                    verticalArrangement = gap) {
                    T(when {
                        selectedLeague == "My Teams" -> "No games for your teams"
                        selectedLeague == "Live" -> "No live games right now"
                        uiState.scoreNote == "Scores unavailable" -> "Scores unavailable"
                        else -> "No games listed today"
                    }, 20, true)
                    H {
                        if (selectedLeague == "My Teams") B("Manage teams", true) { showMyTeamsManager = true }
                        if (selectedLeague != "All") B("All games") { sportsHubEngine.selectLeague("All") }
                        if (!demo) B("Refresh") { refreshScoresNow() }
                    }
                }
            } else {
                val stage: @Composable (Modifier) -> Unit = { mod ->
                    MatchStage(feature, useLarge, matchStableKey(feature) in starred, masked(feature),
                        liveFeedsByMatch[matchStableKey(feature)].orEmpty().ifEmpty {
                            buildGameFeedOptions(feature, emptyList(), emptyList(), { it.title }, prefsSnapshot)
                        },
                        { revealed[scoreId(feature)] = true }, { openChannelPicker(feature) },
                        { teamPicker = feature }, { openStats(feature) }, mod.heightIn(min = stageHeight))
                }
                val board: @Composable (Modifier) -> Unit = { mod ->
                    Column(mod.clip(roundLg).background(boardInk).padding(12.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            T("Scoreboard", 19, true, cream, Modifier.weight(1f), 1)
                            T(if (hidden) "Scores hidden" else uiState.scoreNote, 12, false, textSecondary, lines = 1)
                        }
                        Spacer(Modifier.height(8.dp))
                        key(selectedLeague) {
                            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("scoreboard-list")) {
                                items(games, key = ::matchStableKey) { game ->
                                    ScoreLine(game, matchStableKey(game) == matchStableKey(feature), masked(game),
                                        matchStableKey(game) in starred) { selectedKey = selectionKey(game) }
                                }
                            }
                        }
                    }
                }
                if (split && games.size > 1) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        stage(Modifier.weight(1.42f))
                        board(Modifier.weight(1f).height(stageHeight))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        stage(Modifier.fillMaxWidth())
                        if (games.size > 1) board(Modifier.fillMaxWidth().height((68 + games.size.coerceAtMost(4)*80*scale).dp))
                    }
                }
            }
        }

        // (3) This Week's Schedule (Tomorrow + next 5 days with ScheduleMatchCard)
        item(key = "sports-weekly", contentType = "weeklySection") {
            WeeklyScheduleSection(
                demo = demo,
                selectedLeague = selectedLeague,
                wide = wide,
                prefsSnapshot = prefsSnapshot,
                onPickFavorite = { m -> teamPicker = m },
            )
        }

        // (4) Sports Channels shelf (pre-computed off-main-thread by SportsHubEngine)
        if (uiState.sportsChannels.isNotEmpty()) {
            item(key = "sports-channels", contentType = "channelShelf") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    T("Sports Channels", 20, true, cream)
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            uiState.sportsChannels,
                            key = { card -> card.channel.id },
                            contentType = { "sportsChannelCard" },
                        ) { card ->
                            val ch = card.channel
                            val chCleaned = card.cleaned
                            val brokenImg = card.brokenLogo
                            val matchup = card.matchup
                            val isFavSportsCh = card.isFavorite
                            GlassCard(
                                modifier = Modifier.width(if (wide) 248.dp else 208.dp),
                                shape = round,
                                selected = isFavSportsCh,
                                hairline = true,
                                onClick = { tune(ch) },
                            ) {
                                Column(
                                    Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val brand = chCleaned.brandInfo
                                        Box(
                                            Modifier.size(34.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (brand != null && brokenImg)
                                                        Brush.linearGradient(
                                                            listOf(
                                                                brand.accentColor.copy(alpha = 0.8f),
                                                                brand.secondaryColor,
                                                            )
                                                        )
                                                    else Brush.linearGradient(listOf(glassLight, glassLight))
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (!brokenImg) {
                                                Logo(ch.artworkUrl, 28)
                                            } else {
                                                val monogram =
                                                    brand?.monogram ?: card.displayTitle.take(3).uppercase()
                                                T(monogram, 11, true, cream, lines = 1)
                                            }
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (isFavSportsCh) {
                                                T("★", 13, true, amber, lines = 1)
                                            }
                                            card.badge?.let { badge ->
                                                MicroBadge(badge, accent = true)
                                            }
                                        }
                                    }
                                    T(card.displayTitle, 15, true, cream, lines = 1)
                                    T(
                                        card.subtitle,
                                        13,
                                        matchup != null,
                                        if (isFavSportsCh) amberHighlight else textSecondary,
                                        lines = 2,
                                    )
                                    T("▶  Watch Live", 12, true, amber, lines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
