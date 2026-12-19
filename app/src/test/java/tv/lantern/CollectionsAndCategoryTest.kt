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
}
