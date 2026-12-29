package tv.lantern

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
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
        lineHeight = (size * 1.28).sp,
        letterSpacing = if (size >= 24) (-0.3).sp else if (size <= 13) 0.15.sp else 0.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun B(s: String, on: Boolean = false, mod: Modifier = Modifier, action: () -> Unit) {
    val compact = LocalConfiguration.current.screenWidthDp < 600
    Box(
        mod.defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
            .cinemaFocusable(
                shape = round,
                selected = on,
                showIdleBorder = !on,
                backgroundColor = if (on) amber else glassPillBg,
                onClick = action,
            )
            .padding(horizontal = if (compact) 16.dp else 22.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(s, if (compact) 15 else 16, true, if (on) obsidian else cream, lines = 1)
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
    val progress = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    Box(
        Modifier.fillMaxWidth()
            .height(7.dp)
            .clip(pill)
            .background(Color(0xD90A0E17))
            .border(0.75.dp, glassBorder, pill)
    ) {
        if (progress > 0f) {
            Box(
                Modifier.fillMaxHeight()
                    .fillMaxWidth(progress)
                    .clip(pill)
                    .background(Brush.horizontalGradient(listOf(amber, amberHighlight)))
            )
        }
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
    val shortLabels = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 360f
    val visibleTabs = destinations.filter { it.page != LIST_PAGE && it.page != 3 }
    Column(Modifier.fillMaxWidth().background(surfaceElevated)) {
        HorizontalDivider(thickness = 1.dp, color = glassBorder)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            visibleTabs.forEach { tab ->
                val active = tab.page == page
                Column(
                    Modifier.weight(1f)
                        .heightIn(min = 56.dp)
                        .semantics { selected = active }
                        .cinemaFocusable(
                            shape = roundLg,
                            selected = active,
                            backgroundColor = if (active) Color(0x1CF5A623) else Color.Transparent,
                            onClick = { go(tab.page) },
                        )
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    Box(
                        Modifier.clip(pill)
                            .then(
                                if (active) {
                                    Modifier.background(amber.copy(alpha = 0.20f), pill)
                                        .border(0.75.dp, amber.copy(alpha = 0.55f), pill)
                                } else Modifier
                            )
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CinemaIcon(
                            tab.icon,
                            tint = if (active) amberHighlight else textSecondary,
                            size = 20.dp,
                        )
                    }
                    T(
                        when {
                            shortLabels && tab.page == 2 -> "Shows"
                            shortLabels && tab.page == 0 -> "Live"
                            else -> tab.label
                        },
                        12,
                        active,
                        if (active) cream else textSecondary,
                        lines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun Main.TopNavigationBar(
    onSearch: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Luminous Lantern Emblem + Brand Wordmark
        Row(
            Modifier.cinemaFocusable(
                shape = pill,
                onClick = { go(HOME_PAGE) },
            ).padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LanternBrandLockup(showWordmark = true)
        }

        val tabs = destinations.filter { it.page != 3 }
        val navState = rememberLazyListState()
        LaunchedEffect(page) {
            val index = tabs.indexOfFirst { it.page == page }
            if (index >= 0 && navState.layoutInfo.visibleItemsInfo.none {
                    it.index == index && it.offset >= 0 && it.offset + it.size <= navState.layoutInfo.viewportEndOffset
                }) navState.scrollToItem(index)
        }
        // Center: Frosted obsidian-glass navigation pill
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.lazy.LazyRow(
                Modifier.clip(pill)
                    .background(glassSurface, pill)
                    .border(1.dp, glassBorder, pill)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                state = navState,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(tabs, key = { it.page }, contentType = { "navTab" }) { tab ->
                    val active = page == tab.page
                    Box(
                        Modifier.heightIn(min = 44.dp)
                            .semantics { selected = active }
                            .cinemaFocusable(
                                shape = pill,
                                selected = active,
                                backgroundColor = if (active) Color(0x24F5A623) else Color.Transparent,
                                onClick = { go(tab.page) },
                            )
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        T(
                            tab.label,
                            15,
                            active,
                            if (active) cream else textSecondary,
                            Modifier.padding(vertical = 10.dp),
                            lines = 1,
                        )
                        if (active) {
                            Box(
                                Modifier.align(Alignment.BottomCenter)
                                    .width(34.dp)
                                    .height(3.dp)
                                    .clip(pill)
                                    .background(Brush.horizontalGradient(listOf(amber, amberHighlight)))
                            )
                        }
                    }
                }
            }
        }

        // Right: Frosted circular utility buttons (Search, Cast, Settings)
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp).semantics { contentDescription = "Search" }
                    .cinemaFocusable(
                        shape = CircleShape,
                        showIdleBorder = true,
                        backgroundColor = glassSurface,
                        onClick = onSearch,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CinemaIcon("search", cream, 18.dp)
            }
            Box(
                Modifier.size(48.dp).semantics { contentDescription = "Watch on TV" }
                    .cinemaFocusable(
                        shape = CircleShape,
                        selected = p.destination.isNotEmpty(),
                        showIdleBorder = true,
                        backgroundColor = if (p.destination.isNotEmpty()) amber else glassSurface,
                        onClick = { openTv() },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CinemaIcon("cast", if (p.destination.isNotEmpty()) obsidian else cream, 18.dp)
            }
            Box(
                Modifier.size(48.dp).semantics { contentDescription = "Settings" }
                    .cinemaFocusable(
                        shape = CircleShape,
                        selected = page == 3,
                        showIdleBorder = true,
                        backgroundColor = if (page == 3) amber else glassSurface,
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
        if (p.flag("largeMenus")) density.fontScale * 1.18f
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
                        startupCacheJob?.let { job ->
                            B("Skip saved listings") { job.cancel() }
                        }
                    }
                    return@BoxWithConstraints
                }
                val savedScreens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                val homeCatalog = rememberHomeCatalog()
                val wide = maxWidth >= 880.dp && maxWidth > maxHeight
                val useTopPill = maxWidth >= 900.dp && maxHeight >= 500.dp && maxWidth > maxHeight && fontScale <= 1.32f
                val stacked = !useTopPill
                if (searchOpen) Finder { searchOpen = false }
                trailerItem?.let { (movie, address) ->
                    key(address) { TrailerDialog(movie, address) { trailerItem = null } }
                }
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
                        page == 2 && (loadingEpisodes || show != "") -> {
                            dismissPendingSeries()
                            show = ""
                            p.save("show", "")
                        }
                        else -> go(HOME_PAGE)
                    }
                }

                val hasActiveSeries =
                    page == 2 && remember(LibraryKey(p.catalog), show) {
                        show != "" && p.catalog.any { it.seriesKey == show && it.seriesId.isEmpty() }
                    }
                val isFullBleedPage =
                    page == HOME_PAGE ||
                        (page == 1 && detail != null) ||
                        (page == 2 && (loadingEpisodes || hasActiveSeries))
                val topInset = (84f * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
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
                                LanternBrandLockup(
                                    compact = true,
                                    showWordmark = LocalConfiguration.current.screenWidthDp >= 400 && fontScale <= 1.15f,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                Modifier.size(48.dp).semantics { contentDescription = "My List" }
                                            .cinemaFocusable(
                                                shape = CircleShape,
                                                selected = page == LIST_PAGE,
                                                showIdleBorder = true,
                                                backgroundColor = if (page == LIST_PAGE) amber else glassPillBg,
                                                onClick = { go(LIST_PAGE) },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CinemaIcon("list", if (page == LIST_PAGE) obsidian else cream, 18.dp)
                                    }
                                    Box(
                Modifier.size(48.dp).semantics { contentDescription = "Search" }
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
                Modifier.size(48.dp).semantics { contentDescription = "Watch on TV" }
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
                Modifier.size(48.dp).semantics { contentDescription = "Settings" }
                                            .cinemaFocusable(
                                                shape = CircleShape,
                                                selected = page == 3,
                                                showIdleBorder = true,
                                                backgroundColor = if (page == 3) amber else glassPillBg,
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
                                            if (loadingEpisodes || hasActiveSeries)
                                                Series(wide, overlayTopInset)
                                            else Library(true, wide, overlayTopInset)
                                        3 -> Settings(wide)
                                        HOME_PAGE -> OpenHome(false, wide, overlayTopInset, homeCatalog)
                                        LIST_PAGE -> OpenHome(true, wide, overlayTopInset, homeCatalog)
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
                            TopNavigationBar(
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
fun LanternBrandLockup(compact: Boolean = false, showWordmark: Boolean = true) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
    ) {
        LanternIcon(if (compact) 34.dp else 38.dp)
        if (showWordmark) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                T("Lantern", if (compact) 18 else 19, true, cream, lines = 1)
                Box(
                    Modifier.clip(RoundedCornerShape(6.dp))
                        .background(amber.copy(alpha = 0.16f))
                        .border(0.75.dp, amber.copy(alpha = 0.48f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    T("TV", 11, true, amberHighlight, lines = 1)
                }
            }
        }
    }
}

@Composable
fun LanternIcon(size: Dp = 38.dp) {
    val badgeShape = RoundedCornerShape(size * 0.28f)
    Box(
        Modifier.size(size)
            .clip(badgeShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1A2236), Color(0xFF090D16)),
                )
            )
            .border(0.75.dp, Color(0x55F5A623), badgeShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val u = w / 40f

            // Subtle warm lantern aura behind the chamber
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x55F59E0B), Color(0x18F59E0B), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(20f * u, 21f * u),
                    radius = 18f * u,
                ),
                radius = 18f * u,
                center = androidx.compose.ui.geometry.Offset(20f * u, 21f * u),
            )

            // Curved golden handle/bail
            drawArc(
                color = Color(0xFFFCD34D),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(15f * u, 5.5f * u),
                size = androidx.compose.ui.geometry.Size(10f * u, 8f * u),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.1f * u,
                    cap = StrokeCap.Round,
                ),
            )

            // Sleek tapered hood
            val hood = Path().apply {
                moveTo(10.5f * u, 13.5f * u)
                lineTo(14.5f * u, 9.8f * u)
                lineTo(25.5f * u, 9.8f * u)
                lineTo(29.5f * u, 13.5f * u)
                close()
            }
            drawPath(
                hood,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFDE68A), Color(0xFFF59E0B), Color(0xFFB45309)),
                    start = androidx.compose.ui.geometry.Offset(10f * u, 10f * u),
                    end = androidx.compose.ui.geometry.Offset(30f * u, 14f * u),
                ),
            )

            // Glowing molten-gold glass chamber
            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFFBEB), Color(0xFFFCD34D), Color(0xFFD97706)),
                    center = androidx.compose.ui.geometry.Offset(19f * u, 21f * u),
                    radius = 13f * u,
                ),
                topLeft = androidx.compose.ui.geometry.Offset(11.2f * u, 14.5f * u),
                size = androidx.compose.ui.geometry.Size(17.6f * u, 16.5f * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.2f * u, 3.2f * u),
            )

            // Subtle vertical glass sheen
            drawRoundRect(
                color = Color(0x45FFFFFF),
                topLeft = androidx.compose.ui.geometry.Offset(12.6f * u, 16f * u),
                size = androidx.compose.ui.geometry.Size(1.8f * u, 13.5f * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f * u, 1f * u),
            )

            // Crisp obsidian Play triangle inside the glowing chamber
            val play = Path().apply {
                moveTo(17.4f * u, 18.4f * u)
                lineTo(24.4f * u, 22.75f * u)
                lineTo(17.4f * u, 27.1f * u)
                close()
            }
            drawPath(play, color = Color(0xFF070A12))

            // Sculpted pedestal base
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFF59E0B), Color(0xFF92400E)),
                    start = androidx.compose.ui.geometry.Offset(10f * u, 32f * u),
                    end = androidx.compose.ui.geometry.Offset(30f * u, 35f * u),
                ),
                topLeft = androidx.compose.ui.geometry.Offset(10.2f * u, 32f * u),
                size = androidx.compose.ui.geometry.Size(19.6f * u, 3.0f * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * u, 1.5f * u),
            )
        }
    }
}

fun Main.nowAndNext(m: Item): NowNextInfo {
    val list = if (m.local) emptyList() else programs[m.channel].orEmpty()
    return computeNowAndNext(
        programs = list,
        nowMs = clock,
        fallbackNow = m.now.ifEmpty { "No guide" },
        fallbackNext = m.next.ifEmpty { "—" },
    )
}

fun Main.schedule(m: Item): Pair<String, String> {
    val info = nowAndNext(m)
    return info.nowTitle to info.upNextTitle
}

@Composable
fun Main.Live(wide: Boolean) {
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }
    var providerCategory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var pickingLiveCategory by remember { mutableStateOf(false) }
    var showGuideGrid by remember { mutableStateOf(false) }
    var managingLiveCats by remember { mutableStateOf(false) }
    var liveCatSearch by remember(pickingLiveCategory) { mutableStateOf("") }
    val liveSnapshot = channels
    val liveKey = LibraryKey(liveSnapshot)
    val health = healthSweeper
    val mirrors = p.mirrorHealth
    val ordered = libraryResult(liveKey, health, mirrors) {
        health.filterAndOrderChannels(liveSnapshot, mirrors).distinctBy { it.id }
    }
    val orderedChannels = ordered.orEmpty()
    if (showGuideGrid) TvGuideGrid(orderedChannels) { showGuideGrid = false }
    if (managingLiveCats) {
        CategoryManagerDialog("live", "Live TV", liveQuickCategories) { managingLiveCats = false }
    }
    var fav by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var channelSearch by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val current = p.current
    val cleanOn = p.flag("cleanTitles", true)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    fun channelMonogram(title: String): String {
        val words =
            title
                .trim()
                .split(Regex("""\s+"""))
                .map { w -> w.filter { it.isLetterOrDigit() } }
                .filter { it.isNotEmpty() }
        if (words.size >= 2) {
            return "${words[0].first()}${words[1].first()}".uppercase()
        }
        return (words.firstOrNull() ?: title.filter { it.isLetterOrDigit() })
            .take(3)
            .uppercase()
            .ifEmpty { "TV" }
    }

    @Composable
    fun channelTile(
        channel: Item,
        cleaned: CleanedChannel,
        sizeDp: Int = 46,
        active: Boolean = false,
    ) {
        val cleanTitle = cleaned.displayTitle
        val brand = cleaned.brandInfo
        val brokenArt =
            channel.artworkUrl.isNullOrBlank() ||
                healthSweeper.isImageKnownBroken(channel.artworkUrl)
        val seed = kotlin.math.abs(cleanTitle.hashCode()) % 4
        val tileBrush =
            when {
                brand != null && brokenArt ->
                    Brush.linearGradient(
                        listOf(
                            brand.accentColor.copy(alpha = if (active) 0.95f else 0.78f),
                            brand.secondaryColor,
                        )
                    )
                active -> Brush.linearGradient(listOf(Color(0xFF34240F), Color(0xFF17130D)))
                seed == 0 -> Brush.linearGradient(listOf(Color(0xFF241C14), Color(0xFF111521)))
                seed == 1 -> Brush.linearGradient(listOf(Color(0xFF132438), Color(0xFF0E1420)))
                seed == 2 -> Brush.linearGradient(listOf(Color(0xFF132822), Color(0xFF0E1420)))
                else -> Brush.linearGradient(listOf(Color(0xFF201830), Color(0xFF0E1420)))
            }
        val tileShape = RoundedCornerShape(12.dp)
        Box(
            Modifier.size(sizeDp.dp)
                .clip(tileShape)
                .background(tileBrush)
                .border(
                    0.75.dp,
                    when {
                        active -> amber.copy(alpha = 0.7f)
                        brand != null && brokenArt -> brand.accentColor.copy(alpha = 0.55f)
                        else -> glassBorder
                    },
                    tileShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (!brokenArt) {
                Logo(channel.artworkUrl, sizeDp - 12)
            } else {
                val label = brand?.monogram ?: channelMonogram(cleanTitle)
                T(
                    label,
                    when {
                        label.length >= 4 && sizeDp < 44 -> 10
                        label.length >= 4 -> 11
                        sizeDp >= 44 -> 14
                        else -> 12
                    },
                    true,
                    if (active && brand == null) amberHighlight else cream,
                    lines = 1,
                )
            }
        }
    }

    if (pickingLiveCategory) {
        val liveCategories = libraryResult(liveKey) {
            liveSnapshot.groupingBy { it.genre.trim() }.eachCount().entries
                .filter { it.key.isNotEmpty() && !isNonEnglishLiveCategory(it.key) }
                .sortedWith(compareBy<Map.Entry<String, Int>> { liveCategorySortRank(it.key) }
                    .thenByDescending { it.value }.thenBy { it.key.lowercase() })
                .map { it.key to it.value }
        }.orEmpty()
        val categoryCounts = libraryResult(liveKey) {
            liveQuickCategories.drop(1)
                .map { cat -> cat to liveSnapshot.count { matchesLiveCategory(it, cat) } }
                .sortedByDescending { it.second > 0 }
        }.orEmpty()
        val genreChoices = remember(categoryCounts, liveCatSearch) {
            categoryCounts.filter { it.first.contains(liveCatSearch.trim(), true) }
        }
        val providerChoices =
            remember(liveCategories, liveCatSearch, cleanOn) {
                val q = liveCatSearch.trim()
                liveCategories.filter { (cat, _) ->
                    q.isEmpty() ||
                        cat.contains(q, true) ||
                        formatLiveCategoryLabel(cat).contains(q, true)
                }
            }
        Dialog(onDismissRequest = { pickingLiveCategory = false }) {
            GlassCard(shape = roundLg, backgroundColor = surfaceElevated, hairline = true) {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(18.dp),
                    verticalArrangement = gap,
                ) {
                    item(key = "live-cat-header", contentType = "header") {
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
                    item(key = "live-cat-all", contentType = "action") {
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
                        val uniqueGenres = genreChoices.distinctBy { it.first }
                        item(key = "live-cat-genre-hdr", contentType = "sectionHeader") {
                            T(
                                "BROWSE BY GENRE",
                                12,
                                true,
                                amberHighlight,
                                Modifier.padding(top = 6.dp),
                            )
                        }
                        items(
                            uniqueGenres,
                            key = { (cat, _) -> "genre-$cat" },
                            contentType = { "category" },
                        ) { (cat, count) ->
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
                        val uniqueProviders = providerChoices.distinctBy { it.first }
                        item(key = "live-cat-prov-hdr", contentType = "sectionHeader") {
                            T(
                                "PROVIDER CATEGORIES",
                                12,
                                true,
                                amberHighlight,
                                Modifier.padding(top = 6.dp),
                            )
                        }
                        items(
                            uniqueProviders,
                            key = { (cat, _) -> "prov-$cat" },
                            contentType = { "category" },
                        ) { (cat, count) ->
                            val label = formatLiveCategoryLabel(cat)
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

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun playerStage(mod: Modifier) {
        val shortStage = !wide && LocalConfiguration.current.screenHeightDp < 900
        val chCleaned = cleanedChannel(current)
        val stageBadges =
            (chCleaned.qualityBadges + listOfNotNull(chCleaned.regionBadge.takeIf { it.isNotBlank() }))
                .distinct()
                .take(2)
        val prevCh = channels.find { it.id == p.text("previous") }
        val nowNext = nowAndNext(current)
        val now = nowNext.nowTitle
        val next = nowNext.upNextTitle
        val running = nowNext.currentProgram
        val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
        val times = running?.let { "${time.format(java.util.Date(it.start))} – ${time.format(java.util.Date(it.stop))}" }
        val progFrac = if (nowNext.isLiveProgram) nowNext.progressFraction else null

        Column(mod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 16:9 Live Video Stage
            Box(
                Modifier.fillMaxWidth().weight(1f, fill = false),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(
                    Modifier.aspectRatio(16f / 9f)
                        .clip(roundLg)
                        .background(Color.Black)
                        .border(1.dp, glassBorder, roundLg)
                ) {
                    Video(false)
                }
            }

            // Keep the controls from measuring the video down to a sliver on small phones.
            GlassCard(
                Modifier.fillMaxWidth().then(if (shortStage) Modifier.heightIn(max = 148.dp) else Modifier),
                shape = roundLg,
                backgroundColor = Color(0xFF0C111B),
                hairline = true,
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .then(if (shortStage) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(if (shortStage) 8.dp else if (wide) 14.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (shortStage) 6.dp else 10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        channelTile(current, chCleaned, sizeDp = if (wide) 48 else 42, active = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MicroBadge("LIVE", live = true)
                                T(chCleaned.displayTitle, 14, true, amberHighlight, lines = 1)
                                stageBadges.forEach { MicroBadge(it, accent = true) }
                                if (times != null) {
                                    T("·  $times", 13, false, textSecondary, lines = 1)
                                }
                            }
                            T(
                                if (now == "No guide") chCleaned.displayTitle else now.trim(),
                                if (wide) 22 else 17,
                                true,
                                cream,
                                lines = 1,
                            )
                            if (progFrac != null) {
                                Box(
                                    Modifier.fillMaxWidth()
                                        .padding(top = 2.dp)
                                        .height(4.dp)
                                        .clip(pill)
                                        .background(glassLight)
                                ) {
                                    Box(
                                        Modifier.fillMaxHeight()
                                            .fillMaxWidth(progFrac)
                                            .clip(pill)
                                            .background(amber)
                                    )
                                }
                            }
                        }
                    }

                    @Composable
                    fun stageActions() {
                        B(if (p.destination.isBlank()) "Watch on TV" else "Back to tablet", true) {
                            openTv()
                        }
                        B("Last") {
                            if (prevCh == null) p.notice = "Choose a second channel first."
                            else p.start(prevCh)
                        }
                        B("Full Screen") {
                            statsOpen = false
                            full = true
                            p.save("full", true)
                        }
                        B("Full Guide") { showGuideGrid = true }
                    }

                    val nextTitle = if (next == "—") "Schedule unavailable" else next
                    val compactActions = !wide || fontScale > 1.15f
                    if (compactActions) {
                        if (shortStage) H(Modifier.fillMaxWidth()) { stageActions() }
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(round)
                                .background(glassLight)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            T("UP NEXT", 12, true, amberHighlight, lines = 1)
                            T(nextTitle, 14, false, cream, Modifier.weight(1f), lines = 1)
                            if (prevCh != null) {
                                val prevClean = cleanedChannel(prevCh)
                                T("Prev: ${prevClean.displayTitle}", 12, true, textSecondary, lines = 1)
                            }
                        }
                        if (!shortStage && LocalConfiguration.current.screenWidthDp >= 560 && fontScale <= 1.2f) {
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                stageActions()
                            }
                        } else if (!shortStage) {
                            H(Modifier.fillMaxWidth()) {
                                stageActions()
                            }
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f)
                                    .clip(round)
                                    .background(glassLight)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                T("UP NEXT", 12, true, amberHighlight, lines = 1)
                                T(nextTitle, 14, false, cream, Modifier.weight(1f), lines = 1)
                            }
                            H {
                                stageActions()
                            }
                        }
                    }
                }
            }

            if ("live" in sectionsLoading || "live" in catalogErrors) {
                GlassCard(Modifier.fillMaxWidth(), shape = round, backgroundColor = Color(0xFF0C111B), hairline = true) {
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
                            T(chCleaned.displayTitle, 15, true, cream, Modifier.weight(1f, false), lines = 1)
                            if ("live" in sectionsLoading) {
                                T("Refreshing channel lineup…", 13, false, textSecondary, lines = 1)
                            } else if ("live" in catalogErrors) {
                                provider?.let { api ->
                                    B("Retry") { loadSection(api, "live") }
                                }
                            }
                        }
                        if (prevCh != null) {
                            val prevClean = cleanedChannel(prevCh)
                            T("Prev: ${prevClean.displayTitle}", 13, true, amberHighlight, lines = 1)
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun sideDrawer(mod: Modifier) {
        GlassCard(
            mod,
            shape = roundLg,
            backgroundColor = Color(0xFF0B1019),
            hairline = true,
        ) {
            Column(
                Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val category = providerCategory.ifBlank { filter.takeUnless { it == "All" }.orEmpty() }
                val prefsSnapshot = remember(p.revision) { p.prefs.all }
                val q = channelSearch.trim()
                val favoritesOnly = fav
                val providerFilter = providerCategory
                val quickFilter = filter
                val filteredRows = when {
                    ordered == null -> null
                    !favoritesOnly && category.isBlank() && q.isEmpty() -> orderedChannels
                    else -> libraryResult(LibraryKey(orderedChannels), favoritesOnly, q, quickFilter,
                        providerFilter, if (favoritesOnly) p.revision else 0, cleanOn,
                        delayMs = if (q.isBlank()) 0L else 160L) {
                        orderedChannels.filter {
                            (!favoritesOnly || prefsSnapshot["star" + it.id] == true) &&
                                (if (providerFilter.isNotEmpty()) it.genre.equals(providerFilter, true)
                                 else matchesLiveCategory(it, quickFilter)) &&
                                (q.isEmpty() || it.title.contains(q, true) || it.genre.contains(q, true) ||
                                    it.now.contains(q, true) ||
                                    (cleanOn && ChannelCleaner.cleanChannel(it).displayTitle.contains(q, true)))
                        }
                    }
                }
                val rows = filteredRows.orEmpty()

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    T(if (statsOpen) "Game stats" else "Channels", 21, true, cream, lines = 1)
                    if (!statsOpen) {
                        T(
                            "${rows.size}",
                            12,
                            true,
                            textSecondary,
                            Modifier.clip(pill)
                                .background(glassLight)
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                            lines = 1,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Chip(if (statsOpen) "Channels" else "Stats", statsOpen, accent = true) {
                        statsOpen = !statsOpen
                    }
                }

                if (statsOpen) {
                    StatsPanel(Modifier.fillMaxSize(), embedded = true)
                } else {
                    CinemaSearchBar(
                        value = channelSearch,
                        onValueChange = { channelSearch = it },
                        placeholder = "Find a channel or show",
                        modifier = Modifier.fillMaxWidth(),
                    )

                    var options by remember { mutableStateOf(false) }
                    val quickPills = setOf("Sports", "News", "Movies")
                    @Composable
                    fun categoryPills() {
                        Chip("All", !fav && category.isBlank(), accent = true) {
                            fav = false
                            filter = "All"
                            providerCategory = ""
                            channelSearch = ""
                        }
                        Chip("Favorites", fav, accent = true) { fav = !fav }
                        Chip("Sports", filter == "Sports" && providerCategory.isEmpty(), accent = true) {
                            providerCategory = ""
                            filter = if (filter == "Sports") "All" else "Sports"
                        }
                        Chip("News", filter == "News" && providerCategory.isEmpty(), accent = true) {
                            providerCategory = ""
                            filter = if (filter == "News") "All" else "News"
                        }
                        Chip("Movies", filter == "Movies" && providerCategory.isEmpty(), accent = true) {
                            providerCategory = ""
                            filter = if (filter == "Movies") "All" else "Movies"
                        }
                        Box {
                            Chip("More", category.isNotBlank() && category !in quickPills, accent = true) {
                                options = true
                            }
                            DropdownMenu(
                                expanded = options,
                                onDismissRequest = { options = false },
                                containerColor = surfaceElevated,
                            ) {
                                DropdownMenuItem(
                                    text = { T("Categories", 14, false, cream, lines = 1) },
                                    onClick = { options = false; pickingLiveCategory = true },
                                )
                                DropdownMenuItem(
                                    text = { T("Full Guide", 14, false, cream, lines = 1) },
                                    onClick = { options = false; showGuideGrid = true },
                                )
                                DropdownMenuItem(
                                    text = { T("Multi-View", 14, false, cream, lines = 1) },
                                    onClick = { options = false; multiViewOpen = true },
                                )
                                DropdownMenuItem(
                                    text = { T("Manage categories", 14, false, cream, lines = 1) },
                                    onClick = { options = false; managingLiveCats = true },
                                )
                            }
                        }
                    }
                    if (wide) {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            categoryPills()
                        }
                    } else {
                        H(Modifier.fillMaxWidth()) {
                            categoryPills()
                        }
                    }

                    if (category.isNotBlank() && category !in quickPills) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(round)
                                .background(amber.copy(alpha = 0.12f))
                                .border(0.75.dp, amber.copy(alpha = 0.35f), round)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            T(category, 13, true, amberHighlight, lines = 1)
                            T("Filtered", 11, false, textSecondary, lines = 1)
                        }
                    }

                    if (rows.isEmpty()) {
                        T(
                            when {
                                filteredRows == null -> "Loading channels…"
                                fav && q.isBlank() && category.isBlank() ->
                                    "Tap All, then star a channel to add a favorite."
                                else -> "No matches. Tap All to clear filters."
                            },
                            15,
                            false,
                            textSecondary,
                        )
                    }

                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(rows, key = { it.id }, contentType = { "channelRow" }) { m ->
                            val active = current.id == m.id
                            val nowNext = remember(m.id, LibraryKey(programs), clock / 60000) { nowAndNext(m) }
                            val now = nowNext.nowTitle
                            val next = nowNext.upNextTitle
                            val rowProgFrac = if (nowNext.isLiveProgram) nowNext.progressFraction else null
                            val star = (prefsSnapshot["star" + m.id] as? Boolean) == true
                            val chCleaned = remember(m.id, cleanOn) { cleanedChannel(m) }
                            Row(
                                Modifier.fillMaxWidth()
                                    .cinemaFocusable(
                                        shape = round,
                                        selected = active,
                                        showIdleBorder = !active,
                                        backgroundColor =
                                            if (active) amber.copy(alpha = 0.14f)
                                            else Color(0xFF101622),
                                        onClick = { if (!active) p.start(m) },
                                    )
                                    .then(
                                        if (active) Modifier.border(1.25.dp, amber, round)
                                        else Modifier
                                    )
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                channelTile(m, chCleaned, sizeDp = 46, active = active)
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        T(
                                            chCleaned.displayTitle,
                                            16,
                                            true,
                                            cream,
                                            Modifier.weight(1f, false),
                                            lines = 1,
                                        )
                                        chCleaned.qualityBadges.take(2).forEach { MicroBadge(it, accent = true) }
                                    }
                                    if (now == "No guide") {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            LivePulseDot(6.dp, emeraldLive)
                                            T("Live broadcast", 14, false, textSecondary, lines = 1)
                                        }
                                    } else {
                                        T(
                                            now,
                                            14,
                                            active,
                                            if (active) amberHighlight else Color(0xFFD0DBE8),
                                            lines = 1,
                                        )
                                    }
                                    if (rowProgFrac != null) {
                                        Box(
                                            Modifier.fillMaxWidth()
                                                .padding(vertical = 1.dp)
                                                .height(3.dp)
                                                .clip(pill)
                                                .background(glassLight)
                                        ) {
                                            Box(
                                                Modifier.fillMaxHeight()
                                                    .fillMaxWidth(rowProgFrac)
                                                    .clip(pill)
                                                    .background(amber)
                                            )
                                        }
                                    }
                                    if (next != "—") {
                                        T("Next · $next", 12, false, textMuted, lines = 1)
                                    }
                                }
                                Box(
                                    Modifier.size(48.dp)
                                        .semantics {
                                            contentDescription = if (star) "Remove favorite" else "Add favorite"
                                        }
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
            sideDrawer(Modifier.weight(1.06f).fillMaxHeight())
            playerStage(Modifier.weight(if (fontScale > 1.2f) 2.05f else 2.25f).fillMaxHeight())
        }
    } else {
        Column(
            Modifier.fillMaxSize().padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            playerStage(Modifier.weight(0.95f).fillMaxWidth())
            sideDrawer(Modifier.weight(1.05f).fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Main.Hero(
    m: Item,
    series: Boolean = false,
    details: Boolean = false,
    overlayTopInset: Dp = 76.dp,
    vodDetails: VodDetails? = null,
    previewSeries: Boolean = false,
) {
    val cleanOn = p.flag("cleanTitles", true)
    val clean = scrubbed(m)
    val vodClean =
        remember(m.id, m.title, m.show, m.releaseYear, cleanOn) {
            if (cleanOn && !m.live) {
                cleanVodTitle(
                    if (previewSeries || m.show.isNotBlank()) m.show.ifBlank { m.title } else m.title,
                    fallbackYear = m.releaseYear,
                )
            } else null
        }
    val heroTitle = vodClean?.title?.ifBlank { null } ?: if (previewSeries) m.displayShow else clean.title
    val fullBleedTop = series || details
    val wideHero = LocalConfiguration.current.screenWidthDp >= 600
    val heroHPad = if (wideHero) 24.dp else 16.dp
    val backdropUrl = vodDetails?.backdropUrl
    val initialBackdrop = remember(backdropUrl) { ArtworkCache.peek(backdropUrl, 1280) }
    val backdropBmp by
        key(backdropUrl) {
            produceState(initialBackdrop, backdropUrl) {
                val cur = value
                if ((cur == null || cur.isRecycled) && backdropUrl != null) {
                    value = ArtworkCache.load(backdropUrl, 1280)?.takeIf { !it.isRecycled }
                }
            }
        }
    val itemBmp = artworkBitmap(m, 1280)?.takeIf { !it.isRecycled }
    val portraitHero = backdropBmp == null && isPortraitBitmap(itemBmp)
    val heroImg = (backdropBmp ?: itemBmp)?.takeIf { !it.isRecycled }
    LaunchedEffect(heroImg) {
        if (heroImg != null) heroAccent = extractDominantAccent(heroImg)
    }

    val minHeroHeight =
        when {
            fullBleedTop && wideHero -> 312.dp
            fullBleedTop -> 288.dp
            wideHero -> 196.dp
            else -> 186.dp
        }

    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = minHeroHeight)
            .then(
                if (fullBleedTop) Modifier
                else Modifier.clip(roundLg).border(0.75.dp, glassBorder, roundLg)
            )
            .background(surfaceElevated)
    ) {
        if (heroImg != null) {
            val bmp = remember(heroImg) { if (heroImg.isRecycled) null else heroImg.asImageBitmap() }
            if (bmp != null) {
                Image(
                    bmp,
                    null,
                    Modifier.matchParentSize(),
                    alignment = if (backdropBmp != null) Alignment.Center else BiasAlignment(0f, if (series) -.65f else -.3f),
                    contentScale = ContentScale.Crop,
                    alpha = if (portraitHero) 0.24f else 1f,
                )
            }
        } else if ((m.local || m.live) && m.art != 0) {
            Art(m, Modifier.matchParentSize(), BiasAlignment(0f, if (series) -.65f else -.3f))
        }
        // Multi-stop horizontal obsidian scrim for 10-foot typography contrast
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to obsidian.copy(alpha = if (portraitHero) 0.94f else 0.92f),
                        0.36f to obsidian.copy(alpha = if (portraitHero) 0.80f else 0.72f),
                        0.66f to if (portraitHero || !wideHero) obsidian.copy(alpha = 0.58f) else obsidian.copy(alpha = 0.34f),
                        1.0f to if (portraitHero || !wideHero) obsidian.copy(alpha = 0.48f) else Color.Transparent,
                    )
                )
        )
        // Multi-stop vertical obsidian scrim to protect top nav bar and melt cleanly into canvas
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to obsidian.copy(alpha = if (fullBleedTop) 0.60f else 0.22f),
                        0.24f to Color.Transparent,
                        0.58f to Color.Transparent,
                        0.84f to obsidian.copy(alpha = 0.78f),
                        1.0f to obsidian,
                    )
                )
        )

        Column(
            Modifier.fillMaxWidth()
                .heightIn(min = minHeroHeight)
                .padding(
                    start = heroHPad,
                    end = heroHPad,
                    top = if (fullBleedTop) overlayTopInset else 20.dp,
                    bottom = if (fullBleedTop) 24.dp else 18.dp,
                ),
            verticalArrangement = if (series || details) Arrangement.SpaceBetween else Arrangement.Bottom,
        ) {
            if (series || details) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LibraryPill(if (series) "‹ All Shows" else "‹ All Movies") {
                        if (series) {
                            dismissPendingSeries()
                            show = ""
                            p.save("show", "")
                        } else detail = null
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(
                    Modifier.weight(1f).widthIn(max = 640.dp),
                    verticalArrangement = Arrangement.spacedBy(if (fullBleedTop) 10.dp else 7.dp),
                ) {
                    val ratingStr = formatRating(vodDetails?.rating?.ifBlank { m.rating } ?: m.rating)
                    val qualityBadges =
                        (vodClean?.qualityBadges.orEmpty() + clean.badges)
                            .distinct()
                            .filter {
                                it == "4K" || it == "UHD" || it == "HDR" || it == "HDR10" || it == "DV" || it == "1080p"
                            }
                            .take(2)
                    if (!series && !details) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            T(
                                if (!previewSeries && p.progress(m) > 0) "CONTINUE WATCHING" else if (previewSeries) "FEATURED SERIES" else "FEATURED MOVIE",
                                12,
                                true,
                                amberHighlight,
                                lines = 1,
                            )
                            qualityBadges.forEach { MicroBadge(it, accent = true) }
                            if (ratingStr.isNotBlank()) {
                                MicroBadge("★ $ratingStr", accent = true)
                            }
                            vodDetails?.ageRating?.takeIf { it.isNotBlank() }?.let { cert ->
                                MicroBadge(cert)
                            }
                        }
                    }

                    T(
                        heroTitle,
                        if (fullBleedTop) (if (wideHero) 44 else 32) else (if (wideHero) 34 else 26),
                        true,
                        cream,
                        lines = 2,
                    )

                    if (clean.subtitle.isNotBlank()) {
                        T(clean.subtitle, 15, true, amberHighlight, lines = 1)
                    }

                    if (series || details) {
                        val yearStr =
                            vodDetails?.releaseDate?.takeIf { it.isNotBlank() }?.take(4)
                                ?: vodClean?.year?.toString()
                                ?: m.releaseYear.takeIf { it > 0 }?.toString().orEmpty()
                        val rawDur = vodDetails?.duration?.ifBlank { m.duration } ?: m.duration
                        val durationStr = formatRuntime(rawDur).ifBlank { rawDur }
                        val genreStr = vodDetails?.genre?.ifBlank { m.genre } ?: m.genre
                        val hasMetaPills =
                            yearStr.isNotBlank() ||
                                durationStr.isNotBlank() ||
                                ratingStr.isNotBlank() ||
                                !vodDetails?.ageRating.isNullOrBlank() ||
                                qualityBadges.isNotEmpty() ||
                                genreStr.isNotBlank()
                        if (hasMetaPills) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (yearStr.isNotBlank()) MicroBadge(yearStr)
                                if (durationStr.isNotBlank()) MicroBadge(durationStr)
                                if (ratingStr.isNotBlank()) MicroBadge("★ $ratingStr", accent = true)
                                vodDetails?.ageRating?.takeIf { it.isNotBlank() }?.let { MicroBadge(it) }
                                qualityBadges.forEach { MicroBadge(it, accent = true) }
                                genreStr
                                    .split(",", "•", "/")
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .take(2)
                                    .forEach { MicroBadge(it) }
                            }
                        }
                    }

                    val rawDesc =
                        vodDetails?.plot?.ifBlank { null }
                            ?: if (series || previewSeries || details) m.description.ifEmpty { m.genre }
                            else m.description.ifEmpty { if (p.progress(m) > 0) "Resume where you left off" else m.genre }
                    val desc = cleanSynopsis(rawDesc)
                    if (desc.isNotBlank()) {
                        T(
                            desc,
                            15,
                            false,
                            cream.copy(alpha = 0.86f),
                            lines = if (fullBleedTop) 3 else 2,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (previewSeries) {
                            if (!loadingEpisodes) HeroPrimaryCta("View Episodes") { openSeries(m) }
                        } else if (series) {
                            HeroPrimaryCta("▶  Play S${m.season} · E${m.episode}") { watch(m) }
                        } else {
                            if (p.progress(m) > 0) {
                                HeroPrimaryCta("▶  Resume") { watch(m) }
                                if (details) B("▶  Play") { watch(m, 0) }
                            } else {
                                HeroPrimaryCta("▶  Play") { watch(m, 0) }
                            }
                            if (details) B("Watch on TV") { watch(m, cast = true) }
                        }
                        SaveToList(m)
                        val trailer = vodDetails?.trailerUrl?.takeIf { trailerSource(it) != null }
                        if (!trailer.isNullOrBlank()) {
                            B("▶  Trailer") { trailerItem = m to trailer }
                        }
                    }

                    val heroRatio = p.ratio(m)
                    if (!series && !previewSeries && heroRatio.isFinite() && heroRatio > 0f) {
                        val pct = (heroRatio * 100f).toInt().coerceIn(1, 100)
                        Row(
                            Modifier.fillMaxWidth().padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.weight(1f, fill = false).widthIn(max = 300.dp)) {
                                Bar(heroRatio)
                            }
                            T("$pct% watched", 12, true, amberHighlight, lines = 1)
                        }
                    }
                }

                if (wideHero && portraitHero) {
                    Box(
                        Modifier.height(if (fullBleedTop) 244.dp else 172.dp)
                            .aspectRatio(2f / 3f)
                            .graphicsLayer {
                                shadowElevation = 18.dp.toPx()
                                shape = roundLg
                                ambientShadowColor = obsidian
                                spotShadowColor = obsidian
                            }
                            .clip(roundLg)
                            .border(0.75.dp, glassBorder, roundLg)
                    ) {
                        LibraryArtwork(m, 2f / 3f, heroTitle)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryPill(
    label: String,
    selected: Boolean = false,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg =
        when {
            selected && accent -> amber
            selected -> activePillBg
            else -> glassPillBg
        }
    Box(
        modifier
            .defaultMinSize(minHeight = 48.dp)
            .cinemaFocusable(
                shape = pill,
                selected = selected,
                showIdleBorder = !selected,
                backgroundColor = bg,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) obsidian else cream,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroPrimaryCta(label: String, onClick: () -> Unit) {
    B(
        s = label,
        on = true,
        mod =
            Modifier.graphicsLayer {
                shadowElevation = 14.dp.toPx()
                shape = round
                ambientShadowColor = amber.copy(alpha = 0.65f)
                spotShadowColor = amber.copy(alpha = 0.75f)
            },
        action = onClick,
    )
}

@Composable
private fun AboutAndCastSection(
    details: VodDetails?,
    fallbackPlot: String,
    hPad: Dp,
    onActorClick: ((String) -> Unit)? = null,
) {
    val plot = cleanSynopsis(details?.plot?.ifBlank { fallbackPlot } ?: fallbackPlot)
    val director = details?.director.orEmpty()
    val cast = details?.cast.orEmpty()
    if (plot.isBlank() && director.isBlank() && cast.isEmpty()) return
    GlassCard(
        Modifier.fillMaxWidth().padding(horizontal = hPad),
        shape = roundLg,
        backgroundColor = glassSurface,
        hairline = true,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (plot.isNotBlank()) {
                T("About", 18, true, cream)
                T(plot, 15, false, cream.copy(alpha = 0.88f), lines = 6)
            }
            if (director.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    T("Directed by", 13, true, textSecondary, lines = 1)
                    T(director, 14, true, cream, lines = 1)
                }
            }
            if (cast.isNotEmpty()) {
                if (plot.isNotBlank() || director.isNotBlank()) {
                    HorizontalDivider(color = glassBorder)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T("Cast", 16, true, cream)
                    if (onActorClick != null) {
                        T("Select an actor to find more", 13, false, textSecondary, lines = 1)
                    }
                }
                H {
                    cast.forEach { actor ->
                        val initial = actor.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
                        Row(
                            Modifier.defaultMinSize(minHeight = 40.dp)
                                .then(
                                    if (onActorClick != null) {
                                        Modifier.cinemaFocusable(
                                            shape = pill,
                                            backgroundColor = glassPillBg,
                                            showIdleBorder = true,
                                            onClick = { onActorClick(actor) },
                                        )
                                    } else {
                                        Modifier.clip(pill)
                                            .background(glassPillBg, pill)
                                            .border(0.75.dp, glassBorder, pill)
                                    }
                                )
                                .padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (initial.isNotBlank()) {
                                Box(
                                    Modifier.size(28.dp)
                                        .clip(CircleShape)
                                        .background(amber.copy(alpha = 0.18f))
                                        .border(0.75.dp, amber.copy(alpha = 0.35f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    T(initial, 13, true, amberHighlight, lines = 1)
                                }
                            }
                            T(actor, 14, true, cream, lines = 1)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
internal fun formatVodCategoryLabel(raw: String): String {
    val stripped = raw.trim().replace(Regex("""(?i)^\[EN\]\s*"""), "").trim()
    if (stripped.isEmpty()) return raw.trim()
    val upper = stripped.uppercase(java.util.Locale.ROOT)
    return when (upper) {
        "MOVIES 4K" -> "Movies 4K"
        "SERIES 4K" -> "Series 4K"
        "HBO" -> "HBO"
        "TVSHOWS" -> "TV Shows"
        "UK SERIES" -> "UK Series"
        "SCI-FI/FANTASY" -> "Sci-Fi / Fantasy"
        "ACTION/WAR" -> "Action / War"
        "DRAMA/ROMANCE" -> "Drama / Romance"
        "CRIME/MYSTERY" -> "Crime / Mystery"
        "FAMILY/CHILDREN" -> "Family / Children"
        "MUSIC/CONCERT/FESTIVAL" -> "Music / Concert"
        "AMAZON PRIME+" -> "Amazon Prime+"
        "STAND-UP COMEDY" -> "Stand-Up Comedy"
        else ->
            stripped
                .replace("/", " / ")
                .replace(Regex("""\s{2,}"""), " ")
                .split(' ')
                .joinToString(" ") { w ->
                    when (w.uppercase(java.util.Locale.ROOT)) {
                        "4K", "HBO", "UK", "TV", "3D", "HD" -> w.uppercase(java.util.Locale.ROOT)
                        "/" -> "/"
                        else -> w.lowercase(java.util.Locale.ROOT).replaceFirstChar { it.uppercaseChar() }
                    }
                }
    }
}

private fun vodQualityPriority(item: Item, series: Boolean): Int {
    val raw = if (series) item.show.ifBlank { item.title } else item.title
    val upper = raw.uppercase(java.util.Locale.ROOT)
    val scrubbed = scrubTitle(raw, enabled = true, fallbackYear = item.releaseYear)
    var score = 20
    if ("4K" in scrubbed.badges || "UHD" in scrubbed.badges || upper.contains("[4K]") || item.genre.contains("4K", ignoreCase = true)) {
        score += 20
    }
    if (isSubbedOrCamVodTitle(raw)) {
        score -= if (upper.contains("CAM") || upper.contains("HDTS")) 70 else 50
    }
    if (item.artworkUrl != null) score += 5
    return score
}

private fun isOldAnimeDump(item: Item): Boolean =
    item.genre.contains("ANIME", ignoreCase = true) && item.releaseYear in 1..2015

internal fun filterAndSortLibraryItems(
    list: List<Item>,
    query: String,
    genre: String,
    sort: Int,
    series: Boolean,
): List<Item> {
    val qTrimmed = query.trim()
    val matches =
        if (qTrimmed.isEmpty() && genre == "All") list
        else {
            list.filter {
                (genre == "All" || it.genre == genre) &&
                    (qTrimmed.isEmpty() ||
                        (if (series) it.displayShow else it.displayTitle).contains(qTrimmed, true))
            }
        }
    // One winner per normalized title, retaining insertion order on ties.
    val winners = LinkedHashMap<String, Item>()
    val ranking = compareBy<Item> { vodQualityPriority(it, series) }
        .thenBy { it.rating.trim().toDoubleOrNull() ?: 0.0 }
        .thenBy { it.addedAt }
    for (item in matches) {
        val raw = if (series) item.show.ifBlank { item.title } else item.title
        val clean = scrubTitle(raw, enabled = true, fallbackYear = item.releaseYear).title.lowercase(java.util.Locale.ROOT)
        val key = "$clean|${item.releaseYear}"
        val old = winners[key]
        if (old == null || ranking.compare(item, old) > 0) winners[key] = item
    }
    val deduped = winners.values.toList()
    val sorted =
        when (sort) {
            4 ->
                deduped.sortedWith(
                    compareByDescending<Item> { it.rating.trim().toDoubleOrNull() ?: 0.0 }
                        .thenByDescending { it.releaseYear }
                        .thenByDescending { it.addedAt }
                )
            3 -> {
                // Evaluate expensive flags once per title, not on every sort comparison.
                val buckets = Array(4) { ArrayList<Item>() }
                for (item in deduped) {
                    val raw = if (series) item.show.ifBlank { item.title } else item.title
                    val rank = (if (isSubbedOrCamVodTitle(raw)) 2 else 0) + (if (isOldAnimeDump(item)) 1 else 0)
                    buckets[rank].add(item)
                }
                buckets.forEach { it.sortByDescending(Item::addedAt) }
                buckets.flatMap { it }
            }
            2 -> deduped.sortedByDescending { it.releaseYear }
            1 ->
                deduped.sortedBy {
                    (if (series) it.displayShow else it.displayTitle).lowercase(
                        java.util.Locale.ROOT
                    )
                }
            else -> deduped
        }
    return sorted.distinctBy { it.id }
}

// Construct row keys and the prefetch lookup alongside filtering on a library worker.
internal class LibraryGrid(val titles: List<Item>, columns: Int) {
    val rows = titles.chunked(columns)
    val rowIndex = rows.withIndex().associate { (index, row) -> "lib-row-${row.first().id}" to index }

    companion object {
        val Empty = LibraryGrid(emptyList(), 1)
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
            val filteredCats =
                remember(visibleCategories, categorySearch) {
                    visibleCategories
                        .filter { it.name.contains(categorySearch, true) }
                        .distinctBy { it.id }
                }
            GlassCard(shape = roundLg, backgroundColor = surfaceElevated, hairline = true) {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(18.dp),
                    verticalArrangement = gap,
                ) {
                    item(key = "vod-cat-header", contentType = "header") {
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
                    item(key = "vod-cat-featured", contentType = "action") {
                        B("Featured categories", activeCategory == null, Modifier.fillMaxWidth()) {
                            pickingCategory = false
                            refreshCatalog(kind, null)
                        }
                    }
                    items(
                        filteredCats,
                        key = { entry -> "vod-cat-val-${entry.id}" },
                        contentType = { "category" },
                    ) { entry ->
                        B(formatVodCategoryLabel(entry.name), entry == activeCategory, Modifier.fillMaxWidth()) {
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
    val source = p.catalog
    val index = catalogIndex
    val indexReady = indexedCatalog === source
    val list = when {
        indexReady -> if (series) index.shows else index.movies
        source.size > 200 -> emptyList() // The background index is already in progress.
        else -> remember(LibraryKey(source), series) {
            source.filter { it.show.isNotBlank() == series }
                .let { if (series) it.distinctBy(Item::seriesKey) else it }.distinctBy(Item::id)
        }
    }
    var sort by androidx.compose.runtime.saveable.rememberSaveable(series) { mutableIntStateOf(3) }
    val genreSource = remember(LibraryKey(list), indexReady, genre, series) {
        if (genre == "All") list
        else if (indexReady) {
            if (series) index.showsForGenre(genre) else index.moviesForGenre(genre)
        } else list.filter { it.genre == genre }
    }
    val query = q
    val genreFilter = genre
    val sortMode = sort
    val columns = if (wide && LocalConfiguration.current.screenWidthDp >= 1160) 6 else if (wide) 5 else if (LocalConfiguration.current.screenWidthDp >= 600) 4 else 2
    val results = if (genreSource.isEmpty()) LibraryGrid.Empty else
        libraryResult(LibraryKey(genreSource), query, genreFilter, sortMode, series, columns,
            delayMs = if (query.isBlank()) 0L else 160L) {
            LibraryGrid(filterAndSortLibraryItems(genreSource, query, genreFilter, sortMode, series), columns)
        }
    val preparing = (!indexReady && source.size > 200) || results == null
    val grid = results ?: LibraryGrid.Empty
    val visible = grid.titles
    val selected = detail
    val movieInfo = if (selected != null && !series) titleDetails(selected, false) else null
    val browseScroll = rememberLazyListState()
    val detailScroll = rememberLazyListState()
    val scroll = if (selected == null) browseScroll else detailScroll
    LaunchedEffect(selected?.id) { if (selected != null) detailScroll.scrollToItem(0) }
    var lastFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    LaunchedEffect(series, activeCategory, q, sort, genre) {
        val filter = "$series|$activeCategory|$q|$sort|$genre"
        if (lastFilter != filter) scroll.scrollToItem(0)
        lastFilter = filter
    }
    val visibleChunks = grid.rows
    val chunkIndexByKey = grid.rowIndex
    LaunchedEffect(browseScroll, LibraryKey(visibleChunks), selected) {
        if (selected != null || visibleChunks.isEmpty()) return@LaunchedEffect
        snapshotFlow {
                browseScroll.layoutInfo.visibleItemsInfo
                    .mapNotNull { info -> chunkIndexByKey[info.key] }
                    .maxOrNull() ?: -1
            }
            .distinctUntilChanged()
            .collect { lastVisibleRow ->
                val safeStart = (if (lastVisibleRow >= 0) lastVisibleRow + 1 else 0).coerceIn(0, visibleChunks.size)
                val safeEnd = (safeStart + 2).coerceIn(safeStart, visibleChunks.size)
                if (safeStart < safeEnd) {
                    val lookahead = visibleChunks.subList(safeStart, safeEnd).flatten().take(10)
                    ArtworkCache.prefetch(lookahead, maxDim = 360, scope = this)
                }
            }
    }
    val prefsSnapshot = remember(p.revision) { p.prefs.all }
    val cleanOn = (prefsSnapshot["cleanTitles"] as? Boolean) ?: true
    LazyColumn(
        state = scroll,
        contentPadding =
            if (selected != null && !series) PaddingValues(bottom = 28.dp)
            else PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (list.isEmpty() && (kind in sectionsLoading || connecting || refreshingCatalog == kind))
            item(key = "lib-skeleton", contentType = "skeleton") { Skeleton() }
        if (selected != null && !series) {
            item(key = "lib-detail-hero", contentType = "hero") {
                Hero(selected, details = true, overlayTopInset = overlayTopInset, vodDetails = movieInfo)
            }
            item(key = "lib-detail-about", contentType = "about") {
                AboutAndCastSection(
                    withCatalogCast(movieInfo, selected),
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
            if (q.isBlank() && genre == "All" && activeCategory == null && (preparing || visible.isNotEmpty())) {
                item(key = "lib-browse-hero", contentType = "hero") {
                    if (visible.isEmpty()) {
                        Box(Modifier.fillMaxWidth().height(if (LocalConfiguration.current.screenWidthDp >= 600) 196.dp else 186.dp)
                            .clip(roundLg).background(surfaceElevated), contentAlignment = Alignment.Center) {
                            T("Loading titles…", 16, false, textSecondary)
                        }
                        return@item
                    }
                    val featured = remember(LibraryKey(visible), series, p.revision) {
                        val last = p.text("movie")
                        visible.firstOrNull { it.id == last && p.progress(it) > 0 } ?: visible.first()
                    }
                    Hero(featured, previewSeries = series)
                }
            }
            stickyHeader(key = "lib-sticky-controls", contentType = "controls") {
                Column(
                    Modifier.fillMaxWidth().background(obsidian.copy(alpha = 0.96f)).padding(top = 2.dp, bottom = 6.dp),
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
                                LibraryPill(
                                    if (wide) "Categories ▾" else "Filter",
                                    selected = activeCategory != null,
                                ) { pickingCategory = true }
                        }
                        var choosingSort by remember { mutableStateOf(false) }
                        val orders = listOf("Provider order", "A–Z", "Release year", "Recently added", "Top rated")
                        Box {
                            LibraryPill(
                                if (wide) orders.getOrElse(sort) { orders.last() } + " ▾" else "Sort ▾",
                                selected = false,
                            ) { choosingSort = true }
                            DropdownMenu(
                                expanded = choosingSort,
                                onDismissRequest = { choosingSort = false },
                                containerColor = surfaceElevated,
                            ) {
                                orders.forEachIndexed { index, label ->
                                    DropdownMenuItem(
                                        text = {
                                            T(
                                                if (index == sort) "✓  $label" else label,
                                                14,
                                                index == sort,
                                                if (index == sort) amberHighlight else cream,
                                                lines = 1,
                                            )
                                        },
                                        onClick = { sort = index; choosingSort = false },
                                    )
                                }
                            }
                        }
                    }
                    if (activeCategory != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MicroBadge(activeCategory.name, accent = true)
                        }
                    }
                    val genres =
                        remember(LibraryKey(list), catalogIndex, indexReady, series) {
                            if (indexReady) {
                                if (series) catalogIndex.showGenres else catalogIndex.movieGenres
                            } else {
                                list.asSequence().map { it.genre }.filter { it.isNotBlank() }.distinct().sorted().toList()
                            }
                        }
                    val uniqueGenres = remember(genres) { genres.distinct() }
                    if (uniqueGenres.isNotEmpty()) {
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = gap) {
                            item(key = "genre-all", contentType = "genrePill") {
                                LibraryPill(if (series) "All Shows" else "All Movies", genre == "All") { genre = "All" }
                            }
                            items(
                                uniqueGenres,
                                key = { g -> "genre-val-$g" },
                                contentType = { "genrePill" },
                            ) { g -> LibraryPill(g, genre == g) { genre = g } }
                        }
                    }
                }
            }
            item(key = "lib-heading", contentType = "heading") {
                val heading =
                    if (preparing) "Loading titles…"
                    else if (list.isEmpty()) {
                        val load = vodLoads[kind]
                        when {
                            kind in sectionsLoading || connecting || refreshingCatalog == kind ->
                                "Refreshing library…"
                            provider != null && load == null -> "Library unavailable. Try refreshing or choose a category."
                            load != null && load.hiddenByRegion > 0 ->
                                "No English or US titles found"
                            else -> if (series) "No TV shows available" else "No movies available"
                        }
                    } else if (visible.isEmpty()) "No matching titles"
                    else if (sort == 3 && visible.firstOrNull()?.addedAt?.let { it > 0 } == true) "New Arrivals"
                    else if (series) "TV Shows" else "Movies"
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T(heading, 24, true, cream)
                    if (visible.isNotEmpty()) {
                        T(
                            "${visible.size} ${if (visible.size == 1) "title" else "titles"}",
                            13,
                            true,
                            textSecondary,
                            lines = 1,
                        )
                    }
                }
            }
            val account = provider?.account
            if (vodLoads[kind]?.partial == true && list.isNotEmpty())
                item(key = "lib-partial", contentType = "notice") {
                    T("Showing titles from the categories Lantern could load.", 16, false, muted)
                }
            if (
                !preparing && list.isEmpty() &&
                    account != null &&
                    kind !in sectionsLoading &&
                    !connecting &&
                    refreshingCatalog == null
            )
                item(key = "lib-empty", contentType = "empty") {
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
            items(
                visibleChunks,
                key = { chunk -> "lib-row-${chunk.firstOrNull()?.id ?: ""}" },
                contentType = { "libraryRow" },
            ) { chunk ->
                Row(
                    Modifier.padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    chunk.forEach { m ->
                        val clean = remember(m.id, m.title, m.show, m.releaseYear, cleanOn) { scrubbed(m) }
                        val vodClean =
                            remember(m.id, m.title, m.show, m.releaseYear, cleanOn) {
                                if (cleanOn) {
                                    cleanVodTitle(
                                        if (series) m.displayShow else m.title,
                                        fallbackYear = m.releaseYear,
                                    )
                                } else null
                            }
                        val cardTitle =
                            vodClean?.title?.ifBlank { null } ?: if (series) m.displayShow else clean.title
                        val qualityBadge =
                            (vodClean?.qualityBadges.orEmpty() + clean.badges).firstOrNull {
                                it == "4K" || it == "UHD" || it == "HDR" || it == "HDR10" || it == "DV"
                            }
                        val ratingStr = remember(m.id, m.rating) { formatRating(m.rating) }
                        val metaLine =
                            remember(m.id, m.rating, m.releaseYear, m.duration, m.genre, vodClean) {
                                val yearStr =
                                    (vodClean?.year ?: m.releaseYear.takeIf { it > 0 })?.toString().orEmpty()
                                val runtimeStr = formatRuntime(m.duration)
                                val primary =
                                    listOfNotNull(
                                        yearStr.takeIf { it.isNotBlank() },
                                        runtimeStr.takeIf { it.isNotBlank() },
                                        ratingStr.takeIf { it.isNotBlank() }?.let { "★ $it" },
                                    ).joinToString(" · ")
                                primary.ifBlank { m.genre }
                            }
                        val isWatched = !series && (prefsSnapshot["done" + m.id] as? Boolean) == true
                        val progressRatio =
                            if (series || isWatched) 0f
                            else {
                                val prog = (prefsSnapshot["p" + m.id] as? Long) ?: 0L
                                m.watchedFraction(prog, (prefsSnapshot["d" + m.id] as? Long) ?: 0L)
                            }
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.fillMaxWidth()
                                    .cinemaFocusable(
                                        shape = round,
                                        onClick = { if (series) openSeries(m) else detail = m },
                                    )
                            ) {
                                LibraryArtwork(m, 2f / 3f, cardTitle)
                                if (isWatched || progressRatio > 0f) {
                                    Box(
                                        Modifier.align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, obsidian.copy(alpha = 0.88f))
                                                )
                                            )
                                    )
                                }
                                if (isWatched) {
                                    Box(
                                        Modifier.align(Alignment.BottomStart)
                                            .padding(8.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(obsidian.copy(alpha = 0.78f))
                                    ) {
                                        MicroBadge("✓ Watched", accent = true)
                                    }
                                } else if (progressRatio > 0f) {
                                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)) {
                                        Bar(progressRatio)
                                    }
                                }
                                if (qualityBadge != null) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(obsidian.copy(alpha = 0.78f))
                                    ) {
                                        MicroBadge(qualityBadge, accent = true)
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                T(cardTitle, 15, true, cream, lines = 1)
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
    val pending = pendingSeries
    val m = pending ?: upNext() ?: return
    val seriesDetails = titleDetails(m, true, pending != null)
    val hPad = if (wide) 24.dp else 16.dp
    if (pending != null) {
        LazyColumn(
            verticalArrangement = gap,
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item(key = "series-pending-hero", contentType = "hero") { Hero(m, series = true, previewSeries = true, overlayTopInset = overlayTopInset, vodDetails = seriesDetails) }
            item(key = "series-pending-loading", contentType = "loading") { T("Loading episodes…", 16, true, amber, Modifier.padding(horizontal = hPad)) }
            item(key = "series-pending-about", contentType = "about") {
                AboutAndCastSection(withCatalogCast(seriesDetails, m), m.description, hPad,
                    onActorClick = { searchInitialQuery = it; searchOpen = true })
            }
        }
        return
    }
    val episodes = remember(p.catalog, show) { p.catalog.filter { it.seriesKey == show }.distinctBy { it.id } }
    val seasons = remember(episodes) { episodes.map { it.season }.distinct().sorted() }
    val selected = if (season in seasons) season else m.season
    val n = if (wide) 3 else 2
    val episodeChunks =
        remember(episodes, selected, n) {
            episodes.filter { it.season == selected }.chunked(n)
        }
    val prefsSnapshot = remember(p.revision) { p.prefs.all }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item(key = "series-hero", contentType = "hero") { Hero(m, series = true, overlayTopInset = overlayTopInset, vodDetails = seriesDetails) }
        item(key = "series-about", contentType = "about") {
            AboutAndCastSection(
                withCatalogCast(seriesDetails, m),
                m.description,
                hPad,
                onActorClick = { actor ->
                    searchInitialQuery = actor
                    searchOpen = true
                },
            )
        }
        item(key = "series-controls", contentType = "controls") {
            val seasonEpisodes = remember(episodes, selected) { episodes.filter { it.season == selected } }
            val allWatched = seasonEpisodes.isNotEmpty() && seasonEpisodes.all { p.flag("done" + it.id) }
            if (wide) {
                H(Modifier.padding(horizontal = hPad)) {
                    T("Episodes", 22, true, cream)
                    if (seasonEpisodes.isNotEmpty()) {
                        T(
                            "${seasonEpisodes.size} ${if (seasonEpisodes.size == 1) "ep" else "eps"}",
                            14,
                            true,
                            textSecondary,
                            lines = 1,
                        )
                    }
                    seasons.forEach { i ->
                        LibraryPill("Season $i", selected == i) {
                            season = i
                            p.save("season", i.toString())
                        }
                    }
                    if (seasonEpisodes.isNotEmpty()) {
                        LibraryPill(
                            if (allWatched) "Reset Season" else "✓ Mark Season Watched",
                            selected = allWatched,
                            accent = allWatched,
                        ) {
                            val nextVal = !allWatched
                            seasonEpisodes.forEach { ep -> p.save("done" + ep.id, nextVal) }
                        }
                    }
                }
            } else {
                Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            T("Episodes", 22, true, cream)
                            if (seasonEpisodes.isNotEmpty()) {
                                T(
                                    "${seasonEpisodes.size} ${if (seasonEpisodes.size == 1) "ep" else "eps"}",
                                    14,
                                    true,
                                    textSecondary,
                                    lines = 1,
                                )
                            }
                        }
                        if (seasonEpisodes.isNotEmpty()) {
                            LibraryPill(
                                if (allWatched) "Reset Season" else "✓ Mark Watched",
                                selected = allWatched,
                                accent = allWatched,
                            ) {
                                val nextVal = !allWatched
                                seasonEpisodes.forEach { ep -> p.save("done" + ep.id, nextVal) }
                            }
                        }
                    }
                    H {
                        seasons.forEach { i ->
                            LibraryPill("Season $i", selected == i) {
                                season = i
                                p.save("season", i.toString())
                            }
                        }
                    }
                }
            }
        }
        items(
            episodeChunks,
            key = { row -> "ep-row-${row.firstOrNull()?.id ?: ""}" },
            contentType = { "episodeRow" },
        ) { row ->
            Row(
                Modifier.padding(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                row.forEach { e ->
                    val epClean = scrubbedEpisode(e)
                    val epWatched = (prefsSnapshot["done" + e.id] as? Boolean) == true
                    val epRatio =
                        if (epWatched) 1f
                        else {
                            val prog = (prefsSnapshot["p" + e.id] as? Long) ?: 0L
                            e.watchedFraction(prog, (prefsSnapshot["d" + e.id] as? Long) ?: 0L)
                        }
                    GlassCard(
                        Modifier.weight(1f),
                        shape = roundLg,
                        backgroundColor = glassSurface,
                        hairline = true,
                        onClick = { watch(e) },
                    ) {
                        Box(Modifier.fillMaxWidth()) {
                            LibraryArtwork(e, 16f / 9f, epClean.title)
                            if (epRatio > 0f || epWatched) {
                                Box(
                                    Modifier.align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Transparent, obsidian.copy(alpha = 0.88f))
                                            )
                                        )
                                )
                            }
                            if (epWatched) {
                                Box(
                                    Modifier.align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(obsidian.copy(alpha = 0.80f))
                                ) {
                                    MicroBadge("✓ Watched", accent = true)
                                }
                            }
                            if (epRatio > 0f) {
                                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                                    Bar(epRatio)
                                }
                            }
                        }
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                T("EPISODE ${e.episode}", 12, true, amberHighlight, lines = 1)
                                if (e.duration.isNotBlank()) {
                                    T(e.duration, 12, false, textSecondary, lines = 1)
                                }
                            }
                            T(epClean.title, 16, true, cream, lines = 2)
                            if (e.description.isNotBlank()) {
                                T(e.description, 14, false, textSecondary, lines = 2)
                            }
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
            Setting("Prefer reliable channel sources", checked = p.flag("smartMirror", true)) {
                p.save("smartMirror", !p.flag("smartMirror", true))
            }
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
        Panel("Accessibility", mod) {
            Setting("Large text", checked = p.flag("largeMenus")) { p.save("largeMenus", !p.flag("largeMenus")) }
            Setting("Closed captions", checked = p.flag("cc")) { p.save("cc", !p.flag("cc")) }
            Setting("Caption size", p.text("size", "Large")) { sheet = "Caption size" }
        }
    }
    var section by remember { mutableStateOf("General") }
    var unlocked by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    BackHandler(section != "General" && sheet == "") {
        section = "General"
        unlocked = false
        pin = ""
    }
    @Composable
    fun menu(mod: Modifier) {
        val sections =
            listOf(
                "General" to "home",
            "Accessibility" to "captions",
            "Watch on TV" to "cast",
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
                        .defaultMinSize(minHeight = 48.dp)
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
                "General" -> {
                    val cleanOn = p.flag("cleanTitles", true)
                    val ambientOn = p.flag("ambientGlow", true)
                    val startup = p.text("startup", "Last screen")
                    Panel("General", Modifier.fillMaxWidth()) {
                        var choosingStartup by remember { mutableStateOf(false) }
                        Box {
                            Setting("Start on", startup) { choosingStartup = true }
                            DropdownMenu(
                                expanded = choosingStartup,
                                onDismissRequest = { choosingStartup = false },
                                containerColor = surfaceElevated,
                            ) {
                                listOf("Last screen", "Home", "Live TV", "Sports", "Movies", "TV Shows").forEach { label ->
                                    val chosen = startup == label
                                    DropdownMenuItem(
                                        text = {
                                            T(
                                                if (chosen) "✓  $label" else label,
                                                14,
                                                chosen,
                                                if (chosen) amberHighlight else cream,
                                                lines = 1,
                                            )
                                        },
                                        onClick = {
                                            p.save("startup", label)
                                            choosingStartup = false
                                        },
                                    )
                                }
                            }
                        }
                        Setting("Clean up channel & movie titles", checked = cleanOn) { p.save("cleanTitles", !cleanOn) }
                        Setting("Ambient Lantern Glow", checked = ambientOn) {
                            p.save("ambientGlow", !ambientOn)
                        }
                    }
                }
                "Playback" -> playback(Modifier.fillMaxWidth())
            "Accessibility" -> access(Modifier.fillMaxWidth())
            "Watch on TV" -> Panel("Watch on TV", Modifier.fillMaxWidth()) {
                Setting("Favorite TV", p.text("tv", "Choose")) { sheet = "Favorite TV" }
                Setting(if (p.destination.isBlank()) "Choose a TV" else "Back to tablet", p.destination) { openTv() }
                T("Choose a trusted device on your Wi-Fi. Direct casting shares the full stream address with it.", 15, false, textSecondary)
            }
                "Sports" ->
                    Panel("Game day", Modifier.fillMaxWidth()) {
                    Setting("Hide scores until revealed", checked = scoresHidden()) { toggleScores() }
                        Setting("Crunch Time Alerts", checked = p.flag("crunchTimeAlerts", true)) {
                            p.save("crunchTimeAlerts", !p.flag("crunchTimeAlerts", true))
                        }
                        Setting("Live ticker in player", checked = p.flag("ticker")) {
                            p.save("ticker", !p.flag("ticker"))
                        }
                        T(
                            "Tap the star on a game to choose your favorite teams.",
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
                            else availableUpdate?.let { "Update ${it.tag} available" }
                                ?: "v${currentAppVersion()}",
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
                                    clearTitleDetails()
                                    creditCache.clear()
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
                listOf("General", "Accessibility", "Watch on TV", "Playback", "Sports", "Advanced").forEach {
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
            key(sheet) {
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
                        T("Fire TV, Roku & DLNA", 19, true, amber)
                        Chip(if (route.scanningNetwork) "Scanning…" else "Rescan Wi-Fi") {
                            if (!route.scanningNetwork) route.rescanNetwork()
                        }
                    }
                    T(
                        "On Fire TV, open a receiver app such as AirScreen and enable DLNA. Keep it open, tap Rescan Wi-Fi, then choose its [DLNA] entry.",
                        14,
                        false,
                        textSecondary,
                    )
                    if (!local || favorite) {
                        if (route.networkReceivers.isEmpty()) {
                            T(
                                if (route.scanningNetwork) "Scanning Wi-Fi for Fire TV, Roku & DLNA TVs…"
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
                        var manualIp by remember { mutableStateOf(p.text("manualTvIp")) }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.weight(1f)) {
                                CinemaTextField(
                                    value = manualIp,
                                    onValueChange = { manualIp = it },
                                    label = "TV IP (optional, e.g. 192.168.1.50)",
                                )
                            }
                            B("Connect") {
                                val trimmed = manualIp.trim()
                                p.save("manualTvIp", trimmed)
                                route.connectManualIp(trimmed) { rec ->
                                    if (favorite) p.save("tv", rec.name) else route.chooseNetwork(rec)
                                    sheet = ""
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = glassBorder)
                    T("Screen mirroring & cast apps", 19, true, amber)
                    T(
                        "For Fire TV, go to Settings → Display & Sounds → Enable Display Mirroring if available. On a Galaxy tablet, open Smart View in Quick Settings and choose the Fire TV.",
                        14,
                        false,
                        textSecondary,
                    )
                    B("Wireless display / screen mirroring", false, Modifier.fillMaxWidth()) {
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
    var msg by remember(m.id) { mutableStateOf("") }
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

internal fun isNonEnglishLiveCategory(category: String): Boolean {
    val norm = category.trim().uppercase(java.util.Locale.ROOT)
    return norm.contains("LATINO") ||
        norm.contains("UNIVISION") ||
        norm.contains("TELEMUNDO") ||
        norm.contains("FRANÇAIS") ||
        norm.contains("FRANCAIS") ||
        norm.contains("ESPANOL") ||
        norm.contains("ESPAÑOL") ||
        norm.contains("VIX") ||
        norm.contains("ACCOUT INFORMATION") ||
        norm.contains("ACCOUNT INFORMATION")
}

internal fun formatLiveCategoryLabel(raw: String): String {
    val stripped = raw.trim().replace(Regex("""(?i)^AM\s*\|\s*"""), "").trim()
    if (stripped.isEmpty()) return raw.trim()
    val regionPrefix =
        when {
            stripped.uppercase(java.util.Locale.ROOT).startsWith("USA ") -> "USA · "
            stripped.uppercase(java.util.Locale.ROOT).startsWith("CANADA ") -> "Canada · "
            else -> ""
        }
    val body =
        stripped
            .replace(Regex("""(?i)^(?:USA|CANADA)\s+"""), "")
            .trim()
    val upperBody = body.uppercase(java.util.Locale.ROOT)
    val prettyBody =
        when (upperBody) {
            "KIDS&FAMLIY", "KIDS & FAMILY" -> "Kids & Family"
            "24/7 SEREIS", "24/7 SERIES" -> "24/7 Series"
            "PPV-LIVE EVENTS" -> "PPV & Live Events"
            "METV & ION" -> "MeTV & ION"
            "ESPN PLUS" -> "ESPN+"
            "FOX SPORT" -> "Fox Sports"
            "NBC SPORT" -> "NBC Sports"
            "FANDUEL" -> "FanDuel"
            "PLAY KIDZ" -> "Play Kidz"
            "SPORTS/EVENTS" -> "Sports & Events"
            "ABC", "CBS", "FOX", "NBC", "CW", "PBS", "ESPN", "NFL", "NHL", "NBA", "MLB", "NCAA", "MLS", "BTN", "HBO MAX" ->
                upperBody
            else ->
                body
                    .replace("&", " & ")
                    .replace("/", " / ")
                    .replace(Regex("""\s{2,}"""), " ")
                    .split(' ')
                    .joinToString(" ") { w ->
                        when (w.uppercase(java.util.Locale.ROOT)) {
                            "TV", "HD", "4K", "PPV", "VIP", "ION", "MY" -> w.uppercase(java.util.Locale.ROOT)
                            "&", "/" -> w
                            else -> w.lowercase(java.util.Locale.ROOT).replaceFirstChar { it.uppercaseChar() }
                        }
                    }
        }
    return regionPrefix + prettyBody
}

internal fun liveCategorySortRank(category: String): Int {
    val norm = category.trim().uppercase().removePrefix("AM | ").trim()
    return when {
        // Tier 5: High-volume overflow / niche / non-English folders
        norm.contains("FLO") ||
            norm.contains("CINEMANIA") ||
            norm.contains("24/7") ||
            norm.contains("MILB") ||
            norm.contains("OHL") ||
            norm.contains("WHL") ||
            norm.contains("QMJHL") ||
            norm.contains("DIRTVISION") ||
            norm.contains("VICTORY+") ||
            norm.contains("TRILLER") ||
            norm.contains("VIX") ||
            norm.contains("LATINO") ||
            norm.contains("UNIVISION") ||
            norm.contains("TELEMUNDO") ||
            norm.contains("FRANÇAIS") ||
            norm.contains("FRANCAIS") -> 5
        // Tier 0: Major US/CA Sports
        norm == "USA SPORTS" ||
            norm == "USA ESPN" ||
            norm == "USA NFL" ||
            norm == "USA NHL" ||
            norm == "USA NBA" ||
            norm == "USA MLB" ||
            norm == "USA NCAA" ||
            norm == "USA FOX SPORT" ||
            norm == "USA NBC SPORT" ||
            norm == "USA FANDUEL" ||
            norm.startsWith("CANADA SPORTS") -> 0
        // Tier 1: Core Entertainment & News
        norm == "USA GENERAL" ||
            norm == "USA ENTERTAINMENT" ||
            norm == "USA NEWS" ||
            norm == "USA CINEMA" ||
            norm == "USA DOCUMENTARY" ||
            norm.startsWith("USA KIDS") ||
            norm == "CANADA GENERAL" ||
            norm == "CANADA ENTERTAINMENT" ||
            norm == "CANADA CINEMA" -> 1
        // Tier 2: Major Broadcast Networks
        norm in setOf("USA ABC", "USA CBS", "USA FOX", "USA NBC", "USA CW", "USA PBS", "USA MY", "USA METV & ION", "CANADA LOCAL CHANNELS") -> 2
        // Tier 3: Streaming / Premium / PPV Sports
        norm in setOf("USA HBO MAX", "USA HULU", "USA APPLE TV+", "USA PEACOCK", "USA PARAMOUNT", "USA MUSIC", "USA ESPN PLUS", "USA MAX PPV", "USA PPV-LIVE EVENTS", "USA BTN") -> 3
        // Tier 4: Other US/Canada categories
        else -> 4
    }
}

/** Show either source as soon as it arrives. Keep provider precedence regardless of completion order. */
@Composable
private fun Main.titleDetails(m: Item, series: Boolean, waitingForEpisodes: Boolean = false): VodDetails? {
    val api = provider
    val key = p.text("tmdbApiKey")
    val id = if (series) "series:" + m.seriesKey else m.id
    LaunchedEffect(id, api, waitingForEpisodes) {
        if (api != null && !waitingForEpisodes && id !in providerInfo) {
            val info = try {
                providerRead { if (series) api.seriesDetails(m) else api.vodInfo(m) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null // Keep the catalog and independent metadata available.
            }
            if (info != null && provider === api) providerInfo[id] = info
        }
    }
    LaunchedEffect(id, api, key) {
        if (id !in extraInfo) {
            val info = withContext(Dispatchers.IO) {
                runCatching { MetadataEnricher.enrich(m, key) }.getOrNull()
            }
            if (info != null && provider === api && key == p.text("tmdbApiKey")) extraInfo[id] = info
        }
    }
    val primary = providerInfo[id]
    val extra = extraInfo[id]
    val combined = remember(primary, extra) { mergeVodDetails(primary, extra) }
    LaunchedEffect(m.id, combined) {
        if (combined != null && !waitingForEpisodes) vodDetailsCache[m.id] = combined
    }
    return combined
}
