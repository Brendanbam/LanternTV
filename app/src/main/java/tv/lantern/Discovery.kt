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

private val finderTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("EEE h:mm a")

@Composable
fun BroadcastArt(entry: Airing, mod: Modifier) {
    Box(mod.background(obsidian), contentAlignment = Alignment.CenterEnd) {
        val url = entry.program.image
        val initial = remember(url) { ArtworkCache.peek(url, 480) }
        val image by
            key(url) {
                produceState(initial, url) {
                    val cur = value
                    if ((cur == null || cur.isRecycled) && url != null) {
                        value = ArtworkCache.load(url, 480)?.takeIf { !it.isRecycled }
                    }
                }
            }
        val art = image?.takeIf { !it.isRecycled }
        when {
            art != null -> {
                val img = remember(art) { if (art.isRecycled) null else art.asImageBitmap() }
                if (img != null) {
                    Image(
                        img,
                        null,
                        Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            entry.channel.local && entry.channel.art != 0 -> Art(entry.channel, Modifier.matchParentSize())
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
                .distinctBy { it.seriesKey.ifBlank { it.id } }
                .take(50)
                .map { Hit(it) }
    }
    return results
}

@Composable
fun Main.Finder(close: () -> Unit) {
    var query by remember { mutableStateOf(searchInitialQuery) }
    var scope by remember { mutableStateOf("All") }
    var actor by remember { mutableStateOf(searchInitialQuery) }
    var retry by remember { mutableIntStateOf(0) }
    val actorMode = actor.isNotBlank() && query == actor
    val apiKey = p.text("tmdbApiKey")
    val credits by key(actor, retry, apiKey) {
        produceState<Credits?>(null) {
            if (actorMode) {
                val person = actor
                val cacheKey = person.trim().lowercase() + "|" + apiKey.isNotBlank()
                val results = creditCache[cacheKey] ?: withContext(Dispatchers.IO) { lookupCredits(person, apiKey) }
                if (!results.incomplete && results.titles.isNotEmpty()) creditCache[cacheKey] = results
                value = results
            }
        }
    }
    val prior = actorLibrary
    val cached = vodDetailsCache.toMap()
    fun changeQuery(value: String) {
        actor = ""
        query = value
    }
    DisposableEffect(Unit) { onDispose { searchInitialQuery = "" } }
    val list = channels
    val guide = programs
    val catalog = p.catalog
    val now = clock
    val matchingGames =
        remember(query, scope, liveMatches, actorMode) {
            if (actorMode || query.isBlank() || (scope != "All" && scope != "Sports")) emptyList()
            else
                liveMatches.filter { m ->
                    m.name.contains(query, true) ||
                        m.league.contains(query, true) ||
                        m.sides.any { it.name.contains(query, true) || it.short.contains(query, true) }
                }.take(8)
        }
    val liveAirings by
        produceState(emptyList<Airing>(), list, guide, now / 60000, matchingGames.isNotEmpty()) {
            if (matchingGames.isEmpty()) value = emptyList()
            else {
                value =
                    withContext(Dispatchers.Default) {
                        events(list, guide, now).filter { it.program.start <= now && it.program.stop > now }
                    }
            }
        }
    val sportsIndex by
        produceState<SportsChannelIndex?>(null, list, liveAirings, matchingGames.isNotEmpty()) {
            if (matchingGames.isEmpty()) value = null
            else {
                value =
                    withContext(Dispatchers.Default) {
                        SportsChannelIndex(list, liveAirings)
                    }
            }
        }
    var gameChannelPick by remember { mutableStateOf<Pair<Match, GameChannelBinding>?>(null) }
    gameChannelPick?.let { (m, binding) ->
        PickChannel(
            title = m.name,
            options = binding.channels,
            subtitle = m.networks.joinToString(" / "),
            emptyMessage =
                if (m.networks.isNotEmpty())
                    "No ${m.networks.joinToString(" / ")} channels found in your playlist."
                else "No exact channel match found for this game.",
            onBrowseAll = {
                close()
                go(SPORTS_PAGE)
            },
            feedLabels = binding.feedLabels,
            suggestedOptions = binding.suggestedChannels,
            onTune = { ch ->
                close()
                tune(ch)
            },
        ) { gameChannelPick = null }
    }
    val hits by
        key(query, scope) {
            produceState<List<Hit>?>(null, list, guide, catalog, now / 60000, credits, actorMode, prior, cached) {
                if (query.isNotBlank()) {
                    if (!actorMode) delay(200)
                    value =
                        withContext(Dispatchers.Default) {
                            if (scope == "Sports") emptyList()
                            else {
                                val base = if (actorMode) emptyList() else searchLibrary(query, list, guide, catalog, now, scope)
                                val extra = if (scope == "All" || scope == "Movies" || scope == "TV Shows") {
                                    val library = if (actorMode && prior.isNotEmpty()) catalog + prior.values.flatten() else catalog
                                    castMatches(query, library, cached, credits?.titles.orEmpty(), scope, actorMode).map { Hit(it) }
                                } else emptyList()
                                (base + extra).distinctBy { it.item.id to it.program?.start }
                            }
                        }
                }
            }
        }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(obsidian.copy(alpha = 0.88f))
                .systemBarsPadding()
                .imePadding()
                .padding(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) 8.dp else 24.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            GlassCard(
                Modifier.fillMaxWidth().widthIn(max = 820.dp).fillMaxHeight(),
                shape = roundLg,
                backgroundColor = glassSurface,
                hairline = true,
            ) {
                Column(
                    Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
                        CinemaSearchBar(
                            value = query,
                            onValueChange = ::changeQuery,
                            placeholder = "Search movies, shows, actors, channels, or teams…",
                            modifier = Modifier.weight(1f),
                        )
                        Chip(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) "Voice" else "🎤 Voice") { launchVoiceSearch { spoken -> changeQuery(spoken) } }
                        Chip("Close") { close() }
                    }
                    H {
                        val filters = if (actorMode) listOf("All", "Movies", "TV Shows")
                        else listOf("All", "Channels", "Sports", "Programs", "Movies", "TV Shows")
                        if (!actorMode && query.trim().length in 2..100 && !query.contains("://")) {
                            Chip("Find actor") { scope = "All"; actor = query }
                        }
                        filters.forEach { f ->
                            Chip(f, scope == f) { scope = f }
                        }
                    }
                    if (actorMode) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
                            T(when {
                                credits == null || hits == null -> "Looking up credits…"
                                credits?.incomplete == true -> "Some credits couldn’t load. Showing available matches."
                                else -> "In your loaded library · ${hits?.size ?: 0} matches"
                            }, 15, false, textSecondary, Modifier.weight(1f))
                            if (credits?.incomplete == true) Chip("Retry") { retry++ }
                            Chip("Exit actor search") { actor = ""; scope = "All" }
                        }
                    }
                    if (query.isBlank())
                        T("Search your guide, live games, actors, and loaded movie and TV categories.", 16, false, textSecondary)
                    else if (hits == null && matchingGames.isEmpty()) Skeleton()
                    else if (hits.isNullOrEmpty() && matchingGames.isEmpty())
                        if (actorMode && credits == null) Skeleton()
                        else T(if (actorMode) "No matching credits in the loaded categories. Try another category."
                            else "No matches. Try fewer words or load another category.", 16, false, textSecondary)
                    else
                        key(query, scope) {
                            val uniqueGames =
                                remember(matchingGames) {
                                    matchingGames.distinctBy { "${it.league}|${it.eventId}|${it.name}|${it.start}" }
                                }
                            val uniqueHits =
                                remember(hits) {
                                    hits.orEmpty().distinctBy { h ->
                                        "hit-${if (h.program != null) "p" else "i"}-${h.item.id}|${h.program?.start ?: 0L}|${h.program?.label.orEmpty()}"
                                    }
                                }
                            LazyColumn(
                                contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(
                                    uniqueGames,
                                    key = { m -> "gm-${m.league}|${m.eventId}|${m.name}|${m.start}" },
                                    contentType = { "searchGame" },
                                ) { m ->
                                    val binding = remember(sportsIndex, m) { sportsIndex?.bind(m) }
                                    GlassCard(
                                        Modifier.fillMaxWidth(),
                                        shape = round,
                                        selected = m.live,
                                        onClick = {
                                            if (binding != null) {
                                                when {
                                                    binding.feedOptions.size == 1 -> {
                                                        close()
                                                        tune(binding.feedOptions.first().channel)
                                                    }
                                                    binding.feedOptions.isNotEmpty() || binding.suggestedChannels.isNotEmpty() -> {
                                                        gameChannelPick = m to binding
                                                    }
                                                    else -> {
                                                        close()
                                                        go(SPORTS_PAGE)
                                                    }
                                                }
                                            } else {
                                                close()
                                                val ch = matchGameChannels(m, liveAirings, channels).firstOrNull()
                                                if (ch != null) tune(ch) else go(SPORTS_PAGE)
                                            }
                                        },
                                    ) {
                                        Row(
                                            Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                T("${m.league} · ${m.name}", 15, true, cream, lines = 1)
                                                T(
                                                    listOfNotNull(m.detail, m.networks.joinToString(" / ").takeIf { it.isNotBlank() }).joinToString(" · "),
                                                    13,
                                                    false,
                                                    amberHighlight,
                                                    lines = 1,
                                                )
                                            }
                                            val badgeText =
                                                when {
                                                    binding != null && binding.feedOptions.size > 1 -> "${binding.feedOptions.size} FEEDS"
                                                    binding?.primaryChannel != null && m.live -> "▶ WATCH LIVE"
                                                    m.live -> "LIVE GAME"
                                                    else -> "UPCOMING"
                                                }
                                            MicroBadge(badgeText, live = m.live, accent = !m.live || binding?.primaryChannel != null)
                                        }
                                    }
                                }
                                items(
                                    uniqueHits,
                                    key = { h ->
                                        "hit-${if (h.program != null) "p" else "i"}-${h.item.id}|${h.program?.start ?: 0L}|${h.program?.label.orEmpty()}"
                                    },
                                    contentType = { h -> if (h.program != null) "searchProgram" else "searchItem" },
                                ) { hit ->
                                    val ch = hit.item
                                    val pr = hit.program
                                    val upcoming = pr != null && pr.start > now
                                    val chScrub = if (ch.live) scrubbedChannel(ch) else scrubbed(ch)
                                    GlassCard(
                                        Modifier.fillMaxWidth(),
                                        shape = round,
                                        onClick = {
                                            if (pr != null && pr.start > now)
                                                remind(pr.label, ch.title, pr.start, pr.stop)
                                            else {
                                                close()
                                                if (ch.live) tune(ch) else openLibraryItem(ch)
                                            }
                                        },
                                    ) {
                                        Row(
                                            Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = gap,
                                        ) {
                                            Logo(pr?.image ?: ch.artworkUrl, 52)
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    T(
                                                        pr?.label ?: chScrub.title,
                                                        17,
                                                        true,
                                                        cream,
                                                        Modifier.weight(1f, false),
                                                        lines = 2,
                                                    )
                                                    if (pr == null) {
                                                        chScrub.badges.take(2).forEach { MicroBadge(it, accent = it == "4K" || it == "UHD") }
                                                    }
                                                }
                                                val sub =
                                                    when {
                                                        pr != null ->
                                                            chScrub.title +
                                                                "  ·  " +
                                                                java.time.Instant.ofEpochMilli(pr.start)
                                                                    .atZone(java.time.ZoneId.systemDefault())
                                                                    .format(finderTimeFormatter)
                                                        ch.live -> schedule(ch).first.let { if (it == "No guide") "Live broadcast" else it }
                                                        ch.show.isNotBlank() -> "TV Show"
                                                        else -> "Movie"
                                                    }
                                                T(sub, 14, false, textSecondary, lines = 2)
                                            }
                                            val reminded = upcoming && GameReminderManager.isReminded(p, pr!!.label, pr.start)
                                            MicroBadge(
                                                when {
                                                    reminded -> "✓ Reminded"
                                                    upcoming -> "Remind me"
                                                    ch.live -> "▶ Live"
                                                    else -> "Details"
                                                },
                                                accent = true,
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

@Composable
fun Main.Surf(close: () -> Unit) {
    var mode by remember { mutableStateOf("Recent") }
    val liveGames = remember(liveMatches) { liveMatches.filter { it.live } }
    val liveAirings by
        produceState(emptyList<Airing>(), channels, programs, clock / 60000, mode, liveGames.isNotEmpty()) {
            if (mode != "Live Games" || liveGames.isEmpty()) value = emptyList()
            else {
                val list = channels
                val guide = programs
                val time = clock
                value =
                    withContext(Dispatchers.Default) {
                        events(list, guide, time).filter { it.program.start <= time && it.program.stop > time }
                    }
            }
        }
    val sportsIndex by
        produceState<SportsChannelIndex?>(null, channels, liveAirings, mode, liveGames.isNotEmpty()) {
            if (mode != "Live Games" || liveGames.isEmpty()) value = null
            else {
                val list = channels
                val airings = liveAirings
                value = withContext(Dispatchers.Default) { SportsChannelIndex(list, airings) }
            }
        }
    var gameChannelPick by remember { mutableStateOf<Pair<Match, GameChannelBinding>?>(null) }
    gameChannelPick?.let { (g, binding) ->
        PickChannel(
            title = g.name,
            options = binding.channels,
            subtitle = g.networks.joinToString(" / "),
            emptyMessage =
                if (g.networks.isNotEmpty())
                    "No ${g.networks.joinToString(" / ")} channels found in your playlist."
                else "No exact channel match found for this game.",
            onBrowseAll = {
                close()
                go(SPORTS_PAGE)
            },
            feedLabels = binding.feedLabels,
            suggestedOptions = binding.suggestedChannels,
            onTune = { ch ->
                close()
                tune(ch)
            },
        ) { gameChannelPick = null }
    }
    val rows =
        remember(mode, channels, p.revision) {
            when (mode) {
                "Favorites" -> channels.filter { p.flag("star" + it.id) }
                "Recent" -> recentChannels(p.text("recentChannels"), channels)
                "All" -> channels
                else -> emptyList()
            }.distinctBy { it.id }
        }
    GlassCard(
        Modifier.fillMaxWidth().padding(8.dp),
        shape = roundLg,
        backgroundColor = glassSurface,
        hairline = true,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = gap) {
            H {
                Chip("Close") { close() }
                listOf("Recent", "Favorites", "Live Games", "All").forEach { f ->
                    Chip(f, f == mode) { mode = f }
                }
            }
            if (mode == "Live Games") {
                if (liveGames.isEmpty()) {
                    T("No live games right now.", 16, false, textSecondary)
                } else {
                    val uniqueLiveGames =
                        remember(liveGames) {
                            liveGames.distinctBy { "${it.league}|${it.eventId}|${it.name}|${it.start}" }
                        }
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            uniqueLiveGames,
                            key = { g -> "surf-g-${g.league}|${g.eventId}|${g.name}|${g.start}" },
                            contentType = { "surfGame" },
                        ) { g ->
                            val binding = remember(sportsIndex, g) { sportsIndex?.bind(g) }
                            GlassCard(
                                Modifier.width(268.dp),
                                shape = round,
                                onClick = {
                                    if (binding != null) {
                                        when {
                                            binding.feedOptions.size == 1 -> {
                                                close()
                                                tune(binding.feedOptions.first().channel)
                                            }
                                            binding.feedOptions.isNotEmpty() || binding.suggestedChannels.isNotEmpty() -> {
                                                gameChannelPick = g to binding
                                            }
                                            else -> {
                                                close()
                                                go(SPORTS_PAGE)
                                            }
                                        }
                                    } else {
                                        close()
                                        val ch = matchGameChannels(g, liveAirings, channels).firstOrNull()
                                        if (ch != null) tune(ch) else go(SPORTS_PAGE)
                                    }
                                },
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LivePulseDot(6.dp)
                                        T("${g.league} · ${g.detail}", 12, true, amberHighlight, lines = 1)
                                    }
                                    T(g.name, 15, true, cream, lines = 1)
                                    T(
                                        when {
                                            binding != null && binding.feedOptions.size > 1 ->
                                                "${binding.feedOptions.size} feeds · ${g.networks.joinToString(" / ").ifBlank { "Tap to choose" }}"
                                            binding?.primaryChannel != null ->
                                                "▶ Watch Live · ${g.networks.joinToString(" / ").ifBlank { scrubbedChannel(binding.primaryChannel).title }}"
                                            else -> g.networks.joinToString(" / ").ifBlank { "Tap to find channel" }
                                        },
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
            } else if (rows.isEmpty()) T("Star a channel or watch one to add it here.", 16, false, textSecondary)
            else
                key(mode) {
                    val scroll =
                        rememberLazyListState(
                            rows.indexOfFirst { it.id == p.current.id }.coerceAtLeast(0)
                        )
                    LazyRow(
                        state = scroll,
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                    items(
                        rows,
                        key = { ch -> "surf-ch-${ch.id}" },
                        contentType = { "surfChannel" },
                    ) { ch ->
                        val active = ch.id == p.current.id
                        val chScrub = scrubbedChannel(ch)
                        GlassCard(
                            Modifier.width(256.dp),
                            shape = round,
                            selected = active,
                            onClick = {
                                close()
                                if (!active) tune(ch)
                            },
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    T(chScrub.title, 16, true, if (active) amberHighlight else cream, Modifier.weight(1f, false), lines = 1)
                                    chScrub.badges.firstOrNull()?.let { MicroBadge(it, accent = true) }
                                }
                                val info = schedule(ch)
                                T(if (info.first == "No guide") "Live broadcast" else info.first, 15, true, cream, lines = 1)
                                if (info.second != "—") {
                                    T("Next · ${info.second}", 13, false, textSecondary, lines = 1)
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
fun Main.PickChannel(
    title: String,
    options: List<Item>,
    subtitle: String = "",
    emptyMessage: String = "No matching channels found for this broadcast.",
    onBrowseAll: (() -> Unit)? = null,
    feedLabels: Map<String, String> = emptyMap(),
    suggestedOptions: List<Item> = emptyList(),
    onTune: ((Item) -> Unit)? = null,
    close: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    val uniqueOptions = remember(options) { options.distinctBy { it.id } }
    val uniqueSuggested = remember(suggestedOptions) { suggestedOptions.distinctBy { it.id } }
    val showingSuggestions = uniqueOptions.isEmpty() && uniqueSuggested.isNotEmpty()

    fun tuneChannel(ch: Item) {
        close()
        if (onTune != null) onTune(ch) else tune(ch)
    }

    Dialog(onDismissRequest = close) {
        GlassCard(
            Modifier.fillMaxWidth().padding(4.dp),
            shape = roundLg,
            backgroundColor = surfaceElevated,
            hairline = true,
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

                if (uniqueOptions.isNotEmpty()) {
                    CinemaSearchBar(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = "Filter matching channels",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val filtered =
                        remember(uniqueOptions, q, feedLabels) {
                            if (q.isBlank()) uniqueOptions
                            else {
                                uniqueOptions.filter { ch ->
                                    ch.title.contains(q, true) ||
                                        feedLabels[ch.id]?.contains(q, true) == true
                                }
                            }
                        }
                    if (filtered.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            T("No matching feeds for \"$q\".", 14, false, textSecondary)
                            Chip("Clear Filter") { q = "" }
                        }
                    } else {
                        LazyColumn(
                            Modifier.heightIn(max = 380.dp),
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                filtered,
                                key = { ch -> "pick-${ch.id}" },
                                contentType = { "channelOption" },
                            ) { ch ->
                                val chScrub = scrubbedChannel(ch)
                                val info = schedule(ch)
                                val rawFeedLabel = feedLabels[ch.id].orEmpty()
                                val feedParts =
                                    remember(rawFeedLabel) {
                                        rawFeedLabel
                                            .split(" · ")
                                            .map { it.trim() }
                                            .filter { it.isNotEmpty() }
                                    }
                                val feedBadge =
                                    when {
                                        feedParts.size >= 2 -> feedParts[0]
                                        feedParts.size == 1 && feedParts[0].endsWith("Feed", ignoreCase = true) -> feedParts[0]
                                        else -> ""
                                    }
                                val networkBadge =
                                    when {
                                        feedParts.size >= 2 -> feedParts[1]
                                        feedParts.size == 1 && !feedParts[0].endsWith("Feed", ignoreCase = true) -> feedParts[0]
                                        else -> ""
                                    }
                                val extraBadges = if (feedParts.size > 2) feedParts.drop(2) else emptyList()

                                GlassCard(
                                    Modifier.fillMaxWidth(),
                                    shape = round,
                                    backgroundColor = glassSurface,
                                    hairline = true,
                                    onClick = { tuneChannel(ch) },
                                ) {
                                    Column(
                                        Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (feedBadge.isNotBlank() || networkBadge.isNotBlank() || chScrub.badges.isNotEmpty()) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                if (feedBadge.isNotBlank()) {
                                                    MicroBadge(feedBadge, accent = true)
                                                }
                                                if (networkBadge.isNotBlank()) {
                                                    MicroBadge(networkBadge)
                                                }
                                                extraBadges.forEach { extra ->
                                                    MicroBadge(extra)
                                                }
                                                chScrub.badges.take(2).forEach { badge ->
                                                    if (!badge.equals(networkBadge, true)) {
                                                        MicroBadge(badge, accent = badge == "4K" || badge == "UHD")
                                                    }
                                                }
                                                Spacer(Modifier.weight(1f))
                                                MicroBadge("▶ Tune", accent = true)
                                            }
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            T(
                                                chScrub.title,
                                                16,
                                                true,
                                                if (feedBadge.isBlank()) amberHighlight else cream,
                                                Modifier.weight(1f),
                                                lines = 1,
                                            )
                                            if (feedBadge.isBlank() && networkBadge.isBlank() && chScrub.badges.isEmpty()) {
                                                MicroBadge("▶ Tune", accent = true)
                                            }
                                        }
                                        T(
                                            if (info.first == "No guide") "Live broadcast" else info.first,
                                            14,
                                            false,
                                            textSecondary,
                                            lines = 1,
                                        )
                                        if (info.second != "—") {
                                            T("Next · ${info.second}", 13, false, textMuted, lines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (showingSuggestions) {
                    Box(
                        Modifier.fillMaxWidth()
                            .clip(round)
                            .background(glassLight)
                            .border(0.75.dp, glassBorder, round)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        T(emptyMessage, 13, false, textSecondary, lines = 2)
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            T("Suggested Sports Channels", 16, true, amberHighlight, lines = 1)
                            MicroBadge("${uniqueSuggested.size}", accent = true)
                        }
                        if (onBrowseAll != null) {
                            Chip("Browse Guide") {
                                close()
                                onBrowseAll()
                            }
                        }
                    }
                    CinemaSearchBar(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = "Filter suggested sports channels",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val filteredSuggested =
                        remember(uniqueSuggested, q) {
                            if (q.isBlank()) uniqueSuggested
                            else {
                                uniqueSuggested.filter { ch ->
                                    ch.title.contains(q, true) ||
                                        ch.now.contains(q, true) ||
                                        ch.genre.contains(q, true)
                                }
                            }
                        }
                    if (filteredSuggested.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            T("No suggested channels match \"$q\".", 14, false, textSecondary)
                            Chip("Clear Search") { q = "" }
                        }
                    } else {
                        LazyColumn(
                            Modifier.heightIn(max = 320.dp),
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                filteredSuggested,
                                key = { ch -> "sugg-${ch.id}" },
                                contentType = { "suggestedChannelOption" },
                            ) { ch ->
                                val chScrub = scrubbedChannel(ch)
                                val info = schedule(ch)
                                val brand = ChannelBrandCatalog.match(chScrub.title)
                                GlassCard(
                                    Modifier.fillMaxWidth(),
                                    shape = round,
                                    backgroundColor = glassSurface,
                                    hairline = true,
                                    onClick = { tuneChannel(ch) },
                                ) {
                                    Row(
                                        Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                T(chScrub.title, 16, true, cream, Modifier.weight(1f, false), lines = 1)
                                                if (brand != null) {
                                                    MicroBadge(brand.monogram, accent = true)
                                                }
                                                chScrub.badges.take(2).forEach { badge ->
                                                    MicroBadge(badge, accent = badge == "4K" || badge == "UHD")
                                                }
                                            }
                                            T(
                                                if (info.first == "No guide") ch.genre.ifBlank { "Live sports channel" } else info.first,
                                                13,
                                                false,
                                                textSecondary,
                                                lines = 1,
                                            )
                                            if (info.second != "—") {
                                                T("Next · ${info.second}", 12, false, textMuted, lines = 1)
                                            }
                                        }
                                        MicroBadge("▶ Tune", accent = true)
                                    }
                                }
                            }
                        }
                    }
                } else {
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
                }
            }
        }
    }
}
