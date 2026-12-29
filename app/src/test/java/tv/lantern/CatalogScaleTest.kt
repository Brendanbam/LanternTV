package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class CatalogScaleTest {
    private fun runSize(size: Int) {
        val movieCount = size * 4 / 5
        val items = List(size) { i ->
            val series = i >= movieCount
            val name = if (series) "Northern Lights Z${i}Q" else "Harbor Road Z${i}Q"
            val label = "EN | $name 1080p (${2000 + i % 25})"
            Item(label, if (series) "" else "https://example.invalid/movie/$i.mp4", 0,
                version = "demo:$i", genre = "Genre ${i % 20}", show = if (series) label else "",
                seriesId = if (series) i.toString() else "", addedAt = (i * 9781L) % 100003,
                rating = "${5 + i % 5}.${i % 10}", castNames = listOf("Actor ${i % 300}", "Guest ${i % 800}"),
                artworkUrl = "https://example.invalid/poster/$i.jpg")
        }
        fun <T> bench(label: String, block: () -> T): T {
            val start = System.nanoTime()
            val result = block()
            println("SCALE $size $label ${(System.nanoTime() - start) / 1000000.0}")
            return result
        }
        val idx = bench("index") { CatalogIndex.build(emptyList(), items) }
        assertEquals(movieCount, idx.movies.size)
        assertEquals(size - movieCount, idx.shows.size)
        val snapshot = HomeCatalog(items, true)
        val home = bench("home") { snapshot.shelves.value }
        val movies = bench("movies") { LibraryGrid(filterAndSortLibraryItems(idx.movies, "", "All", 3, false), 6) }
        val shows = bench("shows") { LibraryGrid(filterAndSortLibraryItems(idx.shows, "", "All", 3, true), 6) }
        assertEquals(movieCount, movies.titles.size)
        assertEquals(size - movieCount, shows.titles.size)
        assertEquals(movies.titles.take(14), home.movies)
        assertEquals(shows.titles.take(14), home.shows)
        assertEquals(movies.rows.size, movies.rowIndex.size)
        assertEquals(shows.rows.size, shows.rowIndex.size)
        val needle = "Z${size - 1}Q"
        val hits = bench("titleSearch") { searchLibrary(needle, emptyList(), emptyMap(), items, 0, "All") }
        assertEquals(items.last().id, hits.single().item.id)
        assertTrue(bench("castMiss") { castMatches(needle, items, emptyMap(), emptySet(), "All", false) }.isEmpty())
        val genre = bench("genre") { filterAndSortLibraryItems(idx.moviesForGenre("Genre 3"), "", "Genre 3", 3, false) }
        assertEquals(movieCount / 20, genre.size)
        val franchises = bench("collections") { snapshot.franchises.value }
        assertSame(home, snapshot.shelves.value)
        assertSame(franchises, snapshot.franchises.value)
    }

    @Test fun topRowsPreserveThresholdsAndOriginalTieOrder() {
        val samples = listOf("7.4", "7.5", "9.9", "8.7", "NaN", "", "unknown", "7.3")
        val titles = List(500) { Item("Movie $it", "item/$it", 0, rating = samples[it % samples.size]) }
        fun reference(minimum: Float) = titles.filter { (it.rating.toFloatOrNull() ?: 0f) >= minimum }
            .sortedByDescending { it.rating.toFloatOrNull() }.take(24)
        val rows = buildSmartRows(titles, titles).toMap()
        assertEquals(reference(7.4f), rows["Top Rated Movies"])
        assertEquals(reference(7.5f), rows["Acclaimed Series"])
        val small = buildSmartRows(titles.take(8), titles.take(8)).toMap()
        assertEquals(4, small["Top Rated Movies"]?.size)
        assertEquals(3, small["Acclaimed Series"]?.size)
    }

    @Test fun largeProviderCatalog() {
        runSize(1000)
        for (size in listOf(10000, 50000, 100000)) repeat(3) { runSize(size) }
    }
}
