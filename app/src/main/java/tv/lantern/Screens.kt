package tv.lantern

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

val navy = Color(0xff101217)
val card = Color(0xff1d222b)
val amber = Color(0xffffc367)
val cream = Color(0xfffff8ec)
val mint = Color(0xffffc367)
val muted = Color(0xffbbc5d0)
val line = Color(0xff384254)
val round = RoundedCornerShape(12.dp)
val gap = Arrangement.spacedBy(8.dp)
val palette =
    darkColorScheme(
        primary = amber,
        onPrimary = navy,
        background = navy,
        surface = card,
        onSurface = cream,
        onBackground = cream,
        secondary = mint,
    )

@Composable
fun T(
    s: String,
    size: Int = 18,
    bold: Boolean = false,
    c: Color = cream,
    mod: Modifier = Modifier,
    lines: Int = 4,
) {
    Text(
        s,
        mod,
        color = c,
        fontSize = size.sp,
        lineHeight = (size * 1.24).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun B(s: String, on: Boolean = false, mod: Modifier = Modifier, action: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focus) 1.035f else 1f, label = "Button focus")
    Box(
        mod.defaultMinSize(56.dp, 56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focus = it.isFocused }
            .clip(round)
            .background(if (on) amber else card.copy(alpha = .92f))
            .border(if (focus) 3.dp else 1.dp, if (focus) cream else if (on) amber else line, round)
            .clickable(onClick = action)
            .padding(15.dp, 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(s, 17, true, if (on) navy else cream, lines = 2)
    }
}

@Composable
fun H(mod: Modifier = Modifier, body: @Composable RowScope.() -> Unit) {
    Row(
        mod.horizontalScroll(rememberScrollState()),
        horizontalArrangement = gap,
        verticalAlignment = Alignment.CenterVertically,
        content = body,
    )
}

@Composable
fun Bar(value: Float) {
    Box(Modifier.fillMaxWidth().height(7.dp).clip(round).background(line)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(value).background(mint))
    }
}

private data class Destination(val page: Int, val label: String, val icon: String)

private val destinations =
    listOf(
        Destination(HOME_PAGE, "Home", "⌂"),
        Destination(0, "Live TV", "▣"),
        Destination(1, "Movies", "▶"),
        Destination(2, "TV Shows", "▤"),
        Destination(3, "Settings", "⚙"),
    )

@Composable
private fun Main.BottomNavigation() {
    HorizontalDivider(color = line)
    NavigationBar(containerColor = card, windowInsets = WindowInsets(0.dp)) {
        destinations.forEach { tab ->
            val active = tab.page == page || (tab.page == HOME_PAGE && page == LIST_PAGE)
            NavigationBarItem(
                selected = active,
                onClick = { go(tab.page) },
                icon = { T(tab.icon, 20, true, if (active) navy else muted) },
                label = { T(tab.label, 12, active, if (active) cream else muted, lines = 2) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = amber),
            )
        }
    }
}

@Composable
fun Main.Lantern() {
    val density = LocalDensity.current
    val fontScale = if (p.flag("largeMenus")) density.fontScale * 1.18f else density.fontScale
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
        MaterialTheme(colorScheme = palette) {
            BoxWithConstraints(
                Modifier.fillMaxSize().background(navy).systemBarsPadding().imePadding()
            ) {
                if (!initialized) {
                    T(
                        if (connecting) loginStatus else "Lantern TV",
                        30,
                        true,
                        amber,
                        Modifier.align(Alignment.Center),
                    )
                    return@BoxWithConstraints
                }
                val savedScreens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                val wide = maxWidth >= 880.dp && maxWidth > maxHeight
                val stacked = maxWidth < 1000.dp || LocalDensity.current.fontScale > 1.18f
                val demo =
                    if (provider != null) false
                    else if (full) p.current.local
                    else if (page == 0) channels.firstOrNull()?.local == true
                    else if (page == 3)
                        channels.firstOrNull()?.local == true ||
                            p.catalog.firstOrNull()?.local == true
                    else p.catalog.firstOrNull()?.local == true
                BackHandler(
                    statsOpen || full || detail != null || page != HOME_PAGE || sheet != ""
                ) {
                    when {
                        sheet != "" -> sheet = ""
                        statsOpen -> statsOpen = false
                        full -> closePlayer()
                        detail != null -> detail = null
                        page == 2 && show != "" -> {
                            show = ""
                            p.save("show", "")
                        }
                        else -> go(HOME_PAGE)
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    if (!full) {
                        @Composable
                        fun brand() {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LanternIcon()
                                Column {
                                    T("Lantern TV", 24, true)
                                    T(if (demo) "DEMO MODE" else "MY LIBRARY", 12, true, amber)
                                }
                            }
                        }
                        @Composable
                        fun tabs() {
                            H {
                                destinations.forEach { tab ->
                                    B(
                                        tab.label,
                                        tab.page == page ||
                                            (tab.page == HOME_PAGE && page == LIST_PAGE),
                                    ) {
                                        go(tab.page)
                                    }
                                }
                            }
                        }
                        @Composable
                        fun cast() {
                            B(if (p.destination == "") "▣  Watch on TV" else "Back to tablet") {
                                openTv()
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth()
                                .background(Color(0xff101217))
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalArrangement = gap,
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                brand()
                                if (!stacked) tabs()
                                cast()
                            }
                        }
                        if (p.destination != "")
                            T(
                                "Watching on ${p.destination}",
                                17,
                                true,
                                amber,
                                Modifier.padding(start = 18.dp),
                            )
                    }
                    Box(
                        if (full) Modifier.fillMaxSize()
                        else Modifier.weight(1f).fillMaxWidth().padding(24.dp, 16.dp)
                    ) {
                        if (full) {
                            if (wide)
                                Row(Modifier.fillMaxSize()) {
                                    Box(Modifier.weight(1f)) { Video(true) }
                                    if (statsOpen && p.current.live)
                                        StatsPanel(Modifier.fillMaxHeight().fillMaxWidth(.39f))
                                }
                            else
                                Column(Modifier.fillMaxSize()) {
                                    Box(Modifier.weight(1f)) { Video(true) }
                                    if (statsOpen && p.current.live)
                                        StatsPanel(Modifier.fillMaxWidth().fillMaxHeight(.53f))
                                }
                        } else
                            savedScreens.SaveableStateProvider(page) {
                                when (page) {
                                    0 ->
                                        if (channels.isEmpty()) {
                                            Column(verticalArrangement = gap) {
                                                T("Live TV", 32, true)
                                                if ("live" in sectionsLoading) {
                                                    T("Updating channels…", 21, true, amber)
                                                    T(
                                                        "You can browse the other tabs while this finishes."
                                                    )
                                                    Skeleton()
                                                } else {
                                                    T(
                                                        catalogErrors["live"]
                                                            ?: "No US channels found. Check your provider’s country tags."
                                                    )
                                                    provider?.let { api ->
                                                        B("Try again", true) {
                                                            loadSection(api, "live")
                                                        }
                                                    }
                                                }
                                                H {
                                                    B("Home") { go(HOME_PAGE) }
                                                    B("Settings") { go(3) }
                                                }
                                            }
                                        } else Live(wide)
                                    1 -> Library(false, wide)
                                    2 ->
                                        if (loadingEpisodes) Skeleton()
                                        else if (
                                            show != "" &&
                                                p.catalog.any {
                                                    it.show == show && it.seriesId.isEmpty()
                                                }
                                        )
                                            Series(wide)
                                        else Library(true, wide)
                                    3 -> Settings(wide)
                                    HOME_PAGE -> OpenHome(false, wide)
                                    LIST_PAGE -> OpenHome(true, wide)
                                    else -> Unit
                                }
                            }
                    }
                    if (stacked && !full) BottomNavigation()
                }
                if (sheet != "") Sheet()
                if (p.notice != "") {
                    LaunchedEffect(p.notice) {
                        delay(5000)
                        p.notice = ""
                    }
                    Box(
                        Modifier.align(Alignment.BottomCenter)
                            .padding(
                                start = 18.dp,
                                end = 18.dp,
                                bottom = if (stacked && !full) 92.dp else 18.dp,
                            )
                            .clip(round)
                            .background(amber)
                            .clickable { p.notice = "" }
                            .padding(16.dp)
                    ) {
                        T(p.notice, 17, true, navy)
                    }
                }
            }
        }
    }
}

@Composable
fun LanternIcon() {
    Canvas(Modifier.size(42.dp)) {
        val u = size.width / 42
        drawCircle(
            amber,
            5 * u,
            androidx.compose.ui.geometry.Offset(21 * u, 8 * u),
            style = androidx.compose.ui.graphics.drawscope.Stroke(2 * u),
        )
        drawRoundRect(
            amber,
            androidx.compose.ui.geometry.Offset(10 * u, 10 * u),
            androidx.compose.ui.geometry.Size(22 * u, 26 * u),
            androidx.compose.ui.geometry.CornerRadius(4 * u),
        )
        drawRect(
            navy,
            androidx.compose.ui.geometry.Offset(13 * u, 14 * u),
            androidx.compose.ui.geometry.Size(16 * u, 18 * u),
        )
        drawOval(
            amber,
            androidx.compose.ui.geometry.Offset(17 * u, 19 * u),
            androidx.compose.ui.geometry.Size(8 * u, 12 * u),
        )
    }
}

fun Main.schedule(m: Item): Pair<String, String> {
    val list = if (m.local) emptyList() else programs[m.channel].orEmpty()
    return (list.firstOrNull { clock >= it.start && clock < it.stop }?.label
        ?: m.now.ifEmpty { "No guide" }) to
        (list.firstOrNull { it.start > clock }?.label ?: m.next.ifEmpty { "—" })
}

@Composable
fun Main.Live(wide: Boolean) {
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }
    var fav by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var channelSearch by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val current = p.current
    Column(verticalArrangement = gap) {
        H {
            T("Live TV", 36, true, mod = if (wide) Modifier.width(144.dp) else Modifier)
            if ("live" in sectionsLoading) T("Refreshing…", 16, false, muted)
            else if ("live" in catalogErrors)
                provider?.let { api -> B("Saved channels · Retry") { loadSection(api, "live") } }
            B("Stats", statsOpen) { statsOpen = !statsOpen }
            B("★  Favorites", fav) { fav = !fav }
            B("↺  Last Channel") {
                channels.find { it.id == p.text("previous") }?.let { p.start(it) }
                    ?: run { p.notice = "Choose a second channel first." }
            }
        }
        H {
            listOf("All", "Sports", "News", "Movies", "Kids").forEach { f ->
                B(f, filter == f) { filter = f }
            }
        }
        @Composable
        fun guide(mod: Modifier) {
            if (statsOpen) {
                StatsPanel(mod.fillMaxHeight())
                return
            }
            Column(mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 68.dp, end = 12.dp)) {
                    T("Now", 18, true, muted, Modifier.weight(1f))
                    T("Next", 18, true, muted, Modifier.weight(.72f))
                }
                OutlinedTextField(
                    channelSearch,
                    { channelSearch = it },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = round,
                    placeholder = { T("Find a channel", 16, false, muted) },
                )
                val rows =
                    channels.filter {
                        (!fav || p.flag("star" + it.id)) &&
                            it.title.contains(channelSearch.trim(), true) &&
                            (filter == "All" ||
                                (if (filter == "Sports")
                                    sportsPattern.containsMatchIn(
                                        it.genre + " " + it.title + " " + it.now
                                    )
                                else
                                    (it.genre + " " + it.title + " " + it.now).contains(
                                        filter.removeSuffix("s"),
                                        true,
                                    )))
                    }
                if (rows.isEmpty())
                    T(
                        if (channelSearch.isNotBlank() || filter != "All")
                            "No channels match your search."
                        else "Tap a star beside a channel to add a favorite."
                    )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(rows, key = { it.id }) { m ->
                        val active = current.id == m.id
                        val (now, next) = schedule(m)
                        val star = p.flag("star" + m.id)
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(round)
                                .background(if (active) Color(0xff263643) else card)
                                .border(
                                    if (active) 2.dp else 1.dp,
                                    if (active) amber else line,
                                    round,
                                )
                                .clickable { if (!active) p.start(m) }
                                .padding(8.dp, 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(50.dp)
                                    .clip(round)
                                    .background(
                                        listOf(
                                            Color(0xff295683),
                                            Color(0xff6d4879),
                                            Color(0xff12877e),
                                            Color(0xff99643b),
                                        )[(m.title.hashCode() and 3)]
                                    )
                                    .clickable { p.save("star" + m.id, !star) },
                                contentAlignment = Alignment.Center,
                            ) {
                                T(if (star) "★" else "☆", 28, true, if (star) amber else cream)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Logo(m.artworkUrl, 32)
                                    T(m.title, 19, true, lines = 2)
                                }
                                T(now, 16, false, muted, lines = 2)
                            }
                            T(
                                next,
                                16,
                                false,
                                cream,
                                Modifier.weight(.72f).padding(start = 10.dp),
                                3,
                            )
                        }
                    }
                }
            }
        }
        if (wide)
            Row(Modifier.weight(1f), horizontalArrangement = gap) {
                Box(Modifier.weight(1.3f).fillMaxHeight()) { Video(false) }
                guide(Modifier.weight(1f))
            }
        else {
            Box(Modifier.weight(.9f).fillMaxWidth()) { Video(false) }
            guide(Modifier.weight(1.1f))
        }
    }
}

@Composable
fun Main.Hero(m: Item, series: Boolean = false, details: Boolean = false) {
    Box(Modifier.fillMaxWidth().clip(round).background(card)) {
        Art(m, Modifier.matchParentSize(), BiasAlignment(0f, if (series) -.65f else -.3f))
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xfa040b12), Color(0xca08121d), Color.Transparent)
                    )
                )
        )
        Column(
            Modifier.padding(22.dp).widthIn(max = 540.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (series || details)
                B(if (series) "‹  All Shows" else "‹  All Movies") {
                    if (series) {
                        show = ""
                        p.save("show", "")
                    } else detail = null
                }
            T(if (series) m.displayShow else m.displayTitle, 34, true)
            T(
                if (series || details) m.description.ifEmpty { m.genre }
                else if (p.progress(m) > 0) "Continue Watching" else "Featured movie",
                19,
                !series,
            )
            H {
                if (series) {
                    B("▶  Play Next Episode", true) { watch(m) }
                    T("S${m.season} · E${m.episode}", 18, true)
                } else {
                    if (p.progress(m) > 0) B("▶  Resume", true) { watch(m) }
                    if (details || p.progress(m) == 0L)
                        B("▶  Play", p.progress(m) == 0L) { watch(m, 0) }
                    if (details) B("Watch on TV") { watch(m, cast = true) }
                }
            }
            if (series || details) {
                val info =
                    listOf(
                            m.releaseYear.takeIf { it > 0 }?.toString().orEmpty(),
                            m.duration,
                            m.rating
                                .takeIf { it.isNotBlank() && it != "0" }
                                ?.let { "★ " + it }
                                .orEmpty(),
                        )
                        .filter { it.isNotBlank() }
                if (info.isNotEmpty()) T(info.joinToString("   ·   "), 17, true, amber)
                SaveToList(m)
            }
            if (!series && p.ratio(m) > 0f) Box(Modifier.width(320.dp)) { Bar(p.ratio(m)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Main.Library(series: Boolean, wide: Boolean) {
    val kind = if (series) "series" else "vod"
    val activeCategory = selectedVodCategories[kind]
    val categories = if (provider != null) vodCategories[kind].orEmpty() else emptyList()
    var pickingCategory by remember(series) { mutableStateOf(false) }
    var categorySearch by remember(series, pickingCategory) { mutableStateOf("") }
    if (pickingCategory)
        Dialog(onDismissRequest = { pickingCategory = false }) {
            Surface(shape = round, color = card) {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(16.dp),
                    verticalArrangement = gap,
                ) {
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            T("Categories", 24, true)
                            B("Close") { pickingCategory = false }
                        }
                        OutlinedTextField(
                            categorySearch,
                            { categorySearch = it },
                            Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { T("Find a category", 16, false, muted) },
                        )
                    }
                    item {
                        B("Featured categories", activeCategory == null, Modifier.fillMaxWidth()) {
                            pickingCategory = false
                            refreshCatalog(kind, null)
                        }
                    }
                    items(
                        categories.filter { it.name.contains(categorySearch, true) },
                        key = { it.id },
                    ) { entry ->
                        B(entry.name, entry == activeCategory, Modifier.fillMaxWidth()) {
                            pickingCategory = false
                            refreshCatalog(kind, entry)
                        }
                    }
                }
            }
        }
    var q by androidx.compose.runtime.saveable.rememberSaveable(series) { mutableStateOf("") }
    var genre by
        androidx.compose.runtime.saveable.rememberSaveable(series, activeCategory) {
            mutableStateOf("All")
        }
    val list =
        p.catalog
            .filter { it.show.isNotBlank() == series }
            .let { if (series) it.distinctBy { m -> m.show } else it }
    var sort by androidx.compose.runtime.saveable.rememberSaveable(series) { mutableIntStateOf(0) }
    val alphabetical = sort == 1
    val matches =
        list.filter {
            (if (series) it.displayShow else it.displayTitle).contains(q.trim(), true) &&
                (genre == "All" || it.genre == genre)
        }
    val visible =
        if (sort == 2) matches.sortedByDescending { it.releaseYear }
        else if (sort == 3) matches.sortedByDescending { it.addedAt }
        else if (alphabetical)
            matches.sortedBy {
                (if (series) it.displayShow else it.displayTitle).lowercase(java.util.Locale.ROOT)
            }
        else matches
    val selected = detail
    val columns = if (wide) 5 else if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
    val scroll = rememberLazyListState()
    var lastFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    LaunchedEffect(series, activeCategory, q, sort, genre) {
        val filter = "$series|$activeCategory|$q|$sort|$genre"
        if (lastFilter != filter) scroll.scrollToItem(0)
        lastFilter = filter
    }
    LazyColumn(state = scroll, verticalArrangement = gap) {
        if (list.isEmpty() && (kind in sectionsLoading || connecting || refreshingCatalog == kind))
            item { Skeleton() }
        if (selected != null && !series) item { Hero(selected, details = true) }
        else {
            stickyHeader {
                Column(
                    Modifier.fillMaxWidth().background(navy).padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (wide) T(if (series) "TV Shows" else "Movies", 32, true)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = gap,
                    ) {
                        OutlinedTextField(
                            q,
                            { q = it },
                            Modifier.weight(1f),
                            singleLine = true,
                            shape = round,
                            placeholder = {
                                T(
                                    if (series) "Search TV shows" else "Search movies",
                                    17,
                                    false,
                                    muted,
                                )
                            },
                            trailingIcon =
                                if (q.isNotEmpty()) {
                                    { TextButton(onClick = { q = "" }) { Text("Clear") } }
                                } else null,
                        )
                        if (categories.isNotEmpty()) {
                            if (refreshingCatalog == kind || connecting)
                                T("Loading catalog…", 16, false, muted)
                            else
                                B(if (wide) "Categories ▾" else "Filter") { pickingCategory = true }
                        }
                        B(listOf("Sort", "A–Z", "Year ↓", "Added ↓")[sort], sort != 0) {
                            sort = (sort + 1) % 4
                        }
                    }
                    if (activeCategory != null) T(activeCategory.name, 15, false, muted, lines = 1)
                    if (!series && categories.isEmpty() && list.any { it.genre.isNotBlank() })
                        H {
                            (listOf("All") +
                                    list
                                        .map { it.genre }
                                        .filter { it.isNotBlank() }
                                        .distinct()
                                        .sorted())
                                .forEach { g -> B(g, g == genre) { genre = g } }
                        }
                }
            }
            if (
                !series &&
                    list.isNotEmpty() &&
                    q.isBlank() &&
                    genre == "All" &&
                    activeCategory == null
            ) {
                val resume =
                    list.find { it.id == p.text("movie") && p.progress(it) > 0 }
                        ?: list.find { p.progress(it) > 0 }
                        ?: list.firstOrNull()?.takeIf { provider == null }
                if (resume != null) item { Hero(resume) }
            }
            item {
                T(
                    if (list.isEmpty()) {
                        val load = vodLoads[kind]
                        when {
                            kind in sectionsLoading || connecting || refreshingCatalog == kind ->
                                "Refreshing library…"
                            provider != null && load == null -> "Couldn’t load this library"
                            load != null && load.hiddenByRegion > 0 ->
                                "No English or US titles found"
                            else -> if (series) "No TV shows available" else "No movies available"
                        }
                    } else if (visible.isEmpty()) "No matching titles"
                    else if (series) "All Shows" else "Browse Movies",
                    24,
                    true,
                )
            }
            val account = provider?.account
            if (vodLoads[kind]?.partial == true && list.isNotEmpty())
                item {
                    T("Showing titles from the categories Lantern could load.", 16, false, muted)
                }
            if (
                list.isEmpty() &&
                    account != null &&
                    kind !in sectionsLoading &&
                    !connecting &&
                    refreshingCatalog == null
            )
                item {
                    val load = vodLoads[if (series) "series" else "vod"]
                    if (load != null && load.hiddenByRegion > 0) {
                        T(
                            "${load.hiddenByRegion} titles hidden by the catalog filter.",
                            16,
                            false,
                            muted,
                        )
                        T(
                            "You can review library filters in Settings → Advanced.",
                            16,
                            false,
                            muted,
                        )
                    } else if (load != null) {
                        T("Your provider returned no titles in this section.", 16, false, muted)
                    }
                    catalogErrors[kind]?.let { T(it, 16, false, muted) }
                    B("Refresh library") { refreshCatalog(kind) }
                }
            items(visible.chunked(columns)) { chunk ->
                Row(horizontalArrangement = gap) {
                    chunk.forEach { m ->
                        Column(
                            Modifier.weight(1f).clip(round).background(card).clickable {
                                if (series) openSeries(m) else detail = m
                            }
                        ) {
                            LibraryArtwork(m, 2f / 3f)
                            T(
                                if (series) m.displayShow else m.displayTitle,
                                17,
                                true,
                                cream,
                                Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(10.dp),
                                3,
                            )
                        }
                    }
                    repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun Main.Series(wide: Boolean) {
    val m = upNext() ?: return
    val episodes = p.catalog.filter { it.show == show }
    val seasons = episodes.map { it.season }.distinct().sorted()
    val selected = if (season in seasons) season else m.season
    val n = if (wide) 3 else 2
    LazyColumn(verticalArrangement = gap) {
        item { Hero(m, series = true) }
        item {
            H {
                T("Episodes", 26, true)
                seasons.forEach { i ->
                    B("Season $i", selected == i) {
                        season = i
                        p.save("season", i.toString())
                    }
                }
            }
        }
        items(episodes.filter { it.season == selected }.chunked(n)) { row ->
            Row(horizontalArrangement = gap) {
                row.forEach { e ->
                    Column(
                        Modifier.weight(1f).clickable { watch(e) },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LibraryArtwork(e, 2f)
                        if (p.ratio(e) > 0f) Bar(p.ratio(e))
                        T(
                            (if (p.flag("done" + e.id)) "✓ " else "") +
                                "E${e.episode} · ${e.displayTitle}",
                            19,
                            true,
                        )
                        if (e.description.isNotBlank())
                            T(e.description, 16, false, muted, lines = 2)
                    }
                }
                repeat(n - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun Panel(title: String, mod: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Column(mod.clip(round).background(card).border(1.dp, line, round).padding(24.dp, 16.dp)) {
        T(title, 23, true, mod = Modifier.padding(bottom = 10.dp))
        body()
    }
}

@Composable
fun Setting(title: String, value: String = "", checked: Boolean? = null, action: () -> Unit) {
    HorizontalDivider(color = line)
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 65.dp)
            .clickable(onClick = action)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T(title, 19, true, mod = Modifier.weight(1f))
        if (checked != null)
            Switch(
                checked,
                null,
                colors = SwitchDefaults.colors(checkedTrackColor = mint, checkedThumbColor = cream),
            )
        else T("$value  ›", 17, false, muted, Modifier.widthIn(max = 170.dp))
    }
}

@Composable
fun Main.Settings(wide: Boolean) {
    @Composable
    fun playback(mod: Modifier) {
        Panel("Playback", mod) {
            listOf(
                    Triple("Auto-skip intros", "autointro", true),
                    Triple("Auto-skip credits", "autocredits", false),
                    Triple("Play next episode", "autoNext", true),
                )
                .forEach { (s, k, d) ->
                    val checked = p.flag(k, d)
                    Setting(s, checked = checked) {
                        p.save(k, !checked)
                        if (k == "autoNext") p.counter = 0
                    }
                }
        }
    }
    @Composable
    fun access(mod: Modifier) {
        Panel("Accessibility & TV", mod) {
            Setting("Closed captions", checked = p.flag("cc")) { p.save("cc", !p.flag("cc")) }
            Setting("Caption size", p.text("size", "Large")) { sheet = "Caption size" }
            Setting("Favorite TV", p.text("tv", "Choose")) { sheet = "Favorite TV" }
        }
    }
    var section by remember { mutableStateOf("Appearance") }
    var unlocked by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    BackHandler(section != "Appearance" && sheet == "") {
        section = "Appearance"
        unlocked = false
        pin = ""
    }
    @Composable
    fun menu(mod: Modifier) {
        Column(mod.verticalScroll(rememberScrollState()), verticalArrangement = gap) {
            T("Settings", 34, true)
            listOf("Appearance", "Captions & TV", "Playback", "Sports", "Advanced").forEach { label
                ->
                B(label, section == label, Modifier.fillMaxWidth()) {
                    section = label
                    unlocked = false
                    pin = ""
                }
            }
        }
    }
    @Composable
    fun body(mod: Modifier) {
        Column(mod.verticalScroll(rememberScrollState()), verticalArrangement = gap) {
            when (section) {
                "Appearance" ->
                    Panel("Text size", Modifier.fillMaxWidth()) {
                        H {
                            B("Regular", !p.flag("largeMenus")) { p.save("largeMenus", false) }
                            B("Large", p.flag("largeMenus")) { p.save("largeMenus", true) }
                        }
                        T("Preview", 17, false, muted)
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(round)) {
                            Art(Demo.channels[1], Modifier.matchParentSize())
                            T(
                                "Evening News",
                                24,
                                true,
                                mod =
                                    Modifier.align(Alignment.BottomStart)
                                        .background(navy.copy(alpha = .8f))
                                        .padding(12.dp),
                            )
                        }
                    }
                "Playback" -> playback(Modifier.fillMaxWidth())
                "Captions & TV" -> access(Modifier.fillMaxWidth())
                "Sports" ->
                    Panel("Game day", Modifier.fillMaxWidth()) {
                        Setting("Hide scores", checked = p.flag("hideScores")) {
                            p.save("hideScores", !p.flag("hideScores"))
                        }
                        Setting("Live ticker in player", checked = p.flag("ticker")) {
                            p.save("ticker", !p.flag("ticker"))
                        }
                        T(
                            "Tap Teams on a score card to put your favorites first.",
                            17,
                            false,
                            muted,
                        )
                    }
                else ->
                    Panel("Advanced", Modifier.fillMaxWidth()) {
                        val savedPin = p.text("adminPin")
                        if (savedPin != "" && !unlocked) {
                            PinField(pin) { pin = it }
                            B("Unlock") {
                                if (hash(pin) == savedPin) {
                                    unlocked = true
                                    pin = ""
                                } else p.notice = "Incorrect PIN"
                            }
                        } else {
                            if (savedPin == "") {
                                PinField(pin) { pin = it }
                                B("Set optional PIN") {
                                    if (pin.length == 4) {
                                        p.save("adminPin", hash(pin))
                                        pin = ""
                                    } else p.notice = "Enter four digits"
                                }
                            } else B("Remove PIN") { p.save("adminPin", "") }
                            Setting("Smart Buffer", "Automatic") { sheet = "Smart Buffer" }
                            val browser = LocalUriHandler.current
                            Setting("TV artwork by TVmaze") {
                                runCatching { browser.openUri("https://www.tvmaze.com") }
                            }
                            Setting(
                                "Xtream Codes",
                                if (provider != null) "Connected" else "Sign in",
                            ) {
                                if (p.destination == "") sheet = LOGIN
                                else p.notice = "Return to tablet first."
                            }
                            Setting("Provider setup", if (importing) "Reading…" else "") {
                                if (p.destination == "") sheet = "Provider setup"
                                else p.notice = "Back to tablet first."
                            }
                            if (provider != null) {
                                Setting(
                                    "Include untagged movies & shows",
                                    checked = p.flag("includeUntaggedVod"),
                                ) {
                                    provider?.account?.let {
                                        connect(
                                            it,
                                            Vault.saved(this@Settings),
                                            includeUntaggedVod = !p.flag("includeUntaggedVod"),
                                        )
                                    }
                                }
                                T(
                                    "Live TV is US-only. On-demand includes English and US categories. Untagged titles may come from any country.",
                                    15,
                                    false,
                                    muted,
                                )
                            } else T("US only · Live TV, movies and shows", 16, true, amber)
                            T(
                                if (lastGuide > 0)
                                    "Guide updates every 6 hours · Last updated " +
                                        java.text.DateFormat.getDateTimeInstance(3, 3)
                                            .format(java.util.Date(lastGuide))
                                else "Add a guide for automatic updates every 6 hours.",
                                15,
                                false,
                                muted,
                            )
                            Setting(if (syncing) "Updating guide…" else "Refresh guide") {
                                val uri = p.text("guideUri")
                                if (uri == "") choose("guide") else sync(uri)
                            }
                            Setting("Edit skip markers") {
                                editing = null
                                sheet = "Edit skip markers"
                            }
                            if (channels.firstOrNull()?.local == true)
                                Setting("Test poor connection", "Demo") {
                                    if (p.destination == "") {
                                        page = 0
                                        full = true
                                        p.start(Demo.channels.first(), simulate = true)
                                    }
                                }
                        }
                    }
            }
        }
    }
    if (wide)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            menu(Modifier.weight(.38f))
            key(section) { body(Modifier.weight(.62f)) }
        }
    else
        Column(verticalArrangement = gap) {
            H {
                listOf("Appearance", "Captions & TV", "Playback", "Sports", "Advanced").forEach {
                    label ->
                    B(label, section == label) {
                        section = label
                        unlocked = false
                        pin = ""
                    }
                }
            }
            key(section) { body(Modifier.weight(1f)) }
        }
}

@Composable
fun PinField(pin: String, update: (String) -> Unit) {
    OutlinedTextField(
        pin,
        { update(it.filter(Char::isDigit).take(4)) },
        label = { Text("4-digit PIN") },
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
    )
}

@Composable
fun Main.Sheet() {
    Dialog(
        { if (!connecting) sheet = "" },
        properties =
            androidx.compose.ui.window.DialogProperties(
                securePolicy =
                    if (sheet == LOGIN) androidx.compose.ui.window.SecureFlagPolicy.SecureOn
                    else androidx.compose.ui.window.SecureFlagPolicy.Inherit
            ),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .clip(round)
                .background(card)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = gap,
        ) {
            T(sheet, 23, true)
            when (sheet) {
                LOGIN -> Login()
                "Guide link" -> {
                    var link by remember { mutableStateOf("") }
                    T(
                        "Paste your authorized XMLTV link. Lantern will refresh it every 6 hours.",
                        16,
                    )
                    OutlinedTextField(
                        link,
                        { link = it },
                        singleLine = true,
                        visualTransformation =
                            androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        label = { Text("HTTP or HTTPS guide address") },
                    )
                    if (isWebAddress(link.trim()))
                        B("Save and refresh", true) {
                            sync(link.trim())
                            sheet = ""
                        }
                    else if (link.isNotBlank()) T("Use a valid HTTP or HTTPS link.", 16)
                }
                "Provider setup" -> {
                    B("Xtream Codes", true) { sheet = LOGIN }
                    if (provider != null || Vault.saved(this@Sheet)) {
                        T("Sign out of Xtream Codes to switch to local files or demo mode.")
                    } else {
                        T(
                            "US only. Titles without US tags stay hidden. Choose authorized files. HTTP and HTTPS streams are supported. Files stay on this tablet.",
                            16,
                        )
                        B("Channel list · M3U / M3U8") { choose("playlist") }
                        B("Guide link") { sheet = "Guide link" }
                        B("Program guide · XMLTV") { choose("guide") }
                        B("Movies & series · JSON") { choose("catalog") }
                        B("Use offline demo") {
                            p.save("demoLive", true)
                            p.save("demoVod", true)
                            p.release()
                            restore(true)
                            sheet = ""
                        }
                        if (file("catalog").exists() || file("playlist").exists())
                            B("Use saved files") {
                                p.save("demoLive", false)
                                p.save("demoVod", false)
                                p.release()
                                restore()
                                sheet = ""
                            }
                        if (importing) T("Reading…")
                        if (p.notice != "") T(p.notice, 16, true, amber)
                    }
                }
                "Caption size" ->
                    listOf("Normal", "Large", "Extra large").forEach { s ->
                        B(s, p.text("size", "Large") == s) {
                            p.save("size", s)
                            sheet = ""
                        }
                    }
                "Smart Buffer" ->
                    T(
                        "Starts quickly. After two stalls Lantern saves a larger buffer and tries a lower video quality for that stream. This applies only on the tablet."
                    )
                "Favorite TV",
                "Watch on TV" -> {
                    val route = remember { tv ?: Television(p).also { tv = it } }
                    val favorite = sheet == "Favorite TV"
                    val local = p.current.local
                    if (provider != null && !favorite)
                        T(
                            "Choose a trusted TV. Direct Cast shares the stream address, including its login, with that receiver.",
                            16,
                            false,
                            amber,
                        )
                    DisposableEffect(route) {
                        route.scan(true)
                        onDispose { route.scan(false) }
                    }
                    T("Google Cast", 19, true, amber)
                    if (local && !favorite)
                        T(
                            "Demo videos are on this tablet. For direct Cast, play a channel or movie from your playlist."
                        )
                    else {
                        if (route.routes.isEmpty())
                            T(
                                if (route.cast == null) "Google Cast is unavailable on this tablet."
                                else "Looking for TVs on this Wi-Fi…"
                            )
                        route.routes.forEach { r ->
                            B((if (r.name == p.text("tv")) "★  " else "") + r.name.toString()) {
                                if (favorite) p.save("tv", r.name.toString()) else route.choose(r)
                                sheet = ""
                            }
                        }
                    }
                    if (favorite)
                        B("Forget favorite") {
                            p.save("tv", "")
                            sheet = ""
                        }
                    T("Samsung Smart View", 19, true, amber)
                    T(
                        "On compatible Galaxy tablets, swipe down twice. Tap Smart View, choose your TV and approve mirroring. Keep Lantern open. To finish, tap Smart View and Disconnect.",
                        16,
                    )
                    B("Watch on tablet", true) { sheet = "" }
                }
                "Audio",
                "Captions" -> Tracks(sheet == "Audio")
                "Edit skip markers" -> {
                    val m = editing
                    if (m == null) {
                        T("Choose the exact movie or episode.", 16)
                        var query by remember { mutableStateOf("") }
                        OutlinedTextField(
                            query,
                            { query = it },
                            label = { Text("Search loaded titles") },
                            singleLine = true,
                        )
                        val matches =
                            p.catalog
                                .asSequence()
                                .filter {
                                    it.seriesId.isEmpty() &&
                                        (it.title.contains(query, true) ||
                                            it.show.contains(query, true))
                                }
                                .take(51)
                                .toList()
                        if (matches.size > 50)
                            T("Showing 50 titles. Search to narrow the list.", 15)
                        matches.take(50).forEach { item ->
                            B(
                                listOf(item.show, item.label)
                                    .filter { it != "" }
                                    .joinToString(" · ")
                            ) {
                                editing = item
                            }
                        }
                    } else Editor(m)
                }
            }
            if (!connecting) B("Close") { sheet = "" }
        }
    }
}

fun stamp(ms: Long): String = "%d:%02d".format(java.util.Locale.US, ms / 60000, (ms / 1000) % 60)

fun parseTime(s: String): Long {
    val values = s.trim().split(":").map { it.toLong() }
    require(values.size in 1..3 && values.all { it in 0..99999 } && values.drop(1).all { it < 60 })
    return values.fold(0L) { v, i -> v * 60 + i } * 1000
}

@Composable
fun Main.Editor(m: Item) {
    T(m.label, 18, true, amber)
    var msg by remember { mutableStateOf("") }
    val length = if (m.local) 48000L else p.prefs.getLong("d" + m.id, 0)
    T(
        if (length > 0) "Enter minutes:seconds · ${stamp(length)} total"
        else "Play this title first to check its length.",
        15,
    )
    listOf("intro", "credits").forEach { k ->
        val marker = p.mark(m, k)
        var a by remember(m, k, marker) { mutableStateOf(marker?.let { stamp(it.start) } ?: "") }
        var b by remember(m, k, marker) { mutableStateOf(marker?.let { stamp(it.end) } ?: "") }
        T(if (k == "intro") "Intro" else "Credits", 18, true)
        Row(horizontalArrangement = gap) {
            OutlinedTextField(
                a,
                { a = it },
                Modifier.weight(1f),
                label = { Text("Start") },
                singleLine = true,
            )
            OutlinedTextField(
                b,
                { b = it },
                Modifier.weight(1f),
                label = { Text("End") },
                singleLine = true,
            )
        }
        H {
            B("Save", true) {
                val v = runCatching { Span(parseTime(a), parseTime(b)) }.getOrNull()
                val other = p.mark(m, if (k == "intro") "credits" else "intro")
                if (
                    v == null ||
                        !v.valid(length) ||
                        v.end > (m.post ?: length) ||
                        (k == "intro" && v.end == length) ||
                        (other != null &&
                            other.valid(length) &&
                            (if (k == "intro") v.end > other.start else v.start < other.end))
                )
                    msg = "Check times, overlap and the epilogue."
                else {
                    p.save(k + m.id, "${v.start},${v.end}")
                    msg = "Saved $k."
                }
            }
            B("Off") {
                p.save(k + m.id, "off")
                msg = "Disabled $k."
            }
            B("Reset") {
                p.save(k + m.id, "")
                msg = "Restored original $k."
            }
        }
    }
    if (msg != "") T(msg, 16, true, amber)
    B("Other titles") { editing = null }
}
