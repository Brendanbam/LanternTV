package tv.lantern

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

const val EPG_UNAVAILABLE_TITLE = "Program Info Unavailable"

/**
 * Clamped, gap-filled timeline segment inside a guide window `[windowStartMs, windowEndMs]`.
 * Every slot has `endMs > startMs`, and consecutive slots cover 100% of the window with no gaps
 * or overlaps.
 */
data class GuideTimelineSlot(
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val subtitle: String = "",
    val category: String = "",
    val isPlaceholder: Boolean = false,
    val program: Program? = null,
    val weightFraction: Float = 0f,
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)

    val label: String
        get() = if (subtitle.isBlank() || subtitle == title) title else "$title · $subtitle"
}

/**
 * Snapshot of what is currently airing and what is up next on a channel at a given timestamp.
 */
data class NowNextInfo(
    val nowTitle: String,
    val nowSubtitle: String = "",
    val nowCategory: String = "",
    val progressFraction: Float = 0f,
    val remainingMinutes: Int = 0,
    val upNextTitle: String = "",
    val upNextStartMs: Long? = null,
    val isLiveProgram: Boolean = false,
    val currentProgram: Program? = null,
    val nextProgram: Program? = null,
)

private val multiWhitespaceRegex = Regex("""\s+""")

private fun cleanDisplayText(raw: String): String =
    raw.trim().replace(multiWhitespaceRegex, " ")

private fun cleanProgramLabel(program: Program): String {
    val title = cleanDisplayText(program.name)
    val subtitle = cleanDisplayText(program.subtitle)
    return if (subtitle.isEmpty() || subtitle == title) title else "$title · $subtitle"
}

private fun digits2(s: String, idx: Int): Int {
    val a = s[idx] - '0'
    val b = s[idx + 1] - '0'
    return if (a in 0..9 && b in 0..9) a * 10 + b else -1
}

private fun digits4(s: String, idx: Int): Int {
    val a = digits2(s, idx)
    val b = digits2(s, idx + 2)
    return if (a >= 0 && b >= 0) a * 100 + b else -1
}

private fun maxDaysInMonth(year: Int, month: Int): Int =
    when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
        else -> 0
    }

private fun parseUsOrUtcZone(token: String): ZoneOffset? =
    when (token.uppercase(Locale.US)) {
        "Z", "UTC", "GMT", "UT" -> ZoneOffset.UTC
        "EST" -> ZoneOffset.ofHours(-5)
        "EDT" -> ZoneOffset.ofHours(-4)
        "CST" -> ZoneOffset.ofHours(-6)
        "CDT" -> ZoneOffset.ofHours(-5)
        "MST" -> ZoneOffset.ofHours(-7)
        "MDT" -> ZoneOffset.ofHours(-6)
        "PST" -> ZoneOffset.ofHours(-8)
        "PDT" -> ZoneOffset.ofHours(-7)
        else -> null
    }

private fun parseNumericOffset(suffix: String): ZoneOffset? {
    val first = suffix.firstOrNull() ?: return null
    val sign =
        when (first) {
            '+' -> 1
            '-' -> -1
            else -> return null
        }
    val offH: Int
    val offM: Int
    when (suffix.length) {
        // ±HHMM
        5 -> {
            offH = digits2(suffix, 1)
            offM = digits2(suffix, 3)
        }
        // ±HH:MM
        6 -> {
            if (suffix[3] != ':') return null
            offH = digits2(suffix, 1)
            offM = digits2(suffix, 4)
        }
        // ±HH
        3 -> {
            offH = digits2(suffix, 1)
            offM = 0
        }
        else -> return null
    }
    if (offH !in 0..18 || offM !in 0..59 || (offH == 18 && offM > 0)) return null
    return ZoneOffset.ofTotalSeconds(sign * (offH * 3600 + offM * 60))
}

/**
 * Parses real-world XMLTV timestamps into UTC epoch milliseconds with optional [offsetMinutes]
 * server-correction shift and DST-safe [defaultZone] fallback for bare timestamps.
 *
 * Supported formats:
 * - `yyyyMMddHHmmss ±HHMM` (with or without separating space)
 * - `yyyyMMddHHmmss ±HH:MM` (with or without separating space)
 * - `yyyyMMddHHmmss ±HH` (with or without separating space)
 * - `yyyyMMddHHmmssZ` / `yyyyMMddHHmmss Z` / `yyyyMMddHHmmss UTC` / `yyyyMMddHHmmss GMT`
 * - Named US timezone abbreviations (`EST`, `EDT`, `CST`, `CDT`, `MST`, `MDT`, `PST`, `PDT`)
 * - 12-digit short timestamps (`yyyyMMddHHmm` with any of the above offsets or bare)
 * - Bare 14-digit `yyyyMMddHHmmss` interpreted via [defaultZone] (default [ZoneOffset.UTC])
 */
fun parseEpgTimestamp(
    raw: String?,
    offsetMinutes: Int = 0,
    defaultZone: ZoneId = ZoneOffset.UTC,
): Long? {
    if (raw == null) return null
    val s = raw.trim()
    if (s.isEmpty()) return null

    var digitCount = 0
    while (digitCount < s.length && s[digitCount] in '0'..'9') {
        digitCount++
    }
    if (digitCount != 14 && digitCount != 12) return null

    val year = digits4(s, 0)
    val month = digits2(s, 4)
    val day = digits2(s, 6)
    val hour = digits2(s, 8)
    val minute = digits2(s, 10)
    val second = if (digitCount == 14) digits2(s, 12) else 0

    if (
        year < 0 ||
            month !in 1..12 ||
            day !in 1..maxDaysInMonth(year, month) ||
            hour !in 0..23 ||
            minute !in 0..59 ||
            second !in 0..59
    ) {
        return null
    }

    var suffixIndex = digitCount
    if (digitCount == 14 && suffixIndex < s.length && s[suffixIndex] == '.') {
        suffixIndex++
        var fracDigits = 0
        while (suffixIndex < s.length && s[suffixIndex] in '0'..'9') {
            fracDigits++
            suffixIndex++
        }
        if (fracDigits !in 1..9) return null
    }

    val suffix = s.substring(suffixIndex).trim()
    val explicitOffset: ZoneOffset? =
        if (suffix.isEmpty()) {
            null
        } else {
            parseNumericOffset(suffix) ?: parseUsOrUtcZone(suffix) ?: return null
        }

    val epochMs =
        runCatching {
                val local = LocalDateTime.of(year, month, day, hour, minute, second)
                val instant: Instant =
                    when {
                        explicitOffset != null -> local.toInstant(explicitOffset)
                        defaultZone is ZoneOffset -> local.toInstant(defaultZone)
                        else -> ZonedDateTime.of(local, defaultZone).toInstant()
                    }
                instant.toEpochMilli() + offsetMinutes * 60_000L
            }
            .getOrNull()
    return epochMs
}

/**
 * Clamps, deduplicates/resolves overlapping programs, and fills every uncovered gap inside
 * `[windowStartMs, windowEndMs]` with [EPG_UNAVAILABLE_TITLE] placeholder slots (`isPlaceholder = true`)
 * so guide timeline rows never collapse or misalign and always sum to 100% of the window.
 */
fun buildGuideTimelineSlots(
    programs: List<Program>,
    windowStartMs: Long,
    windowEndMs: Long,
): List<GuideTimelineSlot> {
    if (windowEndMs <= windowStartMs) return emptyList()
    val windowMs = windowEndMs - windowStartMs
    if (windowMs <= 0L) return emptyList()

    val windowDouble = windowMs.toDouble()
    fun placeholderSlot(startMs: Long, endMs: Long): GuideTimelineSlot =
        GuideTimelineSlot(
            startMs = startMs,
            endMs = endMs,
            title = EPG_UNAVAILABLE_TITLE,
            isPlaceholder = true,
            program = null,
            weightFraction = ((endMs - startMs) / windowDouble).toFloat(),
        )

    val relevant =
        programs
            .filter { it.stop > it.start && it.stop > windowStartMs && it.start < windowEndMs && it.name.isNotBlank() }
            .sortedWith(
                compareBy<Program>(
                    { maxOf(it.start, windowStartMs) },
                    { minOf(it.stop, windowEndMs) },
                    { if (it.subtitle.isNotBlank()) 0 else 1 },
                    { if (it.category.isNotBlank()) 0 else 1 },
                )
            )

    if (relevant.isEmpty()) {
        return listOf(placeholderSlot(windowStartMs, windowEndMs))
    }

    val slots = ArrayList<GuideTimelineSlot>(relevant.size * 2 + 1)
    var cursorMs = windowStartMs

    for (prog in relevant) {
        val clampedStart = maxOf(prog.start, cursorMs)
        val clampedEnd = minOf(prog.stop, windowEndMs)
        if (clampedEnd <= clampedStart) continue

        if (clampedStart > cursorMs) {
            slots.add(placeholderSlot(cursorMs, clampedStart))
        }

        val cleanTitle = cleanDisplayText(prog.name)
        val rawSub = cleanDisplayText(prog.subtitle)
        val cleanSub = if (rawSub == cleanTitle) "" else rawSub
        val cleanCat = cleanDisplayText(prog.category)

        slots.add(
            GuideTimelineSlot(
                startMs = clampedStart,
                endMs = clampedEnd,
                title = cleanTitle.ifEmpty { EPG_UNAVAILABLE_TITLE },
                subtitle = cleanSub,
                category = cleanCat,
                isPlaceholder = cleanTitle.isEmpty(),
                program = if (cleanTitle.isEmpty()) null else prog,
                weightFraction = ((clampedEnd - clampedStart) / windowDouble).toFloat(),
            )
        )
        cursorMs = clampedEnd
        if (cursorMs >= windowEndMs) break
    }

    if (cursorMs < windowEndMs) {
        slots.add(placeholderSlot(cursorMs, windowEndMs))
    }

    return slots
}

private fun upperBoundByStart(programs: List<Program>, targetMs: Long): Int {
    var lo = 0
    var hi = programs.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (programs[mid].start <= targetMs) {
            lo = mid + 1
        } else {
            hi = mid
        }
    }
    return lo
}

private fun isValidProgram(program: Program): Boolean =
    program.stop > program.start && program.name.isNotBlank()

/**
 * Computes current program info, progress fraction, remaining minutes, and Up Next metadata
 * at [nowMs] using binary search over a list of [Program]s sorted by `start` ascending.
 */
fun computeNowAndNext(
    programs: List<Program>,
    nowMs: Long,
    fallbackNow: String = "",
    fallbackNext: String = "",
): NowNextInfo {
    val cleanFallbackNow = cleanDisplayText(fallbackNow)
    val cleanFallbackNext = cleanDisplayText(fallbackNext)

    if (programs.isEmpty()) {
        return NowNextInfo(
            nowTitle = cleanFallbackNow.ifEmpty { EPG_UNAVAILABLE_TITLE },
            upNextTitle = cleanFallbackNext,
            isLiveProgram = false,
        )
    }

    val upper = upperBoundByStart(programs, nowMs)

    var current: Program? = null
    // Check the latest program starting at or before nowMs first, with a bounded lookback
    // to handle overlapping/block entries without losing O(log N) performance.
    val minLookback = maxOf(0, upper - 16)
    for (i in (upper - 1) downTo minLookback) {
        val candidate = programs[i]
        if (isValidProgram(candidate) && nowMs >= candidate.start && nowMs < candidate.stop) {
            current = candidate
            break
        }
    }

    var next: Program? = null
    for (i in upper until programs.size) {
        val candidate = programs[i]
        if (isValidProgram(candidate) && candidate.start > nowMs) {
            next = candidate
            break
        }
    }

    val nowTitle: String
    val nowSubtitle: String
    val nowCategory: String
    val progressFraction: Float
    val remainingMinutes: Int
    val isLiveProgram: Boolean

    if (current != null) {
        val durationMs = (current.stop - current.start).coerceAtLeast(1L)
        val remainingMs = (current.stop - nowMs).coerceAtLeast(0L)
        nowTitle = cleanProgramLabel(current)
        val cleanName = cleanDisplayText(current.name)
        val rawSub = cleanDisplayText(current.subtitle)
        nowSubtitle = if (rawSub == cleanName) "" else rawSub
        nowCategory = cleanDisplayText(current.category)
        progressFraction = ((nowMs - current.start).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        remainingMinutes = ((remainingMs + 59_999L) / 60_000L).toInt()
        isLiveProgram = true
    } else {
        nowTitle = cleanFallbackNow.ifEmpty { EPG_UNAVAILABLE_TITLE }
        nowSubtitle = ""
        nowCategory = ""
        progressFraction = 0f
        remainingMinutes = 0
        isLiveProgram = false
    }

    val upNextTitle = if (next != null) cleanProgramLabel(next) else cleanFallbackNext
    val upNextStartMs = next?.start

    return NowNextInfo(
        nowTitle = nowTitle,
        nowSubtitle = nowSubtitle,
        nowCategory = nowCategory,
        progressFraction = progressFraction,
        remainingMinutes = remainingMinutes,
        upNextTitle = upNextTitle,
        upNextStartMs = upNextStartMs,
        isLiveProgram = isLiveProgram,
        currentProgram = current,
        nextProgram = next,
    )
}
