package tv.lantern

import androidx.compose.foundation.background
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            T("This Week's Schedule", 20, true, cream)
            T("Next 6 days", 13, false, textMuted)
        }

        H {
            days.forEachIndexed { idx, day ->
                val label = if (idx == 0) "Tomorrow" else day.format(dayFmt)
                Chip(label, selectedDayIndex == idx) { selectedDayIndex = idx }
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
            LazyRow(
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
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

@Composable
private fun Main.SportsLiveSection(
    allMatches: List<SportsHubMatchCardState>,
    filteredMatches: List<SportsHubMatchCardState>,
    scoreNoteText: String,
    feedsByMatchKey: Map<String, List<GameFeedOption>>,
    selectedLeague: String,
    wide: Boolean,
    hidden: Boolean,
    revealed: MutableMap<String, Boolean>,
    onPickChannel: (Match) -> Unit,
    onPickFavorite: (Match) -> Unit,
    onOpenStats: (Match) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            T("Live Scores", 20, true, cream)
            T(
                scoreNoteText,
                13,
                false,
                textMuted,
                lines = 1,
            )
        }

        if (allMatches.isEmpty()) {
            if (scoreNoteText == "Checking scores…") Skeleton()
            else
                GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                    T(
                        if (scoreNoteText == "Scores unavailable") "Scores unavailable — retrying automatically."
                        else "No games listed today.",
                        15,
                        false,
                        textSecondary,
                        Modifier.padding(18.dp),
                    )
                }
        } else if (filteredMatches.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                T(
                    if (selectedLeague == "My Teams") "Tap ☆ on a game card to follow your favorite teams."
                    else "No $selectedLeague games listed right now. Try All.",
                    15,
                    false,
                    textSecondary,
                    Modifier.padding(18.dp),
                )
            }
        } else {
            val uniqueSorted = remember(filteredMatches) { filteredMatches.distinctBy { it.key } }
            LazyRow(
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(
                    uniqueSorted,
                    key = { it.key },
                    contentType = { "sportsHubMatchCard" },
                ) { card ->
                    val m = card.match
                    val net = m.networks.joinToString(" / ")
                    val feeds = feedsByMatchKey[card.key].orEmpty()
                    val scoresHidden = hidden && revealed[card.scoreKey] != true
                    val canOpenStats = m.eventId.isNotBlank() && m.league in leagues

                    SportsHubMatchCard(
                        match = m,
                        wide = wide,
                        clockMs = clock,
                        isFavorite = card.isFavorite,
                        scoresHidden = scoresHidden,
                        feeds = feeds,
                        isReminded = card.isReminded,
                        canOpenStats = canOpenStats,
                        onRevealScore = { revealed[card.scoreKey] = true },
                        onWatchFeed = { ch -> tune(ch) },
                        onFindChannel = { onPickChannel(m) },
                        onRemind = { remind(m.name, net.ifBlank { m.league }, m.start, m.start + 10800000) },
                        onOpenStats = { onOpenStats(m) },
                        onToggleFavorite = { onPickFavorite(m) },
                    )
                }
            }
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

    val scheduleSnapshot = scheduleCache.values.flatten()
    val spotlightGames =
        remember(uiState.allMatches, scheduleSnapshot, selectedLeague, prefsSnapshot) {
            val boardFavs = uiState.allMatches.filter { it.isFavorite }.map { it.match }
            val schedFavs = scheduleSnapshot.filter { isFavoriteMatch(it, prefsSnapshot) }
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

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item(key = "sports-filters", contentType = "filterBar") {
            if (wide) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        H {
                            uiState.availableLeagues.forEach { l ->
                                Chip(l, selectedLeague == l) { sportsHubEngine.selectLeague(l) }
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    H {
                        Chip("Manage Teams") { showMyTeamsManager = true }
                        Chip("Standings") { showStandings = true }
                        Chip(if (uiState.isRefreshing) "Refreshing…" else "Refresh", uiState.isRefreshing) {
                            if (!uiState.isRefreshing) {
                                if (!demo) refreshScoresNow() else syncSportsHubEngine(immediate = true)
                            }
                        }
                        Chip(if (hidden) "Show scores" else "Hide scores") { toggleScores() }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    H {
                        uiState.availableLeagues.forEach { l ->
                            Chip(l, selectedLeague == l) { sportsHubEngine.selectLeague(l) }
                        }
                    }
                    H {
                        Chip("Manage Teams") { showMyTeamsManager = true }
                        Chip("Standings") { showStandings = true }
                        Chip(if (uiState.isRefreshing) "Refreshing…" else "Refresh", uiState.isRefreshing) {
                            if (!uiState.isRefreshing) {
                                if (!demo) refreshScoresNow() else syncSportsHubEngine(immediate = true)
                            }
                        }
                        Chip(if (hidden) "Show scores" else "Hide scores") { toggleScores() }
                    }
                }
            }
        }

        // (1) My Teams Spotlight Carousel (when favorite games exist)
        if (spotlightGames.isNotEmpty()) {
            item(key = "sports-spotlight", contentType = "spotlightCarousel") {
                MyTeamsSpotlightCarousel(
                    matches = spotlightGames,
                    wide = wide,
                    clockMs = clock,
                    scoresHidden = hidden,
                    revealedKeys = revealed,
                    prefsSnapshot = prefsSnapshot,
                    feedsForMatch = { m -> liveFeedsByMatch[matchStableKey(m)].orEmpty() },
                    isReminded = { m -> GameReminderManager.isReminded(p, m.name, m.start) },
                    canOpenStats = { m -> m.eventId.isNotBlank() && m.league in leagues },
                    onRevealScore = { key -> revealed[key] = true },
                    onWatchFeed = { _, ch -> tune(ch) },
                    onFindChannel = openChannelPicker,
                    onRemind = { m ->
                        val net = m.networks.joinToString(" / ").ifBlank { m.league }
                        remind(m.name, net, m.start, m.start + 10800000)
                    },
                    onOpenStats = openStats,
                    onToggleFavorite = { m -> teamPicker = m },
                )
            }
        }

        // (2) Live & Today Matchups (SportsHubMatchCard)
        item(key = "sports-live", contentType = "liveSection") {
            SportsLiveSection(
                allMatches = uiState.allMatches,
                filteredMatches = uiState.filteredMatches,
                scoreNoteText = uiState.scoreNote,
                feedsByMatchKey = liveFeedsByMatch,
                selectedLeague = selectedLeague,
                wide = wide,
                hidden = hidden,
                revealed = revealed,
                onPickChannel = openChannelPicker,
                onPickFavorite = { m -> teamPicker = m },
                onOpenStats = openStats,
            )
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
