package tv.lantern

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
        lineHeight = (size * 1.26).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun B(s: String, on: Boolean = false, mod: Modifier = Modifier, action: () -> Unit) {
    Box(
        mod.defaultMinSize(44.dp, 44.dp)
            .cinemaFocusable(shape = pill, selected = on, showIdleBorder = !on, onClick = action)
            .background(if (on) amber else Color(0x1CFFFFFF), pill)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(s, 15, true, if (on) obsidian else cream, lines = 1)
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
    Box(Modifier.fillMaxWidth().height(6.dp).clip(pill).background(glassLight)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).clip(pill).background(amber))
    }
}

private data class Destination(val page: Int, val label: String, val icon: String)

private val destinations =
    listOf(
        Destination(HOME_PAGE, "Home", "home"),
        Destination(0, "Live TV", "live"),
        Destination(SPORTS_PAGE, "Sports", "sports"),
        Destination(1, "Movies", "movies"),
        Destination(2, "TV Shows", "shows"),
        Destination(LIST_PAGE, "My List", "list"),
        Destination(3, "Settings", "settings"),
    )

@Composable
private fun Main.BottomNavigation() {
    val dadMode = p.flag("dadMode")
    val visibleTabs =
        destinations.filter {
            it.page != LIST_PAGE &&
                it.page != 3 &&
                (!dadMode || it.page in setOf(HOME_PAGE, 0, SPORTS_PAGE))
        }
    HorizontalDivider(color = glassBorder)
    NavigationBar(containerColor = surfaceElevated, windowInsets = WindowInsets(0.dp)) {
        visibleTabs.forEach { tab ->
            val active = tab.page == page || (tab.page == HOME_PAGE && page == LIST_PAGE)
            NavigationBarItem(
                selected = active,
                onClick = { go(tab.page) },
                icon = { CinemaIcon(tab.icon, tint = if (active) obsidian else textSecondary, size = 20.dp) },
                label = { T(tab.label, 12, active, if (active) cream else textSecondary, lines = 2) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = activePillBg),
            )
        }
    }
}

@Composable
private fun Main.TopGlassNavBar(
    savedCount: Int,
    onSearch: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Lantern Emblem + Wordmark (Apple TV+ Concept #1)
        Row(
            Modifier.cinemaFocusable(
                shape = pill,
                onClick = { go(HOME_PAGE) },
            ).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) { LanternIcon() }
            T("Lantern TV", 18, true, cream, lines = 1)
        }

        // Center: Floating Frosted-Glass Pill Bar
        Row(
            Modifier.weight(1f, fill = false)
                .padding(horizontal = 12.dp)
                .horizontalScroll(rememberScrollState())
                .clip(pill)
                .background(glassPillBg)
                .border(0.75.dp, glassBorder, pill)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dadMode = p.flag("dadMode")
            destinations
                .filter { it.page != 3 && (!dadMode || it.page in setOf(HOME_PAGE, 0, SPORTS_PAGE)) }
                .forEach { dest ->
                val isActive = dest.page == page
                val label =
                    if (dest.page == LIST_PAGE && savedCount > 0) "${dest.label} ($savedCount)"
                    else dest.label
                Row(
                    Modifier.defaultMinSize(minHeight = 36.dp)
                        .cinemaFocusable(
                            shape = pill,
                            selected = isActive,
                            backgroundColor = if (isActive) activePillBg else Color.Transparent,
                            onClick = { go(dest.page) },
                        )
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (dest.page == 0) {
                        LivePulseDot(size = 6.dp)
                    }
                    T(
                        label,
                        14,
                        isActive,
                        if (isActive) obsidian else cream.copy(alpha = 0.80f),
                        lines = 1,
                    )
                }
            }
        }

        // Right: Circular Search, Cast, Settings buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp)
                    .cinemaFocusable(
                        shape = CircleShape,
                        showIdleBorder = true,
                        backgroundColor = glassPillBg,
                        onClick = onSearch,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CinemaIcon("search", cream, 18.dp)
            }
            Box(
                Modifier.size(40.dp)
                    .cinemaFocusable(
                        shape = CircleShape,
                        selected = p.destination.isNotEmpty(),
                        showIdleBorder = true,
                        backgroundColor = if (p.destination.isNotEmpty()) amber else glassPillBg,
                        onClick = { openTv() },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CinemaIcon("cast", if (p.destination.isNotEmpty()) obsidian else cream, 18.dp)
            }
            Box(
                Modifier.size(40.dp)
                    .cinemaFocusable(
                        shape = CircleShape,
                        selected = page == 3,
                        showIdleBorder = true,
                        backgroundColor = if (page == 3) activePillBg else glassPillBg,
                        onClick = { go(3) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CinemaIcon("settings", if (page == 3) obsidian else cream, 18.dp)
            }
        }
    }
}

@Composable
fun Main.Lantern() {
    val density = LocalDensity.current
    val fontScale =
        if (p.flag("largeMenus") || p.flag("dadMode")) density.fontScale * 1.18f
        else density.fontScale
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
        MaterialTheme(colorScheme = palette) {
            BoxWithConstraints(
                Modifier.fillMaxSize().background(obsidian).systemBarsPadding().imePadding()
            ) {
                val ambientEnabled = p.flag("ambientGlow", true)
                AmbientLanternBackdrop(accent = heroAccent, enabled = ambientEnabled)

                if (!initialized) {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        LanternIcon()
                        T(
                            if (connecting && loginStatus.isNotBlank()) loginStatus else "Lantern TV",
                            26,
                            true,
                            amber,
                        )
                        CircularProgressIndicator(
                            color = amber,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    return@BoxWithConstraints
                }
                val savedScreens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                val wide = maxWidth >= 880.dp && maxWidth > maxHeight
                val useTopPill = wide || maxWidth >= 600.dp
                val stacked = !useTopPill
                if (searchOpen) Finder { searchOpen = false }
                if (multiViewOpen) MultiViewOverlay { multiViewOpen = false }
                var dismissedCrunchId by remember { mutableStateOf("") }

                BackHandler(
                    searchOpen || statsOpen || full || detail != null || page != HOME_PAGE || sheet != ""
                ) {
                    when {
                        searchOpen -> searchOpen = false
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

                val savedCount =
                    remember(p.catalog, provider?.account, p.revision) {
                        libraryState.bookmarks(p.catalog, provider?.account).size
                    }
                val hasActiveSeries =
                    remember(p.catalog, show) {
                        show != "" && p.catalog.any { it.seriesKey == show && it.seriesId.isEmpty() }
                    }
                val isFullBleedPage =
                    page == HOME_PAGE ||
                        (page == 1 && detail != null) ||
                        (page == 2 && hasActiveSeries)
                val topInset = (74f * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
                val overlayTopInset = if (useTopPill) topInset else 20.dp

                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        if (!full && !useTopPill) {
                            // Minimal portrait top bar
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LanternIcon()
                                    T("Lantern TV", 19, true)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        Modifier.size(40.dp)
                                            .cinemaFocusable(
                                                shape = CircleShape,
                                                selected = page == LIST_PAGE,
                                                showIdleBorder = true,
                                                backgroundColor = if (page == LIST_PAGE) activePillBg else glassPillBg,
                                                onClick = { go(LIST_PAGE) },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CinemaIcon("list", if (page == LIST_PAGE) obsidian else cream, 18.dp)
                                    }
                                    Box(
                                        Modifier.size(40.dp)
                                            .cinemaFocusable(
                                                shape = CircleShape,
                                                showIdleBorder = true,
                                                backgroundColor = glassPillBg,
                                                onClick = { searchOpen = true },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CinemaIcon("search", cream, 18.dp)
                                    }
                                    Box(
                                        Modifier.size(40.dp)
                                            .cinemaFocusable(
                                                shape = CircleShape,
                                                selected = p.destination.isNotEmpty(),
                                                showIdleBorder = true,
                                                backgroundColor = if (p.destination.isNotEmpty()) amber else glassPillBg,
                                                onClick = { openTv() },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CinemaIcon("cast", if (p.destination.isNotEmpty()) obsidian else cream, 18.dp)
                                    }
                                    Box(
                                        Modifier.size(40.dp)
                                            .cinemaFocusable(
                                                shape = CircleShape,
                                                selected = page == 3,
                                                showIdleBorder = true,
                                                backgroundColor = if (page == 3) activePillBg else glassPillBg,
                                                onClick = { go(3) },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CinemaIcon("settings", if (page == 3) obsidian else cream, 18.dp)
                                    }
                                }
                            }
                        }

                        Box(
                            if (full) Modifier.fillMaxSize()
                            else Modifier.weight(1f)
                                .fillMaxWidth()
                                .padding(
                                    start = if (useTopPill && !isFullBleedPage) 24.dp else if (!useTopPill && !isFullBleedPage) 16.dp else 0.dp,
                                    end = if (useTopPill && !isFullBleedPage) 24.dp else if (!useTopPill && !isFullBleedPage) 16.dp else 0.dp,
                                    top = if (useTopPill && !isFullBleedPage) topInset else 0.dp,
                                )
                        ) {
                            if (full) {
                                if (wide)
                                    Row(Modifier.fillMaxSize()) {
                                        Box(Modifier.weight(1f)) { Video(true) }
                                        if (!inPipMode && statsOpen && p.current.live)
                                            StatsPanel(Modifier.fillMaxHeight().fillMaxWidth(.39f))
                                    }
                                else
                                    Column(Modifier.fillMaxSize()) {
                                        Box(Modifier.weight(1f)) { Video(true) }
                                        if (!inPipMode && statsOpen && p.current.live)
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
                                        1 -> Library(false, wide, overlayTopInset)
                                        2 ->
                                            if (loadingEpisodes) Skeleton()
                                            else if (hasActiveSeries)
                                                Series(wide, overlayTopInset)
                                            else Library(true, wide, overlayTopInset)
                                        3 -> Settings(wide)
                                        HOME_PAGE -> OpenHome(false, wide, overlayTopInset)
                                        LIST_PAGE -> OpenHome(true, wide, overlayTopInset)
                                        SPORTS_PAGE -> OpenSports(wide)
                                        else -> Unit
                                    }
                                }
                        }
                        if (stacked && !full) BottomNavigation()
                    }
                    if (useTopPill && !full) {
                        Box(
                            Modifier.align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to obsidian.copy(alpha = 0.90f),
                                        0.65f to obsidian.copy(alpha = 0.45f),
                                        1.0f to Color.Transparent,
                                    )
                                )
                        ) {
                            TopGlassNavBar(
                                savedCount = savedCount,
                                onSearch = { searchOpen = true },
                            )
                        }
                    }
                    if (!full && !inPipMode && p.flag("crunchTimeAlerts", true) && !p.flag("hideScores") && !p.flag("spoilerFree")) {
                        val followedTeams =
                            remember(liveMatches, p.revision) {
                                liveMatches
                                    .flatMap { it.sides }
                                    .map { it.name }
                                    .filter { p.flag("team:$it") }
                                    .toSet()
                            }
                        val crunch = remember(liveMatches, followedTeams) {
                            detectCrunchTimeGame(liveMatches, followedTeams)
                        }
                        if (crunch != null && crunch.eventId != dismissedCrunchId) {
                            GlassCard(
                                Modifier.align(Alignment.BottomCenter)
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = if (stacked) 92.dp else 18.dp,
                                    ),
                                shape = pill,
                                backgroundColor = Color(0xE60E131D),
                                hairline = true,
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    MicroBadge("🔥 CRUNCH TIME", live = true)
                                    T(
                                        "${crunch.league} · ${crunch.name}",
                                        13,
                                        true,
                                        cream,
                                        Modifier.weight(1f, false),
                                        lines = 1,
                                    )
                                    Chip("Watch", true) {
                                        val ch = matchGameChannels(crunch, emptyList(), channels).firstOrNull()
                                        if (ch != null) tune(ch) else go(SPORTS_PAGE)
                                    }
                                    Chip("×") { dismissedCrunchId = crunch.eventId }
                                }
                            }
                        }
                    }
                }
                if (sheet != "") Sheet()
                availableUpdate?.let { release ->
                    if (!updateDismissed && !full && !showUpdateDialog) {
                        GlassCard(
                            Modifier.align(Alignment.BottomEnd)
                                .padding(
                                    end = 18.dp,
                                    bottom = if (stacked && !full) 92.dp else 18.dp,
                                ),
                            shape = pill,
                            backgroundColor = glassSurface,
                            hairline = true,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                LivePulseDot(8.dp, amber)
                                T("Update ${release.tag} ready", 14, true, cream, lines = 1)
                                B("Update", true) { showUpdateDialog = true }
                                Chip("Later") { updateDismissed = true }
                            }
                        }
                    }
                    if (showUpdateDialog) {
                        Dialog(onDismissRequest = { if (!updateDownloading) showUpdateDialog = false }) {
                            GlassCard(
                                Modifier.fillMaxWidth(),
                                shape = roundLg,
                                backgroundColor = surfaceElevated,
                                hairline = true,
                            ) {
                                Column(
                                    Modifier.padding(22.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    T("Update Available", 22, true, cream)
                                    T(
                                        "v${currentAppVersion()}  →  ${release.tag}",
                                        15,
                                        true,
                                        amberHighlight,
                                    )
                                    if (release.notes.isNotBlank()) {
                                        T(release.notes, 14, false, textSecondary, lines = 6)
                                    }
                                    if (updateDownloading) {
                                        Bar(updateProgress)
                                        T(
                                            "Downloading… ${(updateProgress * 100).toInt()}%",
                                            13,
                                            true,
                                            textSecondary,
                                        )
                                    }
                                    if (updateError.isNotBlank()) {
                                        T(updateError, 14, true, liveRed)
                                    }
                                    H {
                                        val ready = downloadedApk?.exists() == true
                                        B(
                                            when {
                                                updateDownloading -> "Downloading…"
                                                ready -> "Install Update"
                                                else -> "Download & Install"
                                            },
                                            true,
                                        ) {
                                            if (!updateDownloading) installAvailableUpdate()
                                        }
                                        if (!updateDownloading) {
                                            Chip("Later") {
                                                showUpdateDialog = false
                                                updateDismissed = true
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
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
                            .clip(pill)
                            .background(amber)
                            .clickable { p.notice = "" }
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        T(p.notice, 16, true, obsidian)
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
    var providerCategory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var pickingLiveCategory by remember { mutableStateOf(false) }
    var showGuideGrid by remember { mutableStateOf(false) }
    var managingLiveCats by remember { mutableStateOf(false) }
    var liveCatSearch by remember(pickingLiveCategory) { mutableStateOf("") }
    if (showGuideGrid) TvGuideGrid(channels) { showGuideGrid = false }
    if (managingLiveCats) {
        CategoryManagerDialog("live", "Live TV", liveQuickCategories) { managingLiveCats = false }
    }
    var fav by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var channelSearch by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val current = p.current
    val cleanOn = p.flag("cleanTitles", true)
    val liveCategories =
        remember(channels) {
            channels
                .mapNotNull { it.genre.trim().takeIf { g -> g.isNotEmpty() } }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .map { it.key to it.value }
        }

    if (pickingLiveCategory) {
        val genreChoices =
            remember(channels, liveCatSearch) {
                val q = liveCatSearch.trim()
                liveQuickCategories
                    .drop(1)
                    .filter { q.isEmpty() || it.contains(q, true) }
                    .map { cat -> cat to channels.count { matchesLiveCategory(it, cat) } }
                    .sortedByDescending { it.second > 0 }
            }
        val providerChoices =
            remember(liveCategories, liveCatSearch, cleanOn) {
                val q = liveCatSearch.trim()
                liveCategories.filter { (cat, _) ->
                    q.isEmpty() ||
                        cat.contains(q, true) ||
                        scrubTitle(cat, cleanOn).title.contains(q, true)
                }
            }
        Dialog(onDismissRequest = { pickingLiveCategory = false }) {
            GlassCard(shape = roundLg, backgroundColor = surfaceElevated, hairline = true) {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(18.dp),
                    verticalArrangement = gap,
                ) {
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            T("Live TV Categories", 22, true, cream)
                            Chip("Close") { pickingLiveCategory = false }
                        }
                        Spacer(Modifier.height(10.dp))
                        CinemaSearchBar(
                            value = liveCatSearch,
                            onValueChange = { liveCatSearch = it },
                            placeholder = "Find a category",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        B(
                            "All Channels (${channels.size})",
                            filter == "All" && providerCategory.isEmpty(),
                            Modifier.fillMaxWidth(),
                        ) {
                            filter = "All"
                            providerCategory = ""
                            pickingLiveCategory = false
                        }
                    }
                    if (genreChoices.isNotEmpty()) {
                        item {
                            T(
                                "BROWSE BY GENRE",
                                12,
                                true,
                                amberHighlight,
                                Modifier.padding(top = 6.dp),
                            )
                        }
                        itemsIndexed(genreChoices, key = { i, (cat, _) -> "genre-$i-$cat" }) { _, (cat, count) ->
                            B(
                                "$cat ($count)",
                                filter == cat && providerCategory.isEmpty(),
                                Modifier.fillMaxWidth(),
                            ) {
                                filter = cat
                                providerCategory = ""
                                pickingLiveCategory = false
                            }
                        }
                    }
                    if (providerChoices.isNotEmpty()) {
                        item {
                            T(
                                "PROVIDER CATEGORIES",
                                12,
                                true,
                                amberHighlight,
                                Modifier.padding(top = 6.dp),
                            )
                        }
                        itemsIndexed(providerChoices, key = { i, (cat, _) -> "prov-$i-$cat" }) { _, (cat, count) ->
                            val label = scrubTitle(cat, cleanOn).title.ifBlank { cat }
                            B("$label ($count)", providerCategory == cat, Modifier.fillMaxWidth()) {
                                providerCategory = cat
                                filter = "All"
                                pickingLiveCategory = false
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun playerStage(mod: Modifier) {
        val chScrub = scrubbedChannel(current)
        val prevCh = channels.find { it.id == p.text("previous") }
        Column(mod, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.fillMaxWidth()
                    .weight(1f)
                    .clip(roundLg)
                    .background(Color.Black)
                    .border(1.dp, glassBorder, roundLg)
            ) {
                Video(false)
            }
            if (!wide || "live" in sectionsLoading || "live" in catalogErrors) {
                GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            MicroBadge("LIVE", live = true)
                            T(chScrub.title, 15, true, cream, Modifier.weight(1f, false), lines = 1)
                            chScrub.badges.take(2).forEach { MicroBadge(it, accent = true) }
                            if ("live" in sectionsLoading) {
                                T("Refreshing…", 13, false, textSecondary, lines = 1)
                            } else if ("live" in catalogErrors) {
                                provider?.let { api ->
                                    B("Retry") { loadSection(api, "live") }
                                }
                            }
                        }
                        if (prevCh != null) {
                            val prevScrub = scrubbedChannel(prevCh)
                            T("Prev: ${prevScrub.title}", 13, true, amberHighlight, lines = 1)
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun sideDrawer(mod: Modifier) {
        GlassCard(mod, shape = roundLg) {
            Column(
                Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Segmented Switcher: Channel Guide vs Live Game Stats
                Row(
                    Modifier.fillMaxWidth()
                        .clip(round)
                        .background(obsidian.copy(alpha = 0.65f))
                        .border(1.dp, glassBorder, round)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(false to "Channel Guide", true to "Live Game Stats").forEach { (isStats, label) ->
                        val active = statsOpen == isStats
                        Box(
                            Modifier.weight(1f)
                                .cinemaFocusable(
                                    shape = RoundedCornerShape(10.dp),
                                    selected = active,
                                    backgroundColor = if (active) activePillBg else Color.Transparent,
                                    onClick = { statsOpen = isStats },
                                )
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            T(label, 14, true, if (active) obsidian else textSecondary, lines = 1)
                        }
                    }
                }

                if (statsOpen) {
                    StatsPanel(Modifier.fillMaxSize(), embedded = true)
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CinemaSearchBar(
                            value = channelSearch,
                            onValueChange = { channelSearch = it },
                            placeholder = "Find a channel",
                            modifier = Modifier.weight(1f),
                        )
                        val activeCat = providerCategory.isNotEmpty() || filter != "All"
                        val catLabel =
                            when {
                                providerCategory.isNotEmpty() ->
                                    "${scrubTitle(providerCategory, cleanOn).title.ifBlank { providerCategory }} ▾"
                                filter != "All" -> "$filter ▾"
                                else -> "Categories ▾"
                            }
                        Chip(catLabel, selected = activeCat) {
                            pickingLiveCategory = true
                        }
                    }
                    Box(Modifier.fillMaxWidth()) {
                        val visibleQuickCats =
                            remember(p.revision) {
                                applyCategoryPreferences(
                                    liveQuickCategories,
                                    hiddenCategories("live"),
                                    pinnedCategories("live"),
                                )
                            }
                        H(Modifier.padding(end = 24.dp)) {
                            Chip("Guide Grid") { showGuideGrid = true }
                            Chip("Multi-View") { multiViewOpen = true }
                            Chip("★ Favorites", fav) { fav = !fav }
                            visibleQuickCats.forEach { f ->
                                Chip(f, filter == f && providerCategory.isEmpty()) {
                                    filter = f
                                    providerCategory = ""
                                }
                            }
                            Chip("Manage") { managingLiveCats = true }
                        }
                        Box(
                            Modifier.align(Alignment.CenterEnd)
                                .width(28.dp)
                                .height(38.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color.Transparent, surfaceElevated)
                                    )
                                )
                        )
                    }
                    val rows =
                        remember(channels, fav, channelSearch, filter, providerCategory, p.revision) {
                            val q = channelSearch.trim()
                            channels.filter {
                                (!fav || p.flag("star" + it.id)) &&
                                    (q.isEmpty() ||
                                        it.title.contains(q, true) ||
                                        it.genre.contains(q, true)) &&
                                    (if (providerCategory.isNotEmpty()) it.genre.equals(providerCategory, true)
                                    else matchesLiveCategory(it, filter))
                            }
                        }
                    if (rows.isEmpty()) {
                        T(
                            if (channelSearch.isNotBlank() || filter != "All")
                                "No channels match your search."
                            else "Tap a star beside a channel to add a favorite.",
                            15,
                            false,
                            textSecondary,
                        )
                    }
                    val cleanOn = p.flag("cleanTitles", true)
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(rows, key = { i, m -> "$i-${m.id}" }) { _, m ->
                            val active = current.id == m.id
                            val (now, next) = remember(m.id, programs, clock / 60000) { schedule(m) }
                            val star = p.flag("star" + m.id)
                            val chScrub = remember(m.id, cleanOn) { scrubbedChannel(m) }
                            Row(
                                Modifier.fillMaxWidth()
                                    .cinemaFocusable(
                                        shape = round,
                                        selected = active,
                                        backgroundColor = if (active) Color(0x1CFFFFFF) else glassLight,
                                        onClick = { if (!active) p.start(m) },
                                    )
                                    .then(
                                        if (active) Modifier.border(1.dp, Color(0x40FFFFFF), round)
                                        else Modifier
                                    )
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier.size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            listOf(
                                                Color(0xFF1D4ED8),
                                                Color(0xFF6D28D9),
                                                Color(0xFF0F766E),
                                                Color(0xFFB45309),
                                            )[(m.title.hashCode() and 3)]
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (m.artworkUrl != null) Logo(m.artworkUrl, 34)
                                    else T(chScrub.title.take(3).uppercase(), 12, true, cream, lines = 1)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        T(chScrub.title, 15, true, cream, Modifier.weight(1f, false), lines = 1)
                                        if (active) MicroBadge("LIVE", live = true)
                                        chScrub.badges.firstOrNull()?.let { MicroBadge(it, accent = true) }
                                    }
                                    if (now == "No guide") {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            LivePulseDot(6.dp, emeraldLive)
                                            T("Live broadcast", 13, false, textSecondary, lines = 1)
                                        }
                                    } else {
                                        T(now, 13, false, textSecondary, lines = 1)
                                    }
                                    if (next != "—") {
                                        T("Next · $next", 12, false, textMuted, lines = 1)
                                    }
                                }
                                Box(
                                    Modifier.size(38.dp)
                                        .cinemaFocusable(shape = CircleShape, onClick = { p.save("star" + m.id, !star) })
                                        .background(Color.Transparent, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    T(if (star) "★" else "☆", 20, true, if (star) amber else textMuted, lines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (wide) {
        Row(
            Modifier.fillMaxSize().padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            playerStage(Modifier.weight(1.6f).fillMaxHeight())
            sideDrawer(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(
            Modifier.fillMaxSize().padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            playerStage(Modifier.weight(0.85f).fillMaxWidth())
            sideDrawer(Modifier.weight(1.15f).fillMaxWidth())
        }
    }
}

@Composable
fun Main.Hero(
    m: Item,
    series: Boolean = false,
    details: Boolean = false,
    overlayTopInset: Dp = 76.dp,
    vodDetails: VodDetails? = null,
) {
    val clean = scrubbed(m)
    val fullBleedTop = series || details
    val wideHero = LocalConfiguration.current.screenWidthDp >= 600
    val backdropUrl = vodDetails?.backdropUrl
    val initialBackdrop = remember(backdropUrl) { ArtworkCache.peek(backdropUrl, 1280) }
    val backdropBmp by
        key(backdropUrl) {
            produceState(initialBackdrop, backdropUrl) {
                if (value == null && backdropUrl != null) {
                    value = ArtworkCache.load(backdropUrl, 1280)
                }
            }
        }
    val itemBmp = artworkBitmap(m, 1280)
    val portraitHero = backdropBmp == null && isPortraitBitmap(itemBmp)
    val heroImg = backdropBmp ?: itemBmp
    LaunchedEffect(heroImg) {
        if (heroImg != null) heroAccent = extractDominantAccent(heroImg)
    }

    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = if (fullBleedTop) 320.dp else 260.dp)
            .then(if (fullBleedTop) Modifier else Modifier.clip(roundLg))
            .background(surfaceElevated)
    ) {
        if (heroImg != null) {
            val bmp = remember(heroImg) { heroImg.asImageBitmap() }
            Image(
                bmp,
                null,
                Modifier.matchParentSize(),
                alignment = if (backdropBmp != null) Alignment.Center else BiasAlignment(0f, if (series) -.65f else -.3f),
                contentScale = ContentScale.Crop,
                alpha = if (portraitHero) 0.24f else 1f,
            )
        } else if (m.local || m.live) {
            Art(m, Modifier.matchParentSize(), BiasAlignment(0f, if (series) -.65f else -.3f))
        }
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to obsidian.copy(alpha = if (portraitHero) 0.90f else 0.86f),
                        0.32f to obsidian.copy(alpha = if (portraitHero) 0.65f else 0.48f),
                        0.58f to if (portraitHero) obsidian.copy(alpha = 0.45f) else Color.Transparent,
                        1.0f to if (portraitHero) obsidian.copy(alpha = 0.65f) else Color.Transparent,
                    )
                )
        )
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to obsidian.copy(alpha = 0.35f),
                        0.20f to Color.Transparent,
                        0.65f to Color.Transparent,
                        0.88f to obsidian.copy(alpha = 0.72f),
                        1.0f to obsidian,
                    )
                )
        )
        Row(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(
                    start = 24.dp,
                    end = 24.dp,
                    top = if (fullBleedTop) overlayTopInset else 24.dp,
                    bottom = 24.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                Modifier.weight(1f).widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (series || details) {
                    Chip(if (series) "‹ All Shows" else "‹ All Movies") {
                        if (series) {
                            show = ""
                            p.save("show", "")
                        } else detail = null
                    }
                }
                val ratingStr = formatRating(vodDetails?.rating?.ifBlank { m.rating } ?: m.rating)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!series && !details) {
                        T(
                            if (p.progress(m) > 0) "CONTINUE WATCHING" else "FEATURED",
                            12,
                            true,
                            amberHighlight,
                            lines = 1,
                        )
                    }
                    clean.badges.filter { it == "4K" || it == "UHD" || it == "HDR" }.take(2).forEach {
                        MicroBadge(it, accent = true)
                    }
                    if (ratingStr.isNotBlank()) {
                        T("★ $ratingStr", 13, true, textSecondary, lines = 1)
                    }
                    vodDetails?.ageRating?.takeIf { it.isNotBlank() }?.let { cert ->
                        MicroBadge(cert)
                    }
                }
                T(clean.title, 34, true, cream, lines = 2)
                if (clean.subtitle.isNotBlank()) {
                    T(clean.subtitle, 15, true, amberHighlight, lines = 1)
                }
                val desc =
                    vodDetails?.plot?.ifBlank { null }
                        ?: if (series || details) m.description.ifEmpty { m.genre }
                        else m.description.ifEmpty { if (p.progress(m) > 0) "Resume where you left off" else m.genre }
                if (desc.isNotBlank()) {
                    T(desc, 15, false, textSecondary, lines = 2)
                }
                H {
                    if (series) {
                        B("▶  Play S${m.season} · E${m.episode}", true) { watch(m) }
                    } else {
                        if (p.progress(m) > 0) B("▶  Resume", true) { watch(m) }
                        if (details || p.progress(m) == 0L)
                            B("▶  Play", p.progress(m) == 0L) { watch(m, 0) }
                        if (details) B("Watch on TV") { watch(m, cast = true) }
                    }
                    if (series || details) SaveToList(m)
                    val trailer = vodDetails?.trailerUrl
                    if (!trailer.isNullOrBlank()) {
                        val uriHandler = LocalUriHandler.current
                        B("▶  Trailer") { runCatching { uriHandler.openUri(trailer) } }
                    }
                }
                if (series || details) {
                    val info =
                        listOf(
                                (vodDetails?.releaseDate?.takeIf { it.isNotBlank() }?.take(4)
                                    ?: m.releaseYear.takeIf { it > 0 }?.toString().orEmpty()),
                                vodDetails?.duration?.ifBlank { m.duration } ?: m.duration,
                                vodDetails?.genre?.ifBlank { m.genre } ?: m.genre,
                                ratingStr.takeIf { it.isNotBlank() }?.let { "★ $it" }.orEmpty(),
                            )
                            .filter { it.isNotBlank() }
                    if (info.isNotEmpty()) T(info.joinToString("  ·  "), 14, true, textSecondary, lines = 2)
                }
                if (!series && p.ratio(m) > 0f) Box(Modifier.width(320.dp)) { Bar(p.ratio(m)) }
            }
            if (wideHero && portraitHero) {
                Box(
                    Modifier.height(230.dp)
                        .aspectRatio(2f / 3f)
                        .clip(roundLg)
                        .border(0.75.dp, glassBorder, roundLg)
                ) {
                    LibraryArtwork(m, 2f / 3f, clean.title)
                }
            }
        }
    }
}

@Composable
private fun AboutAndCastSection(
    details: VodDetails?,
    fallbackPlot: String,
    hPad: Dp,
    onActorClick: ((String) -> Unit)? = null,
) {
    val plot = details?.plot?.ifBlank { fallbackPlot } ?: fallbackPlot
    val director = details?.director.orEmpty()
    val cast = details?.cast.orEmpty()
    if (plot.isBlank() && director.isBlank() && cast.isEmpty()) return
    GlassCard(
        Modifier.fillMaxWidth().padding(horizontal = hPad),
        shape = roundLg,
        backgroundColor = surfaceElevated,
        hairline = true,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (plot.isNotBlank()) {
                T("About", 16, true, cream)
                T(plot, 15, false, cream.copy(alpha = 0.86f), lines = 6)
            }
            if (director.isNotBlank()) {
                T("Director: $director", 14, true, textSecondary, lines = 1)
            }
            if (cast.isNotEmpty()) {
                T("Cast · Tap an actor to find more", 15, true, cream)
                H {
                    cast.forEach { actor ->
                        Box(
                            Modifier.then(
                                if (onActorClick != null) {
                                    Modifier.cinemaFocusable(
                                        shape = pill,
                                        backgroundColor = glassLight,
                                        showIdleBorder = true,
                                        onClick = { onActorClick(actor) },
                                    )
                                } else {
                                    Modifier.clip(pill)
                                        .background(glassLight, pill)
                                        .border(0.75.dp, glassBorder, pill)
                                }
                            )
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            T(actor, 13, false, cream, lines = 1)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Main.Library(series: Boolean, wide: Boolean, overlayTopInset: Dp = 76.dp) {
    val kind = if (series) "series" else "vod"
    val activeCategory = selectedVodCategories[kind]
    val categories = if (provider != null) vodCategories[kind].orEmpty() else emptyList()
    var pickingCategory by remember(series) { mutableStateOf(false) }
    var managingVodCats by remember(series) { mutableStateOf(false) }
    var categorySearch by remember(series, pickingCategory) { mutableStateOf("") }
    if (managingVodCats) {
        CategoryManagerDialog(
            scope = kind,
            title = if (series) "TV Show" else "Movie",
            categories = categories.map { it.name },
        ) { managingVodCats = false }
    }
    val visibleCategories =
        remember(categories, kind, p.revision) {
            val hidden = hiddenCategories(kind)
            val pinned = pinnedCategories(kind)
            val orderedNames = applyCategoryPreferences(categories.map { it.name }, hidden, pinned)
            val byName = categories.associateBy { it.name }
            orderedNames.mapNotNull { byName[it] }
        }
    if (pickingCategory)
        Dialog(onDismissRequest = { pickingCategory = false }) {
            GlassCard(shape = roundLg, backgroundColor = surfaceElevated) {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(18.dp),
                    verticalArrangement = gap,
                ) {
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            T("Categories", 22, true)
                            H {
                                Chip("Manage") {
                                    pickingCategory = false
                                    managingVodCats = true
                                }
                                Chip("Close") { pickingCategory = false }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        CinemaSearchBar(
                            value = categorySearch,
                            onValueChange = { categorySearch = it },
                            placeholder = "Find a category",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        B("Featured categories", activeCategory == null, Modifier.fillMaxWidth()) {
                            pickingCategory = false
                            refreshCatalog(kind, null)
                        }
                    }
                    itemsIndexed(
                        visibleCategories.filter { it.name.contains(categorySearch, true) },
                        key = { i, entry -> "$i-${entry.id}" },
                    ) { _, entry ->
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
        remember(p.catalog, series) {
            p.catalog
                .filter { it.show.isNotBlank() == series }
                .let { if (series) it.distinctBy { m -> m.seriesKey } else it }
        }
    var sort by androidx.compose.runtime.saveable.rememberSaveable(series) { mutableIntStateOf(0) }
    val alphabetical = sort == 1
    val matches =
        remember(list, q, genre, series) {
            list.filter {
                (if (series) it.displayShow else it.displayTitle).contains(q.trim(), true) &&
                    (genre == "All" || it.genre == genre)
            }
        }
    val visible =
        remember(matches, sort, series) {
            if (sort == 2) matches.sortedByDescending { it.releaseYear }
            else if (sort == 3) matches.sortedByDescending { it.addedAt }
            else if (alphabetical)
                matches.sortedBy {
                    (if (series) it.displayShow else it.displayTitle).lowercase(java.util.Locale.ROOT)
                }
            else matches
        }
    val selected = detail
    val columns = if (wide) 5 else if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
    val scroll = rememberLazyListState()
    var lastFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    LaunchedEffect(series, activeCategory, q, sort, genre) {
        val filter = "$series|$activeCategory|$q|$sort|$genre"
        if (lastFilter != filter) scroll.scrollToItem(0)
        lastFilter = filter
    }
    val visibleChunks = remember(visible, columns) { visible.chunked(columns) }
    val cleanOn = p.flag("cleanTitles", true)
    LazyColumn(
        state = scroll,
        contentPadding =
            if (selected != null && !series) PaddingValues(bottom = 28.dp)
            else PaddingValues(vertical = 6.dp, horizontal = 4.dp),
        verticalArrangement = gap,
    ) {
        if (list.isEmpty() && (kind in sectionsLoading || connecting || refreshingCatalog == kind))
            item { Skeleton() }
        if (selected != null && !series) {
            item {
                val vodInfo = vodDetailsCache[selected.id]
                LaunchedEffect(selected.id, provider) {
                    if (selected.id in vodDetailsCache) return@LaunchedEffect
                    val api = provider
                    val key = p.text("tmdbApiKey")
                    val primary =
                        if (api != null) {
                            withContext(Dispatchers.IO) { runCatching { api.vodInfo(selected) }.getOrNull() }
                        } else null
                    val enriched =
                        withContext(Dispatchers.IO) {
                            runCatching { MetadataEnricher.enrich(selected, key) }.getOrNull()
                        }
                    val merged = mergeVodDetails(primary, enriched)
                    if (merged != null) vodDetailsCache[selected.id] = merged
                }
                Hero(selected, details = true, overlayTopInset = overlayTopInset, vodDetails = vodInfo)
            }
            item {
                AboutAndCastSection(
                    vodDetailsCache[selected.id],
                    selected.description,
                    if (wide) 24.dp else 16.dp,
                    onActorClick = { actor ->
                        searchInitialQuery = actor
                        searchOpen = true
                    },
                )
            }
        }
        else {
            stickyHeader {
                Column(
                    Modifier.fillMaxWidth().background(obsidian).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CinemaSearchBar(
                            value = q,
                            onValueChange = { q = it },
                            placeholder = if (series) "Search TV shows" else "Search movies",
                            modifier = Modifier.weight(1f),
                        )
                        if (categories.isNotEmpty()) {
                            if (refreshingCatalog == kind || connecting)
                                T("Loading…", 14, false, textSecondary)
                            else
                                Chip(if (wide) "Categories ▾" else "Filter", activeCategory != null) { pickingCategory = true }
                        }
                        Chip(listOf("Sort", "A–Z", "Year ↓", "Added ↓")[sort], sort != 0) {
                            sort = (sort + 1) % 4
                        }
                    }
                    if (activeCategory != null) T(activeCategory.name, 13, true, amberHighlight, lines = 1)
                    if (!series && categories.isEmpty() && list.any { it.genre.isNotBlank() })
                        H {
                            (listOf("All") +
                                    list
                                        .map { it.genre }
                                        .filter { it.isNotBlank() }
                                        .distinct()
                                        .sorted())
                                .forEach { g -> Chip(g, g == genre) { genre = g } }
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
            itemsIndexed(
                visibleChunks,
                key = { i, chunk -> "$i-${chunk.joinToString("|") { it.id }}" },
            ) { _, chunk ->
                Row(
                    Modifier.padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    chunk.forEach { m ->
                        val clean = remember(m.id, cleanOn) { scrubbed(m) }
                        val qualityBadge = clean.badges.firstOrNull { it == "4K" || it == "UHD" || it == "HDR" }
                        val metaLine =
                            remember(m.id, m.rating, m.releaseYear) {
                                val ratingStr = formatRating(m.rating)
                                val yearStr = m.releaseYear.takeIf { it > 0 }?.toString().orEmpty()
                                listOfNotNull(
                                    yearStr.takeIf { it.isNotBlank() },
                                    ratingStr.takeIf { it.isNotBlank() }?.let { "★ $it" },
                                ).joinToString(" · ")
                            }
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                Modifier.fillMaxWidth()
                                    .cinemaFocusable(
                                        shape = round,
                                        onClick = { if (series) openSeries(m) else detail = m },
                                    )
                            ) {
                                LibraryArtwork(m, 2f / 3f, clean.title)
                                if (qualityBadge != null) {
                                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                                        MicroBadge(qualityBadge, accent = true)
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                T(clean.title, 14, true, cream, lines = 1)
                                if (metaLine.isNotBlank()) {
                                    T(metaLine, 13, false, textSecondary, lines = 1)
                                }
                            }
                        }
                    }
                    repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun Main.Series(wide: Boolean, overlayTopInset: Dp = 76.dp) {
    val m = upNext() ?: return
    val episodes = remember(p.catalog, show) { p.catalog.filter { it.seriesKey == show } }
    val seasons = remember(episodes) { episodes.map { it.season }.distinct().sorted() }
    val selected = if (season in seasons) season else m.season
    val n = if (wide) 3 else 2
    val hPad = if (wide) 24.dp else 16.dp
    val seriesDetails = vodDetailsCache[m.id]
    LaunchedEffect(m.id, provider) {
        if (m.id in vodDetailsCache) return@LaunchedEffect
        val api = provider
        val key = p.text("tmdbApiKey")
        val primary =
            if (api != null) {
                withContext(Dispatchers.IO) { runCatching { api.seriesDetails(m) }.getOrNull() }
            } else null
        val enriched =
            withContext(Dispatchers.IO) {
                runCatching { MetadataEnricher.enrich(m, key) }.getOrNull()
            }
        val merged = mergeVodDetails(primary, enriched)
        if (merged != null) vodDetailsCache[m.id] = merged
    }
    val episodeChunks =
        remember(episodes, selected, n) {
            episodes.filter { it.season == selected }.chunked(n)
        }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item { Hero(m, series = true, overlayTopInset = overlayTopInset, vodDetails = seriesDetails) }
        item {
            AboutAndCastSection(
                seriesDetails,
                m.description,
                hPad,
                onActorClick = { actor ->
                    searchInitialQuery = actor
                    searchOpen = true
                },
            )
        }
        item {
            val seasonEpisodes = remember(episodes, selected) { episodes.filter { it.season == selected } }
            val allWatched = seasonEpisodes.isNotEmpty() && seasonEpisodes.all { p.flag("done" + it.id) }
            H(Modifier.padding(horizontal = hPad)) {
                T("Episodes", 22, true, cream)
                seasons.forEach { i ->
                    Chip("Season $i", selected == i) {
                        season = i
                        p.save("season", i.toString())
                    }
                }
                if (seasonEpisodes.isNotEmpty()) {
                    Chip(
                        if (allWatched) "Reset Season" else "✓ Mark Season Watched",
                        allWatched,
                    ) {
                        val nextVal = !allWatched
                        seasonEpisodes.forEach { ep -> p.save("done" + ep.id, nextVal) }
                    }
                }
            }
        }
        itemsIndexed(
            episodeChunks,
            key = { i, row -> "$i-${row.joinToString("|") { it.id }}" },
        ) { _, row ->
            Row(
                Modifier.padding(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                row.forEach { e ->
                    val epClean = scrubbedEpisode(e)
                    GlassCard(
                        Modifier.weight(1f),
                        shape = roundLg,
                        hairline = true,
                        onClick = { watch(e) },
                    ) {
                        Box(Modifier.fillMaxWidth()) {
                            LibraryArtwork(e, 16f / 9f, epClean.title)
                            if (p.ratio(e) > 0f) {
                                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                                    Bar(p.ratio(e))
                                }
                            }
                        }
                        Column(
                            Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            T(
                                (if (p.flag("done" + e.id)) "✓ " else "") +
                                    "E${e.episode} · ${epClean.title}",
                                16,
                                true,
                                cream,
                                lines = 2,
                            )
                            if (e.description.isNotBlank())
                                T(e.description, 14, false, textSecondary, lines = 2)
                        }
                    }
                }
                repeat(n - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun Panel(title: String, mod: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    GlassCard(mod, shape = roundLg) {
        Column(Modifier.padding(22.dp, 18.dp)) {
            T(title, 21, true, cream, mod = Modifier.padding(bottom = 10.dp))
            body()
        }
    }
}

@Composable
fun Setting(title: String, value: String = "", checked: Boolean? = null, action: () -> Unit) {
    HorizontalDivider(color = glassBorder)
    Row(
        Modifier.fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .cinemaFocusable(shape = round, onClick = action)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T(title, 17, true, cream, mod = Modifier.weight(1f))
        if (checked != null)
            Switch(
                checked,
                null,
                colors =
                    SwitchDefaults.colors(
                        checkedTrackColor = amber,
                        checkedThumbColor = obsidian,
                        uncheckedTrackColor = glassLight,
                        uncheckedThumbColor = cream,
                    ),
            )
        else T("$value  ›", 15, false, textSecondary, Modifier.widthIn(max = 170.dp))
    }
}

@Composable
fun Main.Settings(wide: Boolean) {
    @Composable
    fun playback(mod: Modifier) {
        Panel("Playback", mod) {
            listOf(
                    Triple("Automatic buffer adjustment", "autoBuffer", true),
                    Triple("Auto-switch backup stream", "autoFailover", true),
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
            Spacer(Modifier.height(6.dp))
            T("Live TV Buffer", 16, true, cream)
            T(
                "Handles buffer length, quality adaptation, and backup failover automatically.",
                13,
                false,
                textSecondary,
            )
            val bufferMode = p.text("liveBuffer", "Auto")
            H {
                listOf(
                        "Auto" to "Auto (Recommended)",
                        "Balanced" to "Balanced (30s)",
                        "Deep" to "Deep (50s)",
                        "Extra Deep" to "Extra Deep (75s)",
                    )
                    .forEach { (value, label) ->
                        Chip(label, bufferMode == value) {
                            p.save("liveBuffer", value)
                            p.notice = "Live TV buffer set to $value."
                        }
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
        val sections =
            listOf(
                "Appearance" to "home",
                "Captions & TV" to "cast",
                "Playback" to "movies",
                "Sports" to "sports",
                "Advanced" to "settings",
            )
        Column(mod.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!wide) T("Settings", 30, true, cream, Modifier.padding(bottom = 8.dp))
            sections.forEach { (label, icon) ->
                val active = section == label
                Row(
                    Modifier.fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .cinemaFocusable(
                            shape = round,
                            selected = active,
                            backgroundColor = if (active) Color(0x1CFFFFFF) else Color.Transparent,
                            onClick = {
                                section = label
                                unlocked = false
                                pin = ""
                            },
                        )
                        .then(if (active) Modifier.border(0.75.dp, glassBorder, round) else Modifier)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CinemaIcon(icon, tint = if (active) cream else textSecondary, size = 18.dp)
                    T(label, 16, active, if (active) cream else textSecondary, lines = 1)
                }
            }
        }
    }
    @Composable
    fun body(mod: Modifier) {
        Column(mod.verticalScroll(rememberScrollState()), verticalArrangement = gap) {
            when (section) {
                "Appearance" -> {
                    val cleanOn = p.flag("cleanTitles", true)
                    val ambientOn = p.flag("ambientGlow", true)
                    val largeOn = p.flag("largeMenus", false)
                    val dadOn = p.flag("dadMode", false)
                    Panel("Warm Cinema & Readability", Modifier.fillMaxWidth()) {
                        Setting(
                            "Simple / Dad Mode",
                            checked = dadOn,
                        ) {
                            p.save("dadMode", !dadOn)
                        }
                        Setting(
                            "Smart Mirror Learning",
                            checked = p.flag("smartMirror", true),
                        ) {
                            p.save("smartMirror", !p.flag("smartMirror", true))
                        }
                        Setting("Clean up channel & movie titles", checked = cleanOn) {
                            p.save("cleanTitles", !cleanOn)
                        }
                        Column(
                            Modifier.fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .clip(round)
                                .background(obsidian.copy(alpha = 0.65f))
                                .border(1.dp, glassBorder, round)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val espn = scrubTitle("4K| ESPN UHD", cleanOn)
                            val munich = scrubTitle("Munich (2005) STEVEN SPIELBERG", cleanOn)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                T("4K| ESPN UHD", 13, false, textMuted, lines = 1)
                                T("→", 13, true, amber, lines = 1)
                                T(espn.title, 14, true, cream, lines = 1)
                                espn.badges.forEach { MicroBadge(it, accent = true) }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                T("Munich (2005) STEVEN SPIELBERG", 13, false, textMuted, lines = 1)
                                T("→", 13, true, amber, lines = 1)
                                T(
                                    if (munich.subtitle.isNotBlank()) "${munich.title} · ${munich.subtitle}"
                                    else munich.title,
                                    14,
                                    true,
                                    cream,
                                    lines = 1,
                                )
                            }
                        }
                        Setting("Ambient Lantern Glow", checked = ambientOn) {
                            p.save("ambientGlow", !ambientOn)
                        }
                        Setting("Large 10-Foot Text", checked = largeOn) {
                            p.save("largeMenus", !largeOn)
                        }
                    }
                }
                "Playback" -> playback(Modifier.fillMaxWidth())
                "Captions & TV" -> access(Modifier.fillMaxWidth())
                "Sports" ->
                    Panel("Game day", Modifier.fillMaxWidth()) {
                        Setting("Spoiler-Free Scores", checked = p.flag("spoilerFree")) {
                            p.save("spoilerFree", !p.flag("spoilerFree"))
                        }
                        Setting("Crunch Time Alerts", checked = p.flag("crunchTimeAlerts", true)) {
                            p.save("crunchTimeAlerts", !p.flag("crunchTimeAlerts", true))
                        }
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
                        Setting(
                            "App updates",
                            if (checkingUpdate) "Checking…"
                            else if (availableUpdate != null) "Update ${availableUpdate!!.tag} available"
                            else "v${currentAppVersion()}",
                        ) {
                            checkUpdates(manual = true)
                        }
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
                            var tmdbDraft by remember { mutableStateOf(p.text("tmdbApiKey")) }
                            CinemaTextField(
                                value = tmdbDraft,
                                onValueChange = { tmdbDraft = it },
                                label = "TMDB API Key (optional, for trailers & 4K art)",
                            )
                            H {
                                B("Save TMDB Key", tmdbDraft.trim().isNotEmpty()) {
                                    p.save("tmdbApiKey", tmdbDraft.trim())
                                    vodDetailsCache.clear()
                                    p.notice = if (tmdbDraft.isBlank()) "TMDB key cleared" else "TMDB key saved"
                                }
                            }
                            Setting(
                                "TV Provider (Xtream Codes)",
                                if (provider != null) "Connected" else "Sign in",
                            ) {
                                if (p.destination == "") sheet = LOGIN
                                else p.notice = "Back to tablet first."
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
                    Chip(label, section == label) {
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
    CinemaTextField(
        value = pin,
        onValueChange = { update(it.filter(Char::isDigit).take(4)) },
        label = "4-digit PIN",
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
        GlassCard(
            Modifier.fillMaxWidth(),
            shape = roundLg,
            backgroundColor = surfaceElevated,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = gap,
            ) {
                T(sheet, 23, true, cream)
            when (sheet) {
                LOGIN -> Login()
                "Guide link" -> {
                    var link by remember { mutableStateOf("") }
                    T(
                        "Paste your authorized XMLTV link. Lantern will refresh it every 6 hours.",
                        16,
                    )
                    CinemaTextField(
                        value = link,
                        onValueChange = { link = it },
                        label = "HTTP or HTTPS guide address",
                        visualTransformation =
                            androidx.compose.ui.text.input.PasswordVisualTransformation(),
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
                    listOf("Small", "Normal", "Large", "Extra large").forEach { s ->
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
                    HorizontalDivider(color = glassBorder)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        T("Firestick, Roku & Smart TVs", 19, true, amber)
                        Chip(if (route.scanningNetwork) "Scanning…" else "Rescan Wi-Fi") {
                            if (!route.scanningNetwork) route.rescanNetwork()
                        }
                    }
                    T(
                        "Discovers Roku, Smart TVs (DLNA), and Firestick (with AirScreen, AirReceiver, or Kodi).",
                        14,
                        false,
                        textSecondary,
                    )
                    if (!local || favorite) {
                        if (route.networkReceivers.isEmpty()) {
                            T(
                                if (route.scanningNetwork) "Scanning Wi-Fi for Firestick, Roku & DLNA TVs…"
                                else "No DLNA/Roku receivers found on this Wi-Fi.",
                                15,
                                false,
                                textSecondary,
                            )
                        }
                        route.networkReceivers.forEach { rec ->
                            B(
                                "${if (rec.name == p.text("tv")) "★  " else ""}${rec.name}  [${rec.protocol.name}]",
                                rec.name == p.text("tv"),
                                Modifier.fillMaxWidth(),
                            ) {
                                if (favorite) p.save("tv", rec.name) else route.chooseNetwork(rec)
                                sheet = ""
                            }
                        }
                    }
                    HorizontalDivider(color = glassBorder)
                    T("Firestick Mirroring & Cast Apps", 19, true, amber)
                    T(
                        "Mirror your screen directly to any Firestick / Miracast TV, or send this stream to a third-party cast app.",
                        14,
                        false,
                        textSecondary,
                    )
                    B("Wireless Display / Firestick Mirroring", false, Modifier.fillMaxWidth()) {
                        UniversalCast.openWirelessDisplaySettings(this@Sheet)
                    }
                    if (!local && !favorite) {
                        B("Send to Cast App (Web Video Caster, VLC…)", false, Modifier.fillMaxWidth()) {
                            val m = p.current
                            val mime =
                                m.mime
                                    ?: when (m.url.substringBefore('?').substringAfterLast('.').lowercase()) {
                                        "m3u8" -> "application/x-mpegURL"
                                        "mpd" -> "application/dash+xml"
                                        "ts" -> "video/mp2t"
                                        else -> "video/mp4"
                                    }
                            if (!UniversalCast.openInExternalCastApp(this@Sheet, m.url, m.label, mime)) {
                                p.notice = "No compatible cast or player app installed."
                            }
                        }
                    }
                    B("Watch on tablet", true) { sheet = "" }
                }
                "Audio",
                "Captions" -> Tracks(sheet == "Audio")
                "Edit skip markers" -> {
                    val m = editing
                    if (m == null) {
                        T("Choose the exact movie or episode.", 16)
                        var query by remember { mutableStateOf("") }
                        CinemaTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = "Search loaded titles",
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
            CinemaTextField(
                value = a,
                onValueChange = { a = it },
                label = "Start",
                modifier = Modifier.weight(1f),
            )
            CinemaTextField(
                value = b,
                onValueChange = { b = it },
                label = "End",
                modifier = Modifier.weight(1f),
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
