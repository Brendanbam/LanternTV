package tv.lantern

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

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

// Limit expensive concurrent transformations on lower-memory tablets. Replacing
// the snapshot immediately detaches its old state so stale results cannot reappear.
@OptIn(ExperimentalCoroutinesApi::class)
private val libraryWorkers = Dispatchers.Default.limitedParallelism(2)

internal suspend fun <T> computeLibraryResult(build: () -> T): T =
    withContext(libraryWorkers) { build() }

@Composable
internal fun <T : Any> libraryResult(vararg keys: Any?, delayMs: Long = 0L, build: () -> T): T? {
    val result = remember(*keys) { mutableStateOf<T?>(null, referentialEqualityPolicy()) }
    LaunchedEffect(result) {
        if (delayMs > 0) delay(delayMs)
        result.value = computeLibraryResult(build)
    }
    return result.value
}

// Keep only the small display rows, never a second sorted copy of the whole library.
internal class HomeShelves(
    val movies: List<Item>,
    val shows: List<Item>,
    val smart: List<Pair<String, List<Item>>>,
)

internal fun buildHomeShelves(catalog: List<Item>): HomeShelves {
    val movies = filterAndSortLibraryItems(catalog.filter { it.show.isBlank() && !it.live }, "", "All", 3, false)
    val shows = filterAndSortLibraryItems(catalog.filter { it.show.isNotBlank() }, "", "All", 3, true)
    return HomeShelves(movies.take(14), shows.take(14), buildSmartRows(movies, shows))
}

// Keep one snapshot above tab navigation. Personal rows and playback progress
// remain live. A new provider list or title preference creates new lazy values.
internal class HomeCatalog(val items: List<Item>, clean: Boolean) {
    val shelves = lazy { buildHomeShelves(items) }
    val franchises = lazy { buildFranchiseCollections(items, clean) }
}

@Composable
internal fun Main.rememberHomeCatalog(): HomeCatalog {
    val items = p.catalog
    val clean = p.flag("cleanTitles", true)
    return remember(LibraryKey(items), clean) { HomeCatalog(items, clean) }
}

@Composable
private fun <T : Any> Lazy<T>.onWorker(): T? =
    if (isInitialized()) value else libraryResult(this) { value }

internal class HomeGuide(
    val current: List<Airing>,
    val later: List<Airing>,
    val tonight: List<Airing>,
    val liveSpecials: List<Airing>,
    val futureSpecials: List<Airing>,
)

internal fun splitHomeGuide(
    listings: List<Airing>,
    time: Long,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): HomeGuide {
    val current = ArrayList<Airing>()
    val later = ArrayList<Airing>()
    val tonight = ArrayList<Airing>()
    val liveSpecials = ArrayList<Airing>()
    val futureSpecials = ArrayList<Airing>()
    for (entry in listings) {
        val show = entry.program
        if (show.start > time) {
            later.add(entry)
            if (java.time.Instant.ofEpochMilli(show.start).atZone(zone).hour >= 18) tonight.add(entry)
            if (show.special) futureSpecials.add(entry)
        } else if (show.stop > time) {
            current.add(entry)
            if (show.special) liveSpecials.add(entry)
        }
    }
    return HomeGuide(current, later, tonight, liveSpecials, futureSpecials)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Main.OpenHome(
    savedOnly: Boolean,
    wide: Boolean,
    overlayTopInset: Dp = 74.dp,
    snapshot: HomeCatalog = rememberHomeCatalog(),
) {
    val account = provider?.account
    val catalog = snapshot.items
    val source = LibraryKey(catalog)
    val live = channels
    val liveKey = LibraryKey(live)
    val prefsSnapshot = remember(p.revision) { p.prefs.all }
    val state = libraryState
    val personal = libraryResult(source, account, p.revision, savedOnly) {
        val history = if (savedOnly) emptyList() else state.continuing(catalog, account).distinctBy { it.id }
        history to state.bookmarks(catalog, account).distinctBy { it.id }
    }
    val continuing = personal?.first.orEmpty()
    val saved = personal?.second.orEmpty()
    val shelves = if (savedOnly) null else snapshot.shelves.onWorker()
    val movies = shelves?.movies.orEmpty()
    val shows = shelves?.shows.orEmpty()
    val favorites = if (savedOnly) emptyList() else libraryResult(liveKey, p.revision) {
        live.asSequence().filter { prefsSnapshot["star" + it.id] == true }.take(12).toList()
    }.orEmpty()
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
    var openCollection by remember { mutableStateOf<Pair<String, List<Item>>?>(null) }
    val openCollectionVisible = openCollection != null
    val homeScroll = rememberLazyListState()
    val heroVisible by remember(homeScroll) { derivedStateOf { homeScroll.firstVisibleItemIndex == 0 } }
    LaunchedEffect(heroSlides, heroVisible, p.foreground, searchOpen, sheet, openCollectionVisible) {
        if (heroSlides.size > 1 && heroVisible && p.foreground && !searchOpen && sheet.isBlank() && !openCollectionVisible) {
            while (isActive) {
                delay(9000)
                heroSlideIdx = (heroSlideIdx + 1) % heroSlides.size
            }
        }
    }
    val feature = heroSlides.getOrNull(heroSlideIdx) ?: heroSlides.firstOrNull()
    val collections = if (savedOnly) emptyList() else snapshot.franchises.onWorker().orEmpty()
    val recommendations = remember(movies, shows, continuing, saved) {
        moreLikeThese((movies + shows), continuing + saved)
    }
    val smartRows = shelves?.smart.orEmpty()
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
                    val uniqueCollectionItems = remember(cItems) { cItems.distinctBy { it.id } }
                    LazyColumn(
                        Modifier.heightIn(max = 380.dp),
                        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            uniqueCollectionItems,
                            key = { it.id },
                            contentType = { "collectionItem" },
                        ) { m ->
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
    val guideSnapshot = programs
    val time = clock
    val guideRows = if (savedOnly) null else libraryResult(liveKey, LibraryKey(guideSnapshot), time / 60000) {
        splitHomeGuide(events(live, guideSnapshot, time), time)
    }
    val now = guideRows?.current.orEmpty()
    val later = guideRows?.later.orEmpty()
    val tonight = guideRows?.tonight.orEmpty()
    val sports = libraryResult(now, board) {
        val games = now.asSequence().filter { it.sport }.distinctBy { it.program.name }.take(100)
        val (liveGames, rest) = games.partition { a -> board.any { it.live && verified(it, a) } }
        liveGames + rest
    }.orEmpty()
    val favIds = remember(favorites) { favorites.map { it.id }.toSet() }
    val featured = if (guideRows == null) null else libraryResult(guideRows, favIds) {
        highlights(guideRows.liveSpecials, favIds) to highlights(guideRows.futureSpecials, favIds)
    }
    val specials = featured?.first.orEmpty()
    val upcomingSpecials = featured?.second.orEmpty()
    val recent =
        if (savedOnly) emptyList() else libraryResult(liveKey, p.text("recentChannels")) { recentChannels(prefsSnapshot["recentChannels"] as? String ?: "", live) }.orEmpty()
    val favoriteGame =
        remember(board, p.revision) {
            board.firstOrNull { g -> g.live && g.sides.any { p.flag("team:" + it.name) } }
        }
    val gameSpot = if (favoriteGame == null || guideRows == null) null else
        libraryResult(guideRows, favoriteGame) {
            now.asSequence().filter { verified(favoriteGame, it) }.take(1).toList()
        }?.firstOrNull()
    val todayFeaturedEvents =
        remember(specials, upcomingSpecials) {
            (specials + upcomingSpecials)
                .distinctBy { it.program.label.lowercase() to it.channel.id }
                .distinctBy { "${it.channel.id}|${it.program.start}|${it.program.label}" }
                .take(18)
        }
    val spot = gameSpot ?: if (feature == null) specials.firstOrNull() ?: sports.firstOrNull() else null
    val columns = if (wide) 5 else if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
    val savedChunks = remember(saved, columns) { saved.chunked(columns) }
    val picks =
        remember(favorites, recent, liveKey) {
            favorites.ifEmpty { recent.ifEmpty { channels.take(8) } }.distinctBy { it.id }
        }
    val uniqueCollections = remember(collections) { collections.distinctBy { it.first } }
    val hPad = if (wide) 24.dp else 16.dp

    LazyColumn(
        Modifier.fillMaxSize(),
        state = homeScroll,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        if (savedOnly) {
            item(key = "mylist-header", contentType = "header") {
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
            if (personal == null) {
                item { T("Loading saved titles…", 16, false, muted) }
            } else if (saved.isEmpty()) {
                item(key = "mylist-empty", contentType = "empty") {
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
                items(
                    savedChunks,
                    key = { chunk -> "saved-${chunk.firstOrNull()?.id ?: ""}" },
                    contentType = { "savedRow" },
                ) { chunk ->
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
                                            .size(48.dp)
                                            .semantics { contentDescription = "Remove ${clean.title} from My List" }
                                            .cinemaFocusable(
                                                shape = androidx.compose.foundation.shape.CircleShape,
                                                showIdleBorder = true,
                                                backgroundColor = obsidian.copy(alpha = 0.72f),
                                                onClick = { libraryState.toggle(item, account) },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CinemaIcon("close", cream, 18.dp)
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
        item(key = "home-hero", contentType = "hero") {
            val stageAllowed = wide || LocalConfiguration.current.screenWidthDp >= 600
            val heroCanvas = Color(0xFF05070B)
            val heroMinHeight = if (wide) 354.dp else 316.dp
            val heroTopPad = overlayTopInset + if (wide) 8.dp else 4.dp
            if (spot != null) {
                val chScrub = scrubbedChannel(spot.channel)
                val (_, nextProg) = schedule(spot.channel)
                val spotDuration = spot.program.stop - spot.program.start
                val spotProgress =
                    if (spotDuration > 0L) {
                        ((clock - spot.program.start).toFloat() / spotDuration.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                LaunchedEffect(spot.channel.id) { heroAccent = amber }
                Box(
                    Modifier.fillMaxWidth()
                        .heightIn(min = heroMinHeight)
                        .background(heroCanvas)
                ) {
                    BroadcastArt(spot, Modifier.matchParentSize())
                    HeroBackdropScrim(portrait = false, wide = wide)
                    Column(
                        Modifier.align(Alignment.BottomStart)
                            .fillMaxWidth(if (wide) 0.68f else 1f)
                            .padding(start = hPad, end = hPad, top = heroTopPad, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            LiveStatusPill()
                            T(chScrub.title, 15, true, cream.copy(alpha = 0.90f), lines = 1)
                            chScrub.badges.take(2).forEach { MicroBadge(it, accent = true) }
                        }
                        HeroHeadline(spot.program.label, wide = wide)
                        if (nextProg != "—") {
                            T("Up next · $nextProg", 15, false, cream.copy(alpha = 0.78f), lines = 1)
                        }
                        Box(Modifier.width(260.dp)) {
                            GlowingProgressBar(spotProgress, height = 5.dp)
                        }
                        FlowRow(
                            horizontalArrangement = gap,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HeroPrimaryButton("▶  Watch Live") { tune(spot.channel) }
                            if (continuing.isNotEmpty()) {
                                val contScrub = scrubbed(continuing.first())
                                HeroGlassButton("▶  Resume ${contScrub.title}") {
                                    watch(continuing.first())
                                }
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
                    val heroBmp = artworkBitmap(slideItem, 1280)?.takeIf { !it.isRecycled }
                    val portraitHero = isPortraitBitmap(heroBmp)
                    val showStage = portraitHero && stageAllowed
                    val resumeRatio =
                        if (resume) p.ratio(slideItem).let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
                        else 0f
                    val savedInList = libraryState.saved(slideItem, account)
                    LaunchedEffect(heroBmp) {
                        heroAccent = extractDominantAccent(heroBmp)
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            .heightIn(min = heroMinHeight)
                            .background(heroCanvas)
                    ) {
                        if (heroBmp != null) {
                            val img = remember(heroBmp) { if (heroBmp.isRecycled) null else heroBmp.asImageBitmap() }
                            if (img != null) {
                                androidx.compose.foundation.Image(
                                    img,
                                    null,
                                    Modifier.matchParentSize(),
                                    contentScale = ContentScale.Crop,
                                    alpha = if (portraitHero) 0.28f else 1f,
                                )
                            }
                        } else if ((slideItem.local || slideItem.live) && slideItem.art != 0) {
                            Art(slideItem, Modifier.matchParentSize(), Alignment.Center)
                        }
                        HeroBackdropScrim(portrait = portraitHero, wide = wide)
                        Row(
                            Modifier.align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(start = hPad, end = hPad, top = heroTopPad, bottom = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column(
                                Modifier.weight(1f).widthIn(max = 640.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        Modifier.clip(pill)
                                            .background(Color(0xA6080E18))
                                            .background(amber.copy(alpha = 0.16f))
                                            .border(0.75.dp, amber.copy(alpha = 0.45f), pill)
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text =
                                                if (resume) "CONTINUE WATCHING"
                                                else if (slideItem.show.isBlank()) "FEATURED MOVIE"
                                                else "FEATURED SERIES",
                                            color = amberHighlight,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.9.sp,
                                            maxLines = 1,
                                        )
                                    }
                                    clean.badges
                                        .filter { it == "4K" || it == "UHD" || it == "HDR" }
                                        .take(2)
                                        .forEach { MicroBadge(it, accent = true) }
                                }
                                HeroHeadline(clean.title, wide = wide)
                                val metaParts =
                                    listOfNotNull(
                                        clean.subtitle.takeIf { it.isNotBlank() },
                                        slideItem.releaseYear.takeIf { it > 0 }?.toString(),
                                        slideItem.duration.takeIf { it.isNotBlank() },
                                        ratingStr.takeIf { it.isNotBlank() }?.let { "★ $it" },
                                    ).joinToString(" · ")
                                if (metaParts.isNotBlank()) {
                                    T(metaParts, 15, false, cream.copy(alpha = 0.78f), lines = 1)
                                }
                                if (resume && slideItem.show.isNotBlank()) {
                                    T(slideItem.label, 15, false, cream.copy(alpha = 0.84f), lines = 2)
                                } else if (slideItem.description.isNotBlank()) {
                                    T(
                                        slideItem.description,
                                        15,
                                        false,
                                        cream.copy(alpha = 0.82f),
                                        lines = 2,
                                    )
                                }
                                if (resumeRatio > 0f) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.padding(top = 2.dp),
                                    ) {
                                        Box(Modifier.width(if (wide) 260.dp else 180.dp)) {
                                            GlowingProgressBar(resumeRatio, height = 5.dp)
                                        }
                                        val durationMs = p.prefs.getLong("d" + slideItem.id, 0L)
                                        val leftMs = durationMs - p.progress(slideItem)
                                        val statusLabel =
                                            if (leftMs > 0L) "${(leftMs + 59999L) / 60000L}m left"
                                            else "${(resumeRatio * 100f).toInt().coerceIn(1, 99)}% watched"
                                        T(statusLabel, 13, true, amberHighlight, lines = 1)
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                FlowRow(
                                    horizontalArrangement = gap,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val playable = slideItem.url.isNotBlank() && slideItem.show.isBlank()
                                    HeroPrimaryButton(
                                        when {
                                            resume -> "▶  Resume"
                                            playable -> "▶  Watch Now"
                                            else -> "View Details"
                                        }
                                    ) {
                                        if (resume || playable) watch(slideItem)
                                        else openLibraryItem(slideItem)
                                    }
                                    if (resume || playable) {
                                        HeroGlassButton("Details") { openLibraryItem(slideItem) }
                                    }
                                    HeroGlassButton(
                                        label = if (savedInList) "✓  In My List" else "+  My List",
                                        active = savedInList,
                                    ) {
                                        libraryState.toggle(slideItem, account)
                                        p.notice =
                                            if (savedInList) "Removed from My List"
                                            else "Added to My List"
                                    }
                                }
                                if (heroSlides.size > 1) {
                                    HeroCarouselDots(
                                        count = heroSlides.size,
                                        activeIndex = heroSlideIdx,
                                        onSelect = { heroSlideIdx = it },
                                    )
                                }
                            }
                            if (showStage) {
                                val stageHeight = if (wide) 272.dp else 208.dp
                                Box(
                                    Modifier.height(stageHeight)
                                        .aspectRatio(2f / 3f)
                                        .drawBehind {
                                            val outline = roundLg.createOutline(size, layoutDirection, this)
                                            drawOutline(
                                                outline = outline,
                                                color = Color.Black.copy(alpha = 0.38f),
                                                style = Stroke(width = 10.dp.toPx()),
                                            )
                                        }
                                        .cinemaFocusable(
                                            shape = roundLg,
                                            showIdleBorder = true,
                                            backgroundColor = Color(0xFF0C111C),
                                            onClick = { openLibraryItem(slideItem) },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (heroBmp != null) {
                                        val posterImg =
                                            remember(heroBmp) {
                                                if (heroBmp.isRecycled) null else heroBmp.asImageBitmap()
                                            }
                                        if (posterImg != null) {
                                            androidx.compose.foundation.Image(
                                                posterImg,
                                                clean.title,
                                                Modifier.matchParentSize(),
                                                contentScale = ContentScale.Fit,
                                            )
                                        }
                                    } else {
                                        LibraryArtwork(slideItem, 2f / 3f, clean.title)
                                    }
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
                        HeroPrimaryButton("Browse Live TV") { go(0) }
                    }
                }
            }
        }

        if (continuing.isNotEmpty()) item(key = "home-continue", contentType = "continueShelf") {
            Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T("Continue Watching", 23, true, cream)
                    T(
                        "${continuing.size} ${if (continuing.size == 1) "title" else "titles"}",
                        13,
                        false,
                        textSecondary,
                        lines = 1,
                    )
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val tile = if (wide) (maxWidth - 42.dp) / 4 else 252.dp
                    val cleanOn = (prefsSnapshot["cleanTitles"] as? Boolean) ?: true
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(
                            continuing,
                            key = { m -> "resume-${m.id}" },
                            contentType = { "continueCard" },
                        ) { m ->
                            val clean = remember(m.id, m.title, m.show, m.releaseYear, cleanOn) { scrubbed(m) }
                            val progMs = (prefsSnapshot["p" + m.id] as? Long) ?: 0L
                            val durationMs = (prefsSnapshot["d" + m.id] as? Long) ?: 0L
                            val isDone = (prefsSnapshot["done" + m.id] as? Boolean) == true
                            val ratio = if (isDone) 1f else m.watchedFraction(progMs, durationMs)
                            val leftMs = durationMs - progMs
                            val timeBadge =
                                when {
                                    leftMs > 0L -> "${(leftMs + 59999L) / 60000L}m left"
                                    ratio > 0f -> "${(ratio * 100f).toInt().coerceIn(1, 99)}%"
                                    else -> "Resume"
                                }
                            val titleText =
                                if (m.show.isBlank()) clean.title else m.displayShow
                            val subtitleText =
                                if (m.show.isNotBlank()) {
                                    "S${m.season} · E${m.episode} — ${clean.title}"
                                } else {
                                    clean.subtitle.ifBlank { m.genre }
                                }
                            Box(
                                Modifier.width(tile)
                                    .aspectRatio(16f / 9f)
                                    .cinemaFocusable(
                                        shape = round,
                                        showIdleBorder = true,
                                        backgroundColor = surfaceElevated,
                                        onClick = { watch(m) },
                                    )
                            ) {
                                LibraryArtwork(m, 16f / 9f, clean.title)
                                Box(
                                    Modifier.matchParentSize()
                                        .background(
                                            Brush.verticalGradient(
                                                0.0f to obsidian.copy(alpha = 0.22f),
                                                0.35f to Color.Transparent,
                                                0.60f to obsidian.copy(alpha = 0.72f),
                                                0.84f to Color(0xEB060A12),
                                                1.0f to Color(0xFA05070B),
                                            )
                                        )
                                )
                                Box(
                                    Modifier.align(Alignment.TopStart)
                                        .padding(10.dp)
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xB80B101B))
                                        .border(0.75.dp, glassBorder, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Canvas(Modifier.size(11.dp)) {
                                        val tri = Path().apply {
                                            moveTo(size.width * 0.22f, size.height * 0.12f)
                                            lineTo(size.width * 0.88f, size.height * 0.50f)
                                            lineTo(size.width * 0.22f, size.height * 0.88f)
                                            close()
                                        }
                                        drawPath(tri, amberHighlight)
                                    }
                                }
                                Box(
                                    Modifier.align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .clip(pill)
                                        .background(Color(0xBA0B101B))
                                        .border(0.75.dp, glassBorder, pill)
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = timeBadge,
                                        color = cream,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                                Column(
                                    Modifier.align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    T(titleText, 16, true, cream, lines = 1)
                                    if (subtitleText.isNotBlank()) {
                                        T(subtitleText, 13, false, cream.copy(alpha = 0.78f), lines = 1)
                                    }
                                    if (ratio > 0f) GlowingProgressBar(ratio, height = 5.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (picks.isNotEmpty()) item(key = "home-picks", contentType = "channelShelf") {
            val shelfTitle =
                when {
                    favorites.isNotEmpty() -> "Favorite Channels"
                    recent.isNotEmpty() -> "Recent Channels"
                    else -> "Live Right Now"
                }
            Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LivePulseDot(8.dp, liveRed)
                        T(shelfTitle, 23, true, cream)
                    }
                    Chip("See All ›") { go(0) }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val tile = if (wide) ((maxWidth - 46.dp) / 4).coerceAtLeast(248.dp) else 252.dp
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(
                            picks,
                            key = { ch -> "network-${ch.id}" },
                            contentType = { "channelCard" },
                        ) { ch ->
                            val chScrub = scrubbedChannel(ch)
                            val activeProgram =
                                now.firstOrNull { it.channel.id == ch.id }?.program
                                    ?: if (!ch.local)
                                        programs[ch.channel]?.firstOrNull {
                                            clock >= it.start && clock < it.stop
                                        }
                                    else null
                            val scheduleInfo = schedule(ch)
                            val currentShow =
                                activeProgram?.label
                                    ?: scheduleInfo.first.let {
                                        if (it == "No guide") "Live broadcast" else it
                                    }
                            val epgProgress =
                                activeProgram?.let { prog ->
                                    val dur = prog.stop - prog.start
                                    if (dur > 0L) {
                                        ((clock - prog.start).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                }
                            val remainingLabel =
                                activeProgram?.let { prog ->
                                    val left = prog.stop - clock
                                    if (left > 0L) "${(left + 59999L) / 60000L}m left" else null
                                } ?: scheduleInfo.second.takeIf { it != "—" }?.let { "Next · $it" }

                            GlassCard(
                                modifier = Modifier.width(tile),
                                shape = roundLg,
                                backgroundColor = Color(0xD90E1420),
                                hairline = true,
                                onClick = { tune(ch) },
                            ) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color(0x12FFFFFF), Color.Transparent)
                                            )
                                        )
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(11.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ChannelLogoBadge(ch = ch, cleanTitle = chScrub.title)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            chScrub.badges.firstOrNull()?.let {
                                                MicroBadge(it, accent = true)
                                            }
                                            LiveStatusPill()
                                        }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        T(chScrub.title, 18, true, cream, lines = 1)
                                        T(
                                            currentShow,
                                            14,
                                            false,
                                            cream.copy(alpha = 0.80f),
                                            lines = 1,
                                        )
                                    }
                                    if (epgProgress != null) {
                                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            GlowingProgressBar(epgProgress, height = 4.dp)
                                            if (remainingLabel != null) {
                                                T(remainingLabel, 12, false, textSecondary, lines = 1)
                                            }
                                        }
                                    } else {
                                        T(
                                            remainingLabel ?: "On air now",
                                            12,
                                            false,
                                            textSecondary,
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

        // Scores follow the two quick access rows.
        item(key = "home-scores", contentType = "scoreRow") { Box(Modifier.padding(horizontal = hPad)) { ScoreRow(board, now) } }

        if (recommendations.isNotEmpty()) item(key = "home-foryou", contentType = "posterShelf") {
            Box(Modifier.padding(horizontal = hPad)) {
                HomeShelf("For You", recommendations, wide, action = ::openLibraryItem)
            }
        }

        // 3. Recently Added Movies (2:3 Theatrical Posters)
        if (movies.isNotEmpty()) {
            item(key = "home-movies", contentType = "posterShelf") {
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
            item(key = "home-shows", contentType = "posterShelf") {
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

        // 3. Live & Today's Featured Events (VMAs, Awards, Concerts, Specials)
        if (todayFeaturedEvents.isNotEmpty()) {
            item(key = "home-featured-events", contentType = "featuredEventShelf") {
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
                        items(
                            todayFeaturedEvents,
                            key = { a -> "feat-${a.channel.id}|${a.program.start}|${a.program.label}" },
                            contentType = { "featuredEventCard" },
                        ) { a ->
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
                                        val evDur = a.program.stop - a.program.start
                                        Bar(
                                            if (evDur > 0L) {
                                                ((clock - a.program.start).toFloat() / evDur.toFloat())
                                                    .coerceIn(0f, 1f)
                                            } else 0f
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier.weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .cinemaFocusable(
                                                    shape = pill,
                                                    selected = true,
                                                    backgroundColor = amber,
                                                    onClick = { tune(a.channel) },
                                                )
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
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

        // 7. Live Sports & Events
        if (sports.isNotEmpty()) {
            item(key = "home-sports", contentType = "eventShelf") {
                Box(Modifier.padding(horizontal = hPad)) {
                    EventRow(
                        "Trending Sports",
                        sports,
                    )
                }
            }
        }
        if (specials.isNotEmpty()) item(key = "home-specials", contentType = "eventShelf") { Box(Modifier.padding(horizontal = hPad)) { EventRow("Trending Events", specials) } }
        if (later.isNotEmpty()) item(key = "home-later", contentType = "eventShelf") { Box(Modifier.padding(horizontal = hPad)) { EventRow("Coming Up Today", later) } }
        if (tonight.isNotEmpty() && tonight.size != later.size) item(key = "home-tonight", contentType = "eventShelf") { Box(Modifier.padding(horizontal = hPad)) { EventRow("Tonight", tonight) } }
        if (now.isNotEmpty()) item(key = "home-livenow", contentType = "eventShelf") { Box(Modifier.padding(horizontal = hPad)) { EventRow("Live Now", now) } }
        if (saved.isNotEmpty()) item(key = "home-saved", contentType = "posterShelf") { Box(Modifier.padding(horizontal = hPad)) { HomeShelf("My List", saved, wide, action = ::openLibraryItem) } }
        if (uniqueCollections.isNotEmpty()) {
            item(key = "home-collections", contentType = "collectionShelf") {
                Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T("Franchise Collections", 22, true, cream)
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(
                            uniqueCollections,
                            key = { c -> "col-${c.first}" },
                            contentType = { "collectionCard" },
                        ) { pair ->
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
                                        items.firstOrNull()?.let { firstItem ->
                                            LibraryArtwork(firstItem, 2f / 3f, title)
                                        }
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
        smartRows.distinctBy { it.first }.forEach { (rowTitle, rowItems) ->
            item(key = "smart-$rowTitle", contentType = "posterShelf") {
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
    val uniqueEntries = remember(entries) { entries.distinctBy { it.id } }
    val scroll = rememberLazyListState()
    LaunchedEffect(scroll, uniqueEntries) {
        if (uniqueEntries.isEmpty()) return@LaunchedEffect
        snapshotFlow { scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisible ->
                val safeStart = (if (lastVisible >= 0) lastVisible + 1 else 0).coerceIn(0, uniqueEntries.size)
                val safeEnd = (safeStart + 8).coerceIn(safeStart, uniqueEntries.size)
                if (safeStart < safeEnd) {
                    ArtworkCache.prefetch(
                        uniqueEntries.subList(safeStart, safeEnd),
                        maxDim = 360,
                        scope = this,
                    )
                }
            }
    }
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
            state = scroll,
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val cleanOn = p.flag("cleanTitles", true)
            items(
                uniqueEntries,
                key = { it.id },
                contentType = { "posterCard" },
            ) { m ->
                val clean = remember(m.id, m.title, m.show, m.releaseYear, cleanOn) { scrubbed(m) }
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

@Composable
private fun BoxScope.HeroBackdropScrim(portrait: Boolean, wide: Boolean) {
    Box(
        Modifier.matchParentSize()
            .background(
                Brush.horizontalGradient(
                    0.0f to Color(0xF505070B),
                    0.28f to obsidian.copy(alpha = if (portrait) 0.90f else 0.84f),
                    0.52f to obsidian.copy(alpha = if (portrait || !wide) 0.58f else 0.42f),
                    0.74f to if (portrait || !wide) obsidian.copy(alpha = 0.34f) else Color.Transparent,
                    1.0f to if (portrait || !wide) obsidian.copy(alpha = 0.48f) else Color.Transparent,
                )
            )
    )
    Box(
        Modifier.matchParentSize()
            .background(
                Brush.verticalGradient(
                    0.0f to obsidian.copy(alpha = 0.72f),
                    0.16f to obsidian.copy(alpha = 0.26f),
                    0.34f to Color.Transparent,
                    0.56f to obsidian.copy(alpha = 0.18f),
                    0.80f to obsidian.copy(alpha = 0.78f),
                    1.0f to obsidian,
                )
            )
    )
}

@Composable
private fun HeroHeadline(title: String, wide: Boolean) {
    Text(
        text = title,
        color = cream,
        fontSize = if (wide) 50.sp else 30.sp,
        lineHeight = if (wide) 54.sp else 34.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style =
            TextStyle(
                letterSpacing = (-0.6).sp,
                shadow = Shadow(Color.Black.copy(alpha = 0.70f), Offset(0f, 3f), 14f),
            ),
    )
}

@Composable
private fun HeroPrimaryButton(label: String, onClick: () -> Unit) {
    val compact = LocalConfiguration.current.screenWidthDp < 600
    Box(
        Modifier.defaultMinSize(minHeight = 48.dp)
            .drawBehind {
                val outline = round.createOutline(size, layoutDirection, this)
                drawOutline(
                    outline = outline,
                    color = amber.copy(alpha = 0.22f),
                    style = Stroke(width = 6.dp.toPx()),
                )
            }
            .cinemaFocusable(
                shape = round,
                backgroundColor = Color(0xFFF5A623),
                onClick = onClick,
            )
            .background(
                Brush.verticalGradient(
                    listOf(amberHighlight.copy(alpha = 0.36f), Color.Transparent)
                ),
                round,
            )
            .padding(horizontal = if (compact) 16.dp else 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(label, 15, true, obsidian, lines = 1)
    }
}

@Composable
private fun HeroGlassButton(label: String, active: Boolean = false, onClick: () -> Unit) {
    val compact = LocalConfiguration.current.screenWidthDp < 600
    Box(
        Modifier.defaultMinSize(minHeight = 48.dp)
            .cinemaFocusable(
                shape = round,
                selected = active,
                showIdleBorder = true,
                backgroundColor = if (active) Color(0xCC162133) else Color(0xB80E1420),
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 14.dp else 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(label, 15, true, if (active) amberHighlight else cream, lines = 1)
    }
}

@Composable
private fun HeroCarouselDots(count: Int, activeIndex: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.padding(top = 4.dp)
            .clip(pill)
            .background(Color(0x88090D16))
            .border(0.75.dp, glassBorder, pill)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(count) { idx ->
            val active = idx == activeIndex
            val dotWidth by
                animateDpAsState(
                    targetValue = if (active) 22.dp else 6.dp,
                    animationSpec = tween(durationMillis = 220),
                    label = "HeroDotWidth",
                )
            Box(
                Modifier.size(48.dp)
                    .semantics {
                        contentDescription = "Featured title ${idx + 1} of $count"
                        selected = active
                    }
                    .cinemaFocusable(shape = CircleShape, onClick = { onSelect(idx) }),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(width = dotWidth, height = 6.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) amberHighlight else Color.White.copy(alpha = 0.34f)
                        )
                )
            }
        }
    }
}

@Composable
private fun GlowingProgressBar(value: Float, height: Dp = 5.dp, modifier: Modifier = Modifier) {
    val frac = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                if (frac > 0f) {
                    val glowPadY = 3.dp.toPx()
                    val glowPadX = 2.dp.toPx()
                    val barW = size.width * frac
                    drawRoundRect(
                        color = amber.copy(alpha = 0.34f),
                        topLeft = Offset(-glowPadX, -glowPadY),
                        size = Size((barW + glowPadX * 2f).coerceAtMost(size.width + glowPadX), size.height + glowPadY * 2f),
                        cornerRadius = CornerRadius(999f, 999f),
                    )
                }
            }
            .clip(pill)
            .background(Color.White.copy(alpha = 0.18f))
    ) {
        if (frac > 0f) {
            Box(
                Modifier.fillMaxHeight()
                    .fillMaxWidth(frac)
                    .clip(pill)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFFF5A623), amberHighlight)
                        )
                    )
            )
        }
    }
}

@Composable
private fun LiveStatusPill() {
    Row(
        Modifier.clip(pill)
            .background(Color(0x2EEF4444))
            .border(0.75.dp, liveRed.copy(alpha = 0.50f), pill)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        LivePulseDot(6.dp, liveRed)
        Text(
            text = "LIVE",
            color = Color(0xFFFFB4B4),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChannelLogoBadge(ch: Item, cleanTitle: String) {
    val badgeShape = RoundedCornerShape(12.dp)
    if (!ch.artworkUrl.isNullOrBlank()) {
        Box(
            Modifier.size(44.dp)
                .clip(badgeShape)
                .background(Color(0xFF131B2B))
                .border(0.75.dp, glassBorder, badgeShape),
            contentAlignment = Alignment.Center,
        ) {
            Logo(ch.artworkUrl, 34)
        }
    } else {
        val seed = kotlin.math.abs(ch.id.hashCode()) % 4
        val palette =
            when (seed) {
                0 -> listOf(Color(0xFF92400E), Color(0xFF1E293B))
                1 -> listOf(Color(0xFF075985), Color(0xFF0F172A))
                2 -> listOf(Color(0xFF4C1D95), Color(0xFF1E1B4B))
                else -> listOf(Color(0xFF065F46), Color(0xFF0F172A))
            }
        Box(
            Modifier.size(44.dp)
                .clip(badgeShape)
                .background(Brush.linearGradient(palette))
                .border(0.75.dp, Color.White.copy(alpha = 0.22f), badgeShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = channelMonogram(cleanTitle),
                color = cream,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp,
                maxLines = 1,
            )
        }
    }
}

private fun channelMonogram(title: String): String {
    val words = title.trim().split(Regex("""\s+""")).filter { it.any(Char::isLetterOrDigit) }
    return when {
        words.size >= 2 ->
            "${words[0].first { it.isLetterOrDigit() }}${words[1].first { it.isLetterOrDigit() }}"
        words.size == 1 ->
            words[0].filter { it.isLetterOrDigit() }.take(2).ifEmpty { "TV" }
        else -> "TV"
    }.uppercase()
}
