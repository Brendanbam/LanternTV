package tv.lantern

import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Immutable in-memory index over live channels and VOD catalog items for O(1) lookups
 * by item ID, genre, series key, EPG channel ID, and live category.
 */
class CatalogIndex private constructor(
    val byId: Map<String, Item>,
    val movies: List<Item>,
    val shows: List<Item>,
    val episodesBySeriesKey: Map<String, List<Item>>,
    val moviesByGenre: Map<String, List<Item>>,
    val showsByGenre: Map<String, List<Item>>,
    val movieGenres: List<String>,
    val showGenres: List<String>,
    val channelsById: Map<String, Item>,
    val channelsByEpgId: Map<String, List<Item>>,
    val channelsByCategory: Map<String, List<Item>>,
) {
    fun findById(id: String): Item? = byId[id]

    fun episodesFor(seriesKey: String): List<Item> = episodesBySeriesKey[seriesKey].orEmpty()

    fun moviesForGenre(genre: String): List<Item> =
        if (genre == "All") movies else moviesByGenre[genre].orEmpty()

    fun showsForGenre(genre: String): List<Item> =
        if (genre == "All") shows else showsByGenre[genre].orEmpty()

    fun channelById(id: String): Item? = channelsById[id]

    fun channelsForEpgId(epgId: String): List<Item> = channelsByEpgId[epgId].orEmpty()

    fun channelsForCategory(category: String): List<Item> =
        channelsByCategory[category].orEmpty()

    companion object {
        val EMPTY =
            CatalogIndex(
                byId = emptyMap(),
                movies = emptyList(),
                shows = emptyList(),
                episodesBySeriesKey = emptyMap(),
                moviesByGenre = emptyMap(),
                showsByGenre = emptyMap(),
                movieGenres = emptyList(),
                showGenres = emptyList(),
                channelsById = emptyMap(),
                channelsByEpgId = emptyMap(),
                channelsByCategory = emptyMap(),
            )

        private val episodeOrder = compareBy<Item>({ it.season }, { it.episode })

        private fun <K> freezeBuckets(
            src: Map<K, ArrayList<Item>>,
        ): Map<K, List<Item>> {
            if (src.isEmpty()) return emptyMap()
            val out = LinkedHashMap<K, List<Item>>(src.size)
            for ((k, list) in src) {
                out[k] = Collections.unmodifiableList(list)
            }
            return Collections.unmodifiableMap(out)
        }

        fun build(channels: List<Item>, catalog: List<Item>): CatalogIndex {
            if (channels.isEmpty() && catalog.isEmpty()) return EMPTY

            val byId = HashMap<String, Item>(channels.size + catalog.size)
            val channelsById = LinkedHashMap<String, Item>(channels.size)
            val channelsByEpgId = LinkedHashMap<String, ArrayList<Item>>()
            val channelsByCategory = LinkedHashMap<String, ArrayList<Item>>()

            for (ch in channels) {
                byId[ch.id] = ch
                channelsById[ch.id] = ch
                if (ch.channel.isNotBlank()) {
                    channelsByEpgId.getOrPut(ch.channel) { ArrayList(1) }.add(ch)
                }
                val cat = ch.genre.trim()
                if (cat.isNotEmpty()) {
                    channelsByCategory.getOrPut(cat) { ArrayList() }.add(ch)
                }
            }

            val movies = ArrayList<Item>(catalog.size)
            val shows = ArrayList<Item>()
            val seenSeriesKeys = HashSet<String>()
            val episodesBySeriesKey = LinkedHashMap<String, ArrayList<Item>>()
            val moviesByGenre = LinkedHashMap<String, ArrayList<Item>>()
            val showsByGenre = LinkedHashMap<String, ArrayList<Item>>()

            for (item in catalog) {
                byId[item.id] = item
                if (item.live) continue
                if (item.show.isBlank()) {
                    movies.add(item)
                    if (item.genre.isNotBlank()) {
                        moviesByGenre.getOrPut(item.genre) { ArrayList() }.add(item)
                    }
                } else {
                    val key = item.seriesKey
                    episodesBySeriesKey.getOrPut(key) { ArrayList(1) }.add(item)
                    if (seenSeriesKeys.add(key)) {
                        shows.add(item)
                        if (item.genre.isNotBlank()) {
                            showsByGenre.getOrPut(item.genre) { ArrayList() }.add(item)
                        }
                    }
                }
            }

            for (episodes in episodesBySeriesKey.values) {
                if (episodes.size > 1) {
                    episodes.sortWith(episodeOrder)
                }
            }

            val movieGenres =
                if (moviesByGenre.isEmpty()) emptyList()
                else Collections.unmodifiableList(moviesByGenre.keys.sorted())
            val showGenres =
                if (showsByGenre.isEmpty()) emptyList()
                else Collections.unmodifiableList(showsByGenre.keys.sorted())

            return CatalogIndex(
                byId = Collections.unmodifiableMap(byId),
                movies = Collections.unmodifiableList(movies),
                shows = Collections.unmodifiableList(shows),
                episodesBySeriesKey = freezeBuckets(episodesBySeriesKey),
                moviesByGenre = freezeBuckets(moviesByGenre),
                showsByGenre = freezeBuckets(showsByGenre),
                movieGenres = movieGenres,
                showGenres = showGenres,
                channelsById = Collections.unmodifiableMap(channelsById),
                channelsByEpgId = freezeBuckets(channelsByEpgId),
                channelsByCategory = freezeBuckets(channelsByCategory),
            )
        }

        suspend fun buildAsync(
            channels: List<Item>,
            catalog: List<Item>,
        ): CatalogIndex = withContext(Dispatchers.Default) { build(channels, catalog) }
    }
}
