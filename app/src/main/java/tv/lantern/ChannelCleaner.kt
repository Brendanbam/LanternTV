package tv.lantern

import androidx.compose.ui.graphics.Color
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale

private val asciiSeparatorTitleRegex = Regex("""^[#*=_\-\s]{3,}$""")
private val decorativeSymbolTitleRegex = Regex("""[✦●★◆■▪▫•]+""")
private val idleEventSlotRegex = Regex("""(?i)\[\s*EVENTS?\s+ONLY\s*\]|\(\s*EVENTS?\s+ONLY\s*\)""")
private val backupChannelTitleRegex =
    Regex("""(?i)(?:\bbackup\b|\bbk\d*\b|\[bk\d*\]|\(bk\d*\)|\[backup\]|\(backup\))""")
private val spanishOrAltFeedRegex =
    Regex("""(?i)(?:\(esp\)|\[esp\]|\ben\s+espa[nñ]ol\b|\bdeportes\b|\blatin\s+espn\b|\buniverso\b|\btelemundo\b)""")

fun isDecorativeSeparatorTitle(title: String): Boolean {
    val t = title.trim()
    if (t.isEmpty()) return true
    if (t.equals("Account Information", ignoreCase = true)) return true
    if (asciiSeparatorTitleRegex.containsMatchIn(t)) return true
    return decorativeSymbolTitleRegex.containsMatchIn(t)
}

fun isIdleEventSlotTitle(title: String): Boolean =
    idleEventSlotRegex.containsMatchIn(title)

fun isBackupChannelTitle(title: String): Boolean =
    backupChannelTitleRegex.containsMatchIn(title)

fun isSpanishOrAlternateFeed(title: String): Boolean =
    spanishOrAltFeedRegex.containsMatchIn(title)

/**
 * Brand metadata for major TV networks so channels without artwork or with broken logos
 * can render crisp, recognizable network badges.
 */
data class ChannelBrandInfo(
    val canonicalKey: String,
    val monogram: String,
    val accentColor: Color,
    val secondaryColor: Color,
)

/**
 * Display-only channel normalization result. Never mutates [Item.id], [Item.url], or [Item.channel].
 */
data class CleanedChannel(
    val displayTitle: String,
    val qualityBadges: List<String> = emptyList(),
    val regionBadge: String = "",
    val brandInfo: ChannelBrandInfo? = null,
    val isBackupFeed: Boolean = false,
)

object ChannelBrandCatalog {
    private val whitespaceRegex = Regex("""\s+""")

    private data class BrandRule(
        val info: ChannelBrandInfo,
        val exactOrPrefixTerms: List<String>,
        val wordTerms: List<String> = emptyList(),
    ) {
        val wordRegexes: List<Regex> =
            wordTerms.map { word -> Regex("""(?i)\b${Regex.escape(word)}\b""") }
    }

    private val rules: List<BrandRule> =
        listOf(
            // Sports — specific multi-word / sub-network rules first
            BrandRule(
                ChannelBrandInfo("fs1", "FS1", Color(0xFF0057B8), Color(0xFF07162E)),
                exactOrPrefixTerms = listOf("fox sports 1", "fs1", "fs 1"),
            ),
            BrandRule(
                ChannelBrandInfo("fs2", "FS2", Color(0xFF0284C7), Color(0xFF07162E)),
                exactOrPrefixTerms = listOf("fox sports 2", "fs2", "fs 2"),
            ),
            BrandRule(
                ChannelBrandInfo("cbs_sports", "CBSS", Color(0xFF005596), Color(0xFF0A192F)),
                exactOrPrefixTerms = listOf("cbs sports", "cbssn"),
            ),
            BrandRule(
                ChannelBrandInfo("nbc_sports", "NBCS", Color(0xFF002B5C), Color(0xFFF59E0B)),
                exactOrPrefixTerms = listOf("nbc sports", "nbcsn"),
            ),
            BrandRule(
                ChannelBrandInfo("fox_news", "FNC", Color(0xFF003366), Color(0xFFDC2626)),
                exactOrPrefixTerms = listOf("fox news", "fox business", "fnc"),
            ),
            BrandRule(
                ChannelBrandInfo("espn", "ESPN", Color(0xFFCC0000), Color(0xFF1F0707)),
                exactOrPrefixTerms = listOf("espn"),
            ),
            BrandRule(
                ChannelBrandInfo("nfl_network", "NFL", Color(0xFF013369), Color(0xFFD50A0A)),
                exactOrPrefixTerms = listOf("nfl network", "nfl redzone", "nfl red zone", "nfl"),
            ),
            BrandRule(
                ChannelBrandInfo("nba_tv", "NBA", Color(0xFF1D428A), Color(0xFFC8102E)),
                exactOrPrefixTerms = listOf("nba tv", "nbatv", "nba league pass", "nba"),
            ),
            BrandRule(
                ChannelBrandInfo("nhl_network", "NHL", Color(0xFF1E293B), Color(0xFFA2AAAD)),
                exactOrPrefixTerms = listOf("nhl network", "nhl center ice", "nhl"),
            ),
            BrandRule(
                ChannelBrandInfo("mlb_network", "MLB", Color(0xFF002D72), Color(0xFFD50032)),
                exactOrPrefixTerms = listOf("mlb network", "mlb extra innings", "mlb"),
            ),
            BrandRule(
                ChannelBrandInfo("ufc", "UFC", Color(0xFFD20A0A), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("ufc"),
            ),
            BrandRule(
                ChannelBrandInfo("wwe", "WWE", Color(0xFFD7182A), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("wwe"),
            ),
            BrandRule(
                ChannelBrandInfo("btn", "BTN", Color(0xFF0088CE), Color(0xFF0B1F33)),
                exactOrPrefixTerms = listOf("btn", "big ten network", "big ten"),
            ),
            BrandRule(
                ChannelBrandInfo("sec_network", "SEC", Color(0xFF004B8D), Color(0xFFFFD046)),
                exactOrPrefixTerms = listOf("sec network", "secn", "sec"),
            ),
            BrandRule(
                ChannelBrandInfo("acc_network", "ACC", Color(0xFF013CA6), Color(0xFF94A3B8)),
                exactOrPrefixTerms = listOf("acc network", "accn", "acc"),
            ),
            BrandRule(
                ChannelBrandInfo("golf_channel", "GOLF", Color(0xFF15803D), Color(0xFF052E16)),
                exactOrPrefixTerms = listOf("golf channel"),
            ),
            BrandRule(
                ChannelBrandInfo("tennis_channel", "TEN", Color(0xFF65A30D), Color(0xFF1A2E05)),
                exactOrPrefixTerms = listOf("tennis channel"),
            ),
            BrandRule(
                ChannelBrandInfo("bein_sports", "beIN", Color(0xFF5C2D91), Color(0xFF1E0E33)),
                exactOrPrefixTerms = listOf("bein sports", "bein sport", "bein"),
            ),
            BrandRule(
                ChannelBrandInfo("sky_sports", "SKY", Color(0xFF0072C9), Color(0xFFE11D48)),
                exactOrPrefixTerms = listOf("sky sports", "sky news", "sky cinema"),
            ),
            BrandRule(
                ChannelBrandInfo("detroit_sportsnet", "DET", Color(0xFFCE1126), Color(0xFF141822)),
                exactOrPrefixTerms = listOf("detroit sportsnet"),
            ),
            BrandRule(
                ChannelBrandInfo("chsn", "CHSN", Color(0xFFCF0A2C), Color(0xFF141822)),
                exactOrPrefixTerms = listOf("chicago sports network", "chsn"),
            ),
            BrandRule(
                ChannelBrandInfo("schn", "SCHN", Color(0xFFCE1141), Color(0xFF141822)),
                exactOrPrefixTerms = listOf("space city home network"),
            ),
            BrandRule(
                ChannelBrandInfo("marquee", "MARQ", Color(0xFF0E3386), Color(0xFF141822)),
                exactOrPrefixTerms = listOf("marquee sports network"),
            ),
            BrandRule(
                ChannelBrandInfo("altitude", "ALT", Color(0xFF6F263D), Color(0xFF141822)),
                exactOrPrefixTerms = listOf("altitude sports"),
            ),
            BrandRule(
                ChannelBrandInfo("sny", "SNY", Color(0xFF002D72), Color(0xFFFF5910)),
                exactOrPrefixTerms = listOf("sportsnet new york", "sny"),
            ),
            BrandRule(
                ChannelBrandInfo("tsn", "TSN", Color(0xFFDC2626), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("tsn1", "tsn2", "tsn3", "tsn4", "tsn5", "tsn"),
            ),
            BrandRule(
                ChannelBrandInfo("sportsnet", "SN", Color(0xFF0284C7), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("sportsnet"),
            ),
            BrandRule(
                ChannelBrandInfo("nesn", "NESN", Color(0xFF00539B), Color(0xFF091B33)),
                exactOrPrefixTerms = listOf("nesn"),
            ),
            BrandRule(
                ChannelBrandInfo("yes_network", "YES", Color(0xFF1D4ED8), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("yes network", "yes"),
            ),
            BrandRule(
                ChannelBrandInfo("msg", "MSG", Color(0xFFEA580C), Color(0xFF1C1917)),
                exactOrPrefixTerms = listOf("msg", "msg sportsnet"),
            ),
            BrandRule(
                ChannelBrandInfo("bally_sports", "BAL", Color(0xFFE11D48), Color(0xFF1E1B4B)),
                exactOrPrefixTerms = listOf("bally sports"),
            ),
            BrandRule(
                ChannelBrandInfo("fanduel_sports", "FD", Color(0xFF1493FF), Color(0xFF081B33)),
                exactOrPrefixTerms = listOf("fanduel sports"),
            ),
            // Broadcast networks
            BrandRule(
                ChannelBrandInfo("cbs", "CBS", Color(0xFF1A56DB), Color(0xFF0B1F4D)),
                exactOrPrefixTerms = listOf("cbs"),
                wordTerms = listOf("cbs"),
            ),
            BrandRule(
                ChannelBrandInfo("nbc", "NBC", Color(0xFF0089D0), Color(0xFFF59E0B)),
                exactOrPrefixTerms = listOf("nbc"),
                wordTerms = listOf("nbc"),
            ),
            BrandRule(
                ChannelBrandInfo("abc", "ABC", Color(0xFF1E293B), Color(0xFFF59E0B)),
                exactOrPrefixTerms = listOf("abc"),
                wordTerms = listOf("abc"),
            ),
            BrandRule(
                ChannelBrandInfo("fox", "FOX", Color(0xFF003366), Color(0xFFF59E0B)),
                exactOrPrefixTerms = listOf("fox"),
                wordTerms = listOf("fox"),
            ),
            BrandRule(
                ChannelBrandInfo("pbs", "PBS", Color(0xFF2563EB), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("pbs"),
            ),
            BrandRule(
                ChannelBrandInfo("cw", "CW", Color(0xFF16A34A), Color(0xFF052E16)),
                exactOrPrefixTerms = listOf("the cw", "cw"),
            ),
            BrandRule(
                ChannelBrandInfo("bbc", "BBC", Color(0xFFBB1919), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("bbc"),
            ),
            BrandRule(
                ChannelBrandInfo("itv", "ITV", Color(0xFF0D9488), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("itv1", "itv2", "itv3", "itv4", "itv"),
            ),
            // News
            BrandRule(
                ChannelBrandInfo("cnn", "CNN", Color(0xFFCC0000), Color(0xFF1F0909)),
                exactOrPrefixTerms = listOf("cnn", "hln"),
            ),
            BrandRule(
                ChannelBrandInfo("msnbc", "MSNBC", Color(0xFF0077C8), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("msnbc"),
            ),
            BrandRule(
                ChannelBrandInfo("cnbc", "CNBC", Color(0xFF005594), Color(0xFFF59E0B)),
                exactOrPrefixTerms = listOf("cnbc"),
            ),
            BrandRule(
                ChannelBrandInfo("bloomberg", "BBG", Color(0xFF1E293B), Color(0xFF38BDF8)),
                exactOrPrefixTerms = listOf("bloomberg"),
            ),
            BrandRule(
                ChannelBrandInfo("cspan", "C-SPAN", Color(0xFF1D4ED8), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("c-span", "cspan"),
            ),
            BrandRule(
                ChannelBrandInfo("newsnation", "NN", Color(0xFF0284C7), Color(0xFF1E293B)),
                exactOrPrefixTerms = listOf("newsnation"),
            ),
            BrandRule(
                ChannelBrandInfo("al_jazeera", "AJ", Color(0xFFD97706), Color(0xFF1F160A)),
                exactOrPrefixTerms = listOf("al jazeera"),
            ),
            BrandRule(
                ChannelBrandInfo("weather_channel", "TWC", Color(0xFF0284C7), Color(0xFF082F49)),
                exactOrPrefixTerms = listOf("the weather channel", "weather channel", "twc"),
            ),
            // Premium & Entertainment / Movies / Lifestyle / Kids
            BrandRule(
                ChannelBrandInfo("hbo", "HBO", Color(0xFF18181B), Color(0xFF8B5CF6)),
                exactOrPrefixTerms = listOf("hbo"),
            ),
            BrandRule(
                ChannelBrandInfo("showtime", "SHO", Color(0xFFB91C1C), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("showtime", "sho"),
            ),
            BrandRule(
                ChannelBrandInfo("starz", "STARZ", Color(0xFF0F172A), Color(0xFF38BDF8)),
                exactOrPrefixTerms = listOf("starz"),
            ),
            BrandRule(
                ChannelBrandInfo("cinemax", "MAX", Color(0xFF0284C7), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("cinemax", "moremax", "actionmax"),
            ),
            BrandRule(
                ChannelBrandInfo("tnt", "TNT", Color(0xFFEA580C), Color(0xFF1C1917)),
                exactOrPrefixTerms = listOf("tnt"),
            ),
            BrandRule(
                ChannelBrandInfo("tbs", "TBS", Color(0xFF00AEEF), Color(0xFF0B1F33)),
                exactOrPrefixTerms = listOf("tbs"),
            ),
            BrandRule(
                ChannelBrandInfo("usa_network", "USA", Color(0xFF1E3A8A), Color(0xFFDC2626)),
                exactOrPrefixTerms = listOf("usa network", "usa east", "usa west", "usa"),
            ),
            BrandRule(
                ChannelBrandInfo("fx", "FX", Color(0xFF18181B), Color(0xFF94A3B8)),
                exactOrPrefixTerms = listOf("fxx", "fxm", "fx"),
            ),
            BrandRule(
                ChannelBrandInfo("amc", "AMC", Color(0xFF111827), Color(0xFFF59E0B)),
                exactOrPrefixTerms = listOf("amc"),
            ),
            BrandRule(
                ChannelBrandInfo("ae", "A&E", Color(0xFF334155), Color(0xFFF59E0B)),
                exactOrPrefixTerms = listOf("a&e"),
            ),
            BrandRule(
                ChannelBrandInfo("bet", "BET", Color(0xFF18181B), Color(0xFFEC4899)),
                exactOrPrefixTerms = listOf("bet"),
            ),
            BrandRule(
                ChannelBrandInfo("hgtv", "HGTV", Color(0xFF0D9488), Color(0xFF062C27)),
                exactOrPrefixTerms = listOf("hgtv"),
            ),
            BrandRule(
                ChannelBrandInfo("mtv", "MTV", Color(0xFFF59E0B), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("mtv2", "mtv"),
            ),
            BrandRule(
                ChannelBrandInfo("syfy", "SYFY", Color(0xFF7C3AED), Color(0xFF1E103B)),
                exactOrPrefixTerms = listOf("syfy"),
            ),
            BrandRule(
                ChannelBrandInfo("tcm", "TCM", Color(0xFFD97706), Color(0xFF1C1917)),
                exactOrPrefixTerms = listOf("tcm", "turner classic movies"),
            ),
            BrandRule(
                ChannelBrandInfo("comedy_central", "CC", Color(0xFF0F172A), Color(0xFFFACC15)),
                exactOrPrefixTerms = listOf("comedy central"),
            ),
            BrandRule(
                ChannelBrandInfo("bravo", "BRV", Color(0xFF0284C7), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("bravo"),
            ),
            BrandRule(
                ChannelBrandInfo("paramount", "PAR", Color(0xFF0064FF), Color(0xFF071A3D)),
                exactOrPrefixTerms = listOf("paramount network", "paramount"),
            ),
            BrandRule(
                ChannelBrandInfo("hallmark", "HLMK", Color(0xFF6D28D9), Color(0xFF1E103B)),
                exactOrPrefixTerms = listOf("hallmark"),
            ),
            BrandRule(
                ChannelBrandInfo("lifetime", "LIFE", Color(0xFFBE185D), Color(0xFF2B0816)),
                exactOrPrefixTerms = listOf("lifetime", "lmn"),
            ),
            BrandRule(
                ChannelBrandInfo("tlc", "TLC", Color(0xFFDC2626), Color(0xFF1F0909)),
                exactOrPrefixTerms = listOf("tlc"),
            ),
            BrandRule(
                ChannelBrandInfo("trutv", "tru", Color(0xFF16A34A), Color(0xFF052E16)),
                exactOrPrefixTerms = listOf("trutv"),
            ),
            BrandRule(
                ChannelBrandInfo("discovery", "DSC", Color(0xFF0369A1), Color(0xFF082F49)),
                exactOrPrefixTerms = listOf("discovery", "investigation discovery"),
            ),
            BrandRule(
                ChannelBrandInfo("nat_geo", "NG", Color(0xFFEAB308), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("national geographic", "nat geo"),
            ),
            BrandRule(
                ChannelBrandInfo("history", "HIST", Color(0xFFB45309), Color(0xFF1C1917)),
                exactOrPrefixTerms = listOf("history"),
            ),
            BrandRule(
                ChannelBrandInfo("food_network", "FOOD", Color(0xFFDC2626), Color(0xFF450A0A)),
                exactOrPrefixTerms = listOf("food network"),
            ),
            BrandRule(
                ChannelBrandInfo("animal_planet", "AP", Color(0xFF15803D), Color(0xFF052E16)),
                exactOrPrefixTerms = listOf("animal planet"),
            ),
            BrandRule(
                ChannelBrandInfo("disney", "DSNY", Color(0xFF1D4ED8), Color(0xFF38BDF8)),
                exactOrPrefixTerms = listOf("disney"),
            ),
            BrandRule(
                ChannelBrandInfo("nickelodeon", "NICK", Color(0xFFEA580C), Color(0xFF2D1204)),
                exactOrPrefixTerms = listOf("nickelodeon", "nick jr", "nicktoons", "teennick", "nick"),
            ),
            BrandRule(
                ChannelBrandInfo("cartoon_network", "CN", Color(0xFF18181B), Color(0xFFEC4899)),
                exactOrPrefixTerms = listOf("cartoon network", "adult swim", "boomerang"),
            ),
            BrandRule(
                ChannelBrandInfo("freeform", "FREE", Color(0xFF0284C7), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("freeform"),
            ),
            BrandRule(
                ChannelBrandInfo("ion", "ION", Color(0xFF0284C7), Color(0xFF0F172A)),
                exactOrPrefixTerms = listOf("ion"),
            ),
            BrandRule(
                ChannelBrandInfo("vh1", "VH1", Color(0xFF7C3AED), Color(0xFF18181B)),
                exactOrPrefixTerms = listOf("vh1"),
            ),
            BrandRule(
                ChannelBrandInfo("cmt", "CMT", Color(0xFFB45309), Color(0xFF1C1917)),
                exactOrPrefixTerms = listOf("cmt"),
            ),
            BrandRule(
                ChannelBrandInfo("own", "OWN", Color(0xFFD97706), Color(0xFF1E1B4B)),
                exactOrPrefixTerms = listOf("own"),
            ),
            BrandRule(
                ChannelBrandInfo("e_entertainment", "E!", Color(0xFF18181B), Color(0xFFF43F5E)),
                exactOrPrefixTerms = listOf("e!"),
            ),
        )

    val entries: List<ChannelBrandInfo> = rules.map { it.info }

    private val byKey: Map<String, ChannelBrandInfo> = entries.associateBy { it.canonicalKey }

    fun findByKey(canonicalKey: String): ChannelBrandInfo? = byKey[canonicalKey]

    /**
     * Matches a cleaned channel display name (or raw channel name) against the brand catalog
     * using word-boundary prefix/exact matching so short keys like "FX" or "BET" do not
     * produce false-positive substring matches.
     */
    fun match(cleanedName: String): ChannelBrandInfo? {
        val norm = cleanedName.trim().lowercase(Locale.ROOT).replace(whitespaceRegex, " ")
        if (norm.isEmpty()) return null
        for (rule in rules) {
            for (term in rule.exactOrPrefixTerms) {
                if (norm == term || norm.startsWith("$term ") || norm.startsWith("$term+") || norm.startsWith("$term-") || norm.startsWith("${term}2")) {
                    return rule.info
                }
            }
            for (wordRegex in rule.wordRegexes) {
                if (wordRegex.containsMatchIn(norm)) {
                    return rule.info
                }
            }
        }
        return null
    }

    /**
     * Produces a deterministic obsidian/amber-compatible fallback badge for channels not in
     * the curated brand catalog.
     */
    fun fallbackFor(displayTitle: String): ChannelBrandInfo {
        val words =
            displayTitle
                .trim()
                .split(whitespaceRegex)
                .filter { it.any(Char::isLetterOrDigit) }
        val monogram =
            when {
                words.isEmpty() -> "TV"
                words.size == 1 -> words[0].filter(Char::isLetterOrDigit).take(4).uppercase(Locale.ROOT).ifEmpty { "TV" }
                else ->
                    words
                        .take(3)
                        .mapNotNull { it.firstOrNull(Char::isLetterOrDigit)?.uppercaseChar() }
                        .joinToString("")
                        .ifEmpty { "TV" }
            }
        val palettePairs =
            listOf(
                Color(0xFF1E293B) to Color(0xFFF5A623),
                Color(0xFF0F2942) to Color(0xFF38BDF8),
                Color(0xFF2E1A47) to Color(0xFFA78BFA),
                Color(0xFF133329) to Color(0xFF34D399),
                Color(0xFF3B1A1E) to Color(0xFFF87171),
            )
        val idx = (displayTitle.lowercase(Locale.ROOT).hashCode() and 0x7fffffff) % palettePairs.size
        val (accent, secondary) = palettePairs[idx]
        return ChannelBrandInfo(
            canonicalKey = "custom_${monogram.lowercase(Locale.ROOT)}",
            monogram = monogram,
            accentColor = accent,
            secondaryColor = secondary,
        )
    }
}

object ChannelCleaner {
    private val cache =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, CleanedChannel>(512, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CleanedChannel>?) =
                    size > 4096
            }
        )

    private val leadingDecorRegex = Regex("""^[\s#*=\-~•·>|/\\]+""")
    private val trailingDecorRegex = Regex("""[\s#*=\-~•·<|/\\]+$""")
    private val channelNumberPrefixRegex = Regex("""^\s*\d{1,5}\s*[|:]\s*""")

    private val regionMap =
        mapOf(
            "US" to "US",
            "USA" to "US",
            "U.S" to "US",
            "U.S.A" to "US",
            "EN" to "US",
            "ENG" to "US",
            "ENGLISH" to "US",
            "UK" to "UK",
            "GB" to "UK",
            "CA" to "CA",
            "CAN" to "CA",
            "AU" to "AU",
            "AUS" to "AU",
            "IE" to "IE",
            "NZ" to "NZ",
            "FR" to "FR",
            "DE" to "DE",
            "ES" to "ES",
            "IT" to "IT",
            "PT" to "PT",
            "NL" to "NL",
            "MX" to "MX",
            "BR" to "BR",
            "IN" to "IN",
            "JP" to "JP",
            "KR" to "KR",
            "AE" to "AE",
            "SA" to "SA",
            "EU" to "EU",
            "LATAM" to "LATAM",
            "INT" to "INT",
        )

    private val qualityOrder =
        listOf(
            "8K",
            "4K",
            "2160P",
            "UHD",
            "FHD",
            "1080P",
            "HD",
            "720P",
            "1080I",
            "SD",
            "HDR10+",
            "HDR10",
            "HDR",
            "60FPS",
            "50FPS",
            "30FPS",
        )

    private val backupTokens =
        setOf("BACKUP", "BKUP", "BK", "ALT", "ALTERNATE", "FAILOVER", "MIRROR", "SECONDARY", "BACKUP FEED", "ALT FEED")

    private val noiseTokens =
        setOf(
            "VIP",
            "RAW",
            "HEVC",
            "H.265",
            "H265",
            "H.264",
            "H264",
            "AVC",
            "HDTV",
            "DIRECT",
            "PRIME",
            "FEED",
            "LIVE",
            "MULTI",
            "MULTI-SUB",
            "MULTISUB",
            "SUB",
        )

    private val categoryPrefixes =
        setOf("TV", "SPORTS", "SPORT", "NEWS", "MOVIES", "MOVIE", "KIDS", "ENTERTAINMENT")

    private val sepPrefixRegex =
        Regex(
            """(?i)^\s*(US|USA|U\.S\.A?|UK|GB|CA|CAN|AU|AUS|IE|NZ|FR|DE|ES|IT|PT|NL|MX|BR|IN|JP|KR|AE|SA|EU|LATAM|INT|EN|ENG|ENGLISH|VIP|RAW|PRIME|DIRECT|TV|SPORTS?|NEWS|MOVIES?|KIDS|ENTERTAINMENT|HEVC|H\.?265|H\.?264|AVC|4K\s+UHD|8K|4K|UHD|FHD|HDTV|HD|SD|2160p|1080p|720p|1080i|60\s*FPS|50\s*FPS|30\s*FPS|HDR10\+?|HDR|BACKUP|BKUP|BK|ALT)\s*(?:[|:/]+|\s+-\s+)\s*"""
        )

    private val bareLeadingNoiseRegex =
        Regex(
            """(?i)^\s*(VIP|RAW|HEVC|H\.?265|H\.?264|AVC|4K\s+UHD|8K|4K|UHD|FHD|HDTV|2160p|1080p|720p|60\s*FPS|50\s*FPS|30\s*FPS|HDR10\+?|HDR|BACKUP|BKUP|BK|ALT)\s+"""
        )

    private val bracketOrParenRegex = Regex("""\[([^\[\]]+)\]|\(([^()]+)\)""")

    private val trailingTagRegex =
        Regex(
            """(?i)(?:\s*[|:/\-]\s*|\s+)(4K\s+UHD|8K|4K|UHD|FHD|HDTV|HD|SD|2160p|1080p|720p|1080i|60\s*FPS|50\s*FPS|30\s*FPS|HDR10\+?|HDR|HEVC|H\.?265|H\.?264|AVC|RAW|VIP|DIRECT|BACKUP\s+FEED|ALT\s+FEED|BACKUP|BKUP|BK|ALT|ALTERNATE|FAILOVER|MIRROR|FEED)\s*$"""
        )

    private val trailingRegionSepRegex =
        Regex("""(?i)\s*[|:/\-]\s*(US|USA|UK|GB|CA|CAN|AU|AUS|EN|ENG)\s*$""")

    private val trailingRegionWordRegex =
        Regex("""(?i)\s+(UK|GB|CA|CAN|AU|AUS)\s*$""")

    private val callsignExclusionWords =
        setOf(
            "WEST",
            "EAST",
            "KIDS",
            "KING",
            "WILD",
            "WINE",
            "WORD",
            "WORK",
            "WAVE",
            "WOLF",
            "KISS",
            "KICK",
            "KEEP",
            "CITY",
            "CLUB",
            "CLAN",
            "CARE",
            "CASE",
            "CAST",
            "CORE",
            "COOK",
            "COOL",
            "CAPS",
            "CNBC",
            "CRIME",
            "CAFE",
            "CINE",
            "CNN",
            "CBS",
            "CW",
            "CBC",
            "CTV",
            "CMT",
        )

    private val parenCallsignRegex = Regex("""^([KCW][A-Z]{2,3}(?:-(?:TV|DT|CD|LD|HD|LP))?)$""")
    private val trailingCallsignWithSuffixRegex =
        Regex("""\s+([KCW][A-Z]{2,3}-(?:TV|DT|CD|LD|HD|LP))\s*$""")
    private val trailingAffiliateCallsignRegex =
        Regex("""(?i)^((?:CBS|NBC|ABC|FOX|PBS|CW|THE\s+CW|ION)\s+.+?)\s+([KW][A-Z]{3})\s*$""")

    private val singleLetterNoiseTags = setOf("S", "A", "C", "V", "G", "H", "SP", "CX")

    private val preservedAcronyms =
        setOf(
            "ESPN",
            "ESPN2",
            "ESPNU",
            "ESPNEWS",
            "CBS",
            "NBC",
            "ABC",
            "FOX",
            "CNN",
            "TNT",
            "TBS",
            "USA",
            "HBO",
            "HBO2",
            "NFL",
            "NHL",
            "NBA",
            "MLB",
            "UFC",
            "WWE",
            "AEW",
            "TNA",
            "BTN",
            "SEC",
            "ACC",
            "PBS",
            "FX",
            "FXX",
            "FXM",
            "AMC",
            "A&E",
            "BET",
            "HGTV",
            "MTV",
            "MTV2",
            "SYFY",
            "TCM",
            "BBC",
            "ITV",
            "ITV1",
            "ITV2",
            "ITV3",
            "ITV4",
            "MSNBC",
            "CNBC",
            "HLN",
            "TLC",
            "OWN",
            "CMT",
            "VH1",
            "CW",
            "ION",
            "TV",
            "TUDN",
            "TSN",
            "TSN1",
            "TSN2",
            "TSN3",
            "TSN4",
            "TSN5",
            "RDS",
            "NESN",
            "SNY",
            "YES",
            "MSG",
            "MASN",
            "CBSSN",
            "NBCSN",
            "F1",
            "MLS",
            "NASCAR",
            "PGA",
            "QVC",
            "HSN",
            "E!",
            "AT&T",
            "WGN",
            "WPIX",
            "KTLA",
            "KCAL",
            "PIX",
            "LMN",
            "REELZ",
            "OAN",
            "TRT",
            "DW",
            "NHK",
            "PPV",
            "C-SPAN",
            "NY",
            "LA",
            "DC",
            "SF",
            "DFW",
            "HD",
            "UK",
            "US",
        )

    private val lowercaseConnectors = setOf("of", "the", "and", "in", "at", "on", "for", "de", "la", "del", "y")

    private val canonicalAliases =
        mapOf(
            "fs1" to "Fox Sports 1",
            "fs 1" to "Fox Sports 1",
            "fox sports 1" to "Fox Sports 1",
            "fs2" to "Fox Sports 2",
            "fs 2" to "Fox Sports 2",
            "fox sports 2" to "Fox Sports 2",
            "fnc" to "Fox News",
            "fox news" to "Fox News",
            "fox news channel" to "Fox News",
            "fox business" to "Fox Business",
            "nfl net" to "NFL Network",
            "nfl network" to "NFL Network",
            "nfl redzone" to "NFL RedZone",
            "nfl red zone" to "NFL RedZone",
            "nhl net" to "NHL Network",
            "nhl network" to "NHL Network",
            "mlb net" to "MLB Network",
            "mlb network" to "MLB Network",
            "nba tv" to "NBA TV",
            "nbatv" to "NBA TV",
            "espnews" to "ESPNews",
            "espn news" to "ESPNews",
            "espn deportes" to "ESPN Deportes",
            "espn2" to "ESPN2",
            "espnu" to "ESPNU",
            "sec network" to "SEC Network",
            "secn" to "SEC Network",
            "acc network" to "ACC Network",
            "accn" to "ACC Network",
            "big ten network" to "Big Ten Network",
            "cbs sports network" to "CBS Sports Network",
            "cbssn" to "CBS Sports Network",
            "nbc sports" to "NBC Sports",
            "nbcsn" to "NBC Sports",
            "bein sports" to "beIN Sports",
            "bein sport" to "beIN Sports",
            "trutv" to "truTV",
            "newsnation" to "NewsNation",
            "motortrend" to "MotorTrend",
            "cspan" to "C-SPAN",
            "c-span" to "C-SPAN",
            "usa network" to "USA Network",
            "discovery channel" to "Discovery Channel",
            "national geographic" to "National Geographic",
            "nat geo" to "Nat Geo",
            "comedy central" to "Comedy Central",
            "cartoon network" to "Cartoon Network",
            "adult swim" to "Adult Swim",
            "paramount network" to "Paramount Network",
            "hallmark channel" to "Hallmark Channel",
            "food network" to "Food Network",
            "animal planet" to "Animal Planet",
            "travel channel" to "Travel Channel",
            "golf channel" to "Golf Channel",
            "tennis channel" to "Tennis Channel",
            "disney channel" to "Disney Channel",
            "disney jr" to "Disney Jr.",
            "disney jr." to "Disney Jr.",
            "disney xd" to "Disney XD",
            "nick jr" to "Nick Jr.",
            "nick jr." to "Nick Jr.",
            "the weather channel" to "The Weather Channel",
            "weather channel" to "The Weather Channel",
            "the cw" to "The CW",
            "bbc one" to "BBC One",
            "bbc 1" to "BBC One",
            "bbc two" to "BBC Two",
            "bbc 2" to "BBC Two",
            "bbc three" to "BBC Three",
            "bbc 3" to "BBC Three",
            "bbc four" to "BBC Four",
            "bbc 4" to "BBC Four",
            "bbc world news" to "BBC World News",
            "bbc news" to "BBC News",
            "bbc america" to "BBC America",
            "al jazeera" to "Al Jazeera",
            "sky sports f1" to "Sky Sports F1",
            "sky sports premier league" to "Sky Sports Premier League",
            "sky sports main event" to "Sky Sports Main Event",
            "hbo 2" to "HBO2",
            "hbo2" to "HBO2",
            "showtime east" to "Showtime East",
            "showtime west" to "Showtime West",
            "starz east" to "Starz East",
            "starz west" to "Starz West",
            "cinemax east" to "Cinemax East",
            "cinemax west" to "Cinemax West",
            "e!" to "E!",
            "e! entertainment" to "E!",
        )

    private val whitespaceRegex = Regex("""\s+""")
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val channelRegionSuffixRegex = Regex("""(?i)\.([a-z]{2})$""")

    fun cleanChannel(item: Item): CleanedChannel {
        val rawTitle =
            item.title.takeUnless { it.isBlank() || it.equals("null", true) }
                ?: item.channel.takeUnless { it.isBlank() || it.equals("null", true) }.orEmpty()
        val cleaned = cleanChannelName(rawTitle)
        if (cleaned.regionBadge.isNotBlank() || item.channel.isBlank() || item.channel.equals("null", true)) return cleaned
        val inferredRegion = inferRegionFromChannelId(item.channel)
        return if (inferredRegion.isNotBlank()) cleaned.copy(regionBadge = inferredRegion) else cleaned
    }

    fun cleanChannelName(raw: String): CleanedChannel {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", true)) return CleanedChannel(displayTitle = "")
        cache[trimmed]?.let { return it }
        val computed = computeCleanChannel(trimmed)
        cache[trimmed] = computed
        return computed
    }

    private fun inferRegionFromChannelId(channelId: String): String {
        val m = channelRegionSuffixRegex.find(channelId.trim()) ?: return ""
        return regionMap[m.groupValues[1].uppercase(Locale.ROOT)].orEmpty()
    }

    private fun computeCleanChannel(raw: String): CleanedChannel {
        val qualitySet = LinkedHashSet<String>()
        var region = ""
        var isBackup = false

        fun recordRegion(token: String) {
            val mapped = regionMap[token.trim().uppercase().removeSuffix(".")] ?: return
            if (region.isEmpty()) region = mapped
        }

        fun recordQuality(rawToken: String) {
            val norm = rawToken.trim().uppercase(Locale.ROOT).replace(whitespaceRegex, "")
            when (norm) {
                "4KUHD" -> {
                    qualitySet += "4K"
                    qualitySet += "UHD"
                }
                else -> qualitySet += norm
            }
        }

        fun classifyToken(rawToken: String): Boolean {
            val upper = rawToken.trim().uppercase(Locale.ROOT).replace(whitespaceRegex, " ")
            val compact = upper.replace(" ", "")
            if (upper in regionMap || upper.removeSuffix(".") in regionMap) {
                recordRegion(upper)
                return true
            }
            if (upper in backupTokens || compact in backupTokens) {
                isBackup = true
                return true
            }
            if (compact in qualityOrder || compact == "4KUHD") {
                recordQuality(upper)
                return true
            }
            if (upper in noiseTokens || compact in noiseTokens) {
                return true
            }
            return false
        }

        var working = raw.trim()
        // 1. Strip decorative hashes/stars/bars wrapping the title
        working = working.replace(leadingDecorRegex, "").replace(trailingDecorRegex, "").trim()

        // 2. Strip leading channel numbers with explicit delimiter like "101 | ESPN"
        working = working.replace(channelNumberPrefixRegex, "").trim()

        // 3. Strip stacked provider/region/quality prefixes
        while (working.isNotEmpty()) {
            val sepMatch = sepPrefixRegex.find(working)
            if (sepMatch != null) {
                val tok = sepMatch.groupValues[1]
                val upper = tok.trim().uppercase()
                if (upper !in categoryPrefixes) {
                    classifyToken(tok)
                }
                working = working.substring(sepMatch.range.last + 1).trimStart()
                continue
            }
            val bareMatch = bareLeadingNoiseRegex.find(working)
            if (bareMatch != null) {
                val candidateRest = working.substring(bareMatch.range.last + 1).trimStart()
                if (candidateRest.isNotEmpty()) {
                    classifyToken(bareMatch.groupValues[1])
                    working = candidateRest
                    continue
                }
            }
            break
        }

        // 4. Inspect bracketed [...] and parenthesized (...) tags inline
        working =
            bracketOrParenRegex.replace(working) { m ->
                val inner = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
                val upper = inner.uppercase(Locale.ROOT).replace(whitespaceRegex, " ")
                when {
                    upper == "EAST" -> " East "
                    upper == "WEST" -> " West "
                    classifyToken(inner) -> " "
                    upper in singleLetterNoiseTags -> " "
                    parenCallsignRegex.matches(upper) && upper !in callsignExclusionWords -> " "
                    else -> m.value
                }
            }

        working = working.replace(multiSpaceRegex, " ").trim()

        // 5. Strip trailing noise/quality/backup/region suffixes
        while (working.isNotEmpty()) {
            val trailTag = trailingTagRegex.find(working)
            if (trailTag != null) {
                val candidate = working.removeRange(trailTag.range).trim()
                if (candidate.isNotEmpty()) {
                    classifyToken(trailTag.groupValues[1])
                    working = candidate
                    continue
                }
            }
            val trailRegSep = trailingRegionSepRegex.find(working)
            if (trailRegSep != null) {
                val candidate = working.removeRange(trailRegSep.range).trim()
                if (candidate.isNotEmpty()) {
                    recordRegion(trailRegSep.groupValues[1])
                    working = candidate
                    continue
                }
            }
            val trailRegWord = trailingRegionWordRegex.find(working)
            if (trailRegWord != null) {
                val candidate = working.removeRange(trailRegWord.range).trim()
                if (candidate.isNotEmpty()) {
                    recordRegion(trailRegWord.groupValues[1])
                    working = candidate
                    continue
                }
            }
            break
        }

        // 6. Strip trailing station callsigns when preceded by network/city context
        val suffixCallsign = trailingCallsignWithSuffixRegex.find(working)
        if (suffixCallsign != null) {
            val candidate = working.removeRange(suffixCallsign.range).trim()
            if (candidate.isNotEmpty()) working = candidate
        }
        val affCallsign = trailingAffiliateCallsignRegex.find(working)
        if (affCallsign != null) {
            val call = affCallsign.groupValues[2].uppercase()
            if (call !in callsignExclusionWords) {
                working = affCallsign.groupValues[1].trim()
            }
        }

        // Final cleanup of stray edge punctuation/whitespace
        working =
            working
                .replace(leadingDecorRegex, "")
                .replace(trailingDecorRegex, "")
                .replace(multiSpaceRegex, " ")
                .trim()

        val displayTitle = canonicalizeTitle(working.ifBlank { raw.trim() })
        val orderedQuality =
            qualityOrder.filter { it in qualitySet } +
                qualitySet.filter { it !in qualityOrder }
        val brand = ChannelBrandCatalog.match(displayTitle)

        return CleanedChannel(
            displayTitle = displayTitle,
            qualityBadges = orderedQuality,
            regionBadge = region,
            brandInfo = brand,
            isBackupFeed = isBackup,
        )
    }

    private fun canonicalizeTitle(input: String): String {
        val compact = input.replace(whitespaceRegex, " ").trim()
        if (compact.isEmpty()) return ""
        canonicalAliases[compact.lowercase(Locale.ROOT)]?.let { return it }

        val words = compact.split(" ")
        val formatted =
            words.mapIndexed { idx, word ->
                formatWord(word, isEdge = (idx == 0 || idx == words.lastIndex))
            }.joinToString(" ")

        return canonicalAliases[formatted.lowercase(Locale.ROOT)] ?: formatted
    }

    private fun formatWord(word: String, isEdge: Boolean): String {
        if (word.isEmpty()) return word
        val upper = word.uppercase(Locale.ROOT)
        if (upper in preservedAcronyms) return upper

        // Preserve intentional mixed-case words (e.g., beIN, truTV, NewsNation, MotorTrend)
        val hasUpper = word.any(Char::isUpperCase)
        val hasLower = word.any(Char::isLowerCase)
        if (hasUpper && hasLower) return word

        val lower = word.lowercase(Locale.ROOT)
        if (!isEdge && lower in lowercaseConnectors) return lower

        // Handle hyphenated sub-parts (e.g., "SAN FRANCISCO-OAKLAND")
        if ('-' in word) {
            return word.split('-').joinToString("-") { part ->
                val partUpper = part.uppercase(Locale.ROOT)
                if (partUpper in preservedAcronyms) partUpper
                else part.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase(Locale.ROOT) }
            }
        }
        // Handle apostrophe names (e.g., "O'REILLY")
        if ('\'' in word) {
            return word.split('\'').joinToString("'") { part ->
                part.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase(Locale.ROOT) }
            }
        }
        return lower.replaceFirstChar { it.uppercase(Locale.ROOT) }
    }
}

fun cleanChannel(item: Item): CleanedChannel = ChannelCleaner.cleanChannel(item)

fun cleanChannelName(raw: String): CleanedChannel = ChannelCleaner.cleanChannelName(raw)
