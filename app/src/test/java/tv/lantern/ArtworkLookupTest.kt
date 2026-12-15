package tv.lantern

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArtworkLookupTest {
    @Test
    fun looksUpTheSeriesNameAndMatchesItsPremiereYear() {
        val episode =
            Item(
                "Pilot",
                "https://example.invalid/episode",
                0,
                show = "EN - The Blacklist 4K (2013) (US)",
                season = 1,
                episode = 1,
            )
        val query = requireNotNull(episode.artworkQuery())
        assertEquals(ArtworkQuery("The Blacklist", 2013, true), query)
        val source = ArtworkLookup { url ->
            assertEquals("https://api.tvmaze.com/search/shows?q=The%20Blacklist", url)
            """[
                {"show":{"name":"The Blacklist","premiered":"1999-01-01","image":{"medium":"https://example.invalid/wrong.jpg"}}},
                {"show":{"name":"The Blacklist","premiered":"2013-09-23","image":{"medium":"https://example.invalid/right.jpg"},"url":"https://www.tvmaze.com/shows/1"}}
            ]"""
        }
        assertEquals("https://example.invalid/right.jpg", source.find(query)?.imageUrl)
        assertNull(source.find(query.copy(year = 2014)))
        assertNull(episode.copy(live = true).artworkQuery())
    }

    @Test
    fun filmLookupRequiresFreeArtworkAndMatchingFilmYear() {
        val source = ArtworkLookup { url ->
            assertTrue(url.contains("pilicense=free"))
            """{"query":{"pages":[
                {"title":"Cleopatra (1934 film)","categories":[{"title":"Category:1934 films"}],"thumbnail":{"source":"https://upload.wikimedia.org/wrong.jpg"},"pageimage":"Wrong.jpg"},
                {"title":"Cleopatra (1963 film)","categories":[{"title":"Category:1963 films"}],"thumbnail":{"source":"https://upload.wikimedia.org/right.jpg"},"pageimage":"Right film.jpg"}
            ]}}"""
        }
        assertEquals(
            ArtworkMatch(
                "https://upload.wikimedia.org/right.jpg",
                "https://en.wikipedia.org/wiki/File:Right%20film.jpg",
                "Wikimedia",
            ),
            source.find(ArtworkQuery("Cleopatra", 1963, false)),
        )
        assertNull(source.find(ArtworkQuery("Cleopatra", 1970, false)))
        assertNull(source.find(ArtworkQuery("Cleopatra", null, false)))
    }
}
