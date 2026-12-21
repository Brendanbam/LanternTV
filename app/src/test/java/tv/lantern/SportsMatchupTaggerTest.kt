package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class SportsMatchupTaggerTest {
    @Test
    fun `default favorite teams and aliases match accurately across leagues`() {
        val empty = emptyMap<String, Any>()

        // Detroit Lions (NFL)
        assertTrue(isFavoriteTeam("Detroit Lions", "NFL", empty))
        assertTrue(isFavoriteTeam("Lions", "NFL", empty))
        assertTrue(isFavoriteTeam("DET", "NFL", empty))
        assertTrue(isFavoriteTeam("Detroit Lions", null, empty))

        // Detroit Red Wings (NHL)
        assertTrue(isFavoriteTeam("Detroit Red Wings", "NHL", empty))
        assertTrue(isFavoriteTeam("Red Wings", "NHL", empty))
        assertTrue(isFavoriteTeam("Wings", "NHL", empty))
        assertTrue(isFavoriteTeam("DET", "NHL", empty))

        // Montreal Canadiens (NHL) with and without accent
        assertTrue(isFavoriteTeam("Montreal Canadiens", "NHL", empty))
        assertTrue(isFavoriteTeam("Montréal Canadiens", "NHL", empty))
        assertTrue(isFavoriteTeam("Canadiens", "NHL", empty))
        assertTrue(isFavoriteTeam("Habs", "NHL", empty))
        assertTrue(isFavoriteTeam("MTL", "NHL", empty))

        // Non-favorite Detroit / Lions teams in other leagues must NOT match
        assertFalse(isFavoriteTeam("Detroit Tigers", "MLB", empty))
        assertFalse(isFavoriteTeam("DET", "MLB", empty))
        assertFalse(isFavoriteTeam("Detroit Pistons", "NBA", empty))
        assertFalse(isFavoriteTeam("DET", "NBA", empty))
        assertFalse(isFavoriteTeam("Penn State Nittany Lions", "NCAAF", empty))
        assertFalse(isFavoriteTeam("Lions", "NCAAF", empty))
    }

    @Test
    fun `team_off unstars defaults while team key stars custom favorites`() {
        val lionsOff = mapOf("team_off:Detroit Lions" to true)
        assertFalse(isFavoriteTeam("Detroit Lions", "NFL", lionsOff))
        assertFalse(isFavoriteTeam("Lions", "NFL", lionsOff))
        assertFalse(isFavoriteTeam("DET", "NFL", lionsOff))
        // Red Wings remain favorite even when Lions are turned off
        assertTrue(isFavoriteTeam("Detroit Red Wings", "NHL", lionsOff))
        assertTrue(isFavoriteTeam("DET", "NHL", lionsOff))

        val habsOff = mapOf("team_off:Montreal Canadiens" to true)
        assertFalse(isFavoriteTeam("Montreal Canadiens", "NHL", habsOff))
        assertFalse(isFavoriteTeam("Habs", "NHL", habsOff))
        assertFalse(isFavoriteTeam("MTL", null, habsOff))

        val customFav = mapOf("team:Boston Celtics" to true, "team:Detroit Tigers" to true)
        assertTrue(isFavoriteTeam("Boston Celtics", "NBA", customFav))
        assertTrue(isFavoriteTeam("Celtics", "NBA", customFav))
        assertTrue(isFavoriteTeam("Detroit Tigers", "MLB", customFav))
        assertFalse(isFavoriteTeam("New York Yankees", "MLB", customFav))
    }

    @Test
    fun `isFavoriteMatch respects defaults and team_off preferences`() {
        val lionsMatch =
            Match(
                league = "NFL",
                name = "Detroit Lions at Green Bay Packers",
                sides = listOf(Side("Detroit Lions", "DET"), Side("Green Bay Packers", "GB")),
                state = "in",
                detail = "Q2 4:10",
                start = 1000L,
                networks = listOf("FOX"),
            )
        val tigersMatch =
            Match(
                league = "MLB",
                name = "Detroit Tigers at New York Yankees",
                sides = listOf(Side("Detroit Tigers", "DET"), Side("New York Yankees", "NYY")),
                state = "in",
                detail = "Top 5th",
                start = 1000L,
                networks = listOf("YES"),
            )

        assertTrue(isFavoriteMatch(lionsMatch, emptyMap<String, Any?>()))
        assertFalse(isFavoriteMatch(lionsMatch, mapOf("team_off:Detroit Lions" to true)))
        assertFalse(isFavoriteMatch(tigersMatch, emptyMap<String, Any?>()))
        assertTrue(isFavoriteMatch(tigersMatch, mapOf("team:Detroit Tigers" to true)))
    }

    @Test
    fun `parseSportsMatchup parses messy NFL NHL NBA MLB NCAAF NCAAM IPTV titles`() {
        val nfl = parseSportsMatchup("NFL | 02 - SAT 5pm Detroit Lions at Green Bay Packers")
        assertNotNull(nfl)
        assertEquals("NFL", nfl!!.league)
        assertEquals("Detroit Lions", nfl.awayTeam)
        assertEquals("Green Bay Packers", nfl.homeTeam)
        assertEquals("DET", nfl.awayAbbrev)
        assertEquals("GB", nfl.homeAbbrev)
        assertTrue(nfl.isFavoriteMatch)
        assertEquals(listOf("Detroit Lions"), nfl.matchedFavoriteTeams)

        val nhl = parseSportsMatchup("NHL 05: Detroit Red Wings vs Montreal Canadiens (FHD)")
        assertNotNull(nhl)
        assertEquals("NHL", nhl!!.league)
        assertEquals("Detroit Red Wings", nhl.awayTeam)
        assertEquals("Montreal Canadiens", nhl.homeTeam)
        assertEquals("DET", nhl.awayAbbrev)
        assertEquals("MTL", nhl.homeAbbrev)
        assertTrue(nhl.isFavoriteMatch)
        assertEquals(listOf("Detroit Red Wings", "Montreal Canadiens"), nhl.matchedFavoriteTeams)

        val nba = parseSportsMatchup("NBA - Lakers @ Celtics [LIVE]")
        assertNotNull(nba)
        assertEquals("NBA", nba!!.league)
        assertEquals("Los Angeles Lakers", nba.awayTeam)
        assertEquals("Boston Celtics", nba.homeTeam)
        assertEquals("LAL", nba.awayAbbrev)
        assertEquals("BOS", nba.homeAbbrev)
        assertFalse(nba.isFavoriteMatch)

        val mlb = parseSportsMatchup("MLB: Detroit Tigers vs NY Yankees")
        assertNotNull(mlb)
        assertEquals("MLB", mlb!!.league)
        assertEquals("Detroit Tigers", mlb.awayTeam)
        assertEquals("New York Yankees", mlb.homeTeam)
        assertEquals("DET", mlb.awayAbbrev)
        assertEquals("NYY", mlb.homeAbbrev)
        assertFalse(mlb.isFavoriteMatch)
        assertTrue(mlb.matchedFavoriteTeams.isEmpty())

        val ncaaf = parseSportsMatchup("NCAAF: Michigan Wolverines vs Ohio State Buckeyes")
        assertNotNull(ncaaf)
        assertEquals("NCAAF", ncaaf!!.league)
        assertEquals("Michigan Wolverines", ncaaf.awayTeam)
        assertEquals("Ohio State Buckeyes", ncaaf.homeTeam)

        val ncaam = parseSportsMatchup("NCAAM: Duke vs North Carolina")
        assertNotNull(ncaam)
        assertEquals("NCAAM", ncaam!!.league)
        assertEquals("Duke Blue Devils", ncaam.awayTeam)
        assertEquals("North Carolina Tar Heels", ncaam.homeTeam)
        assertEquals("DUKE", ncaam.awayAbbrev)
        assertEquals("UNC", ncaam.homeAbbrev)
    }

    @Test
    fun `parseSportsMatchup resolves aliases without league prefix and handles EPG fallback`() {
        val nhlAlias = parseSportsMatchup("CA: 03 - Habs vs Wings HD")
        assertNotNull(nhlAlias)
        assertEquals("NHL", nhlAlias!!.league)
        assertEquals("Montreal Canadiens", nhlAlias.awayTeam)
        assertEquals("Detroit Red Wings", nhlAlias.homeTeam)
        assertTrue(nhlAlias.isFavoriteMatch)

        val kingsNhl = parseSportsMatchup("Kings vs Sharks")
        assertEquals("NHL", kingsNhl?.league)

        val kingsNba = parseSportsMatchup("Kings vs Warriors")
        assertEquals("NBA", kingsNba?.league)

        val giantsMlb = parseSportsMatchup("Giants vs Dodgers")
        assertEquals("MLB", giantsMlb?.league)

        val giantsNfl = parseSportsMatchup("Giants vs Cowboys")
        assertEquals("NFL", giantsNfl?.league)

        val sixers = parseSportsMatchup("NBA 07: 76ers vs Celtics [1080p]")
        assertEquals("Philadelphia 76ers", sixers?.awayTeam)
        assertEquals("Boston Celtics", sixers?.homeTeam)

        val rankedCollege = parseSportsMatchup("NCAAM: #12 Duke vs #4 North Carolina (7:00 PM)")
        assertEquals("NCAAM", rankedCollege?.league)
        assertEquals("Duke Blue Devils", rankedCollege?.awayTeam)
        assertEquals("North Carolina Tar Heels", rankedCollege?.homeTeam)

        val epgMatch =
            parseSportsMatchup(
                channelTitle = "TSN 4",
                programTitle = "NHL Hockey · Detroit Red Wings at Montreal Canadiens",
                channelCategory = "Sports",
            )
        assertNotNull(epgMatch)
        assertEquals("NHL", epgMatch!!.league)
        assertEquals("Detroit Red Wings", epgMatch.awayTeam)
        assertEquals("Montreal Canadiens", epgMatch.homeTeam)
        assertTrue(epgMatch.isFavoriteMatch)

        val descFallback =
            parseSportsMatchup(
                channelTitle = "FOX 2 Detroit",
                programTitle = "",
                programDescription = "Detroit Lions at Chicago Bears",
            )
        assertNotNull(descFallback)
        assertEquals("NFL", descFallback!!.league)
        assertEquals("Detroit Lions", descFallback.awayTeam)
        assertEquals("Chicago Bears", descFallback.homeTeam)
    }

    @Test
    fun `parseSportsMatchup rejects non-game shows and non-sports titles`() {
        assertNull(parseSportsMatchup("ESPN", "Sportscenter"))
        assertNull(parseSportsMatchup("NFL Network", "NFL Live: Lions vs Packers"))
        assertNull(parseSportsMatchup("FOX Sports", "Pre-game: Detroit Lions at Green Bay Packers"))
        assertNull(parseSportsMatchup("NHL Network", "Detroit Red Wings vs Montreal Canadiens Highlights"))
        assertNull(parseSportsMatchup("NFL 02: Detroit Lions at Green Bay Packers", "Replay"))
        assertNull(parseSportsMatchup("NBA TV", "NBA Postgame: Lakers vs Celtics"))
        assertNull(parseSportsMatchup("HBO", "Alien vs Predator"))
        assertNull(parseSportsMatchup("USA Network", "Premier League: Arsenal vs Chelsea"))
    }

    @Test
    fun `enrichAndRankSportsMatches synthesizes deduplicates attaches channels and ranks favorites first`() {
        val nowMs = 1_000_000L

        val espnLiveClose =
            Match(
                league = "NBA",
                name = "Los Angeles Lakers at Boston Celtics",
                sides = listOf(Side("Los Angeles Lakers", "LAL", points = "102"), Side("Boston Celtics", "BOS", points = "104")),
                state = "in",
                detail = "4th 0:45",
                start = nowMs - 3600_000L,
                networks = listOf("TNT"),
                eventId = "401001",
            )
        val espnLiveBlowout =
            Match(
                league = "MLB",
                name = "Detroit Tigers at New York Yankees",
                sides = listOf(Side("Detroit Tigers", "DET", points = "2"), Side("New York Yankees", "NYY", points = "9")),
                state = "in",
                detail = "Top 7th",
                start = nowMs - 5400_000L,
                networks = listOf("YES Network"),
                eventId = "401002",
            )
        val espnUpcoming =
            Match(
                league = "NFL",
                name = "Kansas City Chiefs at Buffalo Bills",
                sides = listOf(Side("Kansas City Chiefs", "KC"), Side("Buffalo Bills", "BUF")),
                state = "pre",
                detail = "8:20 PM",
                start = nowMs + 7200_000L,
                networks = listOf("NBC"),
                eventId = "401003",
            )
        val espnFinal =
            Match(
                league = "NBA",
                name = "Miami Heat at Chicago Bulls",
                sides = listOf(Side("Miami Heat", "MIA", points = "98"), Side("Chicago Bulls", "CHI", points = "105")),
                state = "post",
                detail = "Final",
                start = nowMs - 14400_000L,
                networks = listOf("NBA TV"),
                eventId = "401004",
            )
        val espnFavUpcoming =
            Match(
                league = "NHL",
                name = "Montreal Canadiens at Toronto Maple Leafs",
                sides = listOf(Side("Montreal Canadiens", "MTL"), Side("Toronto Maple Leafs", "TOR")),
                state = "pre",
                detail = "7:00 PM",
                start = nowMs + 3600_000L,
                networks = listOf("Sportsnet"),
                eventId = "401005",
            )

        val channels =
            listOf(
                Item("--- SPORTS ---", "", 0, live = true),
                Item(
                    title = "NFL | 02 - SAT 5pm Detroit Lions at Green Bay Packers",
                    url = "https://example.invalid/lions.m3u8",
                    art = 0,
                    live = true,
                    channel = "nfl02",
                ),
                Item(
                    title = "TSN 4",
                    url = "https://example.invalid/tsn4.m3u8",
                    art = 0,
                    live = true,
                    channel = "tsn4",
                ),
                Item(
                    title = "NHL 06: Red Wings vs Senators (FHD)",
                    url = "https://example.invalid/wings2.m3u8",
                    art = 0,
                    live = true,
                    channel = "nhl06",
                ),
                Item(
                    title = "NBA - Lakers @ Celtics [LIVE]",
                    url = "https://example.invalid/nba1.m3u8",
                    art = 0,
                    live = true,
                    channel = "nba01",
                ),
                Item(
                    title = "NFL 09: Cowboys vs Eagles",
                    url = "https://example.invalid/nfl09.m3u8",
                    art = 0,
                    live = true,
                    channel = "nfl09",
                ),
            )

        val programs =
            mapOf(
                "tsn4" to listOf(Program(nowMs - 1000L, nowMs + 3600_000L, "Detroit Red Wings at Ottawa Senators", category = "NHL")),
                "nfl09" to listOf(Program(nowMs - 1000L, nowMs + 3600_000L, "Pre-game: Cowboys vs Eagles")),
            )

        val ranked =
            enrichAndRankSportsMatches(
                espnMatches = listOf(espnFinal, espnUpcoming, espnLiveBlowout, espnLiveClose, espnFavUpcoming),
                channels = channels,
                programs = programs,
                nowMs = nowMs,
                prefs = emptyMap<String, Any?>(),
            )

        // Pre-game channel (nfl09) should NOT be synthesized; Lions and Red Wings games ARE synthesized (deduped across TSN 4 + NHL 06)
        assertEquals(7, ranked.size)

        // Order:
        // 0: Favorite live (Detroit Red Wings synthesized from TSN 4 + NHL 06, started at nowMs - 1000L)
        // 1: Favorite live (Detroit Lions synthesized from channel title, started at nowMs)
        // 2: Favorite upcoming (Montreal Canadiens) — favorite ALWAYS before non-favorite live close!
        // 3: Non-favorite live close (Lakers at Celtics, diff = 2 <= 5)
        // 4: Non-favorite live (Tigers at Yankees)
        // 5: Non-favorite upcoming (Chiefs at Bills)
        // 6: Non-favorite final (Heat at Bulls)
        assertTrue(ranked[0].name.contains("Detroit Red Wings"))
        assertTrue(ranked[1].name.contains("Detroit Lions"))
        assertTrue(ranked[2].name.contains("Montreal Canadiens"))
        assertEquals("401001", ranked[3].eventId)
        assertEquals("401002", ranked[4].eventId)
        assertEquals("401003", ranked[5].eventId)
        assertEquals("401004", ranked[6].eventId)

        // Verify one-click channel matching works for synthesized games (including EPG-only TSN 4)
        val wingsChannels = matchGameChannels(ranked[0], emptyList(), channels)
        assertEquals(setOf("tsn4", "nhl06"), wingsChannels.map { it.channel }.toSet())

        val lionsChannels = matchGameChannels(ranked[1], emptyList(), channels)
        assertEquals(1, lionsChannels.size)
        assertEquals("nfl02", lionsChannels.first().channel)
    }

    @Test
    fun `enrichAndRankSportsMatches orders favorite tiers and respects team_off and custom stars`() {
        val nowMs = 2_000_000L
        val favFinal =
            Match(
                league = "NHL",
                name = "Montreal Canadiens at Boston Bruins",
                sides = listOf(Side("Montreal Canadiens", "MTL", points = "4"), Side("Boston Bruins", "BOS", points = "2")),
                state = "post",
                detail = "Final",
                start = nowMs - 10_000L,
                networks = listOf("NESN"),
                eventId = "1",
            )
        val favLiveClose =
            Match(
                league = "NHL",
                name = "Detroit Red Wings at Chicago Blackhawks",
                sides = listOf(Side("Detroit Red Wings", "DET", points = "2"), Side("Chicago Blackhawks", "CHI", points = "2")),
                state = "in",
                detail = "3rd 2:10",
                start = nowMs - 5_000L,
                networks = listOf("FDSN"),
                eventId = "2",
            )
        val lionsLiveBlowout =
            Match(
                league = "NFL",
                name = "Detroit Lions at Minnesota Vikings",
                sides = listOf(Side("Detroit Lions", "DET", points = "35"), Side("Minnesota Vikings", "MIN", points = "10")),
                state = "in",
                detail = "4th 6:00",
                start = nowMs - 6_000L,
                networks = listOf("FOX"),
                eventId = "3",
            )
        val celticsLiveClose =
            Match(
                league = "NBA",
                name = "Boston Celtics at New York Knicks",
                sides = listOf(Side("Boston Celtics", "BOS", points = "99"), Side("New York Knicks", "NYK", points = "98")),
                state = "in",
                detail = "4th 1:00",
                start = nowMs - 4_000L,
                networks = listOf("ESPN"),
                eventId = "4",
            )

        // Lions turned off, Celtics starred by user
        val prefs = mapOf("team_off:Detroit Lions" to true, "team:Boston Celtics" to true)
        val ranked =
            enrichAndRankSportsMatches(
                espnMatches = listOf(favFinal, lionsLiveBlowout, celticsLiveClose, favLiveClose),
                channels = emptyList(),
                programs = emptyMap(),
                nowMs = nowMs,
                prefs = prefs,
            )

        // Expected order:
        // 0: Red Wings live close (fav, live close, start = nowMs - 5000)
        // 1: Celtics live close (user-starred fav, live close, start = nowMs - 4000)
        // 2: Canadiens final (fav, final) — favorite ALWAYS before non-fav live!
        // 3: Lions live blowout (unstarred via team_off, non-fav live)
        assertEquals(listOf("2", "4", "1", "3"), ranked.map { it.eventId })
    }
}
