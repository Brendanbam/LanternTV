package tv.lantern

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class SportsHubOverhaulTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val controllers = mutableListOf<ActivityController<Main>>()

    private fun idle(ms: Long = 100L) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    private fun createInitializedMain(nowMs: Long): Main {
        val controller = Robolectric.buildActivity(Main::class.java).setup()
        controllers += controller
        val main = controller.get()
        repeat(40) {
            if (!main.initialized) {
                Thread.sleep(20)
                idle(50)
            }
        }
        assertTrue("Main activity did not finish initialization in time", main.initialized)
        main.clock = nowMs
        main.sportsReader = { _, _ -> JSONObject() }
        val today = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate()
        for (offset in 1L..6L) {
            main.scheduleCache[today.plusDays(offset)] = emptyList()
        }
        return main
    }

    @After
    fun tearDown() {
        controllers.forEach { ctrl ->
            runCatching { ctrl.pause().stop().destroy() }
        }
        controllers.clear()
        idle(50)
    }

    @Test
    fun messyIptvEspnPlusBroadcastTitlesParseCorrectly() {
        val title322 =
            "US (ESPN+ 322) | Hockey: Canadiens vs. Blue Jackets (Blue Jackets Broadcast...)"
        val title323 =
            "US (ESPN+ 323) | Hockey: Canadiens vs. Blue Jackets (Canadiens Broadcast...)"

        val parsed322 = parseSportsMatchup(channelTitle = title322, channelCategory = "US | Sports")
        assertNotNull("Expected ESPN+ 322 Canadiens vs Blue Jackets title to parse", parsed322)
        assertEquals("NHL", parsed322!!.league)
        assertEquals("Montreal Canadiens", parsed322.awayTeam)
        assertEquals("MTL", parsed322.awayAbbrev)
        assertTrue(
            "Expected homeTeam to identify Blue Jackets, was ${parsed322.homeTeam}",
            parsed322.homeTeam.contains("Blue Jackets", ignoreCase = true),
        )
        assertTrue(parsed322.isFavoriteMatch)
        assertTrue("Montreal Canadiens" in parsed322.matchedFavoriteTeams)

        val parsed323 = parseSportsMatchup(channelTitle = title323, channelCategory = "US | Sports")
        assertNotNull("Expected ESPN+ 323 Canadiens vs Blue Jackets title to parse", parsed323)
        assertEquals("NHL", parsed323!!.league)
        assertEquals("Montreal Canadiens", parsed323.awayTeam)
        assertEquals("MTL", parsed323.awayAbbrev)
        assertTrue(
            "Expected homeTeam to identify Blue Jackets, was ${parsed323.homeTeam}",
            parsed323.homeTeam.contains("Blue Jackets", ignoreCase = true),
        )
        assertTrue(parsed323.isFavoriteMatch)
        assertTrue("Montreal Canadiens" in parsed323.matchedFavoriteTeams)

        val messyNfl =
            parseSportsMatchup("US (ESPN+ 105) | NFL: Lions vs. Packers (FHD) [LIVE]")
        assertNotNull(messyNfl)
        assertEquals("NFL", messyNfl!!.league)
        assertEquals("Detroit Lions", messyNfl.awayTeam)
        assertEquals("Green Bay Packers", messyNfl.homeTeam)
        assertTrue(messyNfl.isFavoriteMatch)

        val messyWings =
            parseSportsMatchup("CA | NHL 12 - Red Wings @ Maple Leafs [60fps]")
        assertNotNull(messyWings)
        assertEquals("NHL", messyWings!!.league)
        assertEquals("Detroit Red Wings", messyWings.awayTeam)
        assertEquals("Toronto Maple Leafs", messyWings.homeTeam)
        assertTrue(messyWings.isFavoriteMatch)

        assertNull(
            parseSportsMatchup(
                "US (ESPN+ 322) | Hockey: Canadiens vs. Blue Jackets Highlights"
            )
        )
        assertNull(parseSportsMatchup("ESPN", "SportsCenter"))
    }

    @Test
    fun defaultFavoriteTeamsRankAboveNonFavoritesAcrossLiveUpcomingAndFinal() {
        val nowMs = 1_700_000_000_000L
        val emptyPrefs = emptyMap<String, Any?>()

        // All three default favorite teams and their aliases match cleanly
        assertTrue(isFavoriteTeam("Detroit Lions", "NFL", emptyPrefs))
        assertTrue(isFavoriteTeam("DET", "NFL", emptyPrefs))
        assertTrue(isFavoriteTeam("Detroit Red Wings", "NHL", emptyPrefs))
        assertTrue(isFavoriteTeam("Red Wings", "NHL", emptyPrefs))
        assertTrue(isFavoriteTeam("Montreal Canadiens", "NHL", emptyPrefs))
        assertTrue(isFavoriteTeam("Montréal Canadiens", "NHL", emptyPrefs))
        assertTrue(isFavoriteTeam("Habs", "NHL", emptyPrefs))

        // Non-favorite teams in other leagues sharing "Detroit" / "Lions" must not match
        assertFalse(isFavoriteTeam("Detroit Tigers", "MLB", emptyPrefs))
        assertFalse(isFavoriteTeam("Detroit Pistons", "NBA", emptyPrefs))
        assertFalse(isFavoriteTeam("Penn State Nittany Lions", "NCAAF", emptyPrefs))

        val nonFavLiveClose =
            Match(
                league = "NBA",
                name = "Los Angeles Lakers at Boston Celtics",
                sides =
                    listOf(
                        Side("Los Angeles Lakers", "LAL", points = "101"),
                        Side("Boston Celtics", "BOS", points = "103"),
                    ),
                state = "in",
                detail = "4th 1:12",
                start = nowMs - 3_600_000L,
                networks = listOf("TNT"),
                eventId = "9001",
            )
        val nonFavLiveBlowout =
            Match(
                league = "MLB",
                name = "New York Yankees at Los Angeles Dodgers",
                sides =
                    listOf(
                        Side("New York Yankees", "NYY", points = "1"),
                        Side("Los Angeles Dodgers", "LAD", points = "8"),
                    ),
                state = "in",
                detail = "Bot 7th",
                start = nowMs - 5_400_000L,
                networks = listOf("ESPN"),
                eventId = "9002",
            )
        val nonFavUpcoming =
            Match(
                league = "NFL",
                name = "Kansas City Chiefs at Buffalo Bills",
                sides = listOf(Side("Kansas City Chiefs", "KC"), Side("Buffalo Bills", "BUF")),
                state = "pre",
                detail = "8:20 PM",
                start = nowMs + 7_200_000L,
                networks = listOf("NBC"),
                eventId = "9003",
            )
        val nonFavFinal =
            Match(
                league = "NBA",
                name = "Miami Heat at Chicago Bulls",
                sides =
                    listOf(
                        Side("Miami Heat", "MIA", points = "95"),
                        Side("Chicago Bulls", "CHI", points = "108"),
                    ),
                state = "post",
                detail = "Final",
                start = nowMs - 14_400_000L,
                networks = listOf("NBA TV"),
                eventId = "9004",
            )

        val lionsLive =
            Match(
                league = "NFL",
                name = "Detroit Lions at Chicago Bears",
                sides =
                    listOf(
                        Side("Detroit Lions", "DET", points = "28"),
                        Side("Chicago Bears", "CHI", points = "24"),
                    ),
                state = "in",
                detail = "Q4 3:20",
                start = nowMs - 1_800_000L,
                networks = listOf("FOX"),
                eventId = "9101",
            )
        val wingsUpcoming =
            Match(
                league = "NHL",
                name = "Detroit Red Wings at Toronto Maple Leafs",
                sides =
                    listOf(
                        Side("Detroit Red Wings", "DET"),
                        Side("Toronto Maple Leafs", "TOR"),
                    ),
                state = "pre",
                detail = "7:00 PM",
                start = nowMs + 3_600_000L,
                networks = listOf("FDSN"),
                eventId = "9102",
            )

        val channels =
            listOf(
                Item(
                    title =
                        "US (ESPN+ 322) | Hockey: Canadiens vs. Blue Jackets (Blue Jackets Broadcast...)",
                    url = "https://example.invalid/espn322.m3u8",
                    art = 0,
                    live = true,
                    channel = "espn322",
                    genre = "US | Sports",
                ),
                Item(
                    title =
                        "US (ESPN+ 323) | Hockey: Canadiens vs. Blue Jackets (Canadiens Broadcast...)",
                    url = "https://example.invalid/espn323.m3u8",
                    art = 0,
                    live = true,
                    channel = "espn323",
                    genre = "US | Sports",
                ),
            )

        val ranked =
            enrichAndRankSportsMatches(
                espnMatches =
                    listOf(
                        nonFavFinal,
                        nonFavUpcoming,
                        nonFavLiveBlowout,
                        nonFavLiveClose,
                        wingsUpcoming,
                        lionsLive,
                    ),
                channels = channels,
                programs = emptyMap(),
                nowMs = nowMs,
                prefs = emptyPrefs,
            )

        // All favorite matches (Lions live, Canadiens live synthesized from ESPN+, Red Wings upcoming)
        // must rank strictly ahead of all non-favorite games, even non-favorite live close games.
        val firstNonFavIdx = ranked.indexOfFirst { !isFavoriteMatch(it, emptyPrefs) }
        assertTrue("Expected non-favorite matches in ranked list", firstNonFavIdx >= 3)
        val favoriteSlice = ranked.subList(0, firstNonFavIdx)
        assertTrue(favoriteSlice.all { isFavoriteMatch(it, emptyPrefs) })
        assertTrue(favoriteSlice.any { it.name.contains("Detroit Lions") })
        assertTrue(favoriteSlice.any { it.name.contains("Detroit Red Wings") })
        assertTrue(favoriteSlice.any { it.name.contains("Montreal Canadiens") })

        // Verify Lions live ranks ahead of Red Wings upcoming within favorites
        val lionsIdx = ranked.indexOfFirst { it.eventId == "9101" }
        val wingsIdx = ranked.indexOfFirst { it.eventId == "9102" }
        val lakersIdx = ranked.indexOfFirst { it.eventId == "9001" }
        assertTrue(lionsIdx in 0 until wingsIdx)
        assertTrue(wingsIdx < lakersIdx)

        // Non-favorite ordering: live close -> live blowout -> upcoming -> final
        assertEquals(
            listOf("9001", "9002", "9003", "9004"),
            ranked.subList(firstNonFavIdx, ranked.size).map { it.eventId },
        )

        // Turning off Detroit Lions drops it below non-favorite live close? No, lionsLive is close (diff 4 <= 7),
        // so it drops to non-favorite live close tier (after favorite Red Wings & Canadiens).
        val prefsLionsOff = mapOf("team_off:Detroit Lions" to true)
        val reranked =
            enrichAndRankSportsMatches(
                espnMatches = listOf(nonFavLiveClose, wingsUpcoming, lionsLive),
                channels = emptyList(),
                programs = emptyMap(),
                nowMs = nowMs,
                prefs = prefsLionsOff,
            )
        assertEquals("9102", reranked.first().eventId)
        assertFalse(isFavoriteMatch(lionsLive, prefsLionsOff))
    }

    @Test
    fun sportsTabRendersLiveGamesWeeklyScheduleAndFilterStates() {
        val nowMs = 1_734_890_000_000L
        val main = createInitializedMain(nowMs)
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val dayAfterTomorrow = today.plusDays(2)
        val dayFmt = DateTimeFormatter.ofPattern("EEE, MMM d")

        val liveChannels =
            listOf(
                Item(
                    title =
                        "US (ESPN+ 322) | Hockey: Canadiens vs. Blue Jackets (Blue Jackets Broadcast...)",
                    url = "https://example.invalid/espn322.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "espn322",
                    genre = "US | Sports",
                    version = "espn322",
                ),
                Item(
                    title =
                        "US (ESPN+ 323) | Hockey: Canadiens vs. Blue Jackets (Canadiens Broadcast...)",
                    url = "https://example.invalid/espn323.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "espn323",
                    genre = "US | Sports",
                    version = "espn323",
                ),
                Item(
                    title = "FOX 2 Detroit",
                    url = "https://example.invalid/fox2.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "fox2",
                    now = "Detroit Lions at Green Bay Packers",
                    genre = "US | Sports",
                    version = "fox2",
                ),
            )
        main.channels = liveChannels
        main.p.current = liveChannels.first()
        main.programs =
            mapOf(
                "fox2" to
                    listOf(
                        Program(
                            start = nowMs - 30 * 60_000L,
                            stop = nowMs + 90 * 60_000L,
                            name = "NFL Football: Detroit Lions at Green Bay Packers",
                            category = "Sports Football NFL",
                        )
                    )
            )
        main.liveMatches =
            listOf(
                Match(
                    league = "NFL",
                    name = "Detroit Lions at Green Bay Packers",
                    sides =
                        listOf(
                            Side("Detroit Lions", "DET", points = "21"),
                            Side("Green Bay Packers", "GB", points = "17"),
                        ),
                    state = "in",
                    detail = "Q3 · 6:40",
                    start = nowMs - 3_600_000L,
                    networks = listOf("FOX"),
                    eventId = "401671001",
                ),
                Match(
                    league = "NBA",
                    name = "Boston Celtics at Los Angeles Lakers",
                    sides =
                        listOf(
                            Side("Boston Celtics", "BOS", points = "88"),
                            Side("Los Angeles Lakers", "LAL", points = "84"),
                        ),
                    state = "in",
                    detail = "Q4 · 4:12",
                    start = nowMs - 4_200_000L,
                    networks = listOf("ESPN"),
                    eventId = "401671002",
                ),
            )
        main.scheduleCache[today.plusDays(1)] =
            listOf(
                Match(
                    league = "NHL",
                    name = "Detroit Red Wings at Ottawa Senators",
                    sides =
                        listOf(
                            Side("Detroit Red Wings", "DET"),
                            Side("Ottawa Senators", "OTT"),
                        ),
                    state = "pre",
                    detail = "7:00 PM",
                    start = nowMs + 86_400_000L,
                    networks = listOf("FDSN"),
                    eventId = "401672001",
                )
            )
        main.scheduleCache[dayAfterTomorrow] =
            listOf(
                Match(
                    league = "NFL",
                    name = "Kansas City Chiefs at Buffalo Bills",
                    sides =
                        listOf(
                            Side("Kansas City Chiefs", "KC"),
                            Side("Buffalo Bills", "BUF"),
                        ),
                    state = "pre",
                    detail = "8:15 PM",
                    start = nowMs + 172_800_000L,
                    networks = listOf("NBC"),
                    eventId = "401672002",
                )
            )
        // Keep the empty polling stub from replacing the populated board during taps.
        main.p.foreground = false
        main.scoreNote = "Updated just now"

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        OpenSports(wide = true)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Verify live games, default favorites, action pills, feed toggles, and weekly schedule render cleanly
        composeRule.onNodeWithText("All").assertIsDisplayed()
        composeRule.onNodeWithText("My Teams").assertIsDisplayed()
        composeRule.onNodeWithText("Options").assertIsDisplayed()
        composeRule.onNodeWithText("Standings").assertIsDisplayed()
        composeRule.onNodeWithText("Scoreboard").assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("Detroit Lions", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("Detroit Red Wings", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithTag("scoreboard-list").performScrollToNode(hasText("Canadiens", substring = true))
        composeRule.onNode(hasAnyAncestor(hasTestTag("scoreboard-list")) and hasText("Canadiens", substring = true)).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        val stage = composeRule.onNodeWithTag("featured-match")
        assertTrue(composeRule.onNodeWithTag("scoreboard-list").printToString() + stage.printToString(), composeRule.onAllNodesWithText("Feeds").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithText("Feeds").performClick()
        assertTrue(
            composeRule.onAllNodesWithText("Canadiens Feed").fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("Blue Jackets Feed").fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithText("Close").performClick()
        composeRule.onNodeWithText("Tomorrow").assertIsDisplayed()

        // Open and close Manage Teams dialog
        composeRule.onNodeWithText("Options").performClick()
        composeRule.onNodeWithText("Refresh scores").assertIsDisplayed()
        composeRule.onNodeWithText("Manage teams").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()

        // Switch weekly schedule day chip
        composeRule.onNodeWithText(dayAfterTomorrow.format(dayFmt)).performClick()
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithText("Kansas City Chiefs", substring = true).fetchSemanticsNodes().isNotEmpty()
        )

        // Exercise top filter chips + hide/show scores toggle
        composeRule.onAllNodesWithText("My Teams").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Live").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("NFL").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("All").onFirst().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Options").performClick()
        composeRule.onNodeWithText("Hide scores").performClick()
        composeRule.waitForIdle()
        assertTrue(main.scoresHidden())
        composeRule.onNodeWithText("Options").performClick()
        composeRule.onNodeWithText("Show scores").performClick()
        composeRule.waitForIdle()
        assertFalse(main.scoresHidden())
    }

    @Test
    fun sportsTabCompactLayoutAndEmptyStatesRenderWithoutCrash() {
        val nowMs = 1_734_890_000_000L
        val main = createInitializedMain(nowMs)
        val nonSportsChannel =
            Item(
                title = "Local News 24",
                url = "https://example.invalid/news24.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "news24",
                genre = "News",
                version = "news24",
            )
        main.channels = listOf(nonSportsChannel)
        main.p.current = nonSportsChannel
        main.programs = emptyMap()
        main.liveMatches = emptyList()
        main.scoreNote = "No games today"

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        OpenSports(wide = false)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Empty states for both live scores and weekly schedule should render without crashing
        assertTrue(
            composeRule.onAllNodesWithText("No ", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithText("Tomorrow").assertIsDisplayed()

        listOf("Live", "My Teams", "NHL", "NBA", "All").forEach { chip ->
            composeRule.onAllNodesWithText(chip).onFirst().performClick()
            composeRule.waitForIdle()
        }
    }

    @Test
    fun matchFeedsDeduplicateIntoSingleCardWithResolvedLogosAndToggleOptions() {
        val nowMs = 1_734_890_000_000L
        val ch322 =
            Item(
                title = "US (ESPN+ 322) | Hockey: Canadiens vs. Blue Jackets (Blue Jackets Broadcast...)",
                url = "https://example.invalid/espn322.m3u8",
                art = 0,
                live = true,
                channel = "espn322",
                genre = "US | Sports",
                version = "espn322",
            )
        val ch323 =
            Item(
                title = "US (ESPN+ 323) | Hockey: Canadiens vs. Blue Jackets (Canadiens Broadcast...)",
                url = "https://example.invalid/espn323.m3u8",
                art = 0,
                live = true,
                channel = "espn323",
                genre = "US | Sports",
                version = "espn323",
            )

        val merged =
            enrichAndRankSportsMatches(
                espnMatches = emptyList(),
                channels = listOf(ch322, ch323),
                programs = emptyMap(),
                nowMs = nowMs,
                prefs = emptyMap<String, Any?>(),
            )

        assertEquals("Expected Canadiens vs Blue Jackets feeds to merge into 1 Match", 1, merged.size)
        val cardMatch = merged.single()
        assertEquals("NHL", cardMatch.league)
        assertEquals(2, cardMatch.feeds.size)
        assertEquals(
            setOf("Blue Jackets Feed", "Canadiens Feed"),
            cardMatch.feeds.map { it.feedLabel }.toSet(),
        )
        assertEquals(
            "https://a.espncdn.com/i/teamlogos/nhl/500/mtl.png",
            cardMatch.sides[0].logo,
        )
        assertEquals(
            "https://a.espncdn.com/i/teamlogos/nhl/500/cbj.png",
            cardMatch.sides[1].logo,
        )

        val feedOptions =
            buildGameFeedOptions(
                match = cardMatch,
                exactAirings = emptyList(),
                matchedChannels = emptyList(),
                cleanedTitle = { it.title },
                prefs = emptyMap<String, Any?>(),
            )
        assertEquals(2, feedOptions.size)
        // Favorite team (Canadiens) feed sorts first as default Watch Live option
        assertEquals("Canadiens Feed", feedOptions[0].label)
        assertTrue(feedOptions[0].isFavoriteFeed)
        assertEquals("Blue Jackets Feed", feedOptions[1].label)
    }

    @Test
    fun teamBrandCatalogResolvesOfficialEspnLogosAndAccents() {
        val mtl = TeamBrandCatalog.resolveTeamBrand("Montreal Canadiens", "MTL", "NHL")
        assertNotNull(mtl)
        assertEquals("https://a.espncdn.com/i/teamlogos/nhl/500/mtl.png", mtl!!.logoUrl)
        assertEquals(
            "https://a.espncdn.com/i/teamlogos/nhl/500/mtl.png",
            TeamBrandCatalog.resolveOfficialTeamLogo(null, "Montreal Canadiens", "MTL", "NHL"),
        )

        val cbj = TeamBrandCatalog.resolveTeamBrand("Columbus Blue Jackets", "CBJ", "NHL")
        assertNotNull(cbj)
        assertEquals("https://a.espncdn.com/i/teamlogos/nhl/500/cbj.png", cbj!!.logoUrl)
        assertEquals(
            "https://a.espncdn.com/i/teamlogos/nhl/500/cbj.png",
            TeamBrandCatalog.resolveOfficialTeamLogo("", "Blue Jackets", "CBJ", "NHL"),
        )

        val lions = TeamBrandCatalog.resolveTeamBrand("DET", "DET", "NFL")
        assertNotNull(lions)
        assertEquals("Detroit Lions", lions!!.name)
        assertEquals("https://a.espncdn.com/i/teamlogos/nfl/500/det.png", lions.logoUrl)

        val redWings = TeamBrandCatalog.resolveTeamBrand("DET", "DET", "NHL")
        assertNotNull(redWings)
        assertEquals("Detroit Red Wings", redWings!!.name)
        assertEquals("https://a.espncdn.com/i/teamlogos/nhl/500/det.png", redWings.logoUrl)

        assertNotNull(TeamBrandCatalog.teamAccentColor("Montreal Canadiens", "MTL", "NHL"))
        assertNotNull(TeamBrandCatalog.teamAccentColor("Columbus Blue Jackets", "CBJ", "NHL"))
        assertNotNull(TeamBrandCatalog.teamAccentColor("Detroit Lions", "DET", "NFL"))
        assertNotNull(TeamBrandCatalog.teamAccentColor("Detroit Red Wings", "DET", "NHL"))
    }

    @Test
    fun sportsChannelBinderProvidesInstantBindingAndSuggestedFallback() {
        val nowMs = 1_734_890_000_000L
        val ch322 =
            Item(
                title = "US (ESPN+ 322) | Hockey: Canadiens vs. Blue Jackets (Blue Jackets Broadcast...)",
                url = "https://example.invalid/espn322.m3u8",
                art = 0,
                live = true,
                channel = "espn322",
                genre = "US | Sports",
                version = "espn322",
            )
        val ch323 =
            Item(
                title = "US (ESPN+ 323) | Hockey: Canadiens vs. Blue Jackets (Canadiens Broadcast...)",
                url = "https://example.invalid/espn323.m3u8",
                art = 0,
                live = true,
                channel = "espn323",
                genre = "US | Sports",
                version = "espn323",
            )
        val fox2 =
            Item(
                title = "FOX 2 Detroit",
                url = "https://example.invalid/fox2.m3u8",
                art = 0,
                live = true,
                channel = "fox2",
                now = "Detroit Lions at Green Bay Packers",
                genre = "US | Sports",
                version = "fox2",
            )
        val nbaTv =
            Item(
                title = "US | NBA TV HD",
                url = "https://example.invalid/nbatv.m3u8",
                art = 0,
                live = true,
                channel = "nbatv",
                genre = "US | Sports",
                version = "nbatv",
            )
        val espn =
            Item(
                title = "US | ESPN HD",
                url = "https://example.invalid/espn.m3u8",
                art = 0,
                live = true,
                channel = "espn",
                genre = "US | Sports",
                version = "espn",
            )
        val cnn =
            Item(
                title = "US | CNN HD",
                url = "https://example.invalid/cnn.m3u8",
                art = 0,
                live = true,
                channel = "cnn",
                genre = "US | News",
                version = "cnn",
            )

        val liveAirings =
            listOf(
                Airing(
                    fox2,
                    Program(nowMs - 600_000L, nowMs + 3_000_000L, "NFL: Detroit Lions at Green Bay Packers"),
                    sport = true,
                )
            )
        val index = SportsChannelIndex(listOf(ch322, ch323, fox2, nbaTv, espn, cnn), liveAirings)

        val habsMatch =
            Match(
                league = "NHL",
                name = "Montreal Canadiens at Columbus Blue Jackets",
                sides = listOf(Side("Montreal Canadiens", "MTL"), Side("Columbus Blue Jackets", "CBJ")),
                state = "in",
                detail = "2nd · 11:20",
                start = nowMs,
                networks = listOf("ESPN+"),
            )
        val habsBinding = index.bind(habsMatch)
        assertNotNull(habsBinding.primaryChannel)
        assertEquals(2, habsBinding.feedOptions.size)
        assertTrue(habsBinding.suggestedChannels.isEmpty())
        assertTrue(habsBinding.feedLabels.values.any { it.contains("Canadiens Feed") })
        assertTrue(habsBinding.feedLabels.values.any { it.contains("Blue Jackets Feed") })

        val lionsMatch =
            Match(
                league = "NFL",
                name = "Detroit Lions at Green Bay Packers",
                sides = listOf(Side("Detroit Lions", "DET"), Side("Green Bay Packers", "GB")),
                state = "in",
                detail = "Q3 · 6:40",
                start = nowMs,
                networks = listOf("FOX"),
            )
        val lionsBinding = index.bind(lionsMatch)
        assertEquals("fox2", lionsBinding.primaryChannel?.channel)
        assertEquals(1, lionsBinding.feedOptions.size)

        // Match with no matching team or network falls back to suggested sports channels (never news)
        val unmappedMatch =
            Match(
                league = "NBA",
                name = "Miami Heat at Milwaukee Bucks",
                sides = listOf(Side("Miami Heat", "MIA"), Side("Milwaukee Bucks", "MIL")),
                state = "in",
                detail = "Q2 · 4:00",
                start = nowMs,
                networks = listOf("TNT"),
            )
        val fallbackBinding = index.bind(unmappedMatch)
        assertNull(fallbackBinding.primaryChannel)
        assertTrue(fallbackBinding.feedOptions.isEmpty())
        assertTrue(fallbackBinding.suggestedChannels.isNotEmpty())
        assertTrue(fallbackBinding.suggestedChannels.any { it.channel == "nbatv" || it.channel == "espn" })
        assertFalse(fallbackBinding.suggestedChannels.any { it.channel == "cnn" })
    }

    @Test
    fun sportsHubEngineComputesBackgroundStateUpdatesAndFilters() = runBlocking {
        val nowMs = 1_734_890_000_000L
        val engineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val engine = SportsHubEngine(scope = engineScope, computeDispatcher = Dispatchers.Default)

            val habsChannel =
                Item(
                    title = "US (ESPN+ 323) | Hockey: Canadiens vs. Blue Jackets (Canadiens Broadcast...)",
                    url = "https://example.invalid/espn323.m3u8",
                    art = 0,
                    live = true,
                    channel = "espn323",
                    genre = "US | Sports",
                    version = "espn323",
                )
            val celticsMatch =
                Match(
                    league = "NBA",
                    name = "Boston Celtics at Los Angeles Lakers",
                    sides = listOf(Side("Boston Celtics", "BOS", points = "90"), Side("Los Angeles Lakers", "LAL", points = "88")),
                    state = "in",
                    detail = "Q4 · 2:10",
                    start = nowMs - 1_800_000L,
                    networks = listOf("ESPN"),
                    eventId = "401999",
                )

            engine.update(
                rawMatches = listOf(celticsMatch),
                channels = listOf(habsChannel),
                programs = emptyMap(),
                clockMs = nowMs,
                prefsSnapshot = emptyMap(),
                scoreNote = "ESPN · Live",
            )

            val computed =
                withTimeout(5_000L) {
                    engine.uiState.first { state ->
                        state.lastUpdatedMs == nowMs && state.allMatches.size == 2
                    }
                }
            assertEquals("ESPN · Live", computed.scoreNote)
            assertEquals("All", computed.selectedLeague)
            assertTrue(computed.allMatches.first().isFavorite)
            assertTrue(computed.allMatches.first().match.name.contains("Canadiens"))
            assertEquals(1, computed.sportsChannels.size)
            assertNotNull(computed.spotlightMatch)

            engine.selectLeague("NBA")
            val nbaOnly =
                withTimeout(5_000L) {
                    engine.uiState.first { state ->
                        state.selectedLeague == "NBA" && state.filteredMatches.size == 1
                    }
                }
            assertEquals("401999", nbaOnly.filteredMatches.single().match.eventId)

            engine.setRefreshing(true)
            val refreshingState =
                withTimeout(5_000L) {
                    engine.uiState.first { it.isRefreshing }
                }
            assertTrue(refreshingState.isRefreshing)
        } finally {
            engineScope.cancel()
        }
    }
}
