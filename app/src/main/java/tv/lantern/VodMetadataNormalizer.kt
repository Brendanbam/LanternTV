package tv.lantern

import androidx.compose.ui.graphics.Color
import java.util.Locale

/**
 * Display-only normalized VOD title result. Never mutates underlying [Item.url],
 * [Item.id], or [Item.channel].
 */
data class CleanedVodTitle(
    val title: String,
    val year: Int? = null,
    val qualityBadges: List<String> = emptyList(),
)

/**
 * Rich obsidian/amber cinema fallback presentation data so VOD cards and detail
 * screens never render blank gray placeholders when offline or missing artwork.
 */
data class VodFallbackVisual(
    val gradientColors: List<Color>,
    val accentColor: Color,
    val monogram: String,
    val badge: String,
    val genreTag: String,
    val fallbackSynopsis: String,
)

private val vodPrefixRegex =
    Regex(
        """(?i)^\s*(?:(4K|UHD|FHD|HD|VIP|KIDS|SPORTS?|MOVIES?|VOD|NEW|TV|PRIME|RAW|HDTV|SD|HEVC|H265|BK|DIRECT|US|USA|UK|GB|CA|AU|EN|ENG|ES|FR|DE|IT|PT|NL|AR|TR|IN|NF|AMZN|DSNP|HMAX|ATVP|ENGLISH|MULTI))\s*[|:\-]\s*"""
    )

private val vodBracketPrefixRegex =
    Regex(
        """(?i)^\s*[\[(](4K|UHD|FHD|HD|2160p|1080p|720p|HDR|US|USA|UK|GB|CA|AU|EN|ENG|ES|FR|DE|NF|VIP|NEW|MULTI)[\])]\s*"""
    )

private val dottedCodecRegex = Regex("""(?i)\b(H)\.(26[45])\b""")
private val dottedAudioChannelsRegex = Regex("""(?i)\b(DDP|DD|AC3|EAC3|AAC|DTS)[\s.]?([257])\.([01])\b""")
private val standaloneAudioChannelsRegex = Regex("""(?i)(?:^|[\s.])([257])\.([01])(?=[\s.\-]|$)""")
private val dtsHdRegex = Regex("""(?i)\bDTS[.\-]?HD(?:[.\-]?(?:MA|HR))?\b""")
private val webDlRegex = Regex("""(?i)\bWEB[.\-_ ]?DL\b""")
private val webRipRegex = Regex("""(?i)\bWEB[.\-_ ]?Rip\b""")
private val bluRayRegex = Regex("""(?i)\bBlu[.\-_ ]?Ray\b""")
private val hdr10PlusRegex = Regex("""(?i)\bHDR10\+""")
private val ddPlusRegex = Regex("""(?i)\bDD\+""")
private val ytsMxRegex = Regex("""(?i)\bYTS\.MX\b""")

private val trailingGroupRegex = Regex("""-([A-Za-z0-9]{2,16})\s*$""")
private val sceneDotIndicatorRegex =
    Regex(
        """(?i)\.(?:2160p|1080p|720p|480p|4K|UHD|FHD|BluRay|BDRip|BRRip|WEBDL|WEB-DL|WEBRip|HDRip|DVDRip|HDTV|x264|x265|HEVC|H264|H265|10bit|8bit|REMUX|Atmos|AAC|MULTI|DUAL|PROPER|REPACK|HDR|HDR10|HDR10PLUS|DV|DoVi|S\d{1,2}E\d{1,2}|(?:19|20)\d{2})\b"""
    )

private val bracketGroupRegex = Regex("""\(([^()]*)\)|\[([^\[\]]*)]""")
private val pureYearRegex = Regex("""^((?:18|19|20)\d{2})$""")
private val fourDigitYearRegex = Regex("""^((?:19|20)\d{2})$""")

private val sceneStripTokens =
    setOf(
        "BLURAY",
        "BDRIP",
        "BRRIP",
        "WEB-DL",
        "WEBDL",
        "WEBRIP",
        "WEB",
        "HDRIP",
        "DVDRIP",
        "DVD",
        "HDTV",
        "PDTV",
        "SDTV",
        "CAM",
        "HDCAM",
        "TS",
        "HDTS",
        "TC",
        "SCR",
        "DVDSCR",
        "R5",
        "X264",
        "X265",
        "HEVC",
        "H264",
        "H265",
        "AVC",
        "XVID",
        "DIVX",
        "10BIT",
        "8BIT",
        "HI10P",
        "DDPLUS",
        "EAC3",
        "AC3",
        "DTSHD",
        "DTS",
        "TRUEHD",
        "AAC",
        "FLAC",
        "OPUS",
        "MP3",
        "ATMOS",
        "REMUX",
        "REMASTERED",
        "MULTI",
        "DUAL",
        "PROPER",
        "REPACK",
        "EXTENDED",
        "UNRATED",
        "IMAX",
        "2160P",
        "1080P",
        "720P",
        "480P",
        "4K",
        "UHD",
        "FHD",
        "HD",
        "SD",
        "60FPS",
        "HDR",
        "HDR10",
        "HDR10PLUS",
        "DV",
        "DOVI",
        "HLG",
        "SDR",
        "3D",
        "SUBBED",
        "DUBBED",
        "MULTI-SUB",
        "MULTISUB",
        "VOSTFR",
        "RAW",
        "DIRECT",
        "AMZN",
        "NF",
        "DSNP",
        "HMAX",
        "ATVP",
        "HULU",
        "PMTP",
        "YTSMX",
        "YTS",
        "YIFY",
        "RARBG",
        "TGX",
        "EZTV",
        "EZTVX",
        "SPARKS",
        "FLUX",
        "NTB",
        "FGT",
        "EVO",
        "DEMAND",
        "PSA",
        "CMRG",
        "TIGOLE",
        "ION10",
        "NOGRP",
        "MEGUSTA",
    )

private val regionStripTokens =
    setOf("US", "USA", "UK", "GB", "CA", "AU", "EN", "ENG", "ENGLISH", "ES", "FR", "DE", "IT", "PT", "NL")

private val audioChannelTokenRegex = Regex("""^(?:DDP|DD|AC3|EAC3|AAC|DTS)?[257]CH[01]$""")

private fun isSceneToken(upper: String): Boolean =
    upper in sceneStripTokens || audioChannelTokenRegex.matches(upper)

private val twoLetterAmbiguousTokens =
    setOf("US", "UK", "GB", "CA", "AU", "EN", "ES", "FR", "DE", "IT", "PT", "NL", "TS", "TC", "NF", "HD", "SD", "DV", "MA")

private fun isTailStrippableToken(rawToken: String, upper: String): Boolean {
    if (upper in twoLetterAmbiguousTokens && rawToken != upper) return false
    return isSceneToken(upper) || upper in regionStripTokens
}

private fun toQualityBadge(upper: String): String? =
    when (upper) {
        "2160P", "4K", "UHD" -> "4K"
        "1080P", "FHD" -> "1080p"
        "720P" -> "720p"
        "HDR10PLUS" -> "HDR10+"
        "HDR10" -> "HDR10"
        "HDR" -> "HDR"
        "DV", "DOVI" -> "DV"
        "3D" -> "3D"
        else -> null
    }

private fun addQualityBadge(badges: MutableList<String>, token: String) {
    val badge = toQualityBadge(token.trim().uppercase(Locale.ROOT)) ?: return
    if (badge !in badges) badges += badge
}

/**
 * Strips messy IPTV and scene VOD clutter (dot/underscore separators, provider prefixes,
 * bracketed/parenthesized years, resolution/codec/source/audio tags, and release groups)
 * into a clean display title, extracted release year, and normalized quality badges.
 */
fun cleanVodTitle(raw: String, fallbackYear: Int = 0): CleanedVodTitle {
    val trimmed = raw.trim()
    val validFallback = fallbackYear.takeIf { it in 1888..2099 }
    if (trimmed.isEmpty() || trimmed.equals("null", true)) {
        return CleanedVodTitle(title = "", year = validFallback, qualityBadges = emptyList())
    }

    val prefixBadges = mutableListOf<String>()
    var working = trimmed

    // 1. Strip stacked provider/language/quality prefixes ("EN -", "NF -", "4K |", "US |", "[4K]")
    while (true) {
        val m = vodPrefixRegex.find(working)
        if (m != null) {
            val rest = working.substring(m.range.last + 1).trimStart()
            if (rest.isNotEmpty()) {
                addQualityBadge(prefixBadges, m.groupValues[1])
                working = rest
                continue
            }
        }
        val bm = vodBracketPrefixRegex.find(working)
        if (bm != null) {
            val rest = working.substring(bm.range.last + 1).trimStart()
            if (rest.isNotEmpty()) {
                addQualityBadge(prefixBadges, bm.groupValues[1])
                working = rest
                continue
            }
        }
        break
    }

    // 2. Protect/normalize compound scene/audio/codec tokens before dot replacement
    working = dottedCodecRegex.replace(working) { "${it.groupValues[1]}${it.groupValues[2]}" }
    working = dottedAudioChannelsRegex.replace(working) {
        "${it.groupValues[1].uppercase(Locale.ROOT)}${it.groupValues[2]}CH${it.groupValues[3]}"
    }
    working = standaloneAudioChannelsRegex.replace(working) {
        " ${it.groupValues[1]}CH${it.groupValues[2]}"
    }
    working = dtsHdRegex.replace(working, "DTSHD")
    working = webDlRegex.replace(working, "WEB-DL")
    working = webRipRegex.replace(working, "WEBRip")
    working = bluRayRegex.replace(working, "BluRay")
    working = hdr10PlusRegex.replace(working, "HDR10PLUS")
    working = ddPlusRegex.replace(working, "DDPLUS")
    working = ytsMxRegex.replace(working, "YTSMX")

    val hasSceneDotRuns =
        (!working.contains(' ') && working.contains('.')) ||
            sceneDotIndicatorRegex.containsMatchIn(working)
    val hadUnderscores = '_' in working

    // 3. Strip trailing release group (e.g. "-SPARKS", "-NTb", "-FLUX") when preceded by scene clutter
    val groupMatch = trailingGroupRegex.find(working)
    if (groupMatch != null) {
        val beforeHyphen = working.substring(0, groupMatch.range.first)
        val lastTokenBefore =
            beforeHyphen
                .substringAfterLast('.')
                .substringAfterLast('_')
                .substringAfterLast(' ')
                .trim('[', ']', '(', ')')
                .uppercase(Locale.ROOT)
        if (isSceneToken(lastTokenBefore) || fourDigitYearRegex.matches(lastTokenBefore)) {
            working = beforeHyphen
        }
    }

    // 4. Replace underscore/dot scene separators with spaces
    working = working.replace('_', ' ')
    if (hasSceneDotRuns) {
        working = working.replace(Regex("""(?<=\S)\.(?=\S)"""), " ")
        working = working.replace(Regex("""\s*\.$"""), "")
    }

    // 5. Extract & strip bracketed/parenthesized years, region tags, and scene clutter
    var extractedYear: Int? = null
    val bracketBadges = mutableListOf<String>()
    working =
        bracketGroupRegex.replace(working) { match ->
            val inner = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
            val yearMatch = pureYearRegex.matchEntire(inner)
            if (yearMatch != null) {
                val yr = yearMatch.groupValues[1].toIntOrNull()
                if (yr != null && yr in 1888..2035) {
                    extractedYear = yr
                    return@replace " "
                }
            }
            val subTokens = inner.split(Regex("""[\s,/+|]+""")).filter { it.isNotEmpty() }
            if (
                subTokens.isNotEmpty() &&
                subTokens.all { tok ->
                    val u = tok.uppercase(Locale.ROOT)
                    isSceneToken(u) || u in regionStripTokens || pureYearRegex.matches(u)
                }
            ) {
                for (tok in subTokens) {
                    val u = tok.uppercase(Locale.ROOT)
                    val yr = pureYearRegex.matchEntire(u)?.groupValues?.get(1)?.toIntOrNull()
                    if (yr != null && yr in 1888..2035) {
                        extractedYear = yr
                    } else {
                        addQualityBadge(bracketBadges, tok)
                    }
                }
                return@replace " "
            }
            match.value
        }

    // 6. Strip trailing scene/codec/source/audio tokens left-to-right preserving badge order
    val tokens = working.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }.toMutableList()
    val tailTokens = mutableListOf<String>()
    var strippedSceneTail = false

    while (tokens.size > 1) {
        val lastRaw = tokens.last().trim(',', ';', '.', '|')
        val upper = lastRaw.uppercase(Locale.ROOT)
        if (isTailStrippableToken(lastRaw, upper)) {
            tailTokens.add(0, upper)
            tokens.removeAt(tokens.lastIndex)
            strippedSceneTail = true
            continue
        }
        val bareYear = fourDigitYearRegex.matchEntire(lastRaw)?.groupValues?.get(1)?.toIntOrNull()
        if (
            bareYear != null &&
            extractedYear == null &&
            bareYear in 1900..2035 &&
            (strippedSceneTail || ((hasSceneDotRuns || hadUnderscores) && bareYear >= 1920))
        ) {
            extractedYear = bareYear
            tokens.removeAt(tokens.lastIndex)
            continue
        }
        break
    }

    val badges = mutableListOf<String>()
    prefixBadges.forEach { if (it !in badges) badges += it }
    tailTokens.forEach { addQualityBadge(badges, it) }
    bracketBadges.forEach { if (it !in badges) badges += it }

    val cleanedTitle =
        tokens
            .joinToString(" ")
            .replace(Regex("""\s*[-:|/]+\s*$"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .ifBlank { trimmed }

    return CleanedVodTitle(
        title = cleanedTitle,
        year = extractedYear ?: validFallback,
        qualityBadges = badges,
    )
}

private val hmsRuntimeRegex = Regex("""^(\d{1,3}):(\d{1,2}):(\d{1,2})$""")
private val msRuntimeRegex = Regex("""^(\d{1,3}):(\d{1,2})$""")
private val hmLabelRegex =
    Regex("""(?i)(?:(\d+)\s*h(?:ours?|rs?)?\s*)?(?:(\d+)\s*m(?:in(?:utes?|s)?)?)""")
private val secLabelRegex = Regex("""(?i)^(\d+)\s*s(?:ec(?:onds?|s)?)?$""")
private val pureDigitsRegex = Regex("""^\d+$""")

/**
 * Normalizes runtime strings (`"136 min"`, `"02:16:00"`, `"136"`, `"8160"`) into
 * concise cinema formatting such as `"2h 16m"` or `"45m"`.
 */
fun formatRuntime(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""

    val totalMinutes: Int =
        hmsRuntimeRegex.matchEntire(trimmed)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return ""
            val min = m.groupValues[2].toIntOrNull() ?: return ""
            val sec = m.groupValues[3].toIntOrNull() ?: 0
            h * 60 + min + if (sec >= 30) 1 else 0
        }
            ?: msRuntimeRegex.matchEntire(trimmed)?.let { m ->
                val min = m.groupValues[1].toIntOrNull() ?: return ""
                val sec = m.groupValues[2].toIntOrNull() ?: 0
                min + if (sec >= 30 && min > 0) 1 else 0
            }
            ?: pureDigitsRegex.matchEntire(trimmed)?.let {
                val value = trimmed.toIntOrNull() ?: return ""
                // Bare integers > 600 represent seconds (e.g. Xtream duration_secs = 8160 -> 136m)
                if (value > 600) value / 60 else value
            }
            ?: secLabelRegex.matchEntire(trimmed)?.let { m ->
                val secs = m.groupValues[1].toIntOrNull() ?: return ""
                secs / 60
            }
            ?: hmLabelRegex.matchEntire(trimmed)?.let { m ->
                val h = m.groupValues[1].toIntOrNull() ?: 0
                val min = m.groupValues[2].toIntOrNull() ?: 0
                if (m.groupValues[1].isEmpty() && m.groupValues[2].isEmpty()) return ""
                h * 60 + min
            }
            ?: return ""

    if (totalMinutes <= 0) return ""
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        else -> "${mins}m"
    }
}

private val blockTagRegex = Regex("""(?i)<\s*(?:br\s*/?|/?(?:p|div|li|h[1-6]|tr)\b[^>]*)>""")
private val inlineTagRegex = Regex("""<[^>]+>""")
private val htmlEntityRegex = Regex("""&(#x?[0-9a-fA-F]+|[a-zA-Z]+);""")

/**
 * Strips HTML markup and decodes common HTML entities (`&amp;`, `&#39;`, `&quot;`,
 * `&nbsp;`, `&mdash;`, `&ndash;`, numeric entities) into clean readable prose.
 */
fun cleanSynopsis(raw: String): String {
    if (raw.isBlank()) return ""
    val noTags =
        raw
            .replace(blockTagRegex, " ")
            .replace(inlineTagRegex, "")
    val decoded =
        htmlEntityRegex.replace(noTags) { match ->
            val entity = match.groupValues[1]
            when {
                entity.startsWith("#x", ignoreCase = true) -> {
                    val cp = entity.substring(2).toIntOrNull(16)
                    if (cp != null && cp in 32..0x10FFFF && cp !in 0xD800..0xDFFF) {
                        if (cp == 160) " " else String(Character.toChars(cp))
                    } else {
                        match.value
                    }
                }
                entity.startsWith("#") -> {
                    val cp = entity.substring(1).toIntOrNull()
                    if (cp != null && cp in 32..0x10FFFF && cp !in 0xD800..0xDFFF) {
                        if (cp == 160) " " else String(Character.toChars(cp))
                    } else {
                        match.value
                    }
                }
                else ->
                    when (entity.lowercase(Locale.ROOT)) {
                        "amp" -> "&"
                        "lt" -> "<"
                        "gt" -> ">"
                        "quot" -> "\""
                        "apos" -> "'"
                        "nbsp" -> " "
                        "mdash" -> "\u2014"
                        "ndash" -> "\u2013"
                        "hellip" -> "\u2026"
                        "lsquo" -> "\u2018"
                        "rsquo" -> "\u2019"
                        "ldquo" -> "\u201C"
                        "rdquo" -> "\u201D"
                        else -> match.value
                    }
            }
        }
    return decoded.replace(Regex("""\s+"""), " ").trim()
}

private data class CinemaPalette(
    val gradient: List<Color>,
    val accent: Color,
)

private val cinemaPalettes =
    listOf(
        // Warm Amber Noir
        CinemaPalette(
            gradient = listOf(Color(0xFF261A0C), Color(0xFF121622), Color(0xFF05070B)),
            accent = Color(0xFFF5A623),
        ),
        // Midnight Sapphire
        CinemaPalette(
            gradient = listOf(Color(0xFF0E2036), Color(0xFF0F1420), Color(0xFF05070B)),
            accent = Color(0xFF60A5FA),
        ),
        // Velvet Crimson
        CinemaPalette(
            gradient = listOf(Color(0xFF2A1219), Color(0xFF141320), Color(0xFF05070B)),
            accent = Color(0xFFF87171),
        ),
        // Deep Emerald Slate
        CinemaPalette(
            gradient = listOf(Color(0xFF0E241E), Color(0xFF0F1420), Color(0xFF05070B)),
            accent = Color(0xFF34D399),
        ),
        // Royal Indigo Obsidian
        CinemaPalette(
            gradient = listOf(Color(0xFF1D1330), Color(0xFF0F1420), Color(0xFF05070B)),
            accent = Color(0xFFA78BFA),
        ),
    )

private val leadingArticleSet = setOf("THE", "A", "AN")

private fun buildMonogram(title: String, isSeries: Boolean): String {
    val words =
        title
            .split(Regex("""[\s:\-_/]+"""))
            .map { w -> w.filter(Char::isLetterOrDigit) }
            .filter { it.isNotEmpty() }
    if (words.isEmpty()) return if (isSeries) "TV" else "MV"
    val meaningful =
        if (words.size > 1 && words.first().uppercase(Locale.ROOT) in leadingArticleSet) {
            words.drop(1)
        } else {
            words
        }
    return if (meaningful.size >= 2) {
        "${meaningful[0].first()}${meaningful[1].first()}".uppercase(Locale.ROOT)
    } else {
        meaningful.first().take(2).uppercase(Locale.ROOT)
    }
}

/**
 * Builds deterministic rich obsidian/amber fallback visual metadata (cinema gradient,
 * accent color, monogram/badge, genre tag, and fallback synopsis) so VOD items never
 * render blank gray cards when offline or missing provider artwork.
 */
fun buildFallbackVodVisual(item: Item, cleanTitle: String): VodFallbackVisual {
    val isSeries = item.show.isNotBlank()
    val rawItemName = if (isSeries) item.show else item.title
    val itemCleaned = cleanVodTitle(rawItemName, fallbackYear = item.releaseYear)
    val argCleaned = if (cleanTitle.isNotBlank()) cleanVodTitle(cleanTitle, fallbackYear = item.releaseYear) else null
    val resolvedTitle =
        (argCleaned?.title ?: itemCleaned.title)
            .ifBlank { itemCleaned.title }
            .ifBlank { item.displayShow.ifBlank { item.displayTitle } }
    val resolvedBadges =
        (itemCleaned.qualityBadges + argCleaned?.qualityBadges.orEmpty()).distinct()
    val resolvedYear = argCleaned?.year ?: itemCleaned.year

    val seedSource = item.id.ifBlank { resolvedTitle }
    val palette = cinemaPalettes[(seedSource.hashCode() and 0x7fffffff) % cinemaPalettes.size]

    val monogram = buildMonogram(resolvedTitle, isSeries)
    val badge =
        resolvedBadges.firstOrNull()
            ?: if (isSeries && item.season > 0 && item.episode > 0) {
                "S${item.season} · E${item.episode}"
            } else if (isSeries) {
                "SERIES"
            } else {
                "MOVIE"
            }

    val genreTag =
        item.genre
            .split(',', '/', '|', '·')
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.equals("null", true) && !it.equals("n/a", true) }
            ?: if (isSeries) "Series" else "Cinema"

    val cleanedDesc =
        cleanSynopsis(item.description)
            .takeUnless { it.equals("null", true) || it.equals("n/a", true) }
            .orEmpty()
    val fallbackSynopsis =
        if (cleanedDesc.isNotBlank()) {
            cleanedDesc
        } else {
            val yearLabel = resolvedYear?.let { " ($it)" } ?: ""
            val kind = if (isSeries) "Series" else "Feature"
            val runtimeLabel = formatRuntime(item.duration).takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
            "$kind$yearLabel · $genreTag$runtimeLabel — Ready to stream."
        }

    return VodFallbackVisual(
        gradientColors = palette.gradient,
        accentColor = palette.accent,
        monogram = monogram,
        badge = badge,
        genreTag = genreTag,
        fallbackSynopsis = fallbackSynopsis,
    )
}
