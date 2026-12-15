package tv.lantern

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Main.OpenSports(wide: Boolean) {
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

        // Live Sports Channels On Now
        if (sportsChannels.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T("Sports Channels", 20, true, cream)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(sportsChannels, key = { it.id }) { ch ->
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
                                            else T(chScrub.title.take(3).uppercase(), 11, true, cream, lines = 1)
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
