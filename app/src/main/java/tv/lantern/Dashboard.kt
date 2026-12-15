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
fun Main.PickChannel(title: String, options: List<Item>, close: () -> Unit) {
    var q by remember { mutableStateOf("") }
    Dialog(onDismissRequest = close) {
        Column(
            Modifier.fillMaxWidth().background(navy, round).padding(16.dp),
            verticalArrangement = gap,
        ) {
            T(title, 21, true)
            B("Close") { close() }
            OutlinedTextField(
                q,
                { q = it },
                singleLine = true,
                placeholder = { T("Find a channel") },
            )
            LazyColumn(verticalArrangement = gap) {
                items(options.filter { it.title.contains(q, true) }) { ch ->
                    val info = schedule(ch)
                    Column(
                        Modifier.fillMaxWidth()
                            .background(card, round)
                            .clickable {
                                close()
                                tune(ch)
                            }
                            .padding(16.dp)
                    ) {
                        T(ch.title, 19, true, amber)
                        T(info.first, 17)
                        T("Next · " + info.second, 16, false, muted)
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
    var options by remember { mutableStateOf<List<Item>?>(null) }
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
    options?.let { PickChannel("Check the broadcast", it) { options = null } }
    selected?.let { m ->
        Dialog(onDismissRequest = { selected = null }) {
            Column(Modifier.background(card, round).padding(16.dp), verticalArrangement = gap) {
                T(m.name, 20, true)
                m.sides.forEach { s ->
                    val key = "team:" + s.name
                    B((if (p.flag(key)) "★ " else "☆ ") + s.name, p.flag(key)) {
                        p.save(key, !p.flag(key))
                    }
                }
                B("Done") { selected = null }
            }
        }
    }
    Column(verticalArrangement = gap) {
        H {
            T("Live Scores", 24, true)
            B(if (hidden) "Show scores" else "Hide scores") { p.save("hideScores", !hidden) }
            T(
                if (channels.firstOrNull()?.local == true) "Sample scores" else scoreNote,
                15,
                false,
                muted,
            )
        }
        if (matches.any { it.league != "Demo" })
            H {
                (listOf("All", "Live", "My teams") + matches.map { it.league }.distinct().sorted())
                    .forEach { f -> B(f, f == mode) { mode = f } }
            }
        if (matches.isNotEmpty() && sorted.isEmpty())
            T(
                if (mode == "My teams") "Tap Teams on a game to follow a team."
                else "No games here right now. Try All.",
                17,
                false,
                muted,
            )
        if (matches.isEmpty()) {
            if (scoreNote == "Checking scores…") Skeleton()
            else
                T(
                    if (scoreNote == "Scores unavailable") "We’ll retry automatically."
                    else "No games listed today.",
                    17,
                    false,
                    muted,
                )
        }
        LazyRow(horizontalArrangement = gap) {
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
                val action: () -> Unit = {
                    if (m.live) {
                        if (exact.size == 1) tune(exact.first().channel)
                        else
                            options =
                                exact
                                    .map { it.channel }
                                    .ifEmpty { networkOptions(m, channels) }
                                    .ifEmpty { channels }
                    } else if (m.state == "pre") remind(m.name, net, m.start, m.start + 10800000)
                    else if (m.eventId != "" && m.league in leagues) box = m else selected = m
                }
                Column(
                    Modifier.width(312.dp)
                        .clip(round)
                        .background(card)
                        .clickable { action() }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    T(
                        m.league +
                            "  ·  " +
                            m.detail +
                            if (m.close && !hidden) "  ·  Close" else "",
                        16,
                        true,
                        amber,
                        lines = 1,
                    )
                    if (m.sides.isEmpty()) T(m.name, 18, true, lines = 2)
                    m.sides.take(2).forEach { s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Logo(s.logo, 28)
                            T(s.name, 17, true, mod = Modifier.weight(1f), lines = 1)
                            if (!hidden) T(s.points, 20, true)
                        }
                    }
                    if (m.eventId != "" && m.league in leagues)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T(
                                net.ifBlank { "TV guide" },
                                16,
                                false,
                                muted,
                                Modifier.weight(1f),
                                lines = 1,
                            )
                            TextButton(onClick = { box = m }) { T("Game stats", 16, true, amber) }
                        }
                    else T(net.ifBlank { "Check TV guide" }, 16, false, muted, lines = 1)
                    H {
                        B(
                            if (m.live) if (exact.size == 1) "▶ Watch Live" else "Find channel"
                            else if (m.state == "pre") "Remind me" else "Final",
                            m.live,
                        ) {
                            action()
                        }
                        if (m.sides.isNotEmpty())
                            B(
                                if (m.sides.any { p.flag("team:" + it.name) }) "★ Teams"
                                else "☆ Teams"
                            ) {
                                selected = m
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
        repeat(3) { Box(Modifier.width(240.dp).height(112.dp).background(card, round)) }
    }
}

@Composable
fun Main.EventRow(label: String, entries: List<Airing>) {
    Column(verticalArrangement = gap) {
        T(label, 24, true)
        LazyRow(horizontalArrangement = gap) {
            items(entries.distinctBy { it.program.label to it.program.start }.take(60)) { a ->
                val live = a.program.start <= clock
                Column(
                    Modifier.width(288.dp)
                        .clip(round)
                        .background(card)
                        .clickable {
                            if (live) tune(a.channel)
                            else
                                remind(
                                    a.program.label,
                                    a.channel.title,
                                    a.program.start,
                                    a.program.stop,
                                )
                        }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (a.channel.local || a.program.image != null)
                        BroadcastArt(a, Modifier.fillMaxWidth().height(94.dp).clip(round))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Logo(a.channel.artworkUrl)
                        T(a.channel.title, 16, true, amber, lines = 1)
                    }
                    T(a.program.label, 20, true, lines = 2)
                    if (live)
                        Bar(
                            ((clock - a.program.start).toFloat() /
                                    (a.program.stop - a.program.start))
                                .coerceIn(0f, 1f)
                        )
                    T(
                        if (live) "▶  Watch Live"
                        else localTime(a.program.start) + "  ·  Remind me",
                        16,
                        true,
                        muted,
                    )
                }
            }
        }
    }
}
