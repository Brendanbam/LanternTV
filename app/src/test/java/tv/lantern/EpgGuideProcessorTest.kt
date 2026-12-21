package tv.lantern

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class EpgGuideProcessorTest {
    private fun utc(iso: String): Long = Instant.parse(iso).toEpochMilli()

    @Test
    fun parseEpgTimestamp_numericOffsets_withAndWithoutSpaces() {
        val expectedMidnight = utc("2026-12-22T00:00:00Z")
        assertEquals(expectedMidnight, parseEpgTimestamp("20261221190000 -0500"))
        assertEquals(expectedMidnight, parseEpgTimestamp("20261221190000-0500"))
        assertEquals(expectedMidnight, parseEpgTimestamp("20261221190000 -05:00"))
        assertEquals(expectedMidnight, parseEpgTimestamp("20261221190000-05:00"))
        assertEquals(expectedMidnight, parseEpgTimestamp("20261221190000 -05"))
        assertEquals(expectedMidnight, parseEpgTimestamp("  20261221190000   -0500  "))

        assertEquals(utc("2026-12-21T13:30:00Z"), parseEpgTimestamp("20261221190000 +0530"))
        assertEquals(utc("2026-12-21T13:30:00Z"), parseEpgTimestamp("20261221190000+05:30"))
        assertEquals(utc("2026-12-21T19:00:00Z"), parseEpgTimestamp("20261221190000 +0000"))
        assertEquals(utc("2026-12-21T19:00:00Z"), parseEpgTimestamp("20261221190000 -0000"))
        assertEquals(utc("2026-12-21T19:30:00Z"), parseEpgTimestamp("20261221190000 -0030"))
    }

    @Test
    fun parseEpgTimestamp_utcGmtZ() {
        val expected = utc("2026-12-21T19:00:00Z")
        assertEquals(expected, parseEpgTimestamp("20261221190000Z"))
        assertEquals(expected, parseEpgTimestamp("20261221190000 Z"))
        assertEquals(expected, parseEpgTimestamp("20261221190000z"))
        assertEquals(expected, parseEpgTimestamp("20261221190000 UTC"))
        assertEquals(expected, parseEpgTimestamp("20261221190000UTC"))
        assertEquals(expected, parseEpgTimestamp("20261221190000 GMT"))
        assertEquals(expected, parseEpgTimestamp("20261221190000gmt"))
    }

    @Test
    fun parseEpgTimestamp_usTimezoneAbbreviations_exactFixedOffsets() {
        // Winter timestamp: 2026-12-21 19:00:00
        assertEquals(utc("2026-12-22T00:00:00Z"), parseEpgTimestamp("20261221190000 EST"))
        assertEquals(utc("2026-12-21T23:00:00Z"), parseEpgTimestamp("20261221190000 EDT"))
        assertEquals(utc("2026-12-22T01:00:00Z"), parseEpgTimestamp("20261221190000 CST"))
        assertEquals(utc("2026-12-22T00:00:00Z"), parseEpgTimestamp("20261221190000 CDT"))
        assertEquals(utc("2026-12-22T02:00:00Z"), parseEpgTimestamp("20261221190000 MST"))
        assertEquals(utc("2026-12-22T01:00:00Z"), parseEpgTimestamp("20261221190000 MDT"))
        assertEquals(utc("2026-12-22T03:00:00Z"), parseEpgTimestamp("20261221190000 PST"))
        assertEquals(utc("2026-12-22T02:00:00Z"), parseEpgTimestamp("20261221190000 PDT"))

        // Summer timestamp: verify CST/PST stay fixed standard offsets (-06/-08) rather than shifting
        assertEquals(utc("2026-07-16T01:00:00Z"), parseEpgTimestamp("20260715190000 CST"))
        assertEquals(utc("2026-07-16T00:00:00Z"), parseEpgTimestamp("20260715190000 CDT"))
        assertEquals(utc("2026-07-16T03:00:00Z"), parseEpgTimestamp("20260715190000 PST"))
        assertEquals(utc("2026-07-16T02:00:00Z"), parseEpgTimestamp("20260715190000 PDT"))
    }

    @Test
    fun parseEpgTimestamp_twelveDigitShortAndBareDefaults() {
        assertEquals(utc("2026-12-22T00:00:00Z"), parseEpgTimestamp("202612211900 -0500"))
        assertEquals(utc("2026-12-22T00:00:00Z"), parseEpgTimestamp("202612211900-05:00"))
        assertEquals(utc("2026-12-21T19:00:00Z"), parseEpgTimestamp("202612211900Z"))
        assertEquals(utc("2026-12-22T00:00:00Z"), parseEpgTimestamp("202612211900 EST"))
        assertEquals(utc("2026-12-21T19:00:00Z"), parseEpgTimestamp("202612211900"))
        assertEquals(utc("2026-12-21T19:00:00Z"), parseEpgTimestamp("20261221190000"))

        val eastern = ZoneId.of("America/New_York")
        assertEquals(
            utc("2026-12-22T00:00:00Z"),
            parseEpgTimestamp("20261221190000", defaultZone = eastern),
        )
        assertEquals(
            utc("2026-07-15T23:00:00Z"),
            parseEpgTimestamp("20260715190000", defaultZone = eastern),
        )
    }

    @Test
    fun parseEpgTimestamp_dstTransitions_noOffByOneHourBugs() {
        val eastern = ZoneId.of("America/New_York")

        // 2026 US Spring Forward: March 8, 02:00 EST -> 03:00 EDT
        val beforeSpring = parseEpgTimestamp("20260308013000", defaultZone = eastern)!!
        val afterSpring = parseEpgTimestamp("20260308033000", defaultZone = eastern)!!
        assertEquals(utc("2026-03-08T06:30:00Z"), beforeSpring)
        assertEquals(utc("2026-03-08T07:30:00Z"), afterSpring)
        assertEquals(3_600_000L, afterSpring - beforeSpring)

        // 2026 US Fall Back: November 1, 02:00 EDT -> 01:00 EST
        val beforeFall = parseEpgTimestamp("20261101003000", defaultZone = eastern)!!
        val afterFall = parseEpgTimestamp("20261101023000", defaultZone = eastern)!!
        assertEquals(utc("2026-11-01T04:30:00Z"), beforeFall)
        assertEquals(utc("2026-11-01T07:30:00Z"), afterFall)
        assertEquals(3 * 3_600_000L, afterFall - beforeFall)

        // Explicit offsets during the repeated 01:30 AM hour must remain distinct by 1 hour
        val first0130 = parseEpgTimestamp("20261101013000 -0400")!!
        val second0130 = parseEpgTimestamp("20261101013000 -0500")!!
        assertEquals(3_600_000L, second0130 - first0130)
        assertEquals(first0130, parseEpgTimestamp("20261101013000 EDT"))
        assertEquals(second0130, parseEpgTimestamp("20261101013000 EST"))

        // Europe/London Spring Forward: March 29, 2026 (01:00 GMT -> 02:00 BST)
        val london = ZoneId.of("Europe/London")
        val ukBefore = parseEpgTimestamp("20260329003000", defaultZone = london)!!
        val ukAfter = parseEpgTimestamp("20260329023000", defaultZone = london)!!
        assertEquals(3_600_000L, ukAfter - ukBefore)
    }

    @Test
    fun parseEpgTimestamp_manualOffsetMinutesAndInvalidInputs() {
        assertEquals(
            utc("2026-12-21T20:00:00Z"),
            parseEpgTimestamp("20261221190000 +0000", offsetMinutes = 60),
        )
        assertEquals(
            utc("2026-12-21T18:30:00Z"),
            parseEpgTimestamp("20261221190000 +0000", offsetMinutes = -30),
        )

        // Leap-year date validation
        assertNotNull(parseEpgTimestamp("20240229120000Z"))
        assertNull(parseEpgTimestamp("20260229120000Z"))

        // Invalid formats & garbage must return null (even with offsetMinutes)
        assertNull(parseEpgTimestamp(null, offsetMinutes = 60))
        assertNull(parseEpgTimestamp("", offsetMinutes = 60))
        assertNull(parseEpgTimestamp("   "))
        assertNull(parseEpgTimestamp("not-a-timestamp"))
        assertNull(parseEpgTimestamp("2026122119"))
        assertNull(parseEpgTimestamp("202612211900001"))
        assertNull(parseEpgTimestamp("20261301120000 +0000"))
        assertNull(parseEpgTimestamp("20261221250000 +0000"))
        assertNull(parseEpgTimestamp("20261221190000 +2500"))
        assertNull(parseEpgTimestamp("20261221190000 +1830"))
        assertNull(parseEpgTimestamp("20261221190000 XYZ"))
        assertNull(parseEpgTimestamp("20261221190000 -0500 extra"))
    }

    @Test
    fun buildGuideTimelineSlots_emptyAndOutOfWindow_returnsFullPlaceholder() {
        val start = utc("2026-12-21T18:00:00Z")
        val end = utc("2026-12-21T20:00:00Z")

        val emptySlots = buildGuideTimelineSlots(emptyList(), start, end)
        assertEquals(1, emptySlots.size)
        val slot = emptySlots.single()
        assertTrue(slot.isPlaceholder)
        assertEquals(EPG_UNAVAILABLE_TITLE, slot.title)
        assertEquals(start, slot.startMs)
        assertEquals(end, slot.endMs)
        assertEquals(1.0f, slot.weightFraction, 1e-5f)
        assertNull(slot.program)

        val outsidePrograms =
            listOf(
                Program(start - 3_600_000L, start, "Earlier Show"),
                Program(end, end + 3_600_000L, "Later Show"),
            )
        val outSlots = buildGuideTimelineSlots(outsidePrograms, start, end)
        assertEquals(1, outSlots.size)
        assertTrue(outSlots.single().isPlaceholder)
        assertEquals(end - start, outSlots.single().durationMs)

        // Invalid window yields empty list
        assertTrue(buildGuideTimelineSlots(emptyList(), end, start).isEmpty())
        assertTrue(buildGuideTimelineSlots(emptyList(), start, start).isEmpty())
    }

    @Test
    fun buildGuideTimelineSlots_leadingMiddleTrailingGapsAndClamping_sumTo100Percent() {
        val wStart = utc("2026-12-21T18:00:00Z")
        val wEnd = utc("2026-12-21T20:00:00Z") // 120 min window

        // Case 1: Leading (30m) + Show A (30m) + Middle (15m) + Show B (30m) + Trailing (15m)
        val gapPrograms =
            listOf(
                Program(wStart + 30 * 60_000L, wStart + 60 * 60_000L, "  Evening   News  ", "Live"),
                Program(wStart + 75 * 60_000L, wStart + 105 * 60_000L, "Nightly Sports"),
            )
        val slots = buildGuideTimelineSlots(gapPrograms, wStart, wEnd)
        assertEquals(5, slots.size)
        assertEquals(listOf(true, false, true, false, true), slots.map { it.isPlaceholder })
        assertEquals(
            listOf(
                EPG_UNAVAILABLE_TITLE,
                "Evening News",
                EPG_UNAVAILABLE_TITLE,
                "Nightly Sports",
                EPG_UNAVAILABLE_TITLE,
            ),
            slots.map { it.title },
        )
        assertEquals("Live", slots[1].subtitle)
        assertEquals("Evening News · Live", slots[1].label)
        assertContiguousAndFull(slots, wStart, wEnd)

        // Case 2: Programs extending past both window boundaries
        val spanning =
            listOf(
                Program(wStart - 30 * 60_000L, wStart + 30 * 60_000L, "Pre-Window Show"),
                Program(wStart + 90 * 60_000L, wEnd + 45 * 60_000L, "Post-Window Show"),
            )
        val clampedSlots = buildGuideTimelineSlots(spanning, wStart, wEnd)
        assertEquals(3, clampedSlots.size)
        assertEquals(wStart, clampedSlots[0].startMs)
        assertEquals(wStart + 30 * 60_000L, clampedSlots[0].endMs)
        assertEquals(wStart - 30 * 60_000L, clampedSlots[0].program!!.start)
        assertTrue(clampedSlots[1].isPlaceholder)
        assertEquals(wStart + 90 * 60_000L, clampedSlots[2].startMs)
        assertEquals(wEnd, clampedSlots[2].endMs)
        assertContiguousAndFull(clampedSlots, wStart, wEnd)
    }

    @Test
    fun buildGuideTimelineSlots_deduplicatesAndResolvesOverlaps() {
        val wStart = utc("2026-12-21T18:00:00Z")
        val wEnd = utc("2026-12-21T20:00:00Z")

        val programs =
            listOf(
                // Exact duplicate time slot: richer metadata should win
                Program(wStart, wStart + 60 * 60_000L, "World News"),
                Program(wStart, wStart + 60 * 60_000L, "World News", "6PM Edition", "News"),
                // Partial overlap starting 30m into World News
                Program(wStart + 30 * 60_000L, wStart + 90 * 60_000L, "Cinema Special"),
                // Completely subsumed program inside Cinema Special
                Program(wStart + 65 * 60_000L, wStart + 80 * 60_000L, "Short Filler"),
                // Remaining 30m trailing gap [19:30, 20:00] should become placeholder
            )

        val slots = buildGuideTimelineSlots(programs, wStart, wEnd)
        assertEquals(3, slots.size)
        assertEquals("World News", slots[0].title)
        assertEquals("6PM Edition", slots[0].subtitle)
        assertEquals(60 * 60_000L, slots[0].durationMs)

        assertEquals("Cinema Special", slots[1].title)
        assertEquals(wStart + 60 * 60_000L, slots[1].startMs)
        assertEquals(wStart + 90 * 60_000L, slots[1].endMs)

        assertTrue(slots[2].isPlaceholder)
        assertEquals(EPG_UNAVAILABLE_TITLE, slots[2].title)
        assertContiguousAndFull(slots, wStart, wEnd)
    }

    @Test
    fun computeNowAndNext_liveGapUpNextAndBinarySearch() {
        val t0 = utc("2026-12-21T18:00:00Z")
        val programs =
            listOf(
                Program(t0, t0 + 60 * 60_000L, "Show One", "Ep 1"),
                // 30m gap [19:00, 19:30]
                Program(t0 + 90 * 60_000L, t0 + 150 * 60_000L, "Show Two"),
            )

        // Empty list fallback
        val emptyInfo = computeNowAndNext(emptyList(), t0, fallbackNow = "Live Feed", fallbackNext = "Late News")
        assertFalse(emptyInfo.isLiveProgram)
        assertEquals("Live Feed", emptyInfo.nowTitle)
        assertEquals("Late News", emptyInfo.upNextTitle)
        assertEquals(0f, emptyInfo.progressFraction, 1e-6f)
        assertEquals(0, emptyInfo.remainingMinutes)
        assertNull(emptyInfo.upNextStartMs)

        // Empty list without fallback uses "Program Info Unavailable"
        val defaultEmpty = computeNowAndNext(emptyList(), t0)
        assertEquals(EPG_UNAVAILABLE_TITLE, defaultEmpty.nowTitle)
        assertEquals("", defaultEmpty.upNextTitle)

        // Before first show
        val before = computeNowAndNext(programs, t0 - 15 * 60_000L)
        assertFalse(before.isLiveProgram)
        assertEquals(EPG_UNAVAILABLE_TITLE, before.nowTitle)
        assertEquals("Show One · Ep 1", before.upNextTitle)
        assertEquals(t0, before.upNextStartMs)

        // Exact start of Show One
        val atStart = computeNowAndNext(programs, t0)
        assertTrue(atStart.isLiveProgram)
        assertEquals("Show One · Ep 1", atStart.nowTitle)
        assertEquals(0f, atStart.progressFraction, 1e-5f)
        assertEquals(60, atStart.remainingMinutes)
        assertEquals("Show Two", atStart.upNextTitle)
        assertEquals(t0 + 90 * 60_000L, atStart.upNextStartMs)

        // Midpoint of Show One (30m in, 30m left)
        val mid = computeNowAndNext(programs, t0 + 30 * 60_000L)
        assertTrue(mid.isLiveProgram)
        assertEquals(0.5f, mid.progressFraction, 1e-5f)
        assertEquals(30, mid.remainingMinutes)

        // Sub-minute remaining (20 seconds left -> rounds up to 1 min)
        val almostDone = computeNowAndNext(programs, t0 + 60 * 60_000L - 20_000L)
        assertTrue(almostDone.isLiveProgram)
        assertEquals(1, almostDone.remainingMinutes)
        assertTrue(almostDone.progressFraction in 0.99f..1.0f)

        // Exact stop boundary of Show One enters the gap
        val inGap = computeNowAndNext(programs, t0 + 60 * 60_000L)
        assertFalse(inGap.isLiveProgram)
        assertEquals(EPG_UNAVAILABLE_TITLE, inGap.nowTitle)
        assertEquals(0f, inGap.progressFraction, 1e-6f)
        assertEquals(0, inGap.remainingMinutes)
        assertEquals("Show Two", inGap.upNextTitle)
        assertEquals(t0 + 90 * 60_000L, inGap.upNextStartMs)

        // After all shows
        val after = computeNowAndNext(programs, t0 + 150 * 60_000L, fallbackNext = "Sign Off")
        assertFalse(after.isLiveProgram)
        assertEquals(EPG_UNAVAILABLE_TITLE, after.nowTitle)
        assertEquals("Sign Off", after.upNextTitle)
        assertNull(after.upNextStartMs)
    }

    @Test
    fun computeNowAndNext_largeSortedListAndOverlappingBlock() {
        val base = utc("2026-12-21T00:00:00Z")
        val slotLen = 30 * 60_000L
        val largeList =
            List(5_000) { idx ->
                Program(base + idx * slotLen, base + (idx + 1) * slotLen, "Program #$idx")
            }

        val targetIdx = 3_456
        val probe = base + targetIdx * slotLen + 10 * 60_000L
        val info = computeNowAndNext(largeList, probe)
        assertTrue(info.isLiveProgram)
        assertEquals("Program #3456", info.nowTitle)
        assertEquals(1f / 3f, info.progressFraction, 1e-4f)
        assertEquals(20, info.remainingMinutes)
        assertEquals("Program #3457", info.upNextTitle)
        assertEquals(base + (targetIdx + 1) * slotLen, info.upNextStartMs)

        // Overlapping long block covering a shorter nested slot
        val overlapping =
            listOf(
                Program(base, base + 120 * 60_000L, "Marathon Block"),
                Program(base + 30 * 60_000L, base + 60 * 60_000L, "Halftime Update"),
                Program(base + 120 * 60_000L, base + 180 * 60_000L, "Postgame"),
            )
        val overlapAfterNested = computeNowAndNext(overlapping, base + 90 * 60_000L)
        assertTrue(overlapAfterNested.isLiveProgram)
        assertEquals("Marathon Block", overlapAfterNested.nowTitle)
        assertEquals(0.75f, overlapAfterNested.progressFraction, 1e-5f)
        assertEquals(30, overlapAfterNested.remainingMinutes)
        assertEquals("Postgame", overlapAfterNested.upNextTitle)
    }

    private fun assertContiguousAndFull(
        slots: List<GuideTimelineSlot>,
        windowStartMs: Long,
        windowEndMs: Long,
    ) {
        assertTrue(slots.isNotEmpty())
        assertEquals(windowStartMs, slots.first().startMs)
        assertEquals(windowEndMs, slots.last().endMs)
        for (i in slots.indices) {
            assertTrue("Slot $i must have positive duration", slots[i].endMs > slots[i].startMs)
            if (i > 0) {
                assertEquals(slots[i - 1].endMs, slots[i].startMs)
            }
        }
        assertEquals(windowEndMs - windowStartMs, slots.sumOf { it.durationMs })
        val totalWeight = slots.sumOf { it.weightFraction.toDouble() }
        assertEquals(1.0, totalWeight, 1e-4)
    }
}
