package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class FailoverAndBufferTest {
    @Test
    fun adaptiveBufferEscalatesThroughThreeTiersAndStepsDown() {
        val plan = BufferPlan()
        assertEquals(0, plan.level)
        assertEquals("Fast", plan.label)
        assertFalse(plan.resilient)
        assertEquals(12000, plan.minBufferMs)

        // First stall does not escalate yet
        assertFalse(plan.escalate())
        assertEquals(0, plan.level)

        // Second stall escalates to Balanced (tier 1)
        assertTrue(plan.escalate())
        assertEquals(1, plan.level)
        assertEquals("Balanced", plan.label)
        assertTrue(plan.resilient)
        assertEquals(30000, plan.minBufferMs)

        // Third stall stays at tier 1; fourth escalates to Deep (tier 2)
        assertFalse(plan.escalate())
        assertTrue(plan.escalate())
        assertEquals(2, plan.level)
        assertEquals("Deep", plan.label)
        assertEquals(50000, plan.minBufferMs)

        // Step down cleanly when stream stabilizes
        assertTrue(plan.stepDown())
        assertEquals(1, plan.level)
        assertTrue(plan.stepDown())
        assertEquals(0, plan.level)
        assertFalse(plan.stepDown())
    }

    @Test
    fun reconnectEscalatesUpToExtraDeepAndRespectsFloor() {
        val plan = BufferPlan(initialLevel = 1, minLevel = 1)
        assertEquals("Balanced", plan.label)
        assertTrue(plan.escalateOnReconnect())
        assertEquals(2, plan.level)
        assertEquals("Deep", plan.label)
        assertTrue(plan.escalateOnReconnect())
        assertEquals(3, plan.level)
        assertEquals("Extra Deep", plan.label)
        assertEquals(75000, plan.minBufferMs)
        assertFalse(plan.escalateOnReconnect())

        assertTrue(plan.stepDown())
        assertEquals(2, plan.level)
        assertTrue(plan.stepDown())
        assertEquals(1, plan.level)
        assertFalse(plan.stepDown())
    }

    @Test
    fun findBackupStreamMatchesByNormalizedTitleThenEpgIdThenPrefix() {
        val primary = Item("4K| ESPN UHD", "https://example.invalid/1", 0, live = true, channel = "espn.us", version = "1")
        val exactMatch = Item("US| ESPN", "https://example.invalid/2", 0, live = true, channel = "other", version = "2")
        val epgMatch = Item("Sports Alt", "https://example.invalid/3", 0, live = true, channel = "espn.us", version = "3")
        val prefixMatch = Item("ESPN Backup", "https://example.invalid/4", 0, live = true, channel = "b", version = "4")
        val unrelated = Item("CNN HD", "https://example.invalid/5", 0, live = true, channel = "cnn.us", version = "5")

        val all = listOf(primary, exactMatch, epgMatch, prefixMatch, unrelated)
        val tried = mutableSetOf(primary.id)

        val first = findBackupStream(primary, all, tried)
        assertEquals(exactMatch.id, first?.id)

        tried.add(exactMatch.id)
        val second = findBackupStream(primary, all, tried)
        assertEquals(epgMatch.id, second?.id)

        tried.add(epgMatch.id)
        val third = findBackupStream(primary, all, tried)
        assertEquals(prefixMatch.id, third?.id)

        tried.add(prefixMatch.id)
        assertNull(findBackupStream(primary, all, tried))
    }
}
