package tv.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VodSortingAndEnglishFilterTest {

    private fun movie(
        id: String,
        title: String,
        genre: String = "[EN] NEW RELEASES",
        addedAt: Long = 1000L,
        rating: String = "7.0",
        year: String = "",
    ) =
        Item(
            title = title,
            url = "http://example.invalid/$id.mp4",
            art = R.drawable.ridge,
            live = false,
            channel = id,
            genre = genre,
            addedAt = addedAt,
            rating = rating,
            year = year,
        )

    @Test
    fun nonEnglishAndJunkFoldersExcludedFromEnglishVodGroups() {
        assertTrue(isEnglishVodGroup("[EN] NEW RELEASES"))
        assertTrue(isEnglishVodGroup("[EN] MOVIES 4K"))
        assertTrue(isEnglishVodGroup("[EN] SERIES 4K"))
        assertTrue(isEnglishVodGroup("[EN] NETFLIX"))

        assertFalse(isEnglishVodGroup("[EN] TURKISH SERIES"))
        assertFalse(isEnglishVodGroup("[EN] KOREAN SERIES"))
        assertFalse(isEnglishVodGroup("[EN] WORLD CUP 2026"))
        assertFalse(isEnglishVodGroup("[EN] 3D MOVIES"))
        assertFalse(isEnglishVodGroup("[EN] YOGA/EXERCISE/FITNESS"))
        assertFalse(isEnglishVodGroup("[EN] QUIBI ORIGINALS"))
        assertFalse(isEnglishVodGroup("[MULTI-LANG] TOP 2026 MOVIES"))
        assertFalse(isEnglishVodGroup("[FR] FILMS"))
        assertFalse(isEnglishVodGroup("[IN] SOUTH INDIA"))
    }

    @Test
    fun vodCategorySortRankPrioritizes4kNewReleasesAndStreamingOverAnime() {
        val movieCats =
            listOf("[EN] ANIME", "[EN] DISNEY SHORTS", "[EN] ACTION/WAR", "[EN] NETFLIX", "[EN] NEW RELEASES", "[EN] MOVIES 4K")
                .sortedBy { vodCategorySortRank(it, series = false) }
        assertEquals(setOf("[EN] MOVIES 4K", "[EN] NEW RELEASES"), movieCats.take(2).toSet())
        assertEquals("[EN] NETFLIX", movieCats[2])
        assertTrue(movieCats.indexOf("[EN] ACTION/WAR") < movieCats.indexOf("[EN] ANIME"))

        val seriesCats =
            listOf("[EN] ANIME", "[EN] KIDS", "[EN] SERIES", "[EN] NETFLIX ", "[EN] LATEST SERIES", "[EN] SERIES 4K")
                .sortedBy { vodCategorySortRank(it, series = true) }
        assertEquals(setOf("[EN] SERIES 4K", "[EN] LATEST SERIES"), seriesCats.take(2).toSet())
        assertEquals("[EN] NETFLIX ", seriesCats[2])
        assertTrue(seriesCats.indexOf("[EN] SERIES") < seriesCats.indexOf("[EN] ANIME"))
    }

    @Test
    fun titleScrubberCleansHyphenYearAndBracketTags() {
        val s1 = scrubTitle("EN| Jimmy - 2026")
        assertEquals("Jimmy", s1.title)
        assertTrue("2026" in s1.badges)

        val s2 = scrubTitle("EN| American Hostage [4K]")
        assertEquals("American Hostage", s2.title)
        assertTrue("4K" in s2.badges)

        val m = movie("1", "EN| Club Kid - 2026")
        assertEquals(2026, m.releaseYear)
        assertEquals("Movies 4K", formatVodCategoryLabel("[EN] MOVIES 4K"))
        assertEquals("Sci-Fi / Fantasy", formatVodCategoryLabel("[EN] SCI-FI/FANTASY"))
    }

    @Test
    fun filterAndSortDeduplicatesAcrossFoldersAndPrefers4kEnglishOverCamOrSub() {
        val items =
            listOf(
                movie("cam", "EN| Dune: Part Two - 2024 [HDCAM]", genre = "[EN] NEW RELEASES", addedAt = 5000L),
                movie("hd", "EN| Dune: Part Two - 2024", genre = "[EN] ACTION/WAR", addedAt = 4000L),
                movie("uhd", "EN| Dune: Part Two - 2024 [4K]", genre = "[EN] MOVIES 4K", addedAt = 3000L),
            )
        val result = filterAndSortLibraryItems(items, query = "", genre = "All", sort = 3, series = false)
        assertEquals(1, result.size)
        assertEquals("uhd", result.first().channel)
    }

    @Test
    fun recentlyAddedDemotesOldAnimeAndSubbedAndTopRatedSortsByRating() {
        val oldAnime = movie("anime", "EN| Castle of Otranto - 1977", genre = "[EN] ANIME", addedAt = 9999L, rating = "6.6")
        val subbed = movie("sub", "EN| Foreign Film - 2026 [SUB]", genre = "[EN] NEW RELEASES", addedAt = 9998L, rating = "9.1")
        val freshEn = movie("fresh", "EN| Jimmy - 2026", genre = "[EN] NEW RELEASES", addedAt = 8000L, rating = "8.4")

        val recent = filterAndSortLibraryItems(listOf(oldAnime, subbed, freshEn), query = "", genre = "All", sort = 3, series = false)
        assertEquals("fresh", recent.first().channel)
        assertEquals("sub", recent.last().channel)

        val topRated = filterAndSortLibraryItems(listOf(oldAnime, subbed, freshEn), query = "", genre = "All", sort = 4, series = false)
        assertEquals(listOf("sub", "fresh", "anime"), topRated.map { it.channel })
    }
}
