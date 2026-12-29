package tv.lantern

private val franchiseSeparator = Regex("""[^a-z0-9]+""")
private val sequelSuffixRegex =
    Regex("""(?:\s*(?::|-)\s*.+|\s+(?:II|III|IV|V|VI|VII|VIII|IX|X|\d{1,2})|\s+Part\s+(?:\d+|I+V?|V?I+))\s*$""", RegexOption.IGNORE_CASE)

/**
 * Groups movies that belong to the same franchise (e.g. "Resident Evil", "John Wick")
 * by normalizing scrubbed titles and stripping common sequel/subtitle suffixes.
 */
fun buildFranchiseCollections(
    movies: List<Item>,
    cleanTitles: Boolean = true,
): List<Pair<String, List<Item>>> {
    if (movies.isEmpty()) return emptyList()
    val buckets = linkedMapOf<String, MutableList<Item>>()
    val displayNames = linkedMapOf<String, String>()
    for (m in movies) {
        if (m.local || m.live || m.show.isNotBlank()) continue
        val base = scrubTitle(m.title, enabled = cleanTitles).title
        val root =
            base.replace(sequelSuffixRegex, "")
                .trim()
                .trimEnd(':', '-', ' ')
        if (root.length < 4) continue
        val key = root.lowercase().replace(franchiseSeparator, " ").trim()
        if (key.length < 4) continue
        buckets.getOrPut(key) { mutableListOf() }.add(m)
        displayNames.putIfAbsent(key, root)
    }
    return buckets.entries
        .filter { it.value.size >= 2 }
        .sortedByDescending { it.value.size }
        .take(12)
        .map { (k, list) ->
            (displayNames[k] ?: k) to list.sortedBy { it.title }
        }
}

/**
 * Generates curated discovery rails from the loaded VOD catalog.
 */
fun buildSmartRows(
    movies: List<Item>,
    shows: List<Item>,
): List<Pair<String, List<Item>>> {
    val rows = mutableListOf<Pair<String, List<Item>>>()
    val topRated =
        movies
            .filter { (it.rating?.toFloatOrNull() ?: 0f) >= 7.4f }
            .sortedByDescending { it.rating?.toFloatOrNull() ?: 0f }
            .take(24)
    if (topRated.size >= 3) rows += "Top Rated Movies" to topRated

    val classics =
        movies
            .filter { it.releaseYear in 1975..2004 }
            .take(24)
    if (classics.size >= 3) rows += "90s & Classic Hits" to classics

    val topShows =
        shows
            .filter { (it.rating?.toFloatOrNull() ?: 0f) >= 7.5f }
            .sortedByDescending { it.rating?.toFloatOrNull() ?: 0f }
            .take(24)
    if (topShows.size >= 3) rows += "Acclaimed Series" to topShows

    return rows
}

/** Use only this account's loaded genres and watch list. No remote profiling. */
internal fun moreLikeThese(latest: List<Item>, history: List<Item>): List<Item> {
    fun key(item: Item) = item.seriesKey.ifBlank { item.id }
    fun genres(item: Item) = item.genre.split(',', '|', '/').map { it.trim().lowercase() }
        .filter { it.length > 2 }.distinct()
    val watched = history.map(::key).toHashSet()
    val interests = history.flatMap(::genres).toSet()
    if (interests.isEmpty()) return emptyList()
    return latest.asSequence().filter { !it.live && key(it) !in watched }
        .distinctBy(::key).filter { genres(it).any(interests::contains) }.take(16).toList()
}
