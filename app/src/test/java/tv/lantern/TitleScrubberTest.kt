package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class TitleScrubberTest {
    @Test
    fun scrubsLiveChannelQualityAndRegionPrefixes() {
        val espn = scrubTitle("4K| ESPN UHD", enabled = true, includeRegionBadges = true)
        assertEquals("ESPN", espn.title)
        assertEquals(listOf("4K", "UHD"), espn.badges)

        val spec = scrubTitle("US| SPECTRUM SPORTS 1", enabled = true, includeRegionBadges = true)
        assertEquals("SPECTRUM SPORTS 1", spec.title)
        assertEquals(listOf("US"), spec.badges)
    }

    @Test
    fun scrubsRealIptvShowAndMovieTitlesWithoutRegionClutter() {
        val s1 = scrubTitle("1899 4K", enabled = true)
        assertEquals("1899", s1.title)
        assertEquals(listOf("4K"), s1.badges)

        val s2 = scrubTitle("The Blacklist 4K (US)", enabled = true)
        assertEquals("The Blacklist", s2.title)
        assertEquals(listOf("4K"), s2.badges)

        val s3 = scrubTitle("The Widow (GB)", enabled = true)
        assertEquals("The Widow", s3.title)
        assertTrue(s3.badges.isEmpty())

        val s4 = scrubTitle("Spider-Noir 4K (US)", enabled = true)
        assertEquals("Spider-Noir", s4.title)
        assertEquals(listOf("4K"), s4.badges)
    }

    @Test
    fun scrubsDirectorAllCapsDumpAndPreservesYear() {
        val munich = scrubTitle("Munich (2005) STEVEN SPIELBERG", enabled = true)
        assertEquals("Munich", munich.title)
        assertEquals("2005 · Steven Spielberg", munich.subtitle)
    }

    @Test
    fun scrubsTrailingMultiSubAndYearIntoBadges() {
        val brutalist = scrubTitle("The Brutalist (2024) (MULTI SUB)", enabled = true)
        assertEquals("The Brutalist", brutalist.title)
        assertTrue("MULTI SUB" in brutalist.badges)
        assertTrue("2024" in brutalist.badges)
    }

    @Test
    fun formatsRatingsCleanlyToOneDecimal() {
        assertEquals("7.7", formatRating("7.733"))
        assertEquals("6.9", formatRating("6.928"))
        assertEquals("8.0", formatRating("8"))
        assertEquals("", formatRating("0"))
        assertEquals("", formatRating(""))
    }

    @Test
    fun returnsRawTitleUntouchedWhenDisabled() {
        val raw = "4K| ESPN UHD"
        val off = scrubTitle(raw, enabled = false)
        assertEquals(raw, off.title)
        assertTrue(off.badges.isEmpty())
        assertEquals("", off.subtitle)
    }

    @Test
    fun scrubsProviderNoisePrefixesAndRawSuffixes() {
        val nba1 = scrubTitle("TV| NBA TV RAW", enabled = true)
        assertEquals("NBA TV", nba1.title)
        assertTrue(nba1.badges.isEmpty())

        val nba2 = scrubTitle("PRIME| NBA TV HDTV RAW", enabled = true)
        assertEquals("NBA TV", nba2.title)
        assertTrue(nba2.badges.isEmpty())

        val color = scrubTitle("The Color Of Money (MULTI) PAUL NEWMAN", enabled = true)
        assertEquals("The Color Of Money", color.title)
        assertEquals("Paul Newman", color.subtitle)
        assertTrue("MULTI" in color.badges)
    }
}
