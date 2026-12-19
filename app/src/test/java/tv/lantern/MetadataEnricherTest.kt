package tv.lantern

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MetadataEnricherTest {
    @Test
    fun `parseItunesMovie and mergeVodDetails preserve primary fields and fill missing trailer and rating`() {
        val itunes = JSONObject(
            """
            {
              "results": [{
                "trackName": "Munich",
                "releaseDate": "2005-12-23T08:00:00Z",
                "artworkUrl100": "https://example.invalid/100x100bb.jpg",
                "contentAdvisoryRating": "R",
                "previewUrl": "https://example.invalid/trailer.m4v",
                "longDescription": "Based on true events."
              }]
            }
            """.trimIndent()
        )
        val enriched = MetadataEnricher.parseItunesMovie(itunes, ArtworkQuery("Munich", 2005, false))
        assertNotNull(enriched)
        assertEquals("R", enriched!!.ageRating)
        assertEquals("https://example.invalid/trailer.m4v", enriched.trailerUrl)

        val merged = mergeVodDetails(VodDetails(plot = "Provider plot"), enriched)!!
        assertEquals("Provider plot", merged.plot)
        assertEquals("R", merged.ageRating)
        assertEquals("https://example.invalid/trailer.m4v", merged.trailerUrl)
    }
}
