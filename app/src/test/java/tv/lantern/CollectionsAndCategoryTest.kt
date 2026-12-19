package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class CollectionsAndCategoryTest {
    @Test
    fun `buildFranchiseCollections groups sequels together`() {
        val m1 = Item("Resident Evil (2002)", "https://example.invalid/1", 0, false, rating = "7.6")
        val m2 = Item("Resident Evil: Apocalypse (2004)", "https://example.invalid/2", 0, false, rating = "6.2")
        val m3 = Item("Munich (2005)", "https://example.invalid/3", 0, false, rating = "7.8")
        val cols = buildFranchiseCollections(listOf(m1, m2, m3))
        assertEquals(1, cols.size)
        assertEquals("Resident Evil", cols.first().first)
        assertEquals(2, cols.first().second.size)
    }

    @Test
    fun `applyCategoryPreferences puts pinned first and hides hidden while protecting All and Favorites`() {
        val cats = listOf("All", "Sports", "News", "Kids", "Favorites")
        val result = applyCategoryPreferences(cats, hidden = setOf("Kids", "All"), pinned = listOf("News"))
        assertEquals(listOf("News", "All", "Sports", "Favorites"), result)
    }

    @Test
    fun `buildSmartRows uses releaseYear from title or date strings for 90s & Classic Hits`() {
        val c1 = Item("The Matrix (1999)", "https://example.invalid/c1", 0, false, rating = "8.7")
        val c2 = Item("Jurassic Park", "https://example.invalid/c2", 0, false, year = "1993-06-11", rating = "8.2")
        val c3 = Item("Goodfellas (1990)", "https://example.invalid/c3", 0, false, rating = "8.7")
        val rows = buildSmartRows(listOf(c1, c2, c3), emptyList())
        val classics = rows.firstOrNull { it.first == "90s & Classic Hits" }?.second.orEmpty()
        assertEquals(3, classics.size)
    }
}
