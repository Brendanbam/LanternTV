package tv.lantern

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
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
class TabCrashRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val controllers = mutableListOf<ActivityController<Main>>()

    private fun idle(ms: Long = 100L) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    private fun createInitializedMain(nowMs: Long = System.currentTimeMillis()): Main {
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

    private fun messyChannels(): List<Item> =
        listOf(
            Item(
                title = "US| ESPN HD ᴴᴰ [Backup]",
                url = "https://example.invalid/live/espn_1.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "espn.us",
                now = "  SportsCenter   Live  ",
                next = "NFL Live",
                genre = "US | Sports 24/7",
                version = "espn_1",
            ),
            // Duplicate normalized name ("ESPN") with distinct stream URL / ID
            Item(
                title = "USA: ESPN (FHD) 1080p",
                url = "https://example.invalid/live/espn_2.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "espn.backup",
                now = "",
                next = "",
                genre = "Sports",
                version = "espn_2",
            ),
            // Missing EPG slots completely (channel id not present in programs map)
            Item(
                title = "EN - CNN  International  [H265] [RAW]",
                url = "https://example.invalid/live/cnn_intl.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "cnn.missing.epg",
                now = "",
                next = "",
                genre = "US | News",
                version = "cnn_intl",
            ),
            // Channel with 0L duration EPG slots only
            Item(
                title = "UK | Sky Sports Main Event 4K UHD",
                url = "https://example.invalid/live/sky_zero.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "sky.zero.dur",
                now = "Zero Duration Match",
                next = "",
                genre = "Sports",
                version = "sky_zero",
            ),
            // Channel with reversed stop < start and blank 0L duration EPG entries
            Item(
                title = "FOX News (East) (60fps) [Multi-Audio]",
                url = "https://example.invalid/live/fox_rev.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "fox.reversed",
                now = "The Five",
                next = "",
                genre = "News",
                version = "fox_rev",
            ),
            // Extreme punctuation/tag-only title edge case
            Item(
                title = "  ||| [VIP] [4K] [RAW]  ",
                url = "https://example.invalid/live/tag_only.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "tag.only",
                now = "   ",
                next = "",
                genre = "Entertainment",
                version = "tag_only",
            ),
        )

    private fun messyEpgMap(nowMs: Long): Map<String, List<Program>> =
        mapOf(
            "espn.us" to
                listOf(
                    Program(
                        start = nowMs - 15 * 60_000L,
                        stop = nowMs + 45 * 60_000L,
                        name = "  SportsCenter   Live ",
                        subtitle = "Morning Edition",
                        category = "Sports",
                    ),
                    // 0L duration edge case interleaved between valid programs
                    Program(
                        start = nowMs + 45 * 60_000L,
                        stop = nowMs + 45 * 60_000L,
                        name = "Zero Length Bumper",
                        subtitle = "",
                        category = "Sports",
                    ),
                    Program(
                        start = nowMs + 45 * 60_000L,
                        stop = nowMs + 105 * 60_000L,
                        name = "NBA Today",
                        subtitle = "NBA Today",
                        category = "Basketball",
                    ),
                ),
            // Missing EPG slots for espn.backup (empty) and cnn.missing.epg (omitted)
            "espn.backup" to emptyList(),
            // Strictly 0L duration EPG entries
            "sky.zero.dur" to
                listOf(
                    Program(
                        start = nowMs,
                        stop = nowMs,
                        name = "Zero Duration Kickoff",
                        subtitle = "",
                        category = "Sports",
                    ),
                    Program(
                        start = nowMs + 30 * 60_000L,
                        stop = nowMs + 30 * 60_000L,
                        name = "Zero Duration Halftime",
                        subtitle = "",
                        category = "Sports",
                    ),
                ),
            // Reversed timestamps (stop < start) + blank 0L duration entry
            "fox.reversed" to
                listOf(
                    Program(
                        start = nowMs + 10 * 60_000L,
                        stop = nowMs - 10 * 60_000L,
                        name = "Reversed Window Show",
                    ),
                    Program(
                        start = nowMs,
                        stop = nowMs,
                        name = "",
                    ),
                ),
        )

    private fun messyVodCatalog(): List<Item> =
        listOf(
            Item(
                title = "EN | Edge of Tomorrow 4K (2014)",
                url = "https://example.invalid/vod/edge_2014.mp4",
                art = R.drawable.ridge,
                genre = "Sci-Fi",
                version = "vod_1",
                addedAt = 500L,
                year = "2014",
                description = "Sci-Fi action feature.",
            ),
            Item(
                title = "US:   Mad Max Fury Road   1080p (2015)",
                url = "https://example.invalid/vod/mad_max.mp4",
                art = R.drawable.ridge,
                genre = "Action",
                version = "vod_2",
                addedAt = 600L,
                year = "2015",
            ),
            Item(
                title = "The Dark Knight (2008) [HDR]",
                url = "https://example.invalid/vod/tdk.mp4",
                art = R.drawable.ridge,
                genre = "",
                version = "vod_3",
                addedAt = 400L,
                year = "2008",
            ),
            Item(
                title = "S01E01 · Harbor Dawn",
                url = "https://example.invalid/series/harbor_s1e1.mp4",
                art = R.drawable.harbor,
                genre = "Drama",
                show = "EN - Harbor Patrol (2023)",
                season = 1,
                episode = 1,
                version = "ser_1",
                addedAt = 700L,
            ),
            Item(
                title = "S01E02 · Night Watch",
                url = "https://example.invalid/series/harbor_s1e2.mp4",
                art = R.drawable.harbor,
                genre = "Drama",
                show = "EN - Harbor Patrol (2023)",
                season = 1,
                episode = 2,
                version = "ser_2",
                addedAt = 701L,
            ),
        )

    @Test
    fun liveTvTabRendersMessyChannelsDuplicateNamesMissingEpgAndZeroDurationWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        val channels = messyChannels()
        main.channels = channels
        main.programs = messyEpgMap(nowMs)
        main.p.current = channels.first()

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        Live(wide = true)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Channels").assertIsDisplayed()
        composeRule.onNodeWithText("Full Guide").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("ESPN").fetchSemanticsNodes().isNotEmpty())

        // Open Full Guide (TvGuideGrid) to exercise timeline slot generation with missing EPG & 0L durations
        composeRule.onNodeWithText("Full Guide").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("TV Guide").assertIsDisplayed()

        // Switch timeline windows (+2h, +4h) and close cleanly
        composeRule.onNodeWithText("+2h").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("+4h").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun liveTvTabCompactLayoutAndGuideGridRenderWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        val channels = messyChannels()
        main.channels = channels
        main.programs = messyEpgMap(nowMs)
        main.p.current = channels[3] // sky.zero.dur with 0L duration EPG slots

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        Live(wide = false)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Full Guide").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("TV Guide").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun sportsTabWithZeroLiveGamesAndEmptySchedulesRendersWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        // Non-local channel with no sports tags ensures demo = false and sportsChannels = empty
        val nonSportsChannel =
            Item(
                title = "Local News 24",
                url = "https://example.invalid/live/news24.m3u8",
                art = R.drawable.field,
                live = true,
                channel = "news24",
                genre = "News",
                version = "news24",
            )
        main.channels = listOf(nonSportsChannel)
        main.programs = emptyMap()
        main.liveMatches = emptyList()
        main.scoreNote = "No games today"
        main.p.current = nonSportsChannel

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

        composeRule.onNodeWithText("All").assertIsDisplayed()
        composeRule.onNodeWithText("No games listed today").assertIsDisplayed()
        composeRule.onNodeWithText("Upcoming").assertIsDisplayed()

        // Toggle filter pills with empty data
        composeRule.onNodeWithText("Live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("My Teams").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("NFL").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("All").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun sportsTabWithMessySportsChannelsAndEpgDescriptionsRendersWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        val messySportsChannels =
            listOf(
                Item(
                    title = "US| ESPN HD [RAW]",
                    url = "https://example.invalid/sports/espn1.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "espn.sports",
                    now = "NBA: Boston Celtics vs Los Angeles Lakers (Live)",
                    next = "SportsCenter",
                    genre = "US | Sports",
                    description = "LIVE from TD Garden | 4K HDR | Celtics (42-18) host Lakers (39-21)",
                    version = "sp_1",
                ),
                // Duplicate normalized name with messy matchup text
                Item(
                    title = "USA: ESPN (Backup) [1080p]",
                    url = "https://example.invalid/sports/espn2.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "espn.sports.2",
                    now = "NFL: Kansas City Chiefs at Buffalo Bills | LIVE",
                    next = "",
                    genre = "Sports",
                    description = "   ",
                    version = "sp_2",
                ),
                // Missing EPG slot for F1 channel
                Item(
                    title = "UK | Sky Sports F1 4K UHD",
                    url = "https://example.invalid/sports/skyf1.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "sky.f1",
                    now = "",
                    next = "",
                    genre = "Formula 1 Racing Sports",
                    description = "Qualifying & Race Highlights — [HD] 50fps | #F1",
                    version = "sp_3",
                ),
                // 0L duration sports EPG entry
                Item(
                    title = "beIN SPORTS XTRA [1080p]",
                    url = "https://example.invalid/sports/bein.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "bein.xtra",
                    now = "UFC 310: Main Card",
                    next = "",
                    genre = "Sports",
                    description = "Zero duration sports EPG edge case",
                    version = "sp_4",
                ),
            )
        main.channels = messySportsChannels
        main.p.current = messySportsChannels.first()
        main.programs =
            mapOf(
                "espn.sports" to
                    listOf(
                        Program(
                            start = nowMs - 20 * 60_000L,
                            stop = nowMs + 70 * 60_000L,
                            name = "NBA Basketball: Boston Celtics vs Los Angeles Lakers",
                            subtitle = "Eastern vs Western Conference Showdown [HD]",
                            category = "Sports Basketball NBA",
                        ),
                        Program(
                            start = nowMs + 90 * 60_000L,
                            stop = nowMs + 180 * 60_000L,
                            name = "NHL Hockey: Bruins at Rangers",
                            subtitle = "Original Six Matchup",
                            category = "Sports Hockey NHL",
                        ),
                    ),
                "espn.sports.2" to
                    listOf(
                        Program(
                            start = nowMs - 10 * 60_000L,
                            stop = nowMs + 50 * 60_000L,
                            name = "NFL Football: Chiefs at Bills",
                            subtitle = "AFC Primetime",
                            category = "Sports Football NFL",
                        )
                    ),
                // sky.f1 intentionally omitted (missing EPG)
                "bein.xtra" to
                    listOf(
                        Program(
                            start = nowMs,
                            stop = nowMs,
                            name = "UFC 310 Zero Duration",
                            subtitle = "",
                            category = "Sports UFC",
                        )
                    ),
            )
        main.liveMatches =
            listOf(
                Match(
                    league = "NBA",
                    name = "Boston Celtics at Los Angeles Lakers",
                    sides =
                        listOf(
                            Side("Boston Celtics", "BOS", points = "102"),
                            Side("Los Angeles Lakers", "LAL", points = "99"),
                        ),
                    state = "in",
                    detail = "Q4 · 2:14",
                    start = nowMs - 3600_000L,
                    networks = listOf("ESPN"),
                    eventId = "401585001",
                ),
                // Edge case: empty sides + blank networks
                Match(
                    league = "UFC",
                    name = "UFC 310 Main Event",
                    sides = emptyList(),
                    state = "pre",
                    detail = "10:00 PM",
                    start = nowMs + 3600_000L,
                    networks = emptyList(),
                    eventId = "401585002",
                ),
                Match(
                    league = "NFL",
                    name = "Kansas City Chiefs at Buffalo Bills",
                    sides =
                        listOf(
                            Side("Kansas City Chiefs", "KC", points = "24"),
                            Side("Buffalo Bills", "BUF", points = "21"),
                        ),
                    state = "post",
                    detail = "Final",
                    start = nowMs - 10800_000L,
                    networks = listOf("ESPN", "ABC"),
                    eventId = "401585003",
                ),
            )
        val tomorrow =
            Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate().plusDays(1)
        main.scheduleCache[tomorrow] =
            listOf(
                Match(
                    league = "NBA",
                    name = "Celtics at Knicks",
                    sides = listOf(Side("Boston Celtics", "BOS"), Side("New York Knicks", "NYK")),
                    state = "pre",
                    detail = "7:30 PM",
                    start = nowMs + 86_400_000L,
                    networks = listOf("ESPN"),
                    eventId = "401585099",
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

        composeRule.onNodeWithText("Scoreboard").assertIsDisplayed()
        composeRule.onNodeWithText("Upcoming").assertIsDisplayed()
        composeRule.onNodeWithTag("sports-page").performScrollToNode(hasText("Sports Channels"))
        composeRule.onNodeWithText("Sports Channels").assertIsDisplayed()
    }

    @Test
    fun homeTabRendersWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        val channels = messyChannels()
        val catalog = messyVodCatalog()
        main.channels = channels
        main.programs = messyEpgMap(nowMs)
        main.p.catalog = catalog
        main.p.current = channels.first()

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        OpenHome(savedOnly = false, wide = true)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun moviesTabRendersWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        main.channels = messyChannels()
        main.p.catalog = messyVodCatalog()
        main.p.current = main.channels.first()

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        Library(series = false, wide = true)
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Movies").assertIsDisplayed()
    }

    @Test
    fun tvShowsTabGridAndSeriesDetailRenderWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        val catalog = messyVodCatalog()
        main.channels = messyChannels()
        main.p.catalog = catalog
        main.p.current = main.channels.first()
        main.show = ""
        var renderSeriesDetail by mutableStateOf(false)

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        if (renderSeriesDetail) Series(wide = true)
                        else Library(series = true, wide = true)
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("TV Shows").assertIsDisplayed()

        composeRule.runOnUiThread {
            main.show = catalog.first { it.show.isNotBlank() }.seriesKey
            renderSeriesDetail = true
        }
        composeRule.waitForIdle()
    }

    @Test
    fun myListTabEmptyAndPopulatedRenderWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        val catalog = messyVodCatalog()
        main.channels = messyChannels()
        main.p.catalog = catalog
        main.p.current = main.channels.first()

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        OpenHome(savedOnly = true, wide = true)
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("PERSONAL LIBRARY").assertIsDisplayed()
        composeRule.onNodeWithText("Your list is empty").assertIsDisplayed()

        composeRule.runOnUiThread {
            main.libraryState.toggle(catalog.first(), null)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your list is empty").assertDoesNotExist()
        assertTrue(
            composeRule
                .onAllNodesWithText("Edge of Tomorrow", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        )
    }

    @Test
    fun settingsTabAllSectionsRenderWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        main.channels = messyChannels()
        main.p.catalog = messyVodCatalog()
        main.p.current = main.channels.first()

        composeRule.setContent {
            MaterialTheme(colorScheme = palette) {
                Box(Modifier.fillMaxSize().background(obsidian)) {
                    with(main) {
                        Settings(wide = true)
                    }
                }
            }
        }
        composeRule.waitForIdle()
        listOf("General", "Accessibility", "Watch on TV", "Playback", "Sports", "Advanced").forEach { section ->
            composeRule.onAllNodesWithText(section).onFirst().performClick()
            composeRule.waitForIdle()
        }
    }

    @Test
    fun fullLanternShellNavigatesAcrossAllMainTabsWithoutCrash() {
        val nowMs = System.currentTimeMillis()
        val main = createInitializedMain(nowMs)
        main.channels = messyChannels()
        main.programs = messyEpgMap(nowMs)
        main.p.catalog = messyVodCatalog()
        main.p.current = main.channels.first()

        composeRule.setContent {
            with(main) {
                Lantern()
            }
        }
        composeRule.waitForIdle()

        listOf(
            HOME_PAGE,
            0, // Live TV
            SPORTS_PAGE,
            1, // Movies
            2, // TV Shows
            LIST_PAGE,
            3, // Settings
        ).forEach { targetPage ->
            composeRule.runOnUiThread {
                if (targetPage == 2) main.show = ""
                main.go(targetPage)
            }
            composeRule.waitForIdle()
        }
    }

    private fun resolveAppFile(relativePath: String): File {
        val fromModule = File(relativePath)
        if (fromModule.exists()) return fromModule
        val fromRoot = File("app", relativePath)
        if (fromRoot.exists()) return fromRoot
        return fromModule
    }

    private fun mainKotlinFiles(): List<File> {
        val sourceRoot = resolveAppFile("src/main/java")
        assertTrue("Expected Kotlin source directory at ${sourceRoot.path}", sourceRoot.isDirectory)
        val ktFiles = sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected .kt files under ${sourceRoot.path}", ktFiles.isNotEmpty())
        return ktFiles
    }

    @Test
    fun androidIcuRegexCompatibilityAudit() {
        val offenders =
            mainKotlinFiles().mapNotNull { file ->
                val matchingLines =
                    file.readLines().mapIndexedNotNull { idx, line ->
                        if (line.contains("\\p{In")) "${idx + 1}: ${line.trim()}" else null
                    }
                if (matchingLines.isEmpty()) null else "${file.name} (${matchingLines.joinToString("; ")})"
            }
        assertTrue(
            "Android ICU4C Regex does not support Java \\p{In...} block escapes: $offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun manifestDeclaresWakeLockWhenExoPlayerUsesWakeMode() {
        val wakeModeFiles =
            mainKotlinFiles()
                .filter { it.readText().contains("setWakeMode(") }
                .map { it.name }
        if (wakeModeFiles.isNotEmpty()) {
            val manifest = resolveAppFile("src/main/AndroidManifest.xml")
            assertTrue("Expected AndroidManifest.xml at ${manifest.path}", manifest.isFile)
            val manifestXml = manifest.readText()
            assertTrue(
                "AndroidManifest.xml must declare android.permission.WAKE_LOCK when setWakeMode( is used in $wakeModeFiles",
                manifestXml.contains("android.permission.WAKE_LOCK"),
            )
        }
    }
}
