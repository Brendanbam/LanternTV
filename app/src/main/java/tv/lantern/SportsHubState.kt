package tv.lantern

import androidx.compose.runtime.Immutable
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pre-computed, Compose-immutable UI state for a Sports Channels card so scrolling
 * never evaluates title cleaners, regexes, or favorite-team lookups on the main thread.
 */
@Immutable
data class SportsHubChannelCardState(
    val channel: Item,
    val cleaned: CleanedChannel,
    val nowNext: NowNextInfo,
    val matchup: ParsedSportsMatchup?,
    val isFavorite: Boolean,
    val brokenLogo: Boolean,
    val displayTitle: String = cleaned.displayTitle.ifBlank { channel.title },
    val subtitle: String =
        when {
            matchup != null -> "${matchup.awayTeam} at ${matchup.homeTeam}"
            nowNext.nowTitle == "No guide" -> "Live sports broadcast"
            else -> nowNext.nowTitle
        },
    val badge: String? = matchup?.league ?: cleaned.qualityBadges.firstOrNull(),
)

/**
 * Pre-computed, Compose-immutable UI state for a live/upcoming/final matchup card,
 * including matched broadcast channels and favorite/spotlight status.
 */
@Immutable
data class SportsHubMatchCardState(
    val match: Match,
    val key: String,
    val scoreKey: String,
    val isFavorite: Boolean,
    val networksLabel: String,
    val statusSubtitle: String,
    val exactChannels: List<Item>,
    val matchedChannels: List<Item>,
    val primaryChannel: Item?,
    val isReminded: Boolean,
    val awayLeading: Boolean,
    val homeLeading: Boolean,
    val tiedScore: Boolean,
)

/**
 * Complete off-main-thread snapshot consumed by the Sports Hub screen.
 */
@Immutable
data class SportsHubUiState(
    val isDemo: Boolean = false,
    val scoreNote: String = "Checking scores…",
    val isRefreshing: Boolean = false,
    val scoresHidden: Boolean = false,
    val selectedLeague: String = "All",
    val availableLeagues: List<String> = defaultSportsLeagueFilters,
    val leagueMatchCounts: Map<String, Int> = emptyMap(),
    val allMatches: List<SportsHubMatchCardState> = emptyList(),
    val filteredMatches: List<SportsHubMatchCardState> = emptyList(),
    val liveMatches: List<SportsHubMatchCardState> = emptyList(),
    val upcomingMatches: List<SportsHubMatchCardState> = emptyList(),
    val finalMatches: List<SportsHubMatchCardState> = emptyList(),
    val matchesByLeague: Map<String, List<SportsHubMatchCardState>> = emptyMap(),
    val favoriteLiveMatch: SportsHubMatchCardState? = null,
    val crunchTimeMatch: SportsHubMatchCardState? = null,
    val spotlightMatch: SportsHubMatchCardState? = null,
    val spotlightAiring: Airing? = null,
    val nowAirings: List<Airing> = emptyList(),
    val liveSportsAirings: List<Airing> = emptyList(),
    val upcomingSportsAirings: List<Airing> = emptyList(),
    val sportsChannels: List<SportsHubChannelCardState> = emptyList(),
    val favoriteSportsChannels: List<SportsHubChannelCardState> = emptyList(),
    val lastUpdatedMs: Long = 0L,
)

private val defaultSportsLeagueFilters: List<String> =
    listOf("All", "Live", "My Teams") + leagues.keys.toList()

private val hubSeparatorRegex = Regex("""^[#*=_\-\s]{3,}""")

private class SportsDataKey(
    val rawMatches: List<Match>,
    val channels: List<Item>,
    val programs: Map<String, List<Program>>,
    val clockMs: Long,
    val prefsSnapshot: Map<String, Any?>,
    val healthSweeper: ChannelHealthSweeper?,
    val mirrorHealth: MirrorHealth?,
    val generation: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SportsDataKey) return false
        return rawMatches === other.rawMatches &&
            channels === other.channels &&
            programs === other.programs &&
            clockMs == other.clockMs &&
            prefsSnapshot === other.prefsSnapshot &&
            healthSweeper === other.healthSweeper &&
            mirrorHealth === other.mirrorHealth &&
            generation == other.generation
    }

    override fun hashCode(): Int {
        var result = System.identityHashCode(rawMatches)
        result = 31 * result + System.identityHashCode(channels)
        result = 31 * result + System.identityHashCode(programs)
        result = 31 * result + clockMs.hashCode()
        result = 31 * result + System.identityHashCode(prefsSnapshot)
        result = 31 * result + (healthSweeper?.let(System::identityHashCode) ?: 0)
        result = 31 * result + (mirrorHealth?.let(System::identityHashCode) ?: 0)
        result = 31 * result + generation.hashCode()
        return result
    }
}

private class SportsHubInput(
    val rawMatches: List<Match> = emptyList(),
    val channels: List<Item> = emptyList(),
    val programs: Map<String, List<Program>> = emptyMap(),
    val clockMs: Long = 0L,
    val prefsSnapshot: Map<String, Any?> = emptyMap(),
    val healthSweeper: ChannelHealthSweeper? = null,
    val mirrorHealth: MirrorHealth? = null,
    val scoreNote: String = "Checking scores…",
    val selectedLeague: String = "All",
    val isRefreshing: Boolean = false,
    val generation: Long = 0L,
) {
    fun toDataKey(): SportsDataKey =
        SportsDataKey(
            rawMatches = rawMatches,
            channels = channels,
            programs = programs,
            clockMs = clockMs,
            prefsSnapshot = prefsSnapshot,
            healthSweeper = healthSweeper,
            mirrorHealth = mirrorHealth,
            generation = generation,
        )

    fun copyWith(
        rawMatches: List<Match> = this.rawMatches,
        channels: List<Item> = this.channels,
        programs: Map<String, List<Program>> = this.programs,
        clockMs: Long = this.clockMs,
        prefsSnapshot: Map<String, Any?> = this.prefsSnapshot,
        healthSweeper: ChannelHealthSweeper? = this.healthSweeper,
        mirrorHealth: MirrorHealth? = this.mirrorHealth,
        scoreNote: String = this.scoreNote,
        selectedLeague: String = this.selectedLeague,
        isRefreshing: Boolean = this.isRefreshing,
        generation: Long = this.generation,
    ): SportsHubInput =
        SportsHubInput(
            rawMatches = rawMatches,
            channels = channels,
            programs = programs,
            clockMs = clockMs,
            prefsSnapshot = prefsSnapshot,
            healthSweeper = healthSweeper,
            mirrorHealth = mirrorHealth,
            scoreNote = scoreNote,
            selectedLeague = selectedLeague,
            isRefreshing = isRefreshing,
            generation = generation,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SportsHubInput) return false
        return rawMatches === other.rawMatches &&
            channels === other.channels &&
            programs === other.programs &&
            clockMs == other.clockMs &&
            prefsSnapshot === other.prefsSnapshot &&
            healthSweeper === other.healthSweeper &&
            mirrorHealth === other.mirrorHealth &&
            scoreNote == other.scoreNote &&
            selectedLeague == other.selectedLeague &&
            isRefreshing == other.isRefreshing &&
            generation == other.generation
    }

    override fun hashCode(): Int {
        var result = System.identityHashCode(rawMatches)
        result = 31 * result + System.identityHashCode(channels)
        result = 31 * result + System.identityHashCode(programs)
        result = 31 * result + clockMs.hashCode()
        result = 31 * result + System.identityHashCode(prefsSnapshot)
        result = 31 * result + (healthSweeper?.let(System::identityHashCode) ?: 0)
        result = 31 * result + (mirrorHealth?.let(System::identityHashCode) ?: 0)
        result = 31 * result + scoreNote.hashCode()
        result = 31 * result + selectedLeague.hashCode()
        result = 31 * result + isRefreshing.hashCode()
        result = 31 * result + generation.hashCode()
        return result
    }
}

private class ComputedSportsData(
    val isDemo: Boolean,
    val scoresHidden: Boolean,
    val allMatches: List<SportsHubMatchCardState>,
    val matchesByLeague: Map<String, List<SportsHubMatchCardState>>,
    val leagueMatchCounts: Map<String, Int>,
    val favoriteLiveMatch: SportsHubMatchCardState?,
    val crunchTimeMatch: SportsHubMatchCardState?,
    val spotlightMatch: SportsHubMatchCardState?,
    val spotlightAiring: Airing?,
    val nowAirings: List<Airing>,
    val liveSportsAirings: List<Airing>,
    val upcomingSportsAirings: List<Airing>,
    val sportsChannels: List<SportsHubChannelCardState>,
    val favoriteSportsChannels: List<SportsHubChannelCardState>,
    val computedAtMs: Long,
)

/**
 * Conflated off-main-thread engine that pre-computes all Sports Hub matchup grouping,
 * favorite-team spotlight selection, league filtering, channel matching, and sports-channel
 * tagging on [Dispatchers.Default] so Compose scroll stays completely allocation- and regex-free.
 */
class SportsHubEngine(
    private val scope: CoroutineScope,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val inputFlow = MutableStateFlow(SportsHubInput())
    private val _uiState = MutableStateFlow(SportsHubUiState())
    val uiState: StateFlow<SportsHubUiState> = _uiState.asStateFlow()

    @Volatile
    private var cachedData: Pair<SportsDataKey, ComputedSportsData>? = null

    init {
        scope.launch {
            // MutableStateFlow is inherently conflated; collectLatest cancels stale mid-flight work.
            inputFlow.collectLatest { input ->
                val dataKey = input.toDataKey()
                val cached = cachedData
                val data =
                    if (cached != null && cached.first == dataKey) {
                        cached.second
                    } else {
                        withContext(computeDispatcher) {
                            computeSportsData(dataKey)
                        }.also { computed ->
                            cachedData = dataKey to computed
                        }
                    }
                val nextUi =
                    withContext(computeDispatcher) {
                        buildUiState(data, input)
                    }
                _uiState.value = nextUi
            }
        }
    }

    fun update(
        rawMatches: List<Match> = inputFlow.value.rawMatches,
        channels: List<Item> = inputFlow.value.channels,
        programs: Map<String, List<Program>> = inputFlow.value.programs,
        clockMs: Long = inputFlow.value.clockMs,
        prefsSnapshot: Map<String, Any?> = inputFlow.value.prefsSnapshot,
        healthSweeper: ChannelHealthSweeper? = inputFlow.value.healthSweeper,
        mirrorHealth: MirrorHealth? = inputFlow.value.mirrorHealth,
        scoreNote: String = inputFlow.value.scoreNote,
        selectedLeague: String? = null,
        isRefreshing: Boolean? = null,
    ) {
        inputFlow.update { current ->
            current.copyWith(
                rawMatches = rawMatches,
                channels = channels,
                programs = programs,
                clockMs = clockMs,
                prefsSnapshot = prefsSnapshot,
                healthSweeper = healthSweeper,
                mirrorHealth = mirrorHealth,
                scoreNote = scoreNote,
                selectedLeague = selectedLeague ?: current.selectedLeague,
                isRefreshing = isRefreshing ?: current.isRefreshing,
            )
        }
    }

    internal fun updateImmediate(
        rawMatches: List<Match> = inputFlow.value.rawMatches,
        channels: List<Item> = inputFlow.value.channels,
        programs: Map<String, List<Program>> = inputFlow.value.programs,
        clockMs: Long = inputFlow.value.clockMs,
        prefsSnapshot: Map<String, Any?> = inputFlow.value.prefsSnapshot,
        healthSweeper: ChannelHealthSweeper? = inputFlow.value.healthSweeper,
        mirrorHealth: MirrorHealth? = inputFlow.value.mirrorHealth,
        scoreNote: String = inputFlow.value.scoreNote,
        selectedLeague: String? = null,
        isRefreshing: Boolean? = null,
    ) {
        val nextInput =
            inputFlow.value.copyWith(
                rawMatches = rawMatches,
                channels = channels,
                programs = programs,
                clockMs = clockMs,
                prefsSnapshot = prefsSnapshot,
                healthSweeper = healthSweeper,
                mirrorHealth = mirrorHealth,
                scoreNote = scoreNote,
                selectedLeague = selectedLeague ?: inputFlow.value.selectedLeague,
                isRefreshing = isRefreshing ?: inputFlow.value.isRefreshing,
            )
        val dataKey = nextInput.toDataKey()
        val cached = cachedData
        val data =
            if (cached != null && cached.first == dataKey) {
                cached.second
            } else {
                computeSportsDataSync(dataKey).also { computed ->
                    cachedData = dataKey to computed
                }
            }
        inputFlow.value = nextInput
        _uiState.value = buildUiState(data, nextInput)
    }

    fun selectLeague(league: String) {
        val clean = league.ifBlank { "All" }
        var updated: SportsHubInput? = null
        inputFlow.update { current ->
            if (current.selectedLeague == clean) current
            else current.copyWith(selectedLeague = clean).also { updated = it }
        }
        val next = updated ?: return
        val cached = cachedData
        if (cached != null && cached.first == next.toDataKey()) {
            _uiState.value = buildUiState(cached.second, next)
        }
    }

    fun setRefreshing(refreshing: Boolean) {
        inputFlow.update { current ->
            if (current.isRefreshing == refreshing) current else current.copyWith(isRefreshing = refreshing)
        }
    }

    fun setScoreNote(note: String) {
        inputFlow.update { current ->
            if (current.scoreNote == note) current else current.copyWith(scoreNote = note)
        }
    }

    fun invalidate() {
        inputFlow.update { current -> current.copyWith(generation = current.generation + 1L) }
    }

    private suspend fun computeSportsData(key: SportsDataKey): ComputedSportsData =
        computeSportsDataSync(key) { coroutineContext.ensureActive() }

    private inline fun computeSportsDataSync(
        key: SportsDataKey,
        checkActive: () -> Unit = {},
    ): ComputedSportsData {
        checkActive()
        val nowMs = if (key.clockMs > 0L) key.clockMs else System.currentTimeMillis()
        val prefs = key.prefsSnapshot
        val demo = key.channels.firstOrNull()?.local == true
        val hidden = (prefs["hideScores"] as? Boolean) == true || (prefs["spoilerFree"] as? Boolean) == true
        val cleanTitles = (prefs["cleanTitles"] as? Boolean) ?: true

        val orderedChannels =
            key.healthSweeper?.filterAndOrderChannels(key.channels, key.mirrorHealth) ?: key.channels
        val validChannels =
            orderedChannels.filterNot { it.url.isBlank() || hubSeparatorRegex.containsMatchIn(it.title.trim()) }

        checkActive()

        val rawBoard =
            if (demo) {
                demoMatches(nowMs)
            } else {
                enrichAndRankSportsMatches(
                    espnMatches = key.rawMatches,
                    channels = orderedChannels,
                    programs = key.programs,
                    nowMs = nowMs,
                    prefs = prefs,
                )
            }

        checkActive()

        val listings = events(key.channels, key.programs, nowMs)
        val nowAirings = listings.filter { it.program.start <= nowMs && it.program.stop > nowMs }
        val rawLiveSports = nowAirings.filter { it.sport }
        val upcomingSportsAirings = listings.filter { it.program.start > nowMs && it.sport }

        checkActive()

        val uniqueBoard =
            rawBoard.distinctBy { "${it.league}|${it.eventId}|${it.name}|${it.start}" }
        val favByMatchKey = HashMap<String, Boolean>(uniqueBoard.size)
        for (m in uniqueBoard) {
            val mKey = "${m.league}|${m.eventId}|${m.name}|${m.start}"
            favByMatchKey[mKey] = isFavoriteMatch(m, prefs)
        }

        val rankedBoard =
            uniqueBoard.sortedWith(
                compareByDescending<Match> {
                    favByMatchKey["${it.league}|${it.eventId}|${it.name}|${it.start}"] == true
                }
                    .thenByDescending { it.live }
                    .thenByDescending { !hidden && it.close }
                    .thenBy { it.state == "post" }
                    .thenBy { it.start }
            )

        val liveSportsAirings =
            rawLiveSports
                .distinctBy { it.program.name }
                .take(60)
                .sortedByDescending { a -> rankedBoard.any { it.live && verified(it, a) } }

        val matchCards = ArrayList<SportsHubMatchCardState>(rankedBoard.size)
        val matchesByLeague = LinkedHashMap<String, MutableList<SportsHubMatchCardState>>()

        for (m in rankedBoard) {
            checkActive()
            val cardKey = "${m.league}|${m.eventId}|${m.name}|${m.start}"
            val scoreKey = "${m.league}|${m.eventId}|${m.name}"
            val isFav = favByMatchKey[cardKey] == true
            val networksLabel = m.networks.joinToString(" / ")

            val exactChannels =
                if (!m.live) emptyList()
                else
                    nowAirings
                        .filter {
                            verified(m, it) || (m.league == "Demo" && it.channel.title == "Sports One")
                        }
                        .map { it.channel }
                        .distinctBy { it.id }

            val matchedChannels =
                if (!m.live) emptyList()
                else matchGameChannels(m, nowAirings, validChannels)

            val primaryChannel =
                when {
                    exactChannels.size == 1 -> exactChannels.first()
                    matchedChannels.size == 1 -> matchedChannels.first()
                    else -> null
                }

            val statusSubtitle =
                if (m.state == "pre" && m.start > nowMs) {
                    val minutes = (m.start - nowMs + 59_999L) / 60_000L
                    val countdown =
                        when {
                            minutes < 60L -> "in ${minutes}m"
                            minutes % 60L == 0L -> "in ${minutes / 60L}h"
                            else -> "in ${minutes / 60L}h ${minutes % 60L}m"
                        }
                    "${m.detail} · $countdown"
                } else {
                    m.detail
                }

            val isReminded =
                m.state == "pre" &&
                    ((prefs[GameReminderManager.reminderKey(m.name, m.start)] as? Boolean) == true)

            val sideScores = m.sides.map { it.points.toIntOrNull() }
            val validScores = sideScores.filterNotNull()
            val maxSideScore = validScores.maxOrNull()
            val tiedScore = validScores.distinct().size <= 1
            val awayLeading =
                !tiedScore && maxSideScore != null && sideScores.getOrNull(0) == maxSideScore
            val homeLeading =
                !tiedScore && maxSideScore != null && sideScores.getOrNull(1) == maxSideScore

            val card =
                SportsHubMatchCardState(
                    match = m,
                    key = cardKey,
                    scoreKey = scoreKey,
                    isFavorite = isFav,
                    networksLabel = networksLabel,
                    statusSubtitle = statusSubtitle,
                    exactChannels = exactChannels,
                    matchedChannels = matchedChannels,
                    primaryChannel = primaryChannel,
                    isReminded = isReminded,
                    awayLeading = awayLeading,
                    homeLeading = homeLeading,
                    tiedScore = tiedScore,
                )
            matchCards.add(card)
            matchesByLeague.getOrPut(m.league) { ArrayList() }.add(card)
        }

        val counts = LinkedHashMap<String, Int>(matchesByLeague.size + 3)
        counts["All"] = matchCards.size
        counts["Live"] = matchCards.count { it.match.live }
        counts["My Teams"] = matchCards.count { it.isFavorite }
        for ((league, list) in matchesByLeague) {
            counts[league] = list.size
        }

        val favoriteLiveMatch =
            matchCards.firstOrNull {
                it.match.live && it.isFavorite && it.match.close && it.match.league != "Demo"
            } ?: matchCards.firstOrNull { it.match.live && it.isFavorite }

        val crunchTimeMatch =
            matchCards.firstOrNull {
                it.match.live && it.match.close && it.match.league != "Demo" && it.isFavorite
            } ?: matchCards.firstOrNull {
                it.match.live && it.match.close && it.match.league != "Demo"
            }

        val spotlightMatch =
            favoriteLiveMatch ?: crunchTimeMatch ?: matchCards.firstOrNull { it.match.live }

        val spotlightAiring =
            favoriteLiveMatch?.let { fav -> nowAirings.firstOrNull { verified(fav.match, it) } }
                ?: spotlightMatch?.let { sm -> nowAirings.firstOrNull { verified(sm.match, it) } }
                ?: liveSportsAirings.firstOrNull()

        checkActive()

        val rawSportsChannels =
            orderedChannels
                .filter { sportsPattern.containsMatchIn(it.genre + " " + it.title + " " + it.now) }
                .distinctBy { it.id }

        val channelCards =
            rawSportsChannels
                .map { ch ->
                    checkActive()
                    val programList = if (ch.local) emptyList() else key.programs[ch.channel].orEmpty()
                    val nowNext =
                        computeNowAndNext(
                            programs = programList,
                            nowMs = nowMs,
                            fallbackNow = ch.now.ifEmpty { "No guide" },
                            fallbackNext = ch.next.ifEmpty { "—" },
                        )
                    val nowTitle = if (nowNext.nowTitle == "No guide") ch.now else nowNext.nowTitle
                    val matchup =
                        parseSportsMatchup(
                            channelTitle = ch.title,
                            programTitle = nowTitle,
                            programDescription = ch.description,
                            channelCategory = ch.genre,
                        )
                    val isFav =
                        matchup != null &&
                            (matchup.isFavoriteMatch ||
                                isFavoriteTeam(matchup.awayTeam, matchup.league, prefs) ||
                                isFavoriteTeam(matchup.homeTeam, matchup.league, prefs))
                    val cleaned =
                        if (cleanTitles) ChannelCleaner.cleanChannel(ch)
                        else CleanedChannel(displayTitle = ch.title.trim())
                    val brokenLogo =
                        ch.artworkUrl.isNullOrBlank() ||
                            (key.healthSweeper?.isImageKnownBroken(ch.artworkUrl) == true)
                    SportsHubChannelCardState(
                        channel = ch,
                        cleaned = cleaned,
                        nowNext = nowNext,
                        matchup = matchup,
                        isFavorite = isFav,
                        brokenLogo = brokenLogo,
                    )
                }
                .sortedWith(
                    compareByDescending<SportsHubChannelCardState> { it.isFavorite }
                        .thenByDescending { it.matchup != null }
                )

        val favoriteSportsChannels = channelCards.filter { it.isFavorite }

        return ComputedSportsData(
            isDemo = demo,
            scoresHidden = hidden,
            allMatches = matchCards,
            matchesByLeague = matchesByLeague,
            leagueMatchCounts = counts,
            favoriteLiveMatch = favoriteLiveMatch,
            crunchTimeMatch = crunchTimeMatch,
            spotlightMatch = spotlightMatch,
            spotlightAiring = spotlightAiring,
            nowAirings = nowAirings,
            liveSportsAirings = liveSportsAirings,
            upcomingSportsAirings = upcomingSportsAirings,
            sportsChannels = channelCards,
            favoriteSportsChannels = favoriteSportsChannels,
            computedAtMs = nowMs,
        )
    }

    private fun buildUiState(data: ComputedSportsData, input: SportsHubInput): SportsHubUiState {
        val selected = input.selectedLeague.ifBlank { "All" }
        val filtered =
            when (selected) {
                "All" -> data.allMatches
                "Live" -> data.allMatches.filter { it.match.live }
                "My Teams" -> data.allMatches.filter { it.isFavorite }
                else -> data.matchesByLeague[selected].orEmpty()
            }
        val liveGroup = filtered.filter { it.match.live }
        val upcomingGroup = filtered.filter { it.match.state == "pre" }
        val finalGroup = filtered.filter { it.match.state == "post" }

        return SportsHubUiState(
            isDemo = data.isDemo,
            scoreNote = if (data.isDemo) "Sample scores" else input.scoreNote,
            isRefreshing = input.isRefreshing,
            scoresHidden = data.scoresHidden,
            selectedLeague = selected,
            availableLeagues = defaultSportsLeagueFilters,
            leagueMatchCounts = data.leagueMatchCounts,
            allMatches = data.allMatches,
            filteredMatches = filtered,
            liveMatches = liveGroup,
            upcomingMatches = upcomingGroup,
            finalMatches = finalGroup,
            matchesByLeague = data.matchesByLeague,
            favoriteLiveMatch = data.favoriteLiveMatch,
            crunchTimeMatch = data.crunchTimeMatch,
            spotlightMatch = data.spotlightMatch,
            spotlightAiring = data.spotlightAiring,
            nowAirings = data.nowAirings,
            liveSportsAirings = data.liveSportsAirings,
            upcomingSportsAirings = data.upcomingSportsAirings,
            sportsChannels = data.sportsChannels,
            favoriteSportsChannels = data.favoriteSportsChannels,
            lastUpdatedMs = data.computedAtMs,
        )
    }

    private fun demoMatches(nowMs: Long): List<Match> =
        listOf(
            Match(
                "Demo",
                "Sunday Football",
                listOf(Side("Harbor", "HAR", points = "24"), Side("Ridge", "RDG", points = "17")),
                "in",
                "Q3 · 8:42",
                nowMs,
                listOf("Sports One"),
            ),
            Match(
                "Demo",
                "Bay vs Coast",
                listOf(Side("Bay", "BAY", points = "3"), Side("Coast", "CST", points = "2")),
                "post",
                "Final",
                nowMs,
                emptyList(),
            ),
            Match(
                "Demo",
                "Valley vs City",
                listOf(Side("Valley", "VAL"), Side("City", "CTY")),
                "pre",
                localTime(nowMs + 7_200_000L),
                nowMs + 7_200_000L,
                listOf("Sports One"),
            ),
        )
}
