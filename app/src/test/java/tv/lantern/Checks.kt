package tv.lantern

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class Checks {
    @Test
    fun importAndGuide() {
        val m =
            playlist(
                """#EXTM3U
#EXTINF:-1 tvg-id="ABC" tvg-country="US",Test
https://example.invalid/a.m3u8
#EXTINF:-1 tvg-id="ABC" tvg-country="US",Duplicate
https://example.invalid/a.m3u8
file:///private
"""
                    .byteInputStream()
            )
        assertEquals("ABC", m.single().channel)
        assertEquals("Test", m.single().title)
        val g =
            guide(
                """<tv><programme channel="ABC" start="20261214110000 +0100" stop="20261214120000 +0100"><title>News</title></programme><programme channel="ABC" start="20261214120000 +0100" stop="20261214130000 +0100"><title>Sport</title></programme></tv>"""
                    .byteInputStream(),
                Instant.parse("2026-12-14T10:30:00Z").toEpochMilli(),
            )
        assertEquals(listOf("News", "Sport"), g["ABC"]!!.map { it.name })
    }

    @Test
    fun poorNetwork() {
        val plan = BufferPlan()
        assertFalse(plan.stall())
        assertTrue(plan.stall())
        repeat(15) { assertFalse(plan.stall()) }
        assertTrue(plan.resilient)
        assertEquals(listOf(1000L, 2500L, 5000L, null), List(4) { plan.retry() })
    }

    @Test
    fun markerBounds() {
        val m = Item("Clip", "one", 0, post = 45000)
        assertNotEquals(m.id, m.copy(version = "two").id)
        assertEquals(45000L, m.safeCredits(Span(40000, 48000), 48000)!!.end)
        assertNull(m.safeCredits(Span(46000, 47000), 48000))
        assertNull(m.safeCredits(Span(-1, 50000), 48000))
        assertEquals(734000L, parseTime("12:14"))
        assertTrue(runCatching { parseTime("1:78") }.isFailure)
    }
}
