package tv.lantern

enum class FailoverMatchTier(val rank: Int) {
    EXACT(0),
    EPG(1),
    AFFILIATE_BACKUP(2),
}

enum class StreamQualityTier {
    UHD_4K,
    FHD,
    HD,
    UNKNOWN,
    SD,
}

data class RankedAlternate(
    val item: Item,
    val tier: FailoverMatchTier,
    val healthScore: Int,
    val qualityTier: StreamQualityTier,
    val exactRegionMatch: Boolean,
)

internal data class ChannelNameSignature(
    val exactNormalized: String,
    val regionalNormalized: String,
    val affiliateBase: String,
    val qualityTier: StreamQualityTier,
)

/**
 * Ranks alternate live streams and manages bounded automatic failover hops per channel session.
 * Automatic failover is strictly capped at [maxAutoFailoverHops] (default 3) so it can never loop.
 */
class StreamFailoverManager(
    maxAutoFailoverHops: Int = DEFAULT_MAX_AUTO_FAILOVER_HOPS,
) {
    val maxAutoFailoverHops: Int = maxAutoFailoverHops.coerceAtLeast(0)

    var autoFailoverHops: Int = 0
        private set

    val triedIds: MutableSet<String> = mutableSetOf()

    var sessionChannelId: String? = null
        private set

    val canAutoFailover: Boolean
        get() = autoFailoverHops < maxAutoFailoverHops

    val remainingAutoHops: Int
        get() = (maxAutoFailoverHops - autoFailoverHops).coerceAtLeast(0)

    fun startSession(channel: Item) {
        sessionChannelId = channel.id
        autoFailoverHops = 0
        triedIds.clear()
        triedIds.add(channel.id)
    }

    fun reset() {
        sessionChannelId = null
        autoFailoverHops = 0
        triedIds.clear()
    }

    fun findAlternates(
        failed: Item,
        channels: List<Item>,
        triedIds: Set<String> = this.triedIds,
        health: MirrorHealth? = null,
    ): List<Item> = Companion.findAlternates(failed, channels, triedIds, health)

    fun rankAlternates(
        failed: Item,
        channels: List<Item>,
        triedIds: Set<String> = this.triedIds,
        health: MirrorHealth? = null,
    ): List<RankedAlternate> = Companion.rankAlternates(failed, channels, triedIds, health)

    /**
     * Stateful auto-failover step. Returns `null` once [maxAutoFailoverHops] is reached
     * or when no untried alternate feed exists.
     */
    fun nextBackup(
        failed: Item,
        channels: List<Item>,
        health: MirrorHealth? = null,
    ): Item? {
        if (!failed.live) return null
        if (sessionChannelId == null) sessionChannelId = failed.id
        triedIds.add(failed.id)
        if (autoFailoverHops >= maxAutoFailoverHops) return null
        val backup = findAlternates(failed, channels, triedIds, health).firstOrNull() ?: return null
        triedIds.add(backup.id)
        autoFailoverHops++
        return backup
    }

    /**
     * Stateless/explicit-state overload for callers tracking [triedIds] and [hopsUsed] externally.
     */
    fun nextBackup(
        failed: Item,
        channels: List<Item>,
        triedIds: Set<String>,
        health: MirrorHealth? = null,
        hopsUsed: Int = autoFailoverHops,
    ): Item? {
        if (!failed.live || hopsUsed >= maxAutoFailoverHops) return null
        return findAlternates(failed, channels, triedIds + failed.id, health).firstOrNull()
    }

    /**
     * Selects the best backup feed for manual one-click recovery, even after automatic failover
     * has reached [maxAutoFailoverHops]. Prefers untried feeds first, then falls back to any other
     * matching feed (excluding [failed]).
     */
    fun findManualBackup(
        failed: Item,
        channels: List<Item>,
        triedIds: Set<String> = this.triedIds,
        health: MirrorHealth? = null,
    ): Item? {
        if (!failed.live) return null
        return findAlternates(failed, channels, triedIds, health).firstOrNull()
            ?: findAlternates(failed, channels, setOf(failed.id), health).firstOrNull()
    }

    fun recordManualSwitch(from: Item, to: Item) {
        triedIds.add(from.id)
        autoFailoverHops = 0
        sessionChannelId = to.id
    }

    companion object {
        const val DEFAULT_MAX_AUTO_FAILOVER_HOPS = 3

        private val bracketPrefixRegex =
            Regex(
                """(?i)^\s*\[(?:4K|UHD|FHD|HD|SD|RAW|VIP|DIRECT|US|USA|UK|GB|CA|AU|EN|ENG|ES|NF|ENGLISH|SPORTS?|NEWS|MOVIES?|KIDS|HEVC|H\.?265)\]\s*"""
            )
        private val pipePrefixRegex =
            Regex(
                """(?i)^\s*(?:4K|UHD|FHD|HD|VIP|KIDS|SPORTS?|MOVIES?|NEWS|TV|PRIME|RAW|HDTV|SD|HEVC|H\.?265|BK|DIRECT|US|USA|UK|GB|CA|AU|EN|ENG|ES|NF|ENGLISH)\s*[|:\-]\s*"""
            )
        private val trailingTagRegex =
            Regex(
                """(?i)(?:\s*[\[(](?:4K(?:\s+UHD)?|UHD|FHD|HDTV|HD|SD|RAW|HEVC|H\.?265|H\.?264|DIRECT|VIP|2160p|1080[pi]|720p|480p|HDR10\+?|HDR|60FPS|50FPS|30FPS|US|USA|UK|GB|CA|AU|EN|ENG|ES|NF)[\])]|\s+(?:4K\s+UHD|4K|UHD|FHD|HDTV|HD|RAW|SD|HEVC|H\.?265|H\.?264|DIRECT|2160p|1080[pi]|720p|480p|HDR10\+?|HDR|60FPS|50FPS|30FPS))\s*$"""
            )
        private val trailingDirectionParenRegex =
            Regex("""(?i)\s*[\[(](east|west|pacific|central|mountain|atlantic)[\])]\s*$""")
        private val trailingDirectionWordRegex =
            Regex("""(?i)\s+(east|west|pacific|central|mountain|atlantic)\s*$""")
        private val trailingBackupSuffixRegex =
            Regex(
                """(?i)(?:\s*[\[(](?:backup|bkp|bk|alt|mirror|feed|server|link|spare|secondary)(?:\s*\d+)?[\])]|\s+(?:backup|bkp|bk|alt|mirror|feed|server|link|spare|secondary)(?:\s*\d+)?)\s*$"""
            )
        private val trailingAnyParenRegex = Regex("""\s*[\[(]([^\[\]()]{2,28})[\])]\s*$""")
        private val trailingCallsignWordRegex =
            Regex("""\s+([WK][A-Z]{2,3}(?:-(?:TV|DT|CD|LP))?)\s*$""")
        private val protectedEditionContentRegex =
            Regex(
                """(?i)\b(?:\d+|one|two|three|four|five|six|spanish|espanol|deportes|news|classic|kids|junior|jr|plus|extra|business|comedy|movies|family|sports?)\b"""
            )
        private val nonProtectedCallsignWords =
            setOf("WEST", "KIDS", "WORK", "WEEK", "WIDE", "WILD", "WITH", "WILL", "WHEN", "WHAT")

        private val uhdRegex = Regex("""(?i)(?:^|[^a-z0-9])(4K|UHD|2160p)(?=[^a-z0-9]|$)""")
        private val fhdRegex = Regex("""(?i)(?:^|[^a-z0-9])(FHD|1080[pi])(?=[^a-z0-9]|$)""")
        private val hdRegex = Regex("""(?i)(?:^|[^a-z0-9])(HD|HDTV|720p)(?=[^a-z0-9]|$)""")
        private val sdRegex = Regex("""(?i)(?:^|[^a-z0-9])(SD|480p|360p)(?=[^a-z0-9]|$)""")
        private val nonAlnumRegex = Regex("""[^a-z0-9]+""")

        fun detectQualityTier(rawTitle: String): StreamQualityTier =
            when {
                uhdRegex.containsMatchIn(rawTitle) -> StreamQualityTier.UHD_4K
                fhdRegex.containsMatchIn(rawTitle) -> StreamQualityTier.FHD
                hdRegex.containsMatchIn(rawTitle) -> StreamQualityTier.HD
                sdRegex.containsMatchIn(rawTitle) -> StreamQualityTier.SD
                else -> StreamQualityTier.UNKNOWN
            }

        internal fun analyzeChannelName(rawTitle: String): ChannelNameSignature {
            val qualityTier = detectQualityTier(rawTitle)
            var cleaned = rawTitle.trim()

            // 1. Strip leading provider/region/quality prefixes (stacked pipes or brackets)
            while (cleaned.isNotEmpty()) {
                val bracket = bracketPrefixRegex.find(cleaned)
                if (bracket != null) {
                    cleaned = cleaned.substring(bracket.range.last + 1).trimStart()
                    continue
                }
                val pipe = pipePrefixRegex.find(cleaned)
                if (pipe != null) {
                    cleaned = cleaned.substring(pipe.range.last + 1).trimStart()
                    continue
                }
                break
            }

            // 2. Strip trailing quality and region tags
            while (cleaned.isNotEmpty()) {
                val m = trailingTagRegex.find(cleaned) ?: break
                val next = cleaned.removeRange(m.range).trimEnd()
                if (next.isBlank()) break
                cleaned = next
            }

            val exactNormalized = normalizeTokens(cleaned)

            // 3. Strip timezone/feed direction (East/West/Pacific...) for regional variant matching
            var regional = cleaned
            while (regional.isNotEmpty()) {
                val parenDir = trailingDirectionParenRegex.find(regional)
                if (parenDir != null) {
                    val next = regional.removeRange(parenDir.range).trimEnd()
                    if (next.isNotBlank()) {
                        regional = next
                        continue
                    }
                }
                val wordDir = trailingDirectionWordRegex.find(regional)
                if (wordDir != null) {
                    val next = regional.removeRange(wordDir.range).trimEnd()
                    if (next.isNotBlank()) {
                        regional = next
                        continue
                    }
                }
                break
            }
            val regionalNormalized = normalizeTokens(regional)

            // 4. Strip affiliate callsigns and backup suffixes for Tier 3 matching
            var affiliate = regional
            while (affiliate.isNotEmpty()) {
                val backupMatch = trailingBackupSuffixRegex.find(affiliate)
                if (backupMatch != null) {
                    val next = affiliate.removeRange(backupMatch.range).trimEnd()
                    if (normalizeTokens(next).length >= 2) {
                        affiliate = next
                        continue
                    }
                }
                val parenMatch = trailingAnyParenRegex.find(affiliate)
                if (parenMatch != null) {
                    val inside = parenMatch.groupValues[1].trim()
                    if (!protectedEditionContentRegex.containsMatchIn(inside)) {
                        val next = affiliate.removeRange(parenMatch.range).trimEnd()
                        if (normalizeTokens(next).length >= 2) {
                            affiliate = next
                            continue
                        }
                    }
                }
                val callsignMatch = trailingCallsignWordRegex.find(affiliate)
                if (callsignMatch != null) {
                    val token = callsignMatch.groupValues[1]
                    if (token !in nonProtectedCallsignWords) {
                        val next = affiliate.removeRange(callsignMatch.range).trimEnd()
                        if (normalizeTokens(next).length >= 2) {
                            affiliate = next
                            continue
                        }
                    }
                }
                val dirMatch =
                    trailingDirectionParenRegex.find(affiliate)
                        ?: trailingDirectionWordRegex.find(affiliate)
                if (dirMatch != null) {
                    val next = affiliate.removeRange(dirMatch.range).trimEnd()
                    if (normalizeTokens(next).length >= 2) {
                        affiliate = next
                        continue
                    }
                }
                val tagMatch = trailingTagRegex.find(affiliate)
                if (tagMatch != null) {
                    val next = affiliate.removeRange(tagMatch.range).trimEnd()
                    if (normalizeTokens(next).length >= 2) {
                        affiliate = next
                        continue
                    }
                }
                break
            }
            val affiliateBase = normalizeTokens(affiliate)

            return ChannelNameSignature(
                exactNormalized = exactNormalized,
                regionalNormalized = regionalNormalized,
                affiliateBase = affiliateBase,
                qualityTier = qualityTier,
            )
        }

        private fun normalizeTokens(input: String): String =
            input
                .replace("+", " plus ")
                .lowercase()
                .replace(nonAlnumRegex, " ")
                .trim()

        private fun qualityPreferenceScore(
            candidate: StreamQualityTier,
            failedQuality: StreamQualityTier,
        ): Int =
            if (failedQuality == StreamQualityTier.UHD_4K) {
                // Slightly prefer reliable FHD/HD feeds over another 4K feed when 4K failed
                when (candidate) {
                    StreamQualityTier.FHD -> 5
                    StreamQualityTier.HD -> 4
                    StreamQualityTier.UNKNOWN -> 3
                    StreamQualityTier.SD -> 2
                    StreamQualityTier.UHD_4K -> 1
                }
            } else {
                when (candidate) {
                    StreamQualityTier.FHD -> 5
                    StreamQualityTier.HD -> 4
                    StreamQualityTier.UHD_4K -> 3
                    StreamQualityTier.UNKNOWN -> 2
                    StreamQualityTier.SD -> 1
                }
            }

        fun findExactMirrors(
            target: Item,
            channels: List<Item>,
            triedIds: Set<String> = emptySet(),
            health: MirrorHealth? = null,
        ): List<Item> =
            rankAlternates(target, channels, triedIds, health)
                .filter { it.tier == FailoverMatchTier.EXACT }
                .map { it.item }

        fun findAlternates(
            failed: Item,
            channels: List<Item>,
            triedIds: Set<String> = emptySet(),
            health: MirrorHealth? = null,
        ): List<Item> = rankAlternates(failed, channels, triedIds, health).map { it.item }

        fun rankAlternates(
            failed: Item,
            channels: List<Item>,
            triedIds: Set<String> = emptySet(),
            health: MirrorHealth? = null,
        ): List<RankedAlternate> {
            if (!failed.live || channels.isEmpty()) return emptyList()
            val targetSig = analyzeChannelName(failed.title)
            val targetHasName = targetSig.regionalNormalized.isNotEmpty()
            val targetHasEpg = failed.channel.isNotBlank()

            val seenIds = HashSet<String>()
            val ranked = ArrayList<RankedAlternate>()

            for (candidate in channels) {
                if (!candidate.live || candidate.url.isBlank()) continue
                if (candidate.id == failed.id || candidate.id in triedIds) continue
                if (!seenIds.add(candidate.id)) continue

                val candSig = analyzeChannelName(candidate.title)
                val exactRegion =
                    targetHasName &&
                        candSig.exactNormalized.isNotEmpty() &&
                        candSig.exactNormalized == targetSig.exactNormalized
                val exactRegional =
                    targetHasName &&
                        candSig.regionalNormalized.isNotEmpty() &&
                        candSig.regionalNormalized == targetSig.regionalNormalized
                val epgMatch =
                    targetHasEpg && candidate.channel.equals(failed.channel, ignoreCase = true)
                val affiliateMatch =
                    targetHasName &&
                        targetSig.affiliateBase.length >= 2 &&
                        candSig.affiliateBase.length >= 2 &&
                        candSig.affiliateBase == targetSig.affiliateBase

                val tier =
                    when {
                        exactRegion || exactRegional -> FailoverMatchTier.EXACT
                        epgMatch -> FailoverMatchTier.EPG
                        affiliateMatch -> FailoverMatchTier.AFFILIATE_BACKUP
                        else -> null
                    } ?: continue

                ranked.add(
                    RankedAlternate(
                        item = candidate,
                        tier = tier,
                        healthScore = health?.score(candidate.id) ?: 0,
                        qualityTier = candSig.qualityTier,
                        exactRegionMatch = exactRegion,
                    )
                )
            }

            ranked.sortWith(
                compareBy<RankedAlternate>(
                    { it.healthScore <= MirrorHealth.DEGRADED_THRESHOLD },
                    { it.tier.rank },
                    { -it.healthScore },
                    { -qualityPreferenceScore(it.qualityTier, targetSig.qualityTier) },
                    { !it.exactRegionMatch },
                )
            )
            return ranked
        }
    }
}
