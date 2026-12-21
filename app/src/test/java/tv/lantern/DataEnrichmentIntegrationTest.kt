@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.os.Looper
import androidx.media3.common.PlaybackException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataEnrichmentIntegrationTest {

    private fun idle(ms: Long = 100) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    @Test
    fun channelCleanerPreservesUnderlyingUrlIdAndChannelAndIntegratesWithMain() {
        val ctrl = Robolectric.buildActivity(Main::class.java).setup()
        val main = ctrl.get()
        idle(200)

        val rawUrl = "https://stream.example.invalid/live/espn_uhd_60fps.m3u8"
        val rawEpgId = "ESPN.us"
        val ch =
            Item(
                title = "US | ESPN 4K UHD 60FPS",
                url = rawUrl,
                art = 0,
                live = true,
                channel = rawEpgId,
                genre = "Sports",
                version = "espn_primary",
            )
        val originalId = ch.id

        val cleaned = main.cleanedChannel(ch)
        assertEquals("ESPN", cleaned.displayTitle)
        assertTrue(cleaned.qualityBadges.containsAll(listOf("4K", "UHD", "60FPS")))
        assertEquals("US", cleaned.regionBadge)
        assertNotNull(cleaned.brandInfo)
        assertEquals("ESPN", cleaned.brandInfo?.monogram)

        // Underlying Item identifiers and URL must remain strictly immutable
        assertEquals(rawUrl, ch.url)
        assertEquals(originalId, ch.id)
        assertEquals(rawEpgId, ch.channel)
    }

    @Test
    fun guideTimelineSlotsFillGapsAndDelegateXmltvTimestampParsing() {
        val windowStart = parseXmltvTime("20261221180000 +0000")!!
        val windowEnd = windowStart + 2 * 60 * 60_000L
        assertEquals(parseEpgTimestamp("20261221180000 +0000"), windowStart)

        // Partial schedule: 30-min gap at start, 30-min show, 60-min gap at end
        val showStart = windowStart + 30 * 60_000L
        val showStop = showStart + 30 * 60_000L
        val partialSlots =
            buildGuideTimelineSlots(
                programs = listOf(Program(showStart, showStop, "Evening SportsDesk")),
                windowStartMs = windowStart,
                windowEndMs = windowEnd,
            )

        assertEquals(3, partialSlots.size)
        assertTrue(partialSlots[0].isPlaceholder)
        assertEquals(EPG_UNAVAILABLE_TITLE, partialSlots[0].title)
        assertFalse(partialSlots[1].isPlaceholder)
        assertEquals("Evening SportsDesk", partialSlots[1].title)
        assertTrue(partialSlots[2].isPlaceholder)
        assertEquals(EPG_UNAVAILABLE_TITLE, partialSlots[2].title)
        assertEquals(1.0f, partialSlots.sumOf { it.weightFraction.toDouble() }.toFloat(), 0.001f)

        // Empty schedule covers 100% of the window with a placeholder slot
        val emptySlots = buildGuideTimelineSlots(emptyList(), windowStart, windowEnd)
        assertEquals(1, emptySlots.size)
        assertTrue(emptySlots.single().isPlaceholder)
        assertEquals(EPG_UNAVAILABLE_TITLE, emptySlots.single().title)
        assertEquals(1.0f, emptySlots.single().weightFraction, 0.001f)

        // Main.schedule and Main.nowAndNext integrate computeNowAndNext accurately
        val ctrl = Robolectric.buildActivity(Main::class.java).setup()
        val main = ctrl.get()
        idle(150)
        val testCh = Item("ESPN", "https://example.invalid/espn.m3u8", 0, live = true, channel = "espn.us")
        main.clock = showStart + 15 * 60_000L
        main.programs =
            mapOf(
                "espn.us" to listOf(
                    Program(showStart, showStop, "Evening SportsDesk"),
                    Program(showStop, windowEnd, "Prime Time"),
                )
            )
        val nowNext = main.nowAndNext(testCh)
        assertTrue(nowNext.isLiveProgram)
        assertEquals("Evening SportsDesk", nowNext.nowTitle)
        assertEquals("Prime Time", nowNext.upNextTitle)
        assertEquals(0.5f, nowNext.progressFraction, 0.01f)
        assertEquals("Evening SportsDesk" to "Prime Time", main.schedule(testCh))
    }

    @Test
    fun vodMetadataNormalizerCleansTitleRuntimeSynopsisAndBuildsFallbackVisual() {
        val vod =
            Item(
                title = "EN - Blade.Runner.2049.2017.2160p.UHD.BluRay.x265.HDR-YTS.MX",
                url = "https://vod.example.invalid/blade_runner_2049.mkv",
                art = 0,
                live = false,
                genre = "Sci-Fi, Thriller",
                duration = "9840",
                description = "<p>A young blade runner&#39;s discovery &amp; journey.</p>",
                version = "vod_br2049",
            )

        val cleaned = cleanVodTitle(vod.title, vod.releaseYear)
        assertEquals("Blade Runner 2049", cleaned.title)
        assertEquals(2017, cleaned.year)
        assertTrue("4K" in cleaned.qualityBadges)

        assertEquals("2h 44m", formatRuntime(vod.duration))
        assertEquals("A young blade runner's discovery & journey.", cleanSynopsis(vod.description))

        val visual = buildFallbackVodVisual(vod, cleaned.title)
        assertEquals("BR", visual.monogram)
        assertEquals("4K", visual.badge)
        assertEquals("Sci-Fi", visual.genreTag)
        assertEquals("A young blade runner's discovery & journey.", visual.fallbackSynopsis)
        assertTrue(visual.gradientColors.size >= 3)
        // Underlying Item.url and Item.id untouched
        assertEquals("https://vod.example.invalid/blade_runner_2049.mkv", vod.url)
        assertNotEquals("", vod.id)
    }

    @Test
    fun sportsMatchupTaggerBoostsDetroitAndMontrealAndEnablesOneClickTuneIn() {
        val nowMs = 1_750_000_000_000L
        val espnGames =
            listOf(
                Match(
                    league = "NBA",
                    name = "Boston Celtics at Miami Heat",
                    sides = listOf(Side("Boston Celtics", "BOS"), Side("Miami Heat", "MIA")),
                    state = "in",
                    detail = "Q2 5:00",
                    start = nowMs,
                    networks = listOf("TNT"),
                    eventId = "nba_1",
                ),
                Match(
                    league = "NFL",
                    name = "Chicago Bears at Detroit Lions",
                    sides = listOf(Side("Chicago Bears", "CHI"), Side("Detroit Lions", "DET")),
                    state = "in",
                    detail = "Q3 4:10",
                    start = nowMs,
                    networks = listOf("FOX"),
                    eventId = "nfl_1",
                ),
            )

        val liveChannels =
            listOf(
                Item(
                    title = "NHL 04 | Detroit Red Wings vs Montreal Canadiens [FHD]",
                    url = "https://stream.example.invalid/nhl04.m3u8",
                    art = 0,
                    live = true,
                    genre = "NHL Hockey",
                    version = "nhl04",
                ),
                Item(
                    title = "FOX Detroit HD",
                    url = "https://stream.example.invalid/fox_det.m3u8",
                    art = 0,
                    live = true,
                    genre = "Sports",
                    version = "fox_det",
                ),
            )

        val ranked =
            enrichAndRankSportsMatches(
                espnMatches = espnGames,
                channels = liveChannels,
                programs = emptyMap(),
                nowMs = nowMs,
                prefs = emptyMap<String, Any?>(),
            )

        // Both Detroit Lions (NFL) and Detroit Red Wings vs Montreal Canadiens (NHL synthesized)
        // must boost ahead of Celtics at Heat!
        assertEquals(3, ranked.size)
        assertTrue(isFavoriteMatch(ranked[0]))
        assertTrue(isFavoriteMatch(ranked[1]))
        assertFalse(isFavoriteMatch(ranked[2]))
        assertEquals("Boston Celtics at Miami Heat", ranked[2].name)

        // Synthesized NHL channel match must wire directly to the live IPTV channel for 1-click tune-in
        val nhlMatch = ranked.first { it.league == "NHL" }
        assertTrue(nhlMatch.live)
        val matchedChannels = matchGameChannels(nhlMatch, emptyList(), liveChannels)
        assertEquals(listOf(liveChannels[0].id), matchedChannels.map { it.id })
    }

    @Test
    fun healthSweeperHidesDeadDuplicatesAndReceivesPlaybackOutcomes() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences(ChannelHealthSweeper.PREFS_NAME, 0).edit().clear().commit()
        ctx.getSharedPreferences("lantern", 0).edit().clear().commit()
        ctx.getSharedPreferences("mirror_health", 0).edit().clear().commit()

        val sweeper = ChannelHealthSweeper(ctx)
        val espnDead =
            Item(
                title = "US | ESPN HD",
                url = "https://dead.example.invalid/espn1.m3u8",
                art = 0,
                live = true,
                channel = "espn.us",
                version = "espn1",
            )
        val espnHealthy =
            Item(
                title = "US | ESPN Backup 4K",
                url = "https://ok.example.invalid/espn2.m3u8",
                art = 0,
                live = true,
                channel = "espn.us",
                version = "espn2",
            )
        val espnDeadUrlBefore = espnDead.url
        val espnDeadIdBefore = espnDead.id

        // Wire Playback with sweeper and simulate permanent failure on espnDead
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val playback = Playback(ctx, scope)
        try {
            playback.healthSweeper = sweeper
            playback.channelsProvider = { listOf(espnDead, espnHealthy) }
            playback.save("autoFailover", false)
            playback.start(espnDead)
            idle(50)

            // Exhaust reconnect budget to trigger RecoveryAction.FailoverOrFail -> markStreamDead
            val fatal = PlaybackException("HTTP 404", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
            repeat(3) {
                playback.recover(fatal)
                idle(30)
                playback.retry?.cancel()
                playback.retry = null
            }
            playback.recover(fatal)
            idle(60)

            assertTrue(playback.failed)
            assertEquals(StreamHealthStatus.DEAD, sweeper.getStreamStatus(espnDead))

            sweeper.markStreamHealthy(espnHealthy.id, espnHealthy.url)
            val ordered = sweeper.filterAndOrderChannels(listOf(espnDead, espnHealthy))
            assertEquals(listOf(espnHealthy.id), ordered.map { it.id })

            // Never mutates Item.url or Item.id
            assertEquals(espnDeadUrlBefore, espnDead.url)
            assertEquals(espnDeadIdBefore, espnDead.id)
        } finally {
            playback.release()
            scope.cancel()
        }
    }
}
