package tv.lantern

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportsEnhancementsTest {
    @Test
    fun `parseStandings extracts conference groups and team records`() {
        val json = JSONObject(
            """
            {
              "children": [{
                "name": "Eastern Conference",
                "standings": {
                  "entries": [{
                    "team": { "displayName": "Boston Celtics", "abbreviation": "BOS" },
                    "stats": [
                      { "name": "wins", "abbreviation": "W", "displayValue": "45" },
                      { "name": "losses", "abbreviation": "L", "displayValue": "12" },
                      { "name": "winPercent", "abbreviation": "PCT", "displayValue": ".789" },
                      { "name": "streak", "abbreviation": "STRK", "displayValue": "W4" }
                    ]
                  }]
                }
              }]
            }
            """.trimIndent()
        )
        val groups = parseStandings(json)
        assertEquals(1, groups.size)
        assertEquals("Eastern Conference", groups.first().title)
        assertEquals("Boston Celtics", groups.first().teams.first().teamName)
        assertEquals("45", groups.first().teams.first().wins)
        assertEquals("W4", groups.first().teams.first().streak)
    }

    @Test
    fun `detectCrunchTimeGame prioritizes followed teams in close live games`() {
        val g1 = Match("NBA", "A at B", listOf(Side("Team A", "A", points = "90"), Side("Team B", "B", points = "91")), "in", "1:10 - 4th", 0L, listOf("ESPN"), eventId = "1")
        val g2 = Match("NBA", "C at D", listOf(Side("Team C", "C", points = "95"), Side("Team D", "D", points = "96")), "in", "0:45 - 4th", 0L, listOf("TNT"), eventId = "2")
        val picked = detectCrunchTimeGame(listOf(g1, g2), setOf("Team C"))
        assertEquals("2", picked?.eventId)
    }
}
