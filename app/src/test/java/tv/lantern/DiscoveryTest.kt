package tv.lantern

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    val time = Instant.parse("2026-12-14T16:00:00Z").toEpochMilli()
    val channel = Item("FOX", "a", 0, true, "abc")
    val guideData =
        guide(
            """<tv><programme channel="abc" start="20261214150000 +0000" stop="20261214170000 +0000"><title>Football</title><sub-title>Lions vs Packers</sub-title><category>Sports</category><icon src="https://example.invalid/poster"/></programme><programme channel="abc" start="20261214170000 +0000" stop="20261214173000 +0000"><title>Tonight</title><category>Awards</category><icon src="file:///private"/></programme></tv>"""
                .byteInputStream(),
            time,
        )

    @Test
    fun guideArt() {
        val data = guideData.getValue("abc")
        assertEquals("https://example.invalid/poster", data.first().image)
        assertTrue(data.last().special)
        assertNull(data.last().image)
        assertEquals("Tonight", data.last().label)
    }

    @Test
    fun programSearch() {
        assertEquals(
            "Football · Lions vs Packers",
            searchLibrary("packers fox", listOf(channel), guideData, emptyList(), time, "All")
                .single()
                .program!!
                .label,
        )
        assertTrue(
            searchLibrary("packers", listOf(channel), guideData, emptyList(), time + 7200000, "All")
                .isEmpty()
        )
    }

    @Test
    fun recent() {
        val b = channel.copy(url = "b", version = "b")
        val saved = recordChannel(recordChannel(recordChannel("", channel.id), b.id), channel.id)
        assertEquals(listOf(channel, b), recentChannels(saved, listOf(b, channel)))
        assertEquals(listOf(b), recentChannels(saved, listOf(b)))
    }

    @Test
    fun preferStarred() {
        val b = channel.copy(url = "b", version = "b")
        val entries = events(listOf(channel, b), guideData, time)
        assertEquals(b, highlights(entries, setOf(b.id)).first().channel)
    }
}
