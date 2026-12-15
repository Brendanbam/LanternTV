package tv.lantern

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
    Regex("""(?i)^\s*(?:(4K|UHD|FHD|HD|VIP|KIDS|SPORTS?|MOVIES?|NEWS|US|USA|UK|CA|EN|ENG|ES|NF|ENGLISH))\s*[|:\-]\s*""")

private val trailingTagParenRegex =
    Regex("""(?i)\s*\((MULTI[\s\-]?SUB|SUBBED|DUBBED|CAM|TS|HDR10\+?|HDR|4K(?:\s+UHD)?|UHD|FHD|HD|2160p|1080p|720p|NEW\s+SERIES)\)\s*$""")

private val trailingQualityWordRegex =
    Regex("""(?i)\s+(4K\s+UHD|4K|UHD|FHD|2160p|1080p|720p|HDR10\+?|HDR|60FPS|NEW\s+SERIES)\s*$""")

private val yearParenRegex = Regex("""\(((?:19|20)\d{2})\)""")

private val trailingAllCapsDirectorRegex =
    Regex("""^(.+?)\s*\(((?:19|20)\d{2})\)\s+([A-Z][A-Z\s.'\-]{3,})$""")

private fun toTitleCase(input: String): String =
    input
        .trim()
        .split(Regex("""\s+"""))
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { it.uppercase() }
        }

/**
 * Cleans messy IPTV provider names into a crisp cinema title, optional metadata subtitle,
 * and normalized micro-badges when [enabled] is true. Returns the raw string untouched
 * when [enabled] is false.
 */
fun scrubTitle(raw: String, enabled: Boolean = true, fallbackYear: Int = 0): ScrubbedTitle {
    val trimmed = raw.trim()
    if (!enabled || trimmed.isEmpty()) {
        return ScrubbedTitle(title = trimmed)
    }

    val badges = mutableListOf<String>()
    fun addBadge(tag: String) {
        val normalized =
            when (tag.trim().uppercase()) {
                "USA", "ENGLISH", "ENG", "EN" -> "US"
                "4K UHD" -> {
                    if ("4K" !in badges) badges += "4K"
                    "UHD"
                }
                else -> tag.trim().uppercase()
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

    // 2. Strip trailing parenthesized tags like "(MULTI SUB)", "(CAM)"
    while (true) {
        val m = trailingTagParenRegex.find(working) ?: break
        addBadge(m.groupValues[1])
        working = working.removeRange(m.range).trimEnd()
    }

    // 3. Strip trailing unparenthesized quality/status tags like "UHD", "HDR", "NEW SERIES"
    while (true) {
        val m = trailingQualityWordRegex.find(working) ?: break
        addBadge(m.groupValues[1])
        working = working.removeRange(m.range).trimEnd()
    }

    // 4. Detect "Title (2005) STEVEN SPIELBERG" pattern
    var subtitle = ""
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
            working = working.removeRange(yearMatch.range).replace(Regex("""\s{2,}"""), " ").trim()
        } else if (fallbackYear > 0) {
            addBadge(fallbackYear.toString())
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
    )
}

fun Main.scrubbedEpisode(item: Item): ScrubbedTitle =
    scrubTitle(
        raw = item.title,
        enabled = p.flag("cleanTitles", true),
        fallbackYear = item.releaseYear,
    )

fun Main.scrubbedChannel(channel: Item): ScrubbedTitle =
    scrubTitle(
        raw = channel.title,
        enabled = p.flag("cleanTitles", true),
    )
