package tv.lantern

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

fun recordChannel(history: String, id: String) =
    (listOf(id) + history.split(","))
        .filter { it.isNotBlank() }
        .distinct()
        .take(10)
        .joinToString(",")

fun recentChannels(history: String, channels: List<Item>): List<Item> {
    val byId = channels.associateBy { it.id }
    return history.split(",").mapNotNull { byId[it] }
}

@Composable
fun BroadcastArt(entry: Airing, mod: Modifier) {
    Box(mod.background(navy), contentAlignment = Alignment.CenterEnd) {
        val url = entry.program.image
        val image by
            key(url) {
                produceState<android.graphics.Bitmap?>(null, url) {
                    if (url != null) value = ArtworkCache.load(url)
                }
            }
        val art = image
        when {
            art != null ->
                Image(
                    art.asImageBitmap(),
                    null,
                    Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
            entry.channel.local -> Art(entry.channel, Modifier.matchParentSize())
            else -> Box(Modifier.padding(16.dp)) { Logo(entry.channel.artworkUrl, 132) }
        }
    }
}

data class Hit(val item: Item, val program: Program? = null)

fun searchLibrary(
    query: String,
    channels: List<Item>,
    guide: Map<String, List<Program>>,
    catalog: List<Item>,
    now: Long,
    scope: String,
): List<Hit> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    fun matches(label: String) = words.all { label.contains(it, true) }
    val results = mutableListOf<Hit>()
    if (scope == "All" || scope == "Channels")
        results += channels.asSequence().filter { matches(it.title) }.take(40).map { Hit(it) }
    if (scope == "All" || scope == "Programs") {
        val programs =
            channels.asSequence().flatMap { ch ->
                val entries =
                    if (ch.local)
                        listOf(
                            Program(now - 600000, now + 3000000, ch.now),
                            Program(now + 3000000, now + 6600000, ch.next),
                        )
                    else guide[ch.channel].orEmpty()
                entries
                    .asSequence()
                    .filter { it.stop > now && matches(it.label + " " + ch.title) }
                    .map { Hit(ch, it) }
            }
        results += programs.take(500).sortedBy { it.program!!.start }.take(80)
    }
    for (kind in listOf("Movies", "TV Shows")) {
        if (scope != "All" && scope != kind) continue
        results +=
            catalog
                .asSequence()
                .filter {
                    it.show.isBlank() == (kind == "Movies") &&
                        matches(if (it.show.isBlank()) it.displayTitle else it.displayShow)
                }
                .distinctBy { it.show.ifBlank { it.id } }
                .take(50)
                .map { Hit(it) }
    }
    return results
}

@Composable
fun Main.Finder(close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("All") }
    val list = channels
    val guide = programs
    val catalog = p.catalog
    val now = clock
    val hits by
        key(query, scope) {
            produceState<List<Hit>?>(null, list, guide, catalog, now / 60000) {
                if (query.isNotBlank()) {
                    delay(200)
                    value =
                        withContext(Dispatchers.Default) {
                            searchLibrary(query, list, guide, catalog, now, scope)
                        }
                }
            }
        }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(navy).systemBarsPadding().imePadding().padding(20.dp),
            verticalArrangement = gap,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.weight(1f),
                    singleLine = true,
                    shape = round,
                    placeholder = { T("Title, team or channel", 17, false, muted) },
                )
                B("Close") { close() }
            }
            H {
                listOf("All", "Channels", "Programs", "Movies", "TV Shows").forEach { f ->
                    B(f, scope == f) { scope = f }
                }
            }
            if (query.isBlank())
                T("Search your guide and loaded movie and TV categories.", 18, false, muted)
            else if (hits == null) Skeleton()
            else if (hits.isNullOrEmpty())
                T("No matches. Try fewer words or load another category.")
            else
                key(query, scope) {
                    LazyColumn(verticalArrangement = gap) {
                        items(hits.orEmpty()) { hit ->
                            val ch = hit.item
                            val pr = hit.program
                            val upcoming = pr != null && pr.start > now
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(round)
                                    .background(card)
                                    .clickable {
                                        if (upcoming && pr != null)
                                            remind(pr.label, ch.title, pr.start, pr.stop)
                                        else {
                                            close()
                                            if (ch.live) tune(ch) else openLibraryItem(ch)
                                        }
                                    }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = gap,
                            ) {
                                Logo(pr?.image ?: ch.artworkUrl, 56)
                                Column(Modifier.weight(1f)) {
                                    T(
                                        pr?.label ?: ch.displayShow.ifBlank { ch.displayTitle },
                                        19,
                                        true,
                                        lines = 2,
                                    )
                                    T(
                                        when {
                                            pr != null ->
                                                ch.title +
                                                    "  ·  " +
                                                    java.time.Instant.ofEpochMilli(pr.start)
                                                        .atZone(java.time.ZoneId.systemDefault())
                                                        .format(
                                                            java.time.format.DateTimeFormatter
                                                                .ofPattern("EEE h:mm a")
                                                        )
                                            ch.live -> schedule(ch).first
                                            ch.show.isNotBlank() -> "TV Show"
                                            else -> "Movie"
                                        },
                                        16,
                                        false,
                                        muted,
                                        lines = 2,
                                    )
                                }
                                T(
                                    if (upcoming) "Remind me"
                                    else if (ch.live) "▶ Live" else "Details",
                                    16,
                                    true,
                                    amber,
                                )
                            }
                        }
                    }
                }
        }
    }
}

@Composable
fun Main.Surf(close: () -> Unit) {
    var mode by remember { mutableStateOf("All") }
    val rows =
        when (mode) {
            "Favorites" -> channels.filter { p.flag("star" + it.id) }
            "Recent" -> recentChannels(p.text("recentChannels"), channels)
            else -> channels
        }
    Column(
        Modifier.fillMaxWidth().background(navy.copy(.96f)).padding(12.dp),
        verticalArrangement = gap,
    ) {
        H {
            B("Close") { close() }
            listOf("All", "Favorites", "Recent").forEach { f -> B(f, f == mode) { mode = f } }
        }
        if (rows.isEmpty()) T("Star a channel to add it here.")
        else
            key(mode) {
                val scroll =
                    rememberLazyListState(
                        rows.indexOfFirst { it.id == p.current.id }.coerceAtLeast(0)
                    )
                LazyRow(state = scroll, horizontalArrangement = gap) {
                    items(rows, key = { it.id }) { ch ->
                        val active = ch.id == p.current.id
                        Column(
                            Modifier.width(248.dp)
                                .clip(round)
                                .background(card)
                                .border(2.dp, if (active) amber else line, round)
                                .clickable {
                                    close()
                                    if (!active) tune(ch)
                                }
                                .padding(12.dp)
                        ) {
                            T(ch.title, 18, true, if (active) amber else cream, lines = 1)
                            val info = schedule(ch)
                            T(info.first, 17, true, lines = 1)
                            T("Next · " + info.second, 15, false, muted, lines = 1)
                        }
                    }
                }
            }
    }
}
