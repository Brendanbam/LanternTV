package tv.lantern

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrailerAndCreditsTest {
    @Test fun trailerRoutesStayInsideLantern() {
        val id = "Abcdef123_-"
        listOf(id, "https://youtu.be/$id?t=20", "https://www.youtube.com/watch?v=$id&list=x",
            "https://m.youtube.com/shorts/$id", "https://www.youtube-nocookie.com/embed/$id").forEach {
            assertEquals(id, trailerSource(it)?.videoId)
        }
        val preview = "https://example.org/preview.M4V?token=test"
        assertEquals(preview, trailerSource(preview)?.media)
        assertNull(trailerSource("https://youtube.com.example.org/watch?v=$id"))
        assertNull(trailerSource("javascript:alert(1)"))
        assertNull(trailerSource("https://www.youtube.com/watch?v=invalid"))
        assertEquals(id, parseVodDetails(JSONObject().put("youtube_trailer", id))?.trailerUrl)
    }

    @Test fun unopenedMoviesMatchCreditsAndRejectWrongRemake() {
        val current = Item("The Color of Money (1986)", "one", 0)
        val unopened = Item("4K| Top Gun (MULTI) (1986)", "two", 0)
        val later = Item("Top Gun (2021)", "three", 0)
        val other = Item("Other", "four", 0)
        val credits = lookupCredits("Tom Cruise", "") { u ->
            when {
                "attribute=actorTerm" in u -> """{"results":[{"trackName":"Top Gun","releaseDate":"1986-05-16"}]}"""
                else -> "[]"
            }
        }
        assertFalse(credits.incomplete)
        val result = castMatches("Tom Cruise", listOf(current, unopened, later, other),
            mapOf(current.id to VodDetails(cast = listOf("Tom Cruise"))), credits.titles, "Movies", true)
        assertEquals(listOf(current, unopened), result)
    }

    @Test fun providerCastWorksOfflineWithoutFifteenTitleLimit() {
        val rows = catalogCast(JSONObject("""{"actors":["Tom Cruise",{"name":"Paul Newman"}]}"""))
        val movies = (1..25).map { Item("Film $it", "url$it", 0, castNames = rows) }
        assertEquals(25, castMatches("tom cruise", movies, emptyMap(), emptySet(), "Movies", true).size)
        assertTrue(castMatches("Tom Cruise", movies, emptyMap(), emptySet(), "TV Shows", true).isEmpty())
        assertTrue(lookupCredits("Tom Cruise", "") { error("offline") }.incomplete)
    }

    @Test fun combinedCreditsRespectTypeAndIgnoreCrew() {
        val credits = lookupCredits("Actor Name", "fixture") { u ->
            if ("search/person" in u) """{"results":[{"id":55,"name":"Actor Name"}]}"""
            else """{"cast":[{"name":"Same","media_type":"tv"}],"crew":[{"title":"Other"}]}"""
        }
        val m = Item("Same", "movie", 0)
        val ep = Item("Episode One", "episode", 0, show = "Same")
        assertEquals(listOf(ep), castMatches("Actor Name", listOf(m, ep), emptyMap(), credits.titles, "All", true))
    }
}
