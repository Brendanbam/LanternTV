package tv.lantern

import java.util.Locale

/**
 * Display-only title formatting result. Never mutates underlying Item IDs, stream URLs,
 * or search keys.
 */
data class ScrubbedTitle(
    val title: String,
    val subtitle: String = "",
    val badges: List<String> = emptyList(),
)

private val prefixTokenRegex =
    Regex("""(?i)^\s*(?:(4K|UHD|FHD|HD|VIP|KIDS|SPORTS?|MOVIES?|NEWS|TV|PRIME|RAW|HDTV|SD|HEVC|H265|BK|DIRECT|US|USA|UK|GB|CA|AU|EN|ENG|ES|NF|ENGLISH))\s*[|:\-]\s*""")

private val trailingRegionParenRegex =
    Regex("""(?i)\s*\((?:US|USA|UK|GB|CA|AU|EN|ENG|ES|NF)\)\s*$""")

private val trailingTagParenRegex =
    Regex("""(?i)\s*\((MULTI[\s\-]?SUB|MULTI|SUBBED|DUBBED|CAM|TS|HDR10\+?|HDR|4K(?:\s+UHD)?|UHD|FHD|HD|HDTV|RAW|2160p|1080p|720p|NEW\s+SERIES)\)\s*$""")

private val trailingTagBracketRegex =
    Regex("""(?i)\s*\[(MULTI[\s\-]?SUB|MULTI[\s\-]?AUDIO|SUB|VOSTFR|CAM|HDCAM|HDTS|TS|HDR10\+?|HDR|4K(?:\s+UHD)?|UHD|FHD|HD|2160p|1080p|720p)\]\s*$""")

private val trailingHyphenYearRegex = Regex("""^(.+?)\s+[-–—]\s+((?:19|20)\d{2})\s*$""")

private val subbedOrCamVodRegex =
    Regex("""(?i)(?:\[(?:MULTI[\s\-]?SUB|SUB|VOSTFR|CAM|HDCAM|HDTS)\]|\((?:MULTI[\s\-]?SUB|CAM)\))""")

fun isSubbedOrCamVodTitle(title: String): Boolean =
    subbedOrCamVodRegex.containsMatchIn(title)

private val tagParenFollowedByAllCapsRegex =
    Regex("""^(.+?)\s+\((?i)(MULTI[\s\-]?SUB|MULTI|SUBBED|DUBBED)\)\s+([A-Z][A-Z\s.'\-]{3,})$""")

private val trailingQualityWordRegex =
    Regex("""(?i)\s+(4K\s+UHD|4K|UHD|FHD|HDTV|RAW|SD|HEVC|H265|BK|DIRECT|2160p|1080p|720p|HDR10\+?|HDR|60FPS|NEW\s+SERIES)\s*$""")

private val yearParenRegex = Regex("""\(((?:19|20)\d{2})\)""")
private val repeatedSpaces = Regex("""\s{2,}""")

private val trailingAllCapsDirectorRegex =
    Regex("""^(.+?)\s*\(((?:19|20)\d{2})\)\s+([A-Z][A-Z\s.'\-]{3,})$""")

private val regionTokens = setOf("US", "USA", "UK", "GB", "CA", "AU", "EN", "ENG", "ENGLISH", "NF", "ES")
private val noiseTokens = setOf("TV", "PRIME", "RAW", "HDTV", "SD", "HEVC", "H265", "BK", "DIRECT")

private fun toTitleCase(input: String): String =
    input
        .trim()
        .split(Regex("""\s+"""))
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { it.uppercase() }
        }

/**
 * Formats TMDB/provider ratings cleanly to one decimal place (e.g., "7.733" -> "7.7",
 * "8" -> "8.0", "0" -> "").
 */
fun formatRating(raw: String): String {
    val value = raw.trim().toDoubleOrNull() ?: return ""
    if (!value.isFinite() || value <= 0.0) return ""
    return String.format(Locale.US, "%.1f", value)
}

/**
 * Cleans messy IPTV provider names into a crisp cinema title, optional metadata subtitle,
 * and normalized quality micro-badges when [enabled] is true. Returns the raw string
 * untouched when [enabled] is false.
 */
private val scrubCache =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, ScrubbedTitle>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ScrubbedTitle>?) =
                size > 2048
        }
    )

fun scrubTitle(
    raw: String,
    enabled: Boolean = true,
    fallbackYear: Int = 0,
    includeRegionBadges: Boolean = false,
): ScrubbedTitle {
    val trimmed = raw.trim()
    if (!enabled || trimmed.isEmpty()) {
        return ScrubbedTitle(title = trimmed)
    }
    val cacheKey = "$fallbackYear|$includeRegionBadges|$trimmed"
    scrubCache[cacheKey]?.let { return it }
    val computed = computeScrubTitle(trimmed, fallbackYear, includeRegionBadges)
    scrubCache[cacheKey] = computed
    return computed
}

private fun computeScrubTitle(
    trimmed: String,
    fallbackYear: Int,
    includeRegionBadges: Boolean,
): ScrubbedTitle {

    val badges = mutableListOf<String>()
    fun addBadge(tag: String) {
        val upper = tag.trim().uppercase()
        if (upper in noiseTokens) return
        if (!includeRegionBadges && upper in regionTokens) return
        val normalized =
            when (upper) {
                "USA", "ENGLISH", "ENG", "EN" -> "US"
                "4K UHD" -> {
                    if ("4K" !in badges) badges += "4K"
                    "UHD"
                }
                else -> upper
            }
        if (normalized.isNotEmpty() && normalized !in badges) {
            badges += normalized
        }
    }

    var working = trimmed

    // 1. Strip stacked provider prefixes like "4K| US| ESPN UHD"
    while (true) {
        val m = prefixTokenRegex.find(working) ?: break
        val token = m.groupValues[1]
        if (token.isNotBlank()) addBadge(token)
        working = working.substring(m.range.last + 1).trimStart()
    }

    // 2. Strip trailing region parentheticals, tag parentheticals, and quality words in any order
    while (true) {
        val regionMatch = trailingRegionParenRegex.find(working)
        if (regionMatch != null) {
            working = working.removeRange(regionMatch.range).trimEnd()
            continue
        }
        val tagMatch = trailingTagParenRegex.find(working)
        if (tagMatch != null) {
            addBadge(tagMatch.groupValues[1])
            working = working.removeRange(tagMatch.range).trimEnd()
            continue
        }
        val bracketMatch = trailingTagBracketRegex.find(working)
        if (bracketMatch != null) {
            addBadge(bracketMatch.groupValues[1])
            working = working.removeRange(bracketMatch.range).trimEnd()
            continue
        }
        val qualMatch = trailingQualityWordRegex.find(working)
        if (qualMatch != null) {
            addBadge(qualMatch.groupValues[1])
            working = working.removeRange(qualMatch.range).trimEnd()
            continue
        }
        break
    }

    // 3. Detect "Title (2005) STEVEN SPIELBERG" or "Title (MULTI) PAUL NEWMAN" patterns
    var subtitle = ""
    val tagPersonMatch = tagParenFollowedByAllCapsRegex.find(working)
    if (tagPersonMatch != null) {
        working = tagPersonMatch.groupValues[1].trim()
        addBadge(tagPersonMatch.groupValues[2])
        subtitle = toTitleCase(tagPersonMatch.groupValues[3])
    }
    val dirMatch = trailingAllCapsDirectorRegex.find(working)
    if (dirMatch != null) {
        val cleanName = dirMatch.groupValues[1].trim()
        val yearStr = dirMatch.groupValues[2]
        val director = toTitleCase(dirMatch.groupValues[3])
        working = cleanName
        subtitle = "$yearStr · $director"
    } else {
        val yearMatch = yearParenRegex.find(working)
        if (yearMatch != null) {
            val yearStr = yearMatch.groupValues[1]
            addBadge(yearStr)
            working = working.removeRange(yearMatch.range).replace(repeatedSpaces, " ").trim()
        } else {
            val hyphenMatch = trailingHyphenYearRegex.find(working)
            if (hyphenMatch != null) {
                working = hyphenMatch.groupValues[1].trim()
                val yearStr = hyphenMatch.groupValues[2]
                addBadge(yearStr)
                if (subtitle.isEmpty()) subtitle = yearStr
            } else if (fallbackYear > 0) {
                addBadge(fallbackYear.toString())
            }
        }
    }

    val finalTitle = working.ifBlank { trimmed }
    return ScrubbedTitle(
        title = finalTitle,
        subtitle = subtitle,
        badges = badges,
    )
}

fun Main.scrubbed(item: Item): ScrubbedTitle {
    val raw =
        if (item.live) item.title
        else if (item.show.isNotBlank()) item.show
        else item.title
    return scrubTitle(
        raw = raw,
        enabled = p.flag("cleanTitles", true),
        fallbackYear = item.releaseYear,
        includeRegionBadges = item.live,
    )
}

fun Main.scrubbedEpisode(item: Item): ScrubbedTitle =
    scrubTitle(
        raw = item.title,
        enabled = p.flag("cleanTitles", true),
        fallbackYear = item.releaseYear,
        includeRegionBadges = false,
    )

fun Main.cleanedChannel(channel: Item): CleanedChannel =
    if (p.flag("cleanTitles", true)) {
        ChannelCleaner.cleanChannel(channel)
    } else {
        CleanedChannel(displayTitle = channel.title.trim())
    }

fun Main.scrubbedChannel(channel: Item): ScrubbedTitle {
    if (!p.flag("cleanTitles", true)) {
        return ScrubbedTitle(title = channel.title.trim())
    }
    val cleaned = ChannelCleaner.cleanChannel(channel)
    val badges =
        buildList {
            addAll(cleaned.qualityBadges)
            if (cleaned.regionBadge.isNotBlank() && cleaned.regionBadge !in this) {
                add(cleaned.regionBadge)
            }
            if (cleaned.isBackupFeed) {
                add("BACKUP")
            }
        }
    return ScrubbedTitle(
        title = cleaned.displayTitle,
        subtitle = "",
        badges = badges,
    )
}
