package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class TitleScrubberTest {
    @Test
    fun scrubsLiveChannelQualityAndRegionPrefixes() {
        val espn = scrubTitle("4K| ESPN UHD", enabled = true)
        assertEquals("ESPN", espn.title)
        assertEquals(listOf("4K", "UHD"), espn.badges)

        val spec = scrubTitle("US| SPECTRUM SPORTS 1", enabled = true)
        assertEquals("SPECTRUM SPORTS 1", spec.title)
        assertEquals(listOf("US"), spec.badges)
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
    fun returnsRawTitleUntouchedWhenDisabled() {
        val raw = "4K| ESPN UHD"
        val off = scrubTitle(raw, enabled = false)
        assertEquals(raw, off.title)
        assertTrue(off.badges.isEmpty())
        assertEquals("", off.subtitle)
    }
}
