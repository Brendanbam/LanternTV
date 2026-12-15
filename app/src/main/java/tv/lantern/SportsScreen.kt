package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
private fun Main.WeeklyScheduleSection(demo: Boolean) {
    val zone = ZoneId.systemDefault()
    val today = remember(clock / 60000) { Instant.ofEpochMilli(clock).atZone(zone).toLocalDate() }
    val days = remember(today) { (1L..6L).map { today.plusDays(it) } }
    var selectedDayIndex by remember { mutableIntStateOf(0) }
    var selectedLeague by remember(selectedDayIndex) { mutableStateOf("All") }
    var teamPickerMatch by remember { mutableStateOf<Match?>(null) }

    val selectedDay = days.getOrElse(selectedDayIndex) { days.first() }
    val (dayMatches, loading) = weeklyScheduleForDay(selectedDay, demo)

    teamPickerMatch?.let { m ->
        Dialog(onDismissRequest = { teamPickerMatch = null }) {
            GlassCard(Modifier.fillMaxWidth(), shape = roundLg, backgroundColor = surfaceElevated) {
                Column(Modifier.padding(18.dp), verticalArrangement = gap) {
                    T(m.name, 20, true)
                    m.sides.forEach { s ->
                        val key = "team:" + s.name
                        B((if (p.flag(key)) "★ " else "☆ ") + s.name, p.flag(key), Modifier.fillMaxWidth()) {
                            p.save(key, !p.flag(key))
                        }
                    }
                    B("Done", true, Modifier.fillMaxWidth()) { teamPickerMatch = null }
                }
            }
        }
    }

    val filtered =
        remember(dayMatches, selectedLeague, p.revision) {
            dayMatches
                .filter { m ->
                    when (selectedLeague) {
                        "All" -> true
                        "My teams" -> m.sides.any { p.flag("team:" + it.name) }
                        else -> m.league == selectedLeague
                    }
                }
                .sortedWith(
                    compareByDescending<Match> { m -> m.sides.any { p.flag("team:" + it.name) } }
                        .thenBy { it.start }
                )
        }

    val dayFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                T("This Week's Schedule", 20, true, cream)
                T("Next 6 days", 13, false, textMuted)
            }
        }

        // Day Selector Chips
        H {
            days.forEachIndexed { idx, day ->
                val label = if (idx == 0) "Tomorrow" else day.format(dayFmt)
                Chip(label, selectedDayIndex == idx) { selectedDayIndex = idx }
            }
        }

        // League Filter Chips for Selected Day
        if (dayMatches.isNotEmpty()) {
            H {
                (listOf("All", "My teams") + dayMatches.map { it.league }.distinct().sorted())
                    .forEach { l -> Chip(l, selectedLeague == l) { selectedLeague = l } }
            }
        }

        if (loading && dayMatches.isEmpty()) {
            Skeleton()
        } else if (filtered.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                T(
                    if (selectedLeague == "My teams") "No favorite-team games scheduled on this day."
                    else "No games scheduled for ${if (selectedDayIndex == 0) "Tomorrow" else selectedDay.format(dayFmt)}.",
                    15,
                    false,
                    textSecondary,
                    Modifier.padding(18.dp),
                )
            }
        } else {
            val wideCard = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
            LazyRow(
                contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(filtered, key = { i, m -> "$i-${m.league}-${m.name}-${m.start}" }) { _, m ->
                    val net = m.networks.joinToString(" / ")
                    val isFavTeam = m.sides.any { p.flag("team:" + it.name) }
                    GlassCard(
                        modifier = Modifier.width(if (wideCard) 310.dp else 284.dp),
                        shape = roundLg,
                        hairline = true,
                    ) {
                        Column(
                            Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                T("${m.league} · ${m.detail}", 13, true, amberHighlight, lines = 1)
                                if (m.sides.isNotEmpty()) {
                                    Box(
                                        Modifier.cinemaFocusable(shape = pill, onClick = { teamPickerMatch = m })
                                            .background(if (isFavTeam) amber.copy(alpha = 0.16f) else glassLight, pill)
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        T(
                                            if (isFavTeam) "★ Teams" else "☆ Teams",
                                            12,
                                            true,
                                            if (isFavTeam) amber else textSecondary,
                                            lines = 1,
                                        )
                                    }
                                }
                            }

                            if (m.sides.isEmpty()) {
                                T(m.name, 16, true, cream, lines = 2)
                            } else {
                                m.sides.take(2).forEach { s ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Logo(s.logo, 26)
                                        T(s.name, 15, true, cream, Modifier.weight(1f), lines = 1)
                                    }
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                T(net.ifBlank { "TV TBD" }, 13, false, textSecondary, Modifier.weight(1f), lines = 1)
                                Chip("Remind me") {
                                    remind(m.name, net.ifBlank { m.league }, m.start, m.start + 10800000)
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
    val liveSports = remember(now) { now.filter { it.sport } }
    val upcomingSports =
        remember(listings, clock) {
            listings.filter { it.program.start > clock && it.sport }
        }
    val sportsChannels =
        remember(channels) {
            channels.filter {
                sportsPattern.containsMatchIn(it.genre + " " + it.title + " " + it.now)
            }
        }
    val favoriteGame =
        remember(board, p.revision) {
            board.firstOrNull { g -> g.live && g.sides.any { p.flag("team:" + it.name) } }
        }
    val gameSpot =
        remember(now, favoriteGame) {
            favoriteGame?.let { m -> now.firstOrNull { verified(m, it) } }
        }
    val spot = gameSpot ?: liveSports.firstOrNull()

    var showStatsDialog by remember { mutableStateOf(false) }
    if (showStatsDialog) {
        Dialog(
            onDismissRequest = { showStatsDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            StatsPanel(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.90f)) {
                showStatsDialog = false
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    T("LIVE SPORTS & SCORES", 11, true, amberHighlight)
                    T("Sports Hub", if (wide) 32 else 26, true, cream)
                }
                Chip("Game Stats") { showStatsDialog = true }
            }
        }

        if (spot != null) {
            item {
                val chScrub = scrubbedChannel(spot.channel)
                val (_, nextProg) = schedule(spot.channel)
                Box(
                    Modifier.fillMaxWidth()
                        .heightIn(min = 240.dp, max = 330.dp)
                        .clip(roundLg)
                        .background(surfaceElevated)
                ) {
                    BroadcastArt(spot, Modifier.matchParentSize())
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(obsidian, obsidian.copy(alpha = 0.86f), Color.Transparent)
                                )
                            )
                    )
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, obsidian.copy(alpha = 0.30f), obsidian.copy(alpha = 0.94f))
                                )
                            )
                    )
                    Column(
                        Modifier.align(Alignment.BottomStart)
                            .fillMaxWidth(if (wide) 0.68f else 1f)
                            .padding(if (wide) 26.dp else 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MicroBadge("LIVE", live = true)
                            T(chScrub.title, 15, true, amberHighlight, lines = 1)
                            chScrub.badges.take(2).forEach { MicroBadge(it, accent = true) }
                        }
                        T(spot.program.label, if (wide) 34 else 24, true, cream, lines = 2)
                        if (nextProg != "—") {
                            T("Up next · $nextProg", 14, false, textSecondary, lines = 1)
                        }
                        H {
                            B("▶  Watch Live", true) { tune(spot.channel) }
                            B("Game Stats") { showStatsDialog = true }
                        }
                    }
                }
            }
        }

        // ESPN Live Scores & Instant Tune
        item { ScoreRow(board, now) }

        // 7-Day Weekly Schedule (Tomorrow through +6 days)
        item { WeeklyScheduleSection(demo) }

        // Live Sports Channels On Now
        if (sportsChannels.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T("Sports Channels", 20, true, cream)
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(sportsChannels, key = { i, ch -> "$i-${ch.id}" }) { _, ch ->
                            val chScrub = scrubbedChannel(ch)
                            val (nowProg, _) = schedule(ch)
                            GlassCard(
                                modifier = Modifier.width(if (wide) 232.dp else 192.dp),
                                shape = round,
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
                                        Box(
                                            Modifier.size(34.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(glassLight),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (ch.artworkUrl != null) Logo(ch.artworkUrl, 28)
                                            else T(chScrub.title.take(3).uppercase(), 12, true, cream, lines = 1)
                                        }
                                        chScrub.badges.firstOrNull()?.let { MicroBadge(it, accent = true) }
                                    }
                                    T(chScrub.title, 15, true, cream, lines = 1)
                                    T(
                                        if (nowProg == "No guide") "Live sports broadcast" else nowProg,
                                        13,
                                        false,
                                        textSecondary,
                                        lines = 2,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (liveSports.isNotEmpty()) {
            item {
                EventRow(
                    "Live Sports Now",
                    remember(liveSports, board) {
                        liveSports
                            .distinctBy { it.program.name }
                            .take(60)
                            .sortedByDescending { a -> board.any { it.live && verified(it, a) } }
                    },
                )
            }
        }

        if (upcomingSports.isNotEmpty()) {
            item { EventRow("Upcoming Sports Today", upcomingSports) }
        }
    }
}
