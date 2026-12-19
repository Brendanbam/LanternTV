package tv.lantern

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrailerPlaybackTest {
    @Test fun onlyMatchingMovieCanReplaceFailedEmbed() {
        val data = JSONObject("""{"results":[
            {"trackName":"Unrelated","releaseDate":"1986","previewUrl":"https://example.com/wrong.mov"},
            {"trackName":"Top Gun","releaseDate":"2020","previewUrl":"https://example.com/remake.mov"},
            {"trackName":"Top Gun","releaseDate":"1986","previewUrl":"https://example.com/play.m4v?clip=1"}
        ]}""")
        val q = ArtworkQuery("Top Gun", 1986, false)
        assertEquals("https://example.com/play.m4v?clip=1", matchingPreview(q, data))
        assertNull(matchingPreview(q.copy(series = true), data))
        assertNull(matchingPreview(q.copy(year = 2000), data))
    }

    @Test fun pageHasPlaybackAndFailureCallbacks() {
        val page = trailerPage("abc123xyz00", "https://tv.lantern.us")
        for (token in listOf("onReady", "onError", "onStateChange", "onAutoplayBlocked", "https://tv.lantern.us")) {
            assertTrue(page.contains(token))
        }
        assertTrue(runCatching { trailerPage("bad'input", "https://tv.lantern.us") }.isFailure)
    }
}
