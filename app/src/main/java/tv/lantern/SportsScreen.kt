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
): Map<String, List<GameFeedOption>> {
    val liveMatches = remember(matches) { matches.filter { it.live }.distinctBy(::matchStableKey) }
    if (liveMatches.isEmpty()) return emptyMap()

    fun compute(): Map<String, List<GameFeedOption>> =
        liveMatches.associate { m ->
            val exact =
                now.filter {
                    verified(m, it) || (m.league == "Demo" && it.channel.title == "Sports One")
                }
            val matched = matchGameChannels(m, now, channels)
            val feeds =
                buildGameFeedOptions(
                    match = m,
                    exactAirings = exact,
                    matchedChannels = matched,
                    cleanedTitle = { ch -> cleanedChannel(ch).displayTitle },
                    prefs = prefsSnapshot,
                )
            matchStableKey(m) to feeds
        }

    return if (channels.size <= 200) {
        remember(liveMatches, now, channels, prefsSnapshot) { compute() }
    } else {
        val asyncFeeds by
            produceState(emptyMap<String, List<GameFeedOption>>(), liveMatches, now, channels, prefsSnapshot) {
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
                listOf(
                    Match("NBA", "Celtics at Knicks", listOf(Side("Boston Celtics", "BOS"), Side("New York Knicks", "NYK")), "pre", "7:30 PM", at(1, 19, 30), listOf("ESPN")),
                    Match("NHL", "Bruins at Rangers", listOf(Side("Boston Bruins", "BOS"), Side("New York Rangers", "NYR")), "pre", "7:00 PM", at(1, 19, 0), listOf("TNT")),
                    Match("NFL", "Chiefs at Bills", listOf(Side("Kansas City Chiefs", "KC"), Side("Buffalo Bills", "BUF")), "pre", "8:15 PM", at(2, 20, 15), listOf("NBC")),
                    Match("NBA", "Lakers at Nuggets", listOf(Side("Los Angeles Lakers", "LAL"), Side("Denver Nuggets", "DEN")), "pre", "10:00 PM", at(3, 22, 0), listOf("TNT")),
                    Match("NCAAM", "Duke at North Carolina", listOf(Side("Duke Blue Devils", "DUKE"), Side("North Carolina Tar Heels", "UNC")), "pre", "7:00 PM", at(4, 19, 0), listOf("ESPN")),
                    Match("NFL", "49ers at Lions", listOf(Side("San Francisco 49ers", "SF"), Side("Detroit Lions", "DET")), "pre", "4:25 PM", at(5, 16, 25), listOf("FOX")),
                    Match("NBA", "Bucks at 76ers", listOf(Side("Milwaukee Bucks", "MIL"), Side("Philadelphia 76ers", "PHI")), "pre", "6:00 PM", at(6, 18, 0), listOf("ABC")),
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
    matches: List<Match>,
    feedsByMatchKey: Map<String, List<GameFeedOption>>,
    selectedLeague: String,
    wide: Boolean,
    hidden: Boolean,
    revealed: MutableMap<String, Boolean>,
    prefsSnapshot: Map<String, *>,
    onPickChannel: (Match) -> Unit,
    onPickFavorite: (Match) -> Unit,
    onOpenStats: (Match) -> Unit,
) {
    val sorted =
        remember(matches, selectedLeague, hidden, prefsSnapshot) {
            matches
                .filter { m ->
                    when (selectedLeague) {
                        "All" -> true
                        "Live" -> m.live
                        "My Teams" -> isFavoriteMatch(m, prefsSnapshot)
                        else -> m.league == selectedLeague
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            T("Live Scores", 20, true, cream)
            T(
                if (channels.firstOrNull()?.local == true) "Sample scores" else scoreNote,
                13,
                false,
                textMuted,
                lines = 1,
            )
        }

        if (matches.isEmpty()) {
            if (scoreNote == "Checking scores…") Skeleton()
            else
                GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                    T(
                        if (scoreNote == "Scores unavailable") "Scores unavailable — retrying automatically."
                        else "No games listed today.",
                        15,
                        false,
                        textSecondary,
                        Modifier.padding(18.dp),
                    )
                }
        } else if (sorted.isEmpty()) {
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
            val uniqueSorted = remember(sorted) { sorted.distinctBy(::matchStableKey) }
            LazyRow(
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(
                    uniqueSorted,
                    key = ::matchStableKey,
                    contentType = { "sportsHubMatchCard" },
                ) { m ->
                    val net = m.networks.joinToString(" / ")
                    val feeds = feedsByMatchKey[matchStableKey(m)].orEmpty()
                    val isFavTeam = isFavoriteMatch(m, prefsSnapshot)
                    val scoreKey = "${m.league}|${m.eventId}|${m.name}"
                    val scoresHidden = hidden && revealed[scoreKey] != true
                    val isReminded = m.state == "pre" && GameReminderManager.isReminded(p, m.name, m.start)
                    val canOpenStats = m.eventId.isNotBlank() && m.league in leagues

                    SportsHubMatchCard(
                        match = m,
                        wide = wide,
                        clockMs = clock,
                        isFavorite = isFavTeam,
                        scoresHidden = scoresHidden,
                        feeds = feeds,
                        isReminded = isReminded,
                        canOpenStats = canOpenStats,
                        onRevealScore = { revealed[scoreKey] = true },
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

private fun filterSportsChannels(
    healthSweeper: ChannelHealthSweeper,
    channels: List<Item>,
    mirrorHealth: MirrorHealth?,
): List<Item> =
    healthSweeper
        .filterAndOrderChannels(channels, mirrorHealth)
        .filter { sportsPattern.containsMatchIn(it.genre + " " + it.title + " " + it.now) }

private fun tagAndSortSportsChannels(
    sportsChannels: List<Item>,
    programs: Map<String, List<Program>>,
    nowMs: Long,
    prefs: Map<String, *>,
): List<Triple<Item, NowNextInfo, Pair<ParsedSportsMatchup?, Boolean>>> =
    sportsChannels
        .distinctBy { it.id }
        .map { ch ->
            val list = if (ch.local) emptyList() else programs[ch.channel].orEmpty()
            val nowNext =
                computeNowAndNext(
                    programs = list,
                    nowMs = nowMs,
                    fallbackNow = ch.now.ifEmpty { "No guide" },
                    fallbackNext = ch.next.ifEmpty { "—" },
                )
            val nowTitle = if (nowNext.nowTitle == "No guide") ch.now else nowNext.nowTitle
            val matchup =
                parseSportsMatchup(
                    channelTitle = ch.title,
                    programTitle = nowTitle,
                    programDescription = ch.description,
                    channelCategory = ch.genre,
                )
            val isFav =
                matchup != null &&
                    (matchup.isFavoriteMatch ||
                        isFavoriteTeam(matchup.awayTeam, matchup.league, prefs) ||
                        isFavoriteTeam(matchup.homeTeam, matchup.league, prefs))
            Triple(ch, nowNext, matchup to isFav)
        }
        .sortedWith(
            compareByDescending<Triple<Item, NowNextInfo, Pair<ParsedSportsMatchup?, Boolean>>> {
                it.third.second
            }.thenByDescending { it.third.first != null }
        )

@Composable
fun Main.OpenSports(wide: Boolean) {
    val demo = channels.firstOrNull()?.local == true
    val board = scoreFeed()
    val listings by
        produceState(emptyList<Airing>(), channels, programs, clock / 60000) {
            val list = channels
            val guide = programs
            val time = clock
            value = withContext(Dispatchers.Default) { events(list, guide, time) }
        }
    val now =
        remember(listings, clock) {
            listings.filter { it.program.start <= clock && it.program.stop > clock }
        }
    val prefsSnapshot = remember(p.revision) { p.prefs.all }
    val sportsChannels: List<Item> =
        if (channels.size <= 200) {
            remember(channels, p.revision) {
                filterSportsChannels(healthSweeper, channels, p.mirrorHealth)
            }
        } else {
            val asyncSportsChannels by
                produceState(emptyList<Item>(), channels, p.revision) {
                    val currentChannels = channels
                    val currentMirrorHealth = p.mirrorHealth
                    value =
                        withContext(Dispatchers.Default) {
                            filterSportsChannels(healthSweeper, currentChannels, currentMirrorHealth)
                        }
                }
            asyncSportsChannels
        }

    var options by remember { mutableStateOf<Pair<Match, List<Item>>?>(null) }
    var teamPicker by remember { mutableStateOf<Match?>(null) }
    var statsMatch by remember { mutableStateOf<Match?>(null) }
    var showStatsDialog by remember { mutableStateOf(false) }
    var showStandings by remember { mutableStateOf(false) }
    var selectedLeague by remember { mutableStateOf("All") }
    val hidden = scoresHidden()
    val revealed = remember(hidden) { mutableStateMapOf<String, Boolean>() }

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

    teamPicker?.let { m ->
        FavoriteTeamPickerDialog(m, prefsSnapshot) { teamPicker = null }
    }

    if (showStandings) {
        StandingsDialog(selectedLeague) { showStandings = false }
    }

    if (showStatsDialog) {
        Dialog(
            onDismissRequest = {
                showStatsDialog = false
                statsMatch = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            StatsPanel(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.90f), match = statsMatch) {
                showStatsDialog = false
                statsMatch = null
            }
        }
    }

    val liveFeedsByMatch = rememberLiveFeedsByMatch(board, now, prefsSnapshot)

    val scheduleSnapshot = scheduleCache.values.flatten()
    val spotlightGames =
        remember(board, scheduleSnapshot, selectedLeague, prefsSnapshot) {
            (board + scheduleSnapshot)
                .distinctBy(::matchStableKey)
                .filter { m ->
                    isFavoriteMatch(m, prefsSnapshot) &&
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

    val openChannelPicker: (Match) -> Unit = { m ->
        val matched = if (m.live) matchGameChannels(m, now, channels) else emptyList()
        options = m to matched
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
                            (listOf("All", "Live", "My Teams") + leagues.keys.toList()).forEach { l ->
                                Chip(l, selectedLeague == l) { selectedLeague = l }
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    H {
                        Chip("Standings") { showStandings = true }
                        Chip(if (hidden) "Show scores" else "Hide scores") { toggleScores() }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    H {
                        (listOf("All", "Live", "My Teams") + leagues.keys.toList()).forEach { l ->
                            Chip(l, selectedLeague == l) { selectedLeague = l }
                        }
                    }
                    H {
                        Chip("Standings") { showStandings = true }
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
                matches = board,
                feedsByMatchKey = liveFeedsByMatch,
                selectedLeague = selectedLeague,
                wide = wide,
                hidden = hidden,
                revealed = revealed,
                prefsSnapshot = prefsSnapshot,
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

        // (4) Sports Channels shelf
        if (sportsChannels.isNotEmpty()) {
            item(key = "sports-channels", contentType = "channelShelf") {
                val taggedSportsChannels: List<Triple<Item, NowNextInfo, Pair<ParsedSportsMatchup?, Boolean>>> =
                    if (sportsChannels.size <= 200) {
                        remember(sportsChannels, programs, clock / 60000L, prefsSnapshot) {
                            tagAndSortSportsChannels(sportsChannels, programs, clock, prefsSnapshot)
                        }
                    } else {
                        val asyncTagged by
                            produceState(
                                emptyList<Triple<Item, NowNextInfo, Pair<ParsedSportsMatchup?, Boolean>>>(),
                                sportsChannels,
                                programs,
                                clock / 60000L,
                                prefsSnapshot,
                            ) {
                                val currentChannels = sportsChannels
                                val currentPrograms = programs
                                val currentClock = clock
                                val currentPrefs = prefsSnapshot
                                value =
                                    withContext(Dispatchers.Default) {
                                        tagAndSortSportsChannels(
                                            currentChannels,
                                            currentPrograms,
                                            currentClock,
                                            currentPrefs,
                                        )
                                    }
                            }
                        asyncTagged
                    }
                if (taggedSportsChannels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        T("Sports Channels", 20, true, cream)
                        LazyRow(
                            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                taggedSportsChannels,
                                key = { (ch, _, _) -> ch.id },
                                contentType = { "sportsChannelCard" },
                            ) { (ch, nowNext, matchupPair) ->
                                val (matchup, isFavSportsCh) = matchupPair
                                val chCleaned = cleanedChannel(ch)
                                val brokenImg =
                                    ch.artworkUrl.isNullOrBlank() ||
                                        healthSweeper.isImageKnownBroken(ch.artworkUrl)
                                val nowProg = nowNext.nowTitle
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
                                                        brand?.monogram ?: chCleaned.displayTitle.take(3).uppercase()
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
                                                if (matchup != null) {
                                                    MicroBadge(matchup.league, accent = true)
                                                } else {
                                                    chCleaned.qualityBadges.firstOrNull()?.let {
                                                        MicroBadge(it, accent = true)
                                                    }
                                                }
                                            }
                                        }
                                        T(chCleaned.displayTitle, 15, true, cream, lines = 1)
                                        T(
                                            when {
                                                matchup != null -> "${matchup.awayTeam} at ${matchup.homeTeam}"
                                                nowProg == "No guide" -> "Live sports broadcast"
                                                else -> nowProg
                                            },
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
}
