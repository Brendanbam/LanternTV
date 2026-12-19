package tv.lantern

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DashboardTest {
    val ch = Item("US | FOX HD", "", 0, true, "x")
    val time = java.time.Instant.parse("2026-12-14T15:00:00Z").toEpochMilli()

    @Test
    fun scoreboard() {
        val root =
            JSONObject(
                """{"events":[{"date":"2026-12-14T14:00Z","name":"Detroit Lions at Green Bay Packers","status":{"type":{"state":"in","shortDetail":"Q3"}},"competitions":[{"broadcasts":[{"names":["FOX"]}],"competitors":[{"team":{"displayName":"Detroit Lions"},"score":"24"},{"team":{"displayName":"Green Bay Packers"},"score":"17"}]}]}]}"""
            )
        val m = parseBoard(root, "NFL", time).single()
        assertTrue(m.close)
        assertEquals("24", m.sides.first().points)
        assertEquals(listOf(ch), networkOptions(m, listOf(ch, ch.copy(title = "FOX2"))))
        fun air(title: String) = Airing(ch, Program(time, time + 10000, title), true)
        assertTrue(verified(m, air("NFL Football: Lions vs Packers")))
        assertFalse(verified(m, air("Lions vs Packers highlights")))
        assertFalse(verified(m, air("Lions vs Cowboys")))
        assertFalse(verified(m, air("NFL Football")))
    }

    @Test
    fun guideEvents() {
        val list =
            events(
                listOf(ch),
                mapOf(
                    "x" to
                        listOf(
                            Program(time - 10, time, "Oscars"),
                            Program(time, time + 100, "MTV VMAs"),
                            Program(time + 100, time + 200, "UFC 300"),
                            Program(time + 90000000, time + 90000100, "Emmys"),
                        )
                ),
                time,
            )
        assertEquals(2, list.size)
        assertTrue(eventPattern.containsMatchIn(list.first().program.name))
        assertTrue(list.last().sport)
    }

    @Test
    fun channelArt() {
        val c =
            playlist(
                    """#EXTM3U
#EXTINF:-1 tvg-id="ABC" tvg-country="US" tvg-logo="https://example.invalid/image" group-title="Sports",Test
https://example.invalid/abc
"""
                        .byteInputStream()
                )
                .single()
        assertEquals("Sports", c.genre)
        assertEquals("https://example.invalid/image", c.artworkUrl)
    }

    @Test
    fun weeklyScheduleParsing() {
        val zone = java.time.ZoneId.systemDefault()
        val from = java.time.LocalDate.of(2026, 12, 15)
        val to = java.time.LocalDate.of(2026, 12, 20)
        fun iso(d: java.time.LocalDate, h: Int) =
            d.atTime(h, 0).atZone(zone).toOffsetDateTime().toString()

        val root =
            JSONObject(
                """{"events":[
                    {"id":"10","date":"${iso(from.minusDays(1), 19)}","name":"Yesterday Game","competitions":[{"broadcasts":[{"names":["CBS"]}],"competitors":[{"team":{"displayName":"A"}},{"team":{"displayName":"B"}}]}]},
                    {"id":"11","date":"${iso(from, 20)}","name":"Tomorrow Game","competitions":[{"broadcasts":[{"names":["ESPN"]}],"competitors":[{"team":{"displayName":"Celtics","abbreviation":"BOS"}},{"team":{"displayName":"Knicks","abbreviation":"NYK"}}]}]},
                    {"id":"12","date":"${iso(from.plusDays(3), 18)}","name":"Midweek Game","competitions":[{"broadcasts":[{"names":["TNT"]}],"competitors":[{"team":{"displayName":"Lakers","abbreviation":"LAL"}},{"team":{"displayName":"Heat","abbreviation":"MIA"}}]}]},
                    {"id":"13","date":"${iso(to.plusDays(1), 19)}","name":"Too Far Game","competitions":[{"broadcasts":[{"names":["FOX"]}],"competitors":[{"team":{"displayName":"X"}},{"team":{"displayName":"Y"}}]}]}
                ]}"""
            )
        val list = parseSchedule(root, "NBA", from, to)
        assertEquals(2, list.size)
        assertEquals(listOf("Tomorrow Game", "Midweek Game"), list.map { it.name })
        assertEquals(listOf("ESPN"), list.first().networks)
        assertEquals("BOS", list.first().sides.first().short)
    }

    @Test
    fun gameChannelMatchingExcludesUnrelatedChannels() {
        val game =
            Match(
                league = "NHL",
                name = "San Jose Sharks at Vancouver Canucks",
                sides = listOf(Side("San Jose Sharks", "SJ"), Side("Vancouver Canucks", "VAN")),
                state = "in",
                detail = "3:31 - 3rd",
                start = time,
                networks = listOf("ESPN+", "NBCSCA"),
            )
        val espnPlusGame = Item("ESPN+ 12: Sharks vs Canucks", "https://example.invalid/1", 0, true, "e1")
        val nbcsca = Item("US| NBC Sports California HD", "https://example.invalid/2", 0, true, "e2")
        val diy = Item("US| DIY CHANNEL HD", "https://example.invalid/3", 0, true, "e3")
        val ae = Item("US| A&E HD", "https://example.invalid/4", 0, true, "e4")
        val sep = Item("##### ENTERTAINMENT #####", "https://example.invalid/5", 0, true, "e5")

        val matched = matchGameChannels(game, emptyList(), listOf(diy, sep, nbcsca, ae, espnPlusGame))
        assertEquals(listOf(espnPlusGame.id, nbcsca.id), matched.map { it.id })

        val noMatchGame = game.copy(
            name = "Other Teams",
            sides = listOf(Side("Team Alpha", "TA"), Side("Team Beta", "TB")),
            networks = listOf("SOME_UNKNOWN_NET"),
        )
        assertTrue(matchGameChannels(noMatchGame, emptyList(), listOf(diy, ae, sep)).isEmpty())
    }

    @Test
    fun avoidsFalsePositivesInSportsEventsAndNetworkAliases() {
        val now = 1_700_000_000_000L
        val usaGame =
            Match(
                league = "NHL",
                name = "Rangers at Devils",
                sides = listOf(Side("New York Rangers", "NYR"), Side("New Jersey Devils", "NJD")),
                state = "in",
                detail = "10:00 - 1st",
                start = now,
                networks = listOf("USA"),
            )
        val usaNetwork = Item("US| USA Network HD", "https://example.invalid/1", 0, true, "u1")
        val usaCnn = Item("USA| CNN HD", "https://example.invalid/2", 0, true, "u2")
        val matched = matchGameChannels(usaGame, emptyList(), listOf(usaCnn, usaNetwork))
        assertEquals(listOf(usaNetwork.id), matched.map { it.id })

        assertFalse(sportsPattern.containsMatchIn("Alien vs. Predator"))
        assertFalse(eventPattern.containsMatchIn("Law & Order: Special Victims Unit"))
        assertTrue(eventPattern.containsMatchIn("MTV Video Music Awards"))
        assertTrue(eventPattern.containsMatchIn("Holiday Special Live"))
    }

    @Test
    fun matchesRichLiveTvCategoriesAccurately() {
        val tnt = Item("US| TNT HD", "https://example.invalid/1", 0, true, genre = "US| ENTERTAINMENT")
        val cnn = Item("US| CNN HD", "https://example.invalid/2", 0, true, genre = "US| NEWS")
        val wnbc = Item("US| NBC 4 New York", "https://example.invalid/3", 0, true, genre = "US| LOCAL")
        val hbo = Item("US| HBO East", "https://example.invalid/4", 0, true, genre = "US| MOVIES")
        val natGeo = Item("US| National Geographic", "https://example.invalid/5", 0, true, genre = "US| DOC")
        val hgtv = Item("US| HGTV HD", "https://example.invalid/6", 0, true, genre = "US| LIFESTYLE")
        val disney = Item("US| Disney Channel", "https://example.invalid/7", 0, true, genre = "US| KIDS")
        val mtv = Item("US| MTV Live", "https://example.invalid/8", 0, true, genre = "US| MUSIC")
        val office247 = Item("24/7 The Office", "https://example.invalid/9", 0, true, genre = "24/7 SHOWS")

        assertTrue(matchesLiveCategory(tnt, "Entertainment"))
        assertTrue(matchesLiveCategory(cnn, "News"))
        assertTrue(matchesLiveCategory(wnbc, "Local"))
        assertTrue(matchesLiveCategory(hbo, "Movies"))
        assertTrue(matchesLiveCategory(natGeo, "Documentary"))
        assertTrue(matchesLiveCategory(hgtv, "Lifestyle"))
        assertTrue(matchesLiveCategory(disney, "Kids"))
        assertTrue(matchesLiveCategory(mtv, "Music"))
        assertTrue(matchesLiveCategory(office247, "24/7"))
        assertFalse(matchesLiveCategory(cnn, "Kids"))
        assertTrue(matchesLiveCategory(cnn, "All"))

        val idChannel = Item("US| Investigation Discovery", "https://example.invalid/10", 0, true, genre = "US| CRIME")
        val comedyCentral = Item("US| Comedy Central HD", "https://example.invalid/11", 0, true, genre = "US| COMEDY")
        val amc = Item("US| AMC HD", "https://example.invalid/12", 0, true, genre = "US| DRAMA")
        val grit = Item("US| Grit Westerns", "https://example.invalid/13", 0, true, genre = "US| WESTERNS")
        val syfy = Item("US| Syfy HD", "https://example.invalid/14", 0, true, genre = "US| SCI-FI")
        val foodNet = Item("US| Food Network", "https://example.invalid/15", 0, true, genre = "US| FOOD")
        val motorTrend = Item("US| MotorTrend HD", "https://example.invalid/16", 0, true, genre = "US| AUTO")
        val cnbc = Item("US| CNBC HD", "https://example.invalid/17", 0, true, genre = "US| BUSINESS")
        val ppv = Item("US| PPV Event 1", "https://example.invalid/18", 0, true, genre = "US| PPV")

        assertTrue(matchesLiveCategory(idChannel, "Crime & Mystery"))
        assertTrue(matchesLiveCategory(comedyCentral, "Comedy"))
        assertTrue(matchesLiveCategory(amc, "Drama"))
        assertTrue(matchesLiveCategory(grit, "Westerns & Classics"))
        assertTrue(matchesLiveCategory(syfy, "Action & Sci-Fi"))
        assertTrue(matchesLiveCategory(foodNet, "Food & Home"))
        assertTrue(matchesLiveCategory(motorTrend, "Outdoor & Auto"))
        assertTrue(matchesLiveCategory(cnbc, "Weather & Business"))
        assertTrue(matchesLiveCategory(ppv, "PPV & Live Events"))
    }

    @Test
    fun `parseVodDetails extracts plot cast director genre runtime rating and backdrop`() {
        val info = JSONObject(
            """
            {
              "plot": "A fast-paced pool hall drama.",
              "cast": "Paul Newman, Tom Cruise, Mary Elizabeth Mastrantonio",
              "director": "Martin Scorsese",
              "genre": "Drama / Sport",
              "duration": "119 min",
              "releasedate": "1986-10-17",
              "rating": "7.0",
              "backdrop_path": ["https://example.invalid/backdrop.jpg"]
            }
            """.trimIndent()
        )
        val details = parseVodDetails(info)
        assertNotNull(details)
        assertEquals("A fast-paced pool hall drama.", details!!.plot)
        assertEquals(listOf("Paul Newman", "Tom Cruise", "Mary Elizabeth Mastrantonio"), details.cast)
        assertEquals("Martin Scorsese", details.director)
        assertEquals("Drama / Sport", details.genre)
        assertEquals("119 min", details.duration)
        assertEquals("1986-10-17", details.releaseDate)
        assertEquals("7.0", details.rating)
        assertEquals("https://example.invalid/backdrop.jpg", details.backdropUrl)
    }

    @Test
    fun `gameStats parses team summaries player headshots and shot coordinates`() {
        val root = JSONObject(
            """
            {
              "header": {
                "competitions": [{
                  "competitors": [
                    {
                      "homeAway": "away",
                      "score": "90",
                      "team": { "id": "28", "abbreviation": "TOR", "displayName": "Toronto Raptors" }
                    },
                    {
                      "homeAway": "home",
                      "score": "91",
                      "team": { "id": "9", "abbreviation": "GS", "displayName": "Golden State Warriors" }
                    }
                  ],
                  "status": { "type": { "shortDetail": "10:11 - 4th" } }
                }]
              },
              "boxscore": {
                "teams": [
                  {
                    "team": { "id": "28", "abbreviation": "TOR", "displayName": "Toronto Raptors" },
                    "statistics": [
                      { "name": "fieldGoalsMade-fieldGoalsAttempted", "label": "FG", "displayValue": "33-70" }
                    ]
                  },
                  {
                    "team": { "id": "9", "abbreviation": "GS", "displayName": "Golden State Warriors" },
                    "statistics": [
                      { "name": "fieldGoalsMade-fieldGoalsAttempted", "label": "FG", "displayValue": "35-65" }
                    ]
                  }
                ],
                "players": [
                  {
                    "team": { "id": "9", "abbreviation": "GS", "displayName": "Golden State Warriors" },
                    "statistics": [{
                      "labels": ["MIN", "PTS", "FG", "REB", "AST"],
                      "athletes": [{
                        "athlete": {
                          "displayName": "Stephen Curry",
                          "jersey": "30",
                          "position": { "abbreviation": "G" },
                          "headshot": { "href": "https://example.invalid/curry.png" }
                        },
                        "stats": ["25", "14", "3-7", "4", "4"]
                      }]
                    }]
                  }
                ]
              },
              "plays": [
                {
                  "text": "Stephen Curry makes 26-foot three point jumper",
                  "shootingPlay": true,
                  "scoringPlay": true,
                  "team": { "id": "9" },
                  "coordinate": { "x": 25.0, "y": 28.0 },
                  "period": { "displayValue": "4th" },
                  "clock": { "displayValue": "10:11" }
                }
              ]
            }
            """.trimIndent()
        )
        val stats = gameStats(root)
        assertTrue(stats.teamSummaries.isNotEmpty())
        assertEquals("away", if (stats.teamSummaries[0].abbrev == "TOR") "away" else "home")
        assertEquals("home", if (stats.teamSummaries[1].abbrev == "GS") "home" else "away")
        assertEquals(1, stats.playerGroups.size)
        val curry = stats.playerGroups.first().second.first()
        assertEquals("Stephen Curry", curry.name)
        assertEquals("https://example.invalid/curry.png", curry.headshotUrl)
        assertEquals(1, stats.shots.size)
        assertTrue(stats.shots.first().made)
    }
}
