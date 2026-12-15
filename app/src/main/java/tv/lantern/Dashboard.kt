package tv.lantern

import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*

@Composable
fun Logo(url: String?, size: Int = 40) {
    if (url.isNullOrBlank()) return
    val image by
        key(url) {
            produceState<android.graphics.Bitmap?>(null, url) { value = ArtworkCache.load(url) }
        }
    image?.let {
        Image(it.asImageBitmap(), null, Modifier.size(size.dp), contentScale = ContentScale.Fit)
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
    val intent =
        Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, name)
            .putExtra(CalendarContract.Events.DESCRIPTION, "Lantern TV · $network")
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .putExtra(CalendarContract.Events.HAS_ALARM, true)
    runCatching { startActivity(intent) }
        .onFailure { p.notice = "Install a calendar app to save reminders." }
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
                    LazyColumn(
                        Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filtered) { ch ->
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
    var board by remember { mutableStateOf<List<Match>>(emptyList()) }
    LaunchedEffect(Unit) {
        val paths = leagues.keys + listOf("MLS", "EPL", "UFC", "F1", "NASCAR")
        val limit = kotlinx.coroutines.sync.Semaphore(3)
        scoreNote = "Checking scores…"
        val cache = mutableMapOf<String, List<Match>>()
        var cycle = 0
        val unavailable = mutableSetOf<String>()
        while (isActive) {
            if (!p.foreground) {
                delay(1000)
                continue
            }
            val cycleStart = System.currentTimeMillis()

            coroutineScope {
                paths
                    .filter {
                        cycle % 6 == 0 ||
                            it in unavailable ||
                            cache[it]?.any { m ->
                                m.live || m.state == "pre" && m.start <= cycleStart + 60000
                            } == true
                    }
                    .map { l ->
                        launch {
                            limit.acquire()
                            try {
                                val results =
                                    withContext(Dispatchers.IO) {
                                        parseBoard(
                                            sportsReader(l, null),
                                            l,
                                            System.currentTimeMillis(),
                                        )
                                    }
                                unavailable.remove(l)
                                cache[l] = results
                                board = cache.values.flatten()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                unavailable.add(l)
                                cache.remove(l)
                                board = cache.values.flatten()
                            } finally {
                                limit.release()
                            }
                        }
                    }
                    .joinAll()
            }
            scoreNote =
                if (cache.isEmpty()) "Scores unavailable"
                else
                    "ESPN · " +
                        localTime(System.currentTimeMillis()) +
                        if (unavailable.isNotEmpty()) " · Partial results" else ""
            cycle++
            delay((30000 - (System.currentTimeMillis() - cycleStart)).coerceAtLeast(5000))
        }
    }
    return board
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
    val hidden = p.flag("hideScores")
    val sorted =
        matches
            .filter { m ->
                when (mode) {
                    "Live" -> m.live
                    "My teams" -> m.sides.any { p.flag("team:" + it.name) }
                    "All" -> true
                    else -> m.league == mode
                }
            }
            .sortedWith(
                compareByDescending<Match> { it.live }
                    .thenByDescending { m -> m.sides.any { p.flag("team:" + it.name) } }
                    .thenByDescending { !hidden && it.close }
                    .thenBy { it.state == "post" }
                    .thenBy { it.start }
            )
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
                LivePulseDot(8.dp)
                T("Live Scores", 20, true, cream)
                T(
                    if (channels.firstOrNull()?.local == true) "Sample scores" else scoreNote,
                    13,
                    false,
                    textMuted,
                )
            }
            Chip(if (hidden) "Show scores" else "Hide scores") { p.save("hideScores", !hidden) }
        }
        if (matches.any { it.league != "Demo" })
            H {
                (listOf("All", "Live", "My teams") + matches.map { it.league }.distinct().sorted())
                    .forEach { f -> Chip(f, f == mode) { mode = f } }
            }
        if (matches.isNotEmpty() && sorted.isEmpty())
            T(
                if (mode == "My teams") "Tap Teams on a game to follow a team."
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
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(sorted) { m ->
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
                val isFavTeam = m.sides.any { p.flag("team:" + it.name) }
                GlassCard(
                    modifier = Modifier.width(310.dp),
                    shape = roundLg,
                    selected = false,
                    hairline = true,
                    onClick = action,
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                if (m.live) LivePulseDot(7.dp)
                                T(
                                    m.league + " · " + m.detail,
                                    13,
                                    true,
                                    amberHighlight,
                                    lines = 1,
                                )
                                if (m.close && !hidden && m.live) {
                                    MicroBadge("CLOSE", accent = true)
                                }
                            }
                            if (m.sides.isNotEmpty()) {
                                Box(
                                    Modifier.cinemaFocusable(shape = pill, onClick = { selected = m })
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

                        if (m.sides.isEmpty()) T(m.name, 17, true, cream, lines = 2)
                        m.sides.take(2).forEach { s ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Logo(s.logo, 26)
                                T(s.name, 16, true, cream, Modifier.weight(1f), lines = 1)
                                if (!hidden) T(s.points, 20, true, cream)
                            }
                        }

                        HorizontalDivider(color = glassBorder)

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            T(
                                net.ifBlank { "TV guide" },
                                13,
                                false,
                                textSecondary,
                                Modifier.weight(1f),
                                lines = 1,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (m.eventId != "" && m.league in leagues) {
                                    Box(
                                        Modifier.cinemaFocusable(shape = round, onClick = { box = m })
                                            .background(glassLight, round)
                                            .padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        T("Game stats", 12, true, cream, lines = 1)
                                    }
                                }
                                Box(
                                    Modifier.cinemaFocusable(
                                        shape = round,
                                        selected = m.live,
                                        onClick = action,
                                    )
                                        .background(if (m.live) amber else glassLight, round)
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    T(
                                        if (m.live) if (exact.size == 1) "▶ Watch Live" else "Find channel"
                                        else if (m.state == "pre") "Remind me" else "Final",
                                        12,
                                        true,
                                        if (m.live) obsidian else cream,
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
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(entries.distinctBy { it.program.label to it.program.start }.take(60)) { a ->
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
                                        (a.program.stop - a.program.start))
                                    .coerceIn(0f, 1f)
                            )
                        T(
                            if (live) "▶  Watch Live"
                            else localTime(a.program.start) + "  ·  Remind me",
                            14,
                            true,
                            if (live) amber else textSecondary,
                        )
                    }
                }
            }
        }
    }
}
