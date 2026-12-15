package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

fun Main.openLibraryItem(item: Item) {
    if (item.show.isBlank()) {
        go(1)
        detail = item
        return
    }
    go(2)
    val match = p.catalog.firstOrNull { it.show == item.show }
    val source =
        match
            ?: if (item.seriesId.isEmpty() && item.parentSeriesId.isNotBlank())
                item.copy(seriesId = item.parentSeriesId)
            else item
    openSeries(source)
}

@Composable
fun Main.SaveToList(item: Item) {
    val account = provider?.account
    val saved = libraryState.saved(item, account)
    B(if (saved) "✓  In My List" else "+  My List") {
        libraryState.toggle(item, account)
        p.notice = if (saved) "Removed from My List" else "Added to My List"
    }
}

@Composable
fun Main.OpenHome(savedOnly: Boolean, wide: Boolean) {
    val account = provider?.account
    val catalog = p.catalog
    val continuing = libraryState.continuing(catalog, account)
    val saved = libraryState.bookmarks(catalog, account)
    val latest = remember(catalog) { catalog.sortedByDescending { it.addedAt } }
    val movies = latest.asSequence().filter { it.show.isBlank() }.take(14).toList()
    val shows =
        latest.asSequence().filter { it.show.isNotBlank() }.distinctBy { it.show }.take(14).toList()
    val favorites =
        remember(channels, p.revision) {
            channels.asSequence().filter { p.flag("star" + it.id) }.take(12).toList()
        }
    val feature = continuing.firstOrNull() ?: movies.firstOrNull() ?: shows.firstOrNull()

    val board = if (savedOnly) emptyList() else scoreFeed()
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
    val sports = remember(now) { now.filter { it.sport } }
    val favIds = remember(favorites) { favorites.map { it.id }.toSet() }
    val specials = remember(now, favIds) { highlights(now.filter { it.program.special }, favIds) }
    val recent =
        remember(channels, p.revision) { recentChannels(p.text("recentChannels"), channels) }
    var favoritePicker by remember { mutableStateOf(false) }
    if (favoritePicker)
        PickChannel("Favorite channels", channels.filter { p.flag("star" + it.id) }) {
            favoritePicker = false
        }
    var finder by remember { mutableStateOf(false) }
    if (finder) Finder { finder = false }
    val favoriteGame =
        remember(board, p.revision) {
            board.firstOrNull { g -> g.live && g.sides.any { p.flag("team:" + it.name) } }
        }
    val gameSpot =
        remember(now, favoriteGame) {
            favoriteGame?.let { m -> now.firstOrNull { verified(m, it) } }
        }
    val later = listings.filter { it.program.start > clock }
    val spot = gameSpot ?: specials.firstOrNull() ?: sports.firstOrNull()
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(21.dp),
        contentPadding = PaddingValues(bottom = 26.dp),
    ) {
        if (savedOnly) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T("My List", if (wide) 36 else 29, true)
                    B("‹  Home") { go(HOME_PAGE) }
                }
            }
            if (saved.isEmpty())
                item {
                    Panel("Save something for later", Modifier.fillMaxWidth()) {
                        T("Open a movie or show and tap My List.", 17, false, muted)
                        Spacer(Modifier.height(10.dp))
                        B("Browse Movies", true) { go(1) }
                    }
                }
            items(saved, key = { it.id }) { item ->
                Column(
                    Modifier.fillMaxWidth().clip(round).background(card).padding(14.dp),
                    verticalArrangement = gap,
                ) {
                    T(if (item.show.isBlank()) item.displayTitle else item.displayShow, 21, true)
                    H {
                        B("View details", true) { openLibraryItem(item) }
                        B("Remove") { libraryState.toggle(item, account) }
                    }
                }
            }
            return@LazyColumn
        }

        item {
            H {
                B("Search everything") { finder = true }
                B("My List  ·  " + saved.size) { go(LIST_PAGE) }
                if (favorites.isNotEmpty()) B("★ Favorites") { favoritePicker = true }
                recent.firstOrNull()?.let { ch -> B("Last watched  ·  " + ch.title) { tune(ch) } }
            }
        }
        item {
            if (spot != null) {
                Box(Modifier.fillMaxWidth().clip(round).background(card)) {
                    BroadcastArt(spot, Modifier.matchParentSize())
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(navy, navy.copy(alpha = .83f), Color.Transparent)
                                )
                            )
                    )
                    Column(
                        Modifier.fillMaxWidth(if (wide) .7f else 1f).padding(24.dp),
                        verticalArrangement = gap,
                    ) {
                        T("●  LIVE   /   " + spot.channel.title, 17, true, amber)
                        T(spot.program.label, if (wide) 40 else 28, true, lines = 2)
                        T("Next  ·  " + schedule(spot.channel).second, 17, false, muted, lines = 1)
                        H {
                            B("▶  Watch Live", true) { tune(spot.channel) }
                            if (continuing.isNotEmpty())
                                B("Resume " + continuing.first().displayTitle) {
                                    watch(continuing.first())
                                }
                        }
                    }
                }
            } else if (feature != null) {
                val resume = p.progress(feature) > 0 && feature.url.isNotBlank()
                Box(
                    Modifier.fillMaxWidth().clip(round).background(card).border(1.dp, line, round)
                ) {
                    Art(feature, Modifier.matchParentSize(), Alignment.CenterEnd)
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xff10121d), Color(0xe610121d), Color(0x4010121d))
                                )
                            )
                    )
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color(0x4d070912), Color(0xdb070912))
                                )
                            )
                    )
                    Column(
                        Modifier.fillMaxWidth(if (wide) .64f else 1f)
                            .padding(if (wide) 30.dp else 20.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        T(
                            if (resume) "Continue watching"
                            else if (feature.show.isBlank()) "Featured movie" else "Featured show",
                            16,
                            true,
                            amber,
                        )
                        T(
                            if (feature.show.isBlank()) feature.displayTitle
                            else feature.displayShow,
                            if (wide) 42 else 28,
                            true,
                            lines = 2,
                        )
                        if (resume && feature.show.isNotBlank())
                            T(feature.label, 16, false, muted, lines = 2)
                        else if (feature.description.isNotBlank())
                            T(feature.description, 17, false, muted, lines = 2)
                        H {
                            B(if (resume) "▶  Resume" else "View details", true) {
                                if (resume) watch(feature) else openLibraryItem(feature)
                            }
                            if (resume) B("Details") { openLibraryItem(feature) }
                            SaveToList(feature)
                        }
                    }
                }
            } else {
                Panel("What would you like to watch?", Modifier.fillMaxWidth()) {
                    T("Browse your channels, movies and shows.", 18, false, muted)
                }
            }
        }
        item { ScoreRow(board, now) }
        if (recent.size > 1)
            item {
                Column(verticalArrangement = gap) {
                    T("Recently watched", 24, true)
                    LazyRow(horizontalArrangement = gap) {
                        items(recent) { ch -> B(ch.title) { tune(ch) } }
                    }
                }
            }
        if (favorites.isNotEmpty())
            item {
                Column(verticalArrangement = gap) {
                    T("Favorite Channels", 24, true)
                    LazyRow(horizontalArrangement = gap) {
                        items(favorites, key = { it.id }) { channel ->
                            Column(
                                Modifier.width(if (wide) 220.dp else 178.dp)
                                    .clip(round)
                                    .background(card)
                                    .clickable { tune(channel) }
                                    .padding(13.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Logo(channel.artworkUrl)
                                T(channel.title, 18, true, lines = 2)
                                T(schedule(channel).first, 15, false, muted, lines = 2)
                            }
                        }
                    }
                }
            }
        if (sports.isNotEmpty())
            item {
                EventRow(
                    "Trending sports",
                    remember(sports, board) {
                        sports
                            .distinctBy { it.program.name }
                            .take(100)
                            .sortedByDescending { a -> board.any { it.live && verified(it, a) } }
                    },
                )
            }
        if (specials.isNotEmpty()) item { EventRow("Trending events", specials) }
        if (continuing.isNotEmpty())
            item { HomeShelf("Continue Watching", continuing, wide, true) { watch(it) } }
        if (later.isNotEmpty()) item { EventRow("Coming up today", later) }
        val tonight =
            later.filter {
                java.time.Instant.ofEpochMilli(it.program.start)
                    .atZone(java.time.ZoneId.systemDefault())
                    .hour >= 18
            }
        if (tonight.isNotEmpty() && tonight.size != later.size)
            item { EventRow("Tonight", tonight) }
        if (now.isNotEmpty()) item { EventRow("Live Now", now) }
        if (saved.isNotEmpty())
            item { HomeShelf("My List", saved, wide, action = ::openLibraryItem) }
        if (movies.isNotEmpty())
            item {
                HomeShelf(
                    if (movies.first().addedAt > 0) "Recently added movies" else "Browse Movies",
                    movies,
                    wide,
                    action = ::openLibraryItem,
                )
            }
        if (shows.isNotEmpty())
            item {
                HomeShelf(
                    if (shows.first().addedAt > 0) "Recently updated shows" else "Browse TV Shows",
                    shows,
                    wide,
                    action = ::openLibraryItem,
                )
            }
    }
}

@Composable
private fun Main.HomeShelf(
    title: String,
    entries: List<Item>,
    wide: Boolean,
    progress: Boolean = false,
    action: (Item) -> Unit,
) {
    Column(verticalArrangement = gap) {
        T(title, 24, true)
        LazyRow(horizontalArrangement = gap) {
            items(entries, key = { it.id }) { m ->
                Column(
                    Modifier.width(if (wide) 190.dp else 152.dp)
                        .clip(round)
                        .background(card)
                        .clickable { action(m) }
                ) {
                    LibraryArtwork(m, if (progress) 1.65f else 1.2f)
                    Column(
                        Modifier.fillMaxWidth().padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        T(
                            if (m.show.isBlank()) m.displayTitle else m.displayShow,
                            17,
                            true,
                            lines = 2,
                        )
                        if (progress) {
                            if (m.show.isNotBlank())
                                T("Season ${m.season} · Episode ${m.episode}", 14, false, muted)
                            Bar(p.ratio(m))
                        }
                    }
                }
            }
        }
    }
}
