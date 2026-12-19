package tv.lantern

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*

fun Main.openLibraryItem(item: Item) {
    if (item.show.isBlank()) {
        go(1)
        detail = item
        return
    }
    go(2)
    val match = p.catalog.firstOrNull { it.seriesKey == item.seriesKey }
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
fun Main.OpenHome(savedOnly: Boolean, wide: Boolean, overlayTopInset: Dp = 74.dp) {
    val account = provider?.account
    val catalog = p.catalog
    val continuing = remember(catalog, account, p.revision) { libraryState.continuing(catalog, account) }
    val saved = remember(catalog, account, p.revision) { libraryState.bookmarks(catalog, account) }
    val latest = remember(catalog) { catalog.sortedByDescending { it.addedAt } }
    val movies = remember(latest) { latest.asSequence().filter { it.show.isBlank() }.take(14).toList() }
    val shows =
        remember(latest) {
            latest.asSequence().filter { it.show.isNotBlank() }.distinctBy { it.seriesKey }.take(14).toList()
        }
    val favorites =
        remember(channels, p.revision) {
            channels.asSequence().filter { p.flag("star" + it.id) }.take(12).toList()
        }
    val heroSlides =
        remember(continuing, movies, shows) {
            listOfNotNull(
                continuing.firstOrNull(),
                movies.firstOrNull(),
                shows.firstOrNull(),
                movies.getOrNull(1),
            ).distinctBy { it.id }.take(4)
        }
    var heroSlideIdx by remember(heroSlides) { mutableIntStateOf(0) }
    val dadMode = p.flag("dadMode")
    LaunchedEffect(heroSlides.size, dadMode) {
        if (heroSlides.size > 1 && !dadMode) {
            while (isActive) {
                delay(9000)
                heroSlideIdx = (heroSlideIdx + 1) % heroSlides.size
            }
        }
    }
    val feature = heroSlides.getOrNull(heroSlideIdx) ?: heroSlides.firstOrNull()
    val collections =
        remember(catalog, p.revision) {
            buildFranchiseCollections(catalog, p.flag("cleanTitles", true))
        }
    val smartRows =
        remember(catalog) {
            val allMovies = catalog.filter { it.show.isBlank() && !it.live }
            val allShows = catalog.filter { it.show.isNotBlank() }.distinctBy { it.seriesKey }
            buildSmartRows(allMovies, allShows)
        }
    var openCollection by remember { mutableStateOf<Pair<String, List<Item>>?>(null) }
    openCollection?.let { (cTitle, cItems) ->
        Dialog(onDismissRequest = { openCollection = null }) {
            GlassCard(
                Modifier.fillMaxWidth().padding(6.dp),
                shape = roundLg,
                backgroundColor = Color(0xFF0E131D),
                hairline = true,
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        T("$cTitle Collection (${cItems.size})", 20, true, cream)
                        Chip("Close") { openCollection = null }
                    }
                    LazyColumn(
                        Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(cItems, key = { i, m -> "$i-${m.id}" }) { _, m ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .cinemaFocusable(
                                        shape = round,
                                        onClick = {
                                            openCollection = null
                                            openLibraryItem(m)
                                        },
                                    )
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(46.dp, 68.dp).clip(RoundedCornerShape(8.dp))) {
                                    LibraryArtwork(m, 2f / 3f, scrubbed(m).title)
                                }
                                Column(Modifier.weight(1f)) {
                                    T(scrubbed(m).title, 15, true, cream, lines = 1)
                                    m.releaseYear.takeIf { it > 0 }?.let {
                                        T(it.toString(), 12, false, textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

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
    val favoriteGame =
        remember(board, p.revision) {
            board.firstOrNull { g -> g.live && g.sides.any { p.flag("team:" + it.name) } }
        }
    val gameSpot =
        remember(now, favoriteGame) {
            favoriteGame?.let { m -> now.firstOrNull { verified(m, it) } }
        }
    val later = remember(listings, clock) { listings.filter { it.program.start > clock } }
    val tonight =
        remember(later) {
            later.filter {
                java.time.Instant.ofEpochMilli(it.program.start)
                    .atZone(java.time.ZoneId.systemDefault())
                    .hour >= 18
            }
        }
    val upcomingSpecials =
        remember(later, favIds) { highlights(later.filter { it.program.special }, favIds) }
    val todayFeaturedEvents =
        remember(specials, upcomingSpecials) {
            (specials + upcomingSpecials)
                .distinctBy { it.program.label.lowercase() to it.channel.id }
                .take(18)
        }
    val spot = gameSpot ?: specials.firstOrNull() ?: sports.firstOrNull()
    val columns = if (wide) 5 else if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
    val savedChunks = remember(saved, columns) { saved.chunked(columns) }
    val hPad = if (wide) 24.dp else 16.dp

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        if (savedOnly) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        T("PERSONAL LIBRARY", 12, true, amber)
                        T("My List", if (wide) 36 else 28, true)
                    }
                    if (!wide) B("‹  Home") { go(HOME_PAGE) }
                }
            }
            if (saved.isEmpty()) {
                item {
                    GlassCard(Modifier.fillMaxWidth(), hairline = true) {
                        Column(Modifier.padding(24.dp)) {
                            T("Your list is empty", 20, true)
                            Spacer(Modifier.height(6.dp))
                            T("Open any movie or TV show and tap + My List to build your cinema queue.", 16, false, textSecondary)
                            Spacer(Modifier.height(14.dp))
                            B("Browse Movies", true) { go(1) }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    savedChunks,
                    key = { i, chunk -> "$i-${chunk.joinToString("|") { it.id }}" },
                ) { _, chunk ->
                    Row(
                        Modifier.padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        chunk.forEach { item ->
                            val clean = scrubbed(item)
                            val qualityBadge = clean.badges.firstOrNull { it == "4K" || it == "UHD" || it == "HDR" }
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth()
                                        .cinemaFocusable(shape = round, onClick = { openLibraryItem(item) })
                                ) {
                                    LibraryArtwork(item, 2f / 3f, clean.title)
                                    Box(
                                        Modifier.align(Alignment.TopStart)
                                            .padding(8.dp)
                                            .size(28.dp)
                                            .cinemaFocusable(
                                                shape = androidx.compose.foundation.shape.CircleShape,
                                                showIdleBorder = true,
                                                backgroundColor = obsidian.copy(alpha = 0.72f),
                                                onClick = { libraryState.toggle(item, account) },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CinemaIcon("close", cream, 12.dp)
                                    }
                                    if (qualityBadge != null) {
                                        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                                            MicroBadge(qualityBadge, accent = true)
                                        }
                                    }
                                }
                                T(clean.title, 14, true, cream, lines = 1)
                            }
                        }
                        repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            return@LazyColumn
        }

        // 1. Full-Bleed Edge-to-Edge Hero Spotlight
        item {
            if (spot != null) {
                val chScrub = scrubbedChannel(spot.channel)
                val (_, nextProg) = schedule(spot.channel)
                LaunchedEffect(spot.channel.id) { heroAccent = amber }
                Box(
                    Modifier.fillMaxWidth()
                        .heightIn(min = if (wide) 380.dp else 320.dp)
                        .background(surfaceElevated)
                ) {
                    BroadcastArt(spot, Modifier.matchParentSize())
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to obsidian.copy(alpha = 0.86f),
                                    0.32f to obsidian.copy(alpha = 0.48f),
                                    0.58f to Color.Transparent,
                                    1.0f to Color.Transparent,
                                )
                            )
                    )
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to obsidian.copy(alpha = 0.30f),
                                    0.20f to Color.Transparent,
                                    0.65f to Color.Transparent,
                                    0.88f to obsidian.copy(alpha = 0.72f),
                                    1.0f to obsidian,
                                )
                            )
                    )
                    Column(
                        Modifier.align(Alignment.BottomStart)
                            .fillMaxWidth(if (wide) 0.68f else 1f)
                            .padding(start = hPad, end = hPad, top = overlayTopInset, bottom = 26.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MicroBadge("LIVE", live = true)
                            T(chScrub.title, 15, true, cream.copy(alpha = 0.85f), lines = 1)
                            chScrub.badges.take(2).forEach { MicroBadge(it, accent = true) }
                        }
                        T(spot.program.label, if (wide) 42 else 28, true, cream, lines = 2)
                        if (nextProg != "—") {
                            T("Up next · $nextProg", 15, false, textSecondary, lines = 1)
                        }
                        H {
                            B("▶  Watch Live", true) { tune(spot.channel) }
                            if (continuing.isNotEmpty()) {
                                val contScrub = scrubbed(continuing.first())
                                B("▶  Resume ${contScrub.title}") { watch(continuing.first()) }
                            }
                        }
                    }
                }
            } else if (feature != null) {
                Crossfade(
                    targetState = feature,
                    animationSpec = tween(durationMillis = 550),
                    label = "HomeHeroCrossfade",
                ) { slideItem ->
                    val resume = p.progress(slideItem) > 0 && slideItem.url.isNotBlank()
                    val clean = scrubbed(slideItem)
                    val ratingStr = formatRating(slideItem.rating)
                    val heroBmp = artworkBitmap(slideItem, 1280)
                    val portraitHero = isPortraitBitmap(heroBmp)
                    LaunchedEffect(heroBmp) {
                        heroAccent = extractDominantAccent(heroBmp)
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            .heightIn(min = if (wide) 380.dp else 320.dp)
                            .background(surfaceElevated)
                    ) {
                        if (heroBmp != null) {
                            val img = remember(heroBmp) { heroBmp.asImageBitmap() }
                            androidx.compose.foundation.Image(
                                img,
                                null,
                                Modifier.matchParentSize(),
                                contentScale = ContentScale.Crop,
                                alpha = if (portraitHero) 0.24f else 1f,
                            )
                        } else if (slideItem.local || slideItem.live) {
                            Art(slideItem, Modifier.matchParentSize(), Alignment.Center)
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
                                .padding(start = hPad, end = hPad, top = overlayTopInset, bottom = 26.dp),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column(
                                Modifier.weight(1f).widthIn(max = 620.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    T(
                                        if (resume) "CONTINUE WATCHING"
                                        else if (slideItem.show.isBlank()) "FEATURED MOVIE" else "FEATURED SERIES",
                                        12,
                                        true,
                                        cream.copy(alpha = 0.72f),
                                        lines = 1,
                                    )
                                    clean.badges.filter { it == "4K" || it == "UHD" || it == "HDR" }.take(2).forEach {
                                        MicroBadge(it, accent = true)
                                    }
                                }
                                T(clean.title, if (wide) 44 else 30, true, cream, lines = 2)
                                val metaParts =
                                    listOfNotNull(
                                        clean.subtitle.takeIf { it.isNotBlank() },
                                        slideItem.releaseYear.takeIf { it > 0 }?.toString(),
                                        slideItem.duration.takeIf { it.isNotBlank() },
                                        ratingStr.takeIf { it.isNotBlank() }?.let { "★ $it" },
                                    ).joinToString(" · ")
                                if (metaParts.isNotBlank()) {
                                    T(metaParts, 15, false, textSecondary, lines = 1)
                                }
                                if (resume && slideItem.show.isNotBlank()) {
                                    T(slideItem.label, 15, false, textSecondary, lines = 2)
                                } else if (slideItem.description.isNotBlank()) {
                                    T(slideItem.description, 15, false, textSecondary, lines = 2)
                                }
                                if (resume && p.ratio(slideItem) > 0f) {
                                    Box(Modifier.width(260.dp).padding(vertical = 2.dp)) { Bar(p.ratio(slideItem)) }
                                }
                                H {
                                    B(if (resume) "▶  Resume" else "▶  View Details", true) {
                                        if (resume) watch(slideItem) else openLibraryItem(slideItem)
                                    }
                                    if (resume) B("View Details") { openLibraryItem(slideItem) }
                                    SaveToList(slideItem)
                                }
                                if (heroSlides.size > 1 && !dadMode) {
                                    Row(
                                        Modifier.padding(top = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        heroSlides.forEachIndexed { idx, _ ->
                                            val active = idx == heroSlideIdx
                                            Box(
                                                Modifier.size(28.dp)
                                                    .cinemaFocusable(
                                                        shape = CircleShape,
                                                        selected = active,
                                                        onClick = { heroSlideIdx = idx },
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Box(
                                                    Modifier.size(if (active) 18.dp else 8.dp, 8.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (active) amber
                                                            else Color.White.copy(alpha = 0.28f)
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (wide && portraitHero) {
                                Box(
                                    Modifier.height(256.dp)
                                        .aspectRatio(2f / 3f)
                                        .cinemaFocusable(shape = roundLg, onClick = { openLibraryItem(slideItem) })
                                ) {
                                    LibraryArtwork(slideItem, 2f / 3f, clean.title)
                                }
                            }
                        }
                    }
                }
            } else {
                GlassCard(
                    Modifier.fillMaxWidth().padding(start = hPad, end = hPad, top = overlayTopInset),
                    hairline = true,
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        T("What would you like to watch?", 24, true)
                        T("Browse your live channels, movies, and shows.", 16, false, textSecondary)
                        B("Browse Live TV", true) { go(0) }
                    }
                }
            }
        }

        if (dadMode) {
            item {
                Box(Modifier.padding(horizontal = hPad)) {
                    GlassCard(Modifier.fillMaxWidth(), shape = round, hairline = true) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                T("SIMPLE MODE", 11, true, amberHighlight)
                                T("Favorite Channels, Tonight’s Games & Continue Watching", 15, true, cream)
                            }
                            H {
                                B("Live TV") { go(0) }
                                B("Exit Simple Mode") { p.save("dadMode", false) }
                            }
                        }
                    }
                }
            }
            val dadFavs = if (favorites.isNotEmpty()) favorites else recent.ifEmpty { channels.take(8) }
            if (dadFavs.isNotEmpty()) {
                item {
                    Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        T("Favorite Channels", 24, true, cream)
                        LazyRow(
                            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            itemsIndexed(dadFavs, key = { i, ch -> "dad-$i-${ch.id}" }) { _, channel ->
                                val chScrub = scrubbedChannel(channel)
                                GlassCard(
                                    modifier = Modifier.width(240.dp),
                                    shape = roundLg,
                                    onClick = { tune(channel) },
                                ) {
                                    Row(
                                        Modifier.padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Logo(channel.artworkUrl, 40)
                                        T(chScrub.title, 17, true, cream, Modifier.weight(1f), lines = 2)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Box(Modifier.padding(horizontal = hPad)) { ScoreRow(board, now) } }
            if (continuing.isNotEmpty()) {
                item {
                    Box(Modifier.padding(horizontal = hPad)) {
                        HomeShelf("Continue Watching", continuing, wide, action = ::openLibraryItem)
                    }
                }
            }
            return@LazyColumn
        }

        // 2. Live Scores & Instant Tune Ribbon (immediately below Hero like Concept #1)
        item { Box(Modifier.padding(horizontal = hPad)) { ScoreRow(board, now) } }

        // 3. Recently Added Movies (2:3 Theatrical Posters)
        if (movies.isNotEmpty()) {
            item {
                Box(Modifier.padding(horizontal = hPad)) {
                    HomeShelf(
                        if (movies.first().addedAt > 0) "Recently Added Movies" else "Browse Movies",
                        movies,
                        wide,
                        onSeeAll = { go(1) },
                        action = ::openLibraryItem,
                    )
                }
            }
        }

        // 4. Recently Updated Shows (2:3 Theatrical Posters)
        if (shows.isNotEmpty()) {
            item {
                Box(Modifier.padding(horizontal = hPad)) {
                    HomeShelf(
                        if (shows.first().addedAt > 0) "Recently Updated Shows" else "Browse TV Shows",
                        shows,
                        wide,
                        onSeeAll = { go(2) },
                        action = ::openLibraryItem,
                    )
                }
            }
        }

        // 5. Jump Back In Strip (Last Watched Live + In-Progress VOD)
        if (recent.isNotEmpty() || continuing.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        T("Jump Back In", 22, true, cream)
                        T("Resume where you left off", 14, false, textMuted)
                    }
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(recent.take(3), key = { i, ch -> "$i-recent-${ch.id}" }) { _, ch ->
                            val chScrub = scrubbedChannel(ch)
                            val (nowProg, _) = schedule(ch)
                            GlassCard(
                                modifier = Modifier.width(if (wide) 290.dp else 250.dp),
                                shape = round,
                                onClick = { tune(ch) },
                            ) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        Modifier.size(56.dp, 44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(surfaceElevated),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Logo(ch.artworkUrl, 36)
                                        Box(Modifier.align(Alignment.TopStart).padding(4.dp)) {
                                            LivePulseDot(7.dp)
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            T(chScrub.title, 15, true, cream, Modifier.weight(1f, false), lines = 1)
                                            chScrub.badges.firstOrNull()?.let { MicroBadge(it, accent = true) }
                                        }
                                        val progLabel = if (nowProg == "No guide") "Live broadcast" else nowProg
                                        T(progLabel, 13, false, textSecondary, lines = 1)
                                    }
                                }
                            }
                        }
                        itemsIndexed(continuing.take(6), key = { i, m -> "$i-cont-${m.id}" }) { _, m ->
                            val clean = scrubbed(m)
                            GlassCard(
                                modifier = Modifier.width(if (wide) 290.dp else 250.dp),
                                shape = round,
                                onClick = { watch(m) },
                            ) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(Modifier.size(56.dp, 44.dp).clip(RoundedCornerShape(10.dp))) {
                                        LibraryArtwork(m, 1.27f, clean.title)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        T(clean.title, 15, true, cream, lines = 1)
                                        if (m.show.isNotBlank()) {
                                            T("S${m.season} · E${m.episode}", 12, false, textSecondary, lines = 1)
                                        }
                                        Bar(p.ratio(m))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Live & Today's Featured Events (VMAs, Awards, Concerts, Specials)
        if (todayFeaturedEvents.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LivePulseDot(8.dp, amber)
                        T("Live & Today's Featured Events", 20, true, cream)
                    }
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(todayFeaturedEvents, key = { i, a -> "$i-${a.channel.id}-${a.program.start}" }) { _, a ->
                            val isLiveNow = a.program.start <= clock && a.program.stop > clock
                            val chScrub = scrubbedChannel(a.channel)
                            GlassCard(
                                modifier = Modifier.width(if (wide) 316.dp else 280.dp),
                                shape = roundLg,
                                hairline = true,
                            ) {
                                Column(
                                    Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (a.channel.local || a.program.image != null) {
                                        BroadcastArt(a, Modifier.fillMaxWidth().height(98.dp).clip(round))
                                    }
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
                                            Logo(a.channel.artworkUrl, 24)
                                            T(chScrub.title, 13, true, amberHighlight, Modifier.weight(1f, false), lines = 1)
                                            chScrub.badges.firstOrNull()?.let { MicroBadge(it, accent = true) }
                                        }
                                        if (isLiveNow) {
                                            MicroBadge("LIVE", live = true)
                                        } else {
                                            MicroBadge("TODAY · ${localTime(a.program.start)}", accent = true)
                                        }
                                    }
                                    T(a.program.label, 17, true, cream, lines = 2)
                                    if (isLiveNow) {
                                        Bar(
                                            ((clock - a.program.start).toFloat() /
                                                    (a.program.stop - a.program.start).coerceAtLeast(1))
                                                .coerceIn(0f, 1f)
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier.weight(1f)
                                                .cinemaFocusable(
                                                    shape = pill,
                                                    selected = true,
                                                    backgroundColor = amber,
                                                    onClick = { tune(a.channel) },
                                                )
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            T("▶ Go to Channel", 13, true, obsidian, lines = 1)
                                        }
                                        if (!isLiveNow) {
                                            val evReminded =
                                                GameReminderManager.isReminded(
                                                    p,
                                                    a.program.label,
                                                    a.program.start,
                                                )
                                            Chip(
                                                if (evReminded) "✓ Reminded" else "Remind me",
                                                evReminded,
                                            ) {
                                                remind(
                                                    a.program.label,
                                                    a.channel.title,
                                                    a.program.start,
                                                    a.program.stop,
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
        }

        // 6. Favorite Channels
        if (favorites.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T("Favorite Channels", 22, true, cream)
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(favorites, key = { i, channel -> "$i-${channel.id}" }) { _, channel ->
                            val chScrub = scrubbedChannel(channel)
                            val (nowProg, _) = schedule(channel)
                            GlassCard(
                                modifier = Modifier.width(if (wide) 224.dp else 184.dp),
                                shape = round,
                                onClick = { tune(channel) },
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Logo(channel.artworkUrl, 34)
                                        chScrub.badges.firstOrNull()?.let { MicroBadge(it, accent = true) }
                                    }
                                    T(chScrub.title, 16, true, cream, lines = 1)
                                    T(
                                        if (nowProg == "No guide") "Live broadcast" else nowProg,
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

        // 7. Live Sports & Events
        if (sports.isNotEmpty()) {
            item {
                Box(Modifier.padding(horizontal = hPad)) {
                    EventRow(
                        "Trending Sports",
                        remember(sports, board) {
                            sports
                                .distinctBy { it.program.name }
                                .take(100)
                                .sortedByDescending { a -> board.any { it.live && verified(it, a) } }
                        },
                    )
                }
            }
        }
        if (specials.isNotEmpty()) item { Box(Modifier.padding(horizontal = hPad)) { EventRow("Trending Events", specials) } }
        if (later.isNotEmpty()) item { Box(Modifier.padding(horizontal = hPad)) { EventRow("Coming Up Today", later) } }
        if (tonight.isNotEmpty() && tonight.size != later.size) item { Box(Modifier.padding(horizontal = hPad)) { EventRow("Tonight", tonight) } }
        if (now.isNotEmpty()) item { Box(Modifier.padding(horizontal = hPad)) { EventRow("Live Now", now) } }
        if (saved.isNotEmpty()) item { Box(Modifier.padding(horizontal = hPad)) { HomeShelf("My List", saved, wide, action = ::openLibraryItem) } }
        if (collections.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T("Franchise Collections", 22, true, cream)
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(collections, key = { i, c -> "col-$i-${c.first}" }) { _, pair ->
                            val (title, items) = pair
                            GlassCard(
                                modifier = Modifier.width(240.dp),
                                shape = roundLg,
                                onClick = { openCollection = pair },
                            ) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(Modifier.size(52.dp, 76.dp).clip(RoundedCornerShape(8.dp))) {
                                        LibraryArtwork(items.first(), 2f / 3f, title)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        T(title, 16, true, cream, lines = 2)
                                        T("${items.size} Movies", 12, true, amberHighlight)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        smartRows.forEach { (rowTitle, rowItems) ->
            item {
                Box(Modifier.padding(horizontal = hPad)) {
                    HomeShelf(rowTitle, rowItems, wide, action = ::openLibraryItem)
                }
            }
        }
    }
}

@Composable
private fun Main.HomeShelf(
    title: String,
    entries: List<Item>,
    wide: Boolean,
    onSeeAll: (() -> Unit)? = null,
    action: (Item) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T(title, 20, true, cream)
            if (onSeeAll != null) Chip("See All ›", onClick = onSeeAll)
        }
        LazyRow(
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val cleanOn = p.flag("cleanTitles", true)
            itemsIndexed(entries, key = { i, m -> "$i-${m.id}" }) { _, m ->
                val clean = remember(m.id, cleanOn) { scrubbed(m) }
                val cardWidth = if (wide) 156.dp else 132.dp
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
                    Modifier.width(cardWidth),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .cinemaFocusable(shape = round, onClick = { action(m) })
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
        }
    }
}
