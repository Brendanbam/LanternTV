package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
private fun Main.WeeklyScheduleSection(demo: Boolean, selectedLeague: String) {
    val zone = ZoneId.systemDefault()
    val today = remember(clock / 60000) { Instant.ofEpochMilli(clock).atZone(zone).toLocalDate() }
    val days = remember(today) { (1L..6L).map { today.plusDays(it) } }
    var selectedDayIndex by remember { mutableIntStateOf(0) }
    var teamPickerMatch by remember { mutableStateOf<Match?>(null) }

    val selectedDay = days.getOrElse(selectedDayIndex) { days.first() }
    val (dayMatches, loading) = weeklyScheduleForDay(selectedDay, demo)

    teamPickerMatch?.let { m ->
        Dialog(onDismissRequest = { teamPickerMatch = null }) {
            GlassCard(Modifier.fillMaxWidth(), shape = roundLg, backgroundColor = surfaceElevated, hairline = true) {
                Column(Modifier.padding(18.dp), verticalArrangement = gap) {
                    T(m.name, 20, true, cream)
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

    val prefsSnapshot = remember(p.revision) { p.prefs.all }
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            T("This Week's Schedule", 20, true, cream)
            T("Next 6 days", 13, false, textMuted)
        }

        // Day Selector Chips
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
            val wideCard = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
            val uniqueFiltered = remember(filtered) {
                filtered.distinctBy { "${it.league}|${it.eventId}|${it.name}|${it.start}" }
            }
            LazyRow(
                contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(
                    uniqueFiltered,
                    key = { m -> "${m.league}|${m.eventId}|${m.name}|${m.start}" },
                    contentType = { "scheduleCard" },
                ) { m ->
                    val net = m.networks.joinToString(" / ")
                    val isFavTeam = isFavoriteMatch(m, prefsSnapshot)
                    Column(
                        modifier =
                            Modifier.width(if (wideCard) 360.dp else 304.dp)
                                .clip(roundLg)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF151C2A), Color(0xFF0C1018))
                                    )
                                )
                                .border(
                                    1.dp,
                                    if (isFavTeam) amber.copy(alpha = 0.36f) else glassBorder,
                                    roundLg,
                                )
                                .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                                Box(
                                    Modifier.clip(pill)
                                        .background(glassLight)
                                        .border(0.75.dp, glassBorder, pill)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    T(m.league, 11, true, textSecondary, lines = 1)
                                }
                                T(m.detail, 13, true, cream.copy(alpha = 0.90f), lines = 1)
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (net.isNotBlank()) NetworkBroadcastPill(net)
                                if (m.sides.isNotEmpty()) {
                                    Box(
                                        Modifier.cinemaFocusable(
                                            shape = CircleShape,
                                            showIdleBorder = true,
                                            backgroundColor = if (isFavTeam) amber.copy(alpha = 0.18f) else glassLight,
                                            onClick = { teamPickerMatch = m },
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

                        if (m.sides.isEmpty()) {
                            T(m.name, 16, true, cream, lines = 2)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                m.sides.take(2).forEach { s ->
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 34.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        TeamBadge(s.logo, s.short, s.name, size = 30.dp)
                                        T(s.name, 16, true, cream, Modifier.weight(1f), lines = 1)
                                    }
                                }
                            }
                        }

                        val schedReminded = GameReminderManager.isReminded(p, m.name, m.start)
                        Box(
                            Modifier.fillMaxWidth()
                                .cinemaFocusable(
                                    shape = pill,
                                    selected = schedReminded,
                                    showIdleBorder = true,
                                    backgroundColor = if (schedReminded) amber.copy(alpha = 0.16f) else glassLight,
                                    onClick = {
                                        remind(m.name, net.ifBlank { m.league }, m.start, m.start + 10800000)
                                    },
                                )
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            T(
                                if (schedReminded) "✓ Reminded" else "Remind Me",
                                13,
                                true,
                                if (schedReminded) amberHighlight else cream,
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
private fun Main.SportsLiveSection(
    matches: List<Match>,
    now: List<Airing>,
    selectedLeague: String,
    wide: Boolean,
    onOpenStats: (Match) -> Unit,
) {
    var options by remember { mutableStateOf<Pair<Match, List<Item>>?>(null) }
    var teamPicker by remember { mutableStateOf<Match?>(null) }
    val hidden = p.flag("hideScores") || p.flag("spoilerFree")
    val revealed = remember(hidden) { mutableStateMapOf<String, Boolean>() }
    var teamDetail by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    teamDetail?.let { (lg, tName, tLogo) ->
        TeamDetailDialog(lg, tName, tLogo) { teamDetail = null }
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

    teamPicker?.let { m ->
        Dialog(onDismissRequest = { teamPicker = null }) {
            GlassCard(Modifier.fillMaxWidth(), shape = roundLg, backgroundColor = surfaceElevated, hairline = true) {
                Column(Modifier.padding(18.dp), verticalArrangement = gap) {
                    T(m.name, 20, true, cream)
                    m.sides.forEach { s ->
                        val key = "team:" + s.name
                        B((if (p.flag(key)) "★ " else "☆ ") + s.name, p.flag(key), Modifier.fillMaxWidth()) {
                            p.save(key, !p.flag(key))
                        }
                    }
                    B("Done", true, Modifier.fillMaxWidth()) { teamPicker = null }
                }
            }
        }
    }

    val prefsSnapshot = remember(p.revision) { p.prefs.all }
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    contentType = { "sportsMatchCard" },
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
                        else if (m.eventId != "" && m.league in leagues) onOpenStats(m)
                        else teamPicker = m
                    }
                    val isFavTeam = isFavoriteMatch(m, prefsSnapshot)
                    val scoreKey = "${m.league}|${m.eventId}|${m.name}"
                    val scoresHidden = hidden && revealed[scoreKey] != true
                    val sideScores = m.sides.map { it.points.toIntOrNull() }
                    val maxSideScore = sideScores.filterNotNull().maxOrNull()
                    val tiedScore = sideScores.filterNotNull().distinct().size <= 1
                    val cardBorder =
                        when {
                            m.live -> liveRed.copy(alpha = 0.44f)
                            isFavTeam -> amber.copy(alpha = 0.36f)
                            else -> glassBorder
                        }
                    val statusSubtitle =
                        if (m.state == "pre" && m.start > clock) {
                            val minutes = (m.start - clock + 59999) / 60000
                            val countdown =
                                when {
                                    minutes < 60 -> "in ${minutes}m"
                                    minutes % 60L == 0L -> "in ${minutes / 60}h"
                                    else -> "in ${minutes / 60}h ${minutes % 60}m"
                                }
                            "${m.detail} · $countdown"
                        } else m.detail
                    Column(
                        modifier =
                            Modifier.width(if (wide) 360.dp else 304.dp)
                                .clip(roundLg)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF151C2A), Color(0xFF0C1018))
                                    )
                                )
                                .border(1.dp, cardBorder, roundLg)
                                .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                                    T(m.detail, 13, true, cream.copy(alpha = 0.92f), lines = 1)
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
                                        statusSubtitle,
                                        12,
                                        true,
                                        if (m.state == "pre") amberHighlight else textSecondary,
                                        lines = 1,
                                    )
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
                                if (m.sides.isNotEmpty()) {
                                    Box(
                                        Modifier.cinemaFocusable(
                                            shape = CircleShape,
                                            showIdleBorder = true,
                                            backgroundColor = if (isFavTeam) amber.copy(alpha = 0.18f) else glassLight,
                                            onClick = { teamPicker = m },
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

                        if (m.sides.isEmpty()) {
                            T(m.name, 16, true, cream, lines = 2)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                m.sides.take(2).forEach { s ->
                                    val sInt = s.points.toIntOrNull()
                                    val isLeading = !scoresHidden && !tiedScore && sInt != null && sInt == maxSideScore
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .heightIn(min = 34.dp)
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
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        TeamBadge(s.logo, s.short, s.name, size = 30.dp)
                                        T(
                                            s.name,
                                            16,
                                            true,
                                            if (m.state == "post" && !isLeading && !tiedScore && !scoresHidden) textSecondary else cream,
                                            Modifier.weight(1f),
                                            lines = 1,
                                        )
                                        if (scoresHidden) {
                                            Text(
                                                text = "••",
                                                color = textMuted,
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        } else if (s.points.isNotBlank()) {
                                            Text(
                                                text = s.points,
                                                color = if (isLeading || m.live || tiedScore) cream else textSecondary,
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

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (m.eventId != "" && m.league in leagues) {
                                Box(
                                    Modifier.weight(1f)
                                        .cinemaFocusable(
                                            shape = pill,
                                            showIdleBorder = true,
                                            backgroundColor = glassLight,
                                            onClick = { onOpenStats(m) },
                                        )
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    T("Game Stats", 13, true, cream, lines = 1)
                                }
                            }
                            val isReminded = m.state == "pre" && GameReminderManager.isReminded(p, m.name, m.start)
                            Box(
                                Modifier.weight(1f)
                                    .cinemaFocusable(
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
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                T(
                                    if (m.live) if (exact.size == 1 || matched.size == 1) "▶  Watch Live" else "Find Channel"
                                    else if (m.state == "pre") (if (isReminded) "✓ Reminded" else "Remind Me")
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
    val liveSports = remember(now) { now.filter { it.sport } }
    val upcomingSports =
        remember(listings, clock) {
            listings.filter { it.program.start > clock && it.sport }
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
    val favoriteGame =
        remember(board, prefsSnapshot) {
            board.firstOrNull { g -> g.live && isFavoriteMatch(g, prefsSnapshot) }
        }
    val gameSpot =
        remember(now, favoriteGame) {
            favoriteGame?.let { m -> now.firstOrNull { verified(m, it) } }
        }
    val spot = gameSpot ?: liveSports.firstOrNull()

    var statsMatch by remember { mutableStateOf<Match?>(null) }
    var showStatsDialog by remember { mutableStateOf(false) }
    var showStandings by remember { mutableStateOf(false) }
    var selectedLeague by remember { mutableStateOf("All") }
    val hidden = scoresHidden()
    if (showStandings) {
        StandingsDialog(selectedLeague) { showStandings = false }
    }
    if (showStatsDialog) {
        Dialog(
            onDismissRequest = { showStatsDialog = false; statsMatch = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            StatsPanel(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.90f), match = statsMatch) {
                showStatsDialog = false
                statsMatch = null
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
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

        // First-Party Live Scores & Instant Tune
        item(key = "sports-live", contentType = "liveSection") {
            SportsLiveSection(board, now, selectedLeague, wide) { match ->
                statsMatch = match
                showStatsDialog = true
            }
        }

        // 7-Day Weekly Schedule (Tomorrow through +6 days, synced with top league bar)
        item(key = "sports-weekly", contentType = "weeklySection") { WeeklyScheduleSection(demo, selectedLeague) }

        // Live Sports Channels On Now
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
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T("Sports Channels", 20, true, cream)
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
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

        if (liveSports.isNotEmpty()) {
            item(key = "live-sports-now", contentType = "eventRow") {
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
            item(key = "upcoming-sports-today", contentType = "eventRow") {
                EventRow("Upcoming Sports Today", upcomingSports)
            }
        }
    }
}
